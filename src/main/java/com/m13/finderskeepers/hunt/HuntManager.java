package com.m13.finderskeepers.hunt;

import com.m13.finderskeepers.FindersKeepers;
import com.m13.finderskeepers.Messages;
import com.m13.finderskeepers.api.HuntStartEvent;
import com.m13.finderskeepers.api.HuntStopEvent;
import com.m13.finderskeepers.api.PresentFoundEvent;
import com.m13.finderskeepers.model.Heads;
import com.m13.finderskeepers.model.ModelService;
import com.m13.finderskeepers.reward.RewardService;
import com.m13.finderskeepers.reward.RewardTable;
import com.m13.finderskeepers.theme.Schedule;
import com.m13.finderskeepers.theme.Theme;
import com.m13.finderskeepers.theme.Tier;
import com.m13.finderskeepers.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Runs the hunts: decides from the calendar (or a manual start) which theme is on, puts its
 * presents into the world, spawns random presents, handles a player opening one, and cleans up
 * when the hunt ends. One hunt runs at a time; when two scheduled windows overlap, the theme
 * with the higher {@code priority} wins.
 */
public final class HuntManager {

    /** A random present in the world. */
    public record RandomPresent(Placement placement, UUID spawnedFor, long expiresAt) {}

    private final FindersKeepers plugin;
    private final HuntState state;
    private final PlacementStore placements;
    private final PendingRemovals pending;
    private final SeasonStore seasons;
    private final ModelService models;
    private final RewardService rewards;

    private Theme active;
    private SeasonStore.Season season;
    private boolean manual;
    private ZonedDateTime endsAt;

    private final Map<String, RandomPresent> randoms = new HashMap<>();
    private final Map<UUID, Long> lastFind = new HashMap<>();
    private final List<BukkitTask> huntTasks = new ArrayList<>();
    private BukkitTask scheduler;
    private long tick;

    public HuntManager(FindersKeepers plugin, HuntState state, PlacementStore placements, PendingRemovals pending,
                       SeasonStore seasons, ModelService models, RewardService rewards) {
        this.plugin = plugin;
        this.state = state;
        this.placements = placements;
        this.pending = pending;
        this.seasons = seasons;
        this.models = models;
        this.rewards = rewards;
    }

    // ======================================================================
    // lifecycle
    // ======================================================================

    /** Called on enable, after everything is loaded. */
    public void startup() {
        cleanUpRandomsFromLastRun();
        // pick up where we left off without announcing it again
        String previous = state.activeTheme;
        String previousSeason = state.activeSeason;
        Desired d = desired();
        if (previous != null && (d == null || !d.theme.id().equals(previous))) {
            plugin.getLogger().info("Hunt '" + previous + "' is no longer scheduled; removing its presents.");
            removeThemeFromWorld(previous);
            state.activeTheme = null;
            state.activeSeason = null;
            state.save();
        }
        if (d != null) {
            boolean resume = d.theme.id().equals(previous)
                    && SeasonStore.seasonId(d.theme.id(), d.year).equals(previousSeason);
            start(d, !resume);
        }
        scheduler = Bukkit.getScheduler().runTaskTimer(plugin, this::schedulerTick, 20L * 30, 20L * 30);
    }

    public void shutdown() {
        if (scheduler != null) scheduler.cancel();
        cancelHuntTasks();
        for (RandomPresent r : new ArrayList<>(randoms.values())) despawnRandom(r);
        randoms.clear();
        state.randoms.clear();
        state.save();
    }

    /** Re-applies settings after /hunt reload (themes may have changed). */
    public void reloaded() {
        if (active != null) {
            Theme fresh = plugin.themes().get(active.id());
            if (fresh == null) {
                stop(true);
            } else {
                active = fresh;
                cancelHuntTasks();
                startHuntTasks();
            }
        }
        schedulerTick();
    }

    private record Desired(Theme theme, int year, boolean manual, ZonedDateTime endsAt) {}

    public ZoneId zone() {
        try {
            return ZoneId.of(plugin.getConfig().getString("timezone", "America/Edmonton"));
        } catch (RuntimeException e) {
            return ZoneId.systemDefault();
        }
    }

    public ZonedDateTime now() {
        return ZonedDateTime.now(zone());
    }

    private Desired desired() {
        ZonedDateTime now = now();
        HuntState.Override o = state.override;
        if (o != null) {
            if (o.until() > 0 && o.until() <= System.currentTimeMillis()) {
                state.override = null;
                state.save();
            } else {
                Theme t = plugin.themes().get(o.theme());
                if (t != null) {
                    ZonedDateTime end = o.until() > 0 ? ZonedDateTime.ofInstant(Instant.ofEpochMilli(o.until()), zone()) : null;
                    return new Desired(t, o.year(), true, end);
                }
            }
        }
        if (!plugin.getConfig().getBoolean("scheduler.enabled", true)) return null;
        Desired best = null;
        for (Theme t : plugin.themes().all()) {
            Optional<Schedule.Window> w = t.schedule().current(now);
            if (w.isEmpty()) continue;
            Long off = state.suppressed.get(t.id());
            if (off != null && off >= w.get().end().toInstant().toEpochMilli()) continue;
            if (best == null || t.priority() > best.theme.priority()) {
                best = new Desired(t, w.get().year(), false, w.get().end());
            }
        }
        return best;
    }

    private void schedulerTick() {
        Desired d = desired();
        if (d == null) {
            if (active != null) stop(true);
            return;
        }
        String wantSeason = SeasonStore.seasonId(d.theme.id(), d.year);
        if (active != null && active.id().equals(d.theme.id()) && season != null && season.id.equals(wantSeason)) {
            manual = d.manual;
            endsAt = d.endsAt;
            return;
        }
        if (active != null) stop(true);
        start(d, true);
    }

    private void start(Desired d, boolean announce) {
        active = d.theme;
        manual = d.manual;
        endsAt = d.endsAt;
        season = seasons.getOrCreate(active.id(), d.year);
        state.activeTheme = active.id();
        state.activeSeason = season.id;
        state.save();
        seasons.saveDirty();

        int placed = 0;
        if (active.hidden().enabled()) {
            for (Placement p : placements.forTheme(active.id())) {
                pending.cancel(p.world(), p.x(), p.y(), p.z());
                Location l = p.location();
                if (l != null && l.isChunkLoaded() && models.materialize(p)) placed++;
            }
        }
        pending.save();
        startHuntTasks();
        plugin.getLogger().info("Hunt started: " + active.id() + " (season " + season.id + ", "
                + placements.count(active.id()) + " hidden, " + placed + " in loaded chunks)"
                + (manual ? " [manual]" : ""));
        if (announce) {
            plugin.messages().broadcast("hunt-started", active, Messages.vars(
                    "season", season.id, "total", Integer.toString(placements.count(active.id()))));
        }
        Bukkit.getPluginManager().callEvent(new HuntStartEvent(active.id(), season.id, manual));
        // show opened looks to players already online
        for (Player pl : Bukkit.getOnlinePlayers()) refreshOpenedLooks(pl);
    }

    /** Ends the running hunt and takes its presents out of the world. */
    public void stop(boolean announce) {
        if (active == null) return;
        Theme t = active;
        String sid = season == null ? null : season.id;
        cancelHuntTasks();
        for (RandomPresent r : new ArrayList<>(randoms.values())) despawnRandom(r);
        randoms.clear();
        state.randoms.clear();
        removeThemeFromWorld(t.id());
        active = null;
        season = null;
        manual = false;
        endsAt = null;
        state.activeTheme = null;
        state.activeSeason = null;
        state.save();
        seasons.saveDirty();
        plugin.getLogger().info("Hunt stopped: " + t.id());
        if (announce) plugin.messages().broadcast("hunt-ended", t, Messages.vars("season", sid == null ? "" : sid));
        Bukkit.getPluginManager().callEvent(new HuntStopEvent(t.id(), sid));
    }

    private void removeThemeFromWorld(String themeId) {
        for (Placement p : placements.forTheme(themeId)) {
            Location l = p.location();
            if (l != null && l.isChunkLoaded()) models.dematerialize(p);
            else pending.add(p);
        }
        pending.save();
    }

    // ---------------- admin controls ----------------

    /** /hunt start: run a theme now, until {@code until} (epoch millis, 0 = until /hunt stop). */
    public void manualStart(Theme theme, long until) {
        state.override = new HuntState.Override(theme.id(), currentSeasonYear(theme), until);
        state.suppressed.remove(theme.id());
        state.save();
        schedulerTick();
    }

    /** /hunt stop: end the running hunt; a scheduled window stays off until it ends. */
    public void manualStop() {
        if (active == null) return;
        if (state.override != null) state.override = null;
        Optional<Schedule.Window> w = active.schedule().current(now());
        w.ifPresent(win -> state.suppressed.put(active.id(), win.end().toInstant().toEpochMilli()));
        state.save();
        stop(true);
    }

    /** Clears a /hunt stop so the calendar can start the theme again. */
    public void resume(String themeId) {
        state.suppressed.remove(themeId);
        state.save();
        schedulerTick();
    }

    /** The season year a manual start uses: the theme's current/most recent window, else this year. */
    public int currentSeasonYear(Theme theme) {
        ZonedDateTime now = now();
        Optional<Schedule.Window> w = theme.schedule().current(now);
        if (w.isPresent()) return w.get().year();
        return now.getYear();
    }

    // ======================================================================
    // queries
    // ======================================================================

    public Theme active() { return active; }

    public SeasonStore.Season season() { return season; }

    public boolean isManual() { return manual; }

    public ZonedDateTime endsAt() { return endsAt; }

    public boolean isActive(String themeId) {
        return active != null && (themeId == null || active.id().equalsIgnoreCase(themeId));
    }

    public int randomCount() { return randoms.size(); }

    public int hiddenTotal() {
        return active == null ? 0 : placements.count(active.id());
    }

    public int hiddenFound(UUID player) {
        if (season == null) return 0;
        SeasonStore.Progress p = season.progress(player);
        if (p == null) return 0;
        int n = 0;
        for (String id : p.hidden) if (placements.get(active.id(), id) != null) n++;
        return n;
    }

    public RandomPresent randomAt(String blockKey) {
        return randoms.get(blockKey);
    }

    // ======================================================================
    // chunks and players
    // ======================================================================

    public void onChunkLoad(Chunk chunk) {
        String world = chunk.getWorld().getName();
        long key = Placement.chunkKey(chunk.getX(), chunk.getZ());
        List<PendingRemovals.Entry> toRemove = pending.takeChunk(world, key);
        List<Placement> here = active != null && active.hidden().enabled() ? placements.inChunk(world, key) : List.of();
        if (toRemove.isEmpty() && here.isEmpty()) return;
        // change blocks a tick later, not inside the load event
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!chunk.isLoaded()) {
                // unloaded again before we got to it: keep the removals for next time
                for (PendingRemovals.Entry e : toRemove) pending.add(new Placement("pending", "", "", "", e.world(),
                        e.x(), e.y(), e.z(), BlockFace.UP, BlockFace.SOUTH, 0, e.original(), false));
                return;
            }
            for (PendingRemovals.Entry e : toRemove) {
                Placement current = placements.at(Placement.blockKey(e.world(), e.x(), e.y(), e.z()));
                if (current != null && active != null && current.theme().equals(active.id())) continue;
                if (randoms.containsKey(Placement.blockKey(e.world(), e.x(), e.y(), e.z()))) continue;
                models.restoreBlock(chunk.getWorld().getBlockAt(e.x(), e.y(), e.z()), e.original());
            }
            if (active != null) {
                for (Placement p : here) if (p.theme().equals(active.id())) models.materialize(p);
            }
        });
    }

    public void onChunkUnload(Chunk chunk) {
        models.forgetChunk(chunk.getWorld().getName(), Placement.chunkKey(chunk.getX(), chunk.getZ()),
                placements.inChunk(chunk.getWorld().getName(), Placement.chunkKey(chunk.getX(), chunk.getZ())));
    }

    /** Re-sends the opened look of presents this player found in a chunk they just received. */
    public void onPlayerChunk(Player player, Chunk chunk) {
        if (active == null || season == null) return;
        SeasonStore.Progress p = season.progress(player.getUniqueId());
        if (p == null || p.hidden.isEmpty()) return;
        List<Placement> here = placements.inChunk(chunk.getWorld().getName(), Placement.chunkKey(chunk.getX(), chunk.getZ()));
        if (here.isEmpty()) return;
        Theme t = active;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline() || active != t) return;
            for (Placement pl : here) {
                if (pl.theme().equals(t.id()) && p.hidden.contains(pl.id())) models.showOpened(player, pl, t.openedModel());
            }
        }, 2L);
    }

    public void refreshOpenedLooks(Player player) {
        if (active == null || season == null) return;
        SeasonStore.Progress p = season.progress(player.getUniqueId());
        if (p == null) return;
        for (String id : p.hidden) {
            Placement pl = placements.get(active.id(), id);
            if (pl != null) models.showOpened(player, pl, active.openedModel());
        }
    }

    // ======================================================================
    // finding a present
    // ======================================================================

    /** A player clicked a present. Returns true if the click was ours (cancel the event). */
    public boolean handleClick(Player player, String blockKey) {
        RandomPresent r = randoms.get(blockKey);
        if (r != null) {
            openRandom(player, r);
            return true;
        }
        Placement p = placements.at(blockKey);
        if (p == null) return false;
        if (active == null || !p.theme().equals(active.id())) return true;
        openHidden(player, p);
        return true;
    }

    private boolean preCheck(Player player) {
        if (!player.hasPermission("finderskeepers.find")) {
            plugin.messages().send(player, "no-permission", active);
            return false;
        }
        long now = System.currentTimeMillis();
        long cd = plugin.getConfig().getLong("limits.cooldown-ms", 750);
        Long last = lastFind.get(player.getUniqueId());
        if (last != null && now - last < cd) return false;
        int max = plugin.getConfig().getInt("limits.max-per-season", -1);
        if (max > 0 && season.count(player.getUniqueId()) >= max) {
            plugin.messages().send(player, "limit-reached", active, "max", Integer.toString(max));
            return false;
        }
        return true;
    }

    private void openHidden(Player player, Placement p) {
        SeasonStore.Progress prog = season.progress(player.getUniqueId());
        if (prog != null && prog.hidden.contains(p.id())) {
            playSound(player, p.center(), active.effects().alreadyFoundSound());
            plugin.messages().send(player, "already-found", active);
            models.showOpened(player, p, active.openedModel());
            return;
        }
        if (!preCheck(player)) return;
        PresentFoundEvent ev = new PresentFoundEvent(player, active.id(), season.id, p.id(), p.tier(), false, p.location());
        Bukkit.getPluginManager().callEvent(ev);
        if (ev.isCancelled()) return;

        lastFind.put(player.getUniqueId(), System.currentTimeMillis());
        prog = season.progressOrCreate(player.getUniqueId(), player.getName());
        prog.hidden.add(p.id());
        models.showOpened(player, p, active.openedModel());
        reward(player, p, "hidden:" + p.id());
        int found = hiddenFound(player.getUniqueId());
        int total = hiddenTotal();
        if (total > 0 && found >= total) plugin.messages().send(player, "all-found", active, "total", Integer.toString(total));
    }

    private void openRandom(Player player, RandomPresent r) {
        if (active == null) return;
        if (!preCheck(player)) return;
        Placement p = r.placement();
        PresentFoundEvent ev = new PresentFoundEvent(player, active.id(), season.id, p.id(), p.tier(), true, p.location());
        Bukkit.getPluginManager().callEvent(ev);
        if (ev.isCancelled()) return;

        lastFind.put(player.getUniqueId(), System.currentTimeMillis());
        despawnRandom(r);
        SeasonStore.Progress prog = season.progressOrCreate(player.getUniqueId(), player.getName());
        prog.random++;
        reward(player, p, "random");
    }

    private void reward(Player player, Placement p, String source) {
        Theme t = active;
        Tier tier = t.tier(p.tier());
        if (tier == null) tier = t.tiers().values().iterator().next();
        int count = season.count(player.getUniqueId());
        season.markDirty();

        Location at = p.center();
        playSound(player, at, t.effects().foundSound());
        spawnFoundParticles(at, t);

        plugin.messages().send(player, "found", t, "tier", tier.name(), "count", Integer.toString(count),
                "found", Integer.toString(hiddenFound(player.getUniqueId())), "total", Integer.toString(hiddenTotal()));
        int rolls = tier.rolls().roll(ThreadLocalRandom.current());
        List<RewardService.Given> given = rewards.givePresent(player, t, tier.key(), rolls, season.id, source);
        announce(player, t, given);

        for (RewardTable.Milestone m : t.rewards().milestones()) {
            if (!m.matches(count)) continue;
            List<RewardService.Given> mg = rewards.giveAll(player, t, m.rewards(), season.id, "milestone:" + m.id());
            String msg = m.message() != null ? m.message() : plugin.messages().raw("milestone", t);
            player.sendMessage(Text.parse(plugin.messages().fill(msg, t, Messages.vars("count", Integer.toString(count)))));
            announce(player, t, mg);
        }
    }

    private void announce(Player player, Theme t, List<RewardService.Given> given) {
        boolean queued = false;
        for (RewardService.Given g : given) {
            plugin.messages().send(player, "reward-line", t, "reward", g.nameMini(),
                    "rarity", g.rarity() == null ? "" : g.rarity().name());
            queued |= g.queued();
        }
        if (queued) {
            plugin.messages().send(player, "claim-queued", t, "count",
                    Integer.toString(plugin.claims().count(player.getUniqueId())));
        }
    }

    // ======================================================================
    // random presents
    // ======================================================================

    private void startHuntTasks() {
        if (active == null) return;
        Theme.RandomSettings rs = active.random();
        if (rs.enabled()) {
            long interval = rs.intervalSeconds() * 20L;
            huntTasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::spawnRound, interval, interval));
            huntTasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::randomEffects,
                    Math.max(5, rs.particleTicks()), Math.max(5, rs.particleTicks())));
        }
        Theme.HiddenSettings hs = active.hidden();
        if (hs.enabled() && hs.hintParticles()) {
            huntTasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::hintParticles,
                    Math.max(5, hs.hintTicks()), Math.max(5, hs.hintTicks())));
        }
        if (active.actionBarEnabled()) {
            huntTasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::actionBar, 40L, 40L));
        }
        huntTasks.add(Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            seasons.saveDirty();
            plugin.claims().save();
        }, 20L * 60, 20L * 60));
    }

    private void cancelHuntTasks() {
        for (BukkitTask t : huntTasks) t.cancel();
        huntTasks.clear();
    }

    private void spawnRound() {
        if (active == null) return;
        Theme.RandomSettings rs = active.random();
        for (Player pl : Bukkit.getOnlinePlayers()) {
            if (randoms.size() >= rs.maxActive()) break;
            if (!active.coversWorld(pl.getWorld())) continue;
            if (!pl.hasPermission("finderskeepers.find")) continue;
            if (pl.getGameMode() == org.bukkit.GameMode.SPECTATOR) continue;
            if (ThreadLocalRandom.current().nextDouble() >= rs.chancePerPlayer()) continue;
            spawnRandomNear(pl, null);
        }
    }

    /**
     * Spawns a random present near a player.
     *
     * @param tierKey a tier, or null for a weighted random tier
     * @return the present, or null if no spot was found
     */
    public RandomPresent spawnRandomNear(Player player, String tierKey) {
        if (active == null) return null;
        Theme.RandomSettings rs = active.random();
        Block spot = findSpot(player.getLocation(), rs.minDistance(), rs.maxDistance());
        if (spot == null) return null;
        Tier tier = tierKey != null ? active.tier(tierKey) : active.randomTier();
        if (tier == null) tier = active.randomTier();
        String original = spot.getType().isAir() ? null : spot.getBlockData().getAsString();
        BlockFace rot = Heads.rotationFromYaw(ThreadLocalRandom.current().nextFloat() * 360f);
        Placement p = new Placement("r" + Long.toString(System.nanoTime(), 36), active.id(), tier.key(), tier.randomModel(),
                spot.getWorld().getName(), spot.getX(), spot.getY(), spot.getZ(), BlockFace.UP, rot,
                ThreadLocalRandom.current().nextFloat() * 360f, original, true);
        if (!models.materialize(p)) return null;
        RandomPresent r = new RandomPresent(p, player.getUniqueId(), System.currentTimeMillis() + rs.despawnSeconds() * 1000L);
        randoms.put(p.blockKey(), r);
        state.randoms.add(p.blockKey() + "|" + (original == null ? "" : original));
        state.save();
        if (rs.notifyPlayer()) plugin.messages().send(player, "random-spawned", active, "tier", tier.name());
        return r;
    }

    /**
     * A spot on the ground near {@code origin}: solid ground below, and the spot itself air or
     * something replaceable (snow layer, grass, flowers). Tree canopies are skipped so presents
     * land under trees, not on top of the leaves.
     */
    Block findSpot(Location origin, int min, int max) {
        World w = origin.getWorld();
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < 16; attempt++) {
            double angle = rnd.nextDouble() * Math.PI * 2;
            double dist = min + rnd.nextDouble() * Math.max(1, max - min);
            int x = origin.getBlockX() + (int) Math.round(Math.cos(angle) * dist);
            int z = origin.getBlockZ() + (int) Math.round(Math.sin(angle) * dist);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            Block ground = w.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            // stay near the player's height (no presents on mountain tops far above or in ravines)
            if (Math.abs(ground.getY() - origin.getBlockY()) > 12) continue;
            Material g = ground.getType();
            if (!g.isSolid() || ground.isLiquid() || isBadGround(g)) continue;
            Block spot = ground.getRelative(BlockFace.UP);
            if (!(spot.getType().isAir() || (spot.isReplaceable() && !spot.isLiquid()))) continue;
            if (spot.getY() >= w.getMaxHeight()) continue;
            Block above = spot.getRelative(BlockFace.UP);
            if (!above.isPassable()) continue;
            String key = Placement.blockKey(w.getName(), spot.getX(), spot.getY(), spot.getZ());
            if (randoms.containsKey(key) || placements.at(key) != null) continue;
            return spot;
        }
        return null;
    }

    private static boolean isBadGround(Material m) {
        String n = m.name();
        return n.endsWith("_LEAVES") || n.equals("CACTUS") || n.equals("MAGMA_BLOCK") || n.endsWith("CAMPFIRE")
                || n.equals("POWDER_SNOW") || n.endsWith("_FENCE") || n.endsWith("_WALL") || n.endsWith("_HEAD")
                || n.endsWith("_SKULL") || n.equals("BARRIER");
    }

    private void despawnRandom(RandomPresent r) {
        Placement p = r.placement();
        randoms.remove(p.blockKey());
        state.randoms.removeIf(s -> s.startsWith(p.blockKey() + "|"));
        Location l = p.location();
        if (l != null && l.isChunkLoaded()) models.dematerialize(p);
        else if (l != null) {
            pending.add(p);
            pending.save();
        }
    }

    private void randomEffects() {
        if (active == null) return;
        long now = System.currentTimeMillis();
        Theme.RandomSettings rs = active.random();
        tick += Math.max(5, rs.particleTicks());
        boolean sound = rs.soundTicks() > 0 && tick % Math.max(rs.soundTicks(), 1) < Math.max(5, rs.particleTicks());
        Particle particle = particle(rs.particle());
        Iterator<RandomPresent> it = new ArrayList<>(randoms.values()).iterator();
        boolean changed = false;
        while (it.hasNext()) {
            RandomPresent r = it.next();
            if (now >= r.expiresAt()) {
                despawnRandom(r);
                changed = true;
                continue;
            }
            Location c = r.placement().center();
            if (c == null || !c.isChunkLoaded()) continue;
            if (particle != null) {
                try {
                    c.getWorld().spawnParticle(particle, c.clone().add(0, 0.6, 0), 4, 0.25, 0.25, 0.25, 0);
                } catch (IllegalArgumentException ignored) {
                }
            }
            if (sound) {
                try {
                    c.getWorld().playSound(c, rs.sound(), SoundCategory.AMBIENT, rs.soundVolume(), rs.soundPitch());
                } catch (RuntimeException ignored) {
                }
            }
        }
        if (changed) state.save();
    }

    private void cleanUpRandomsFromLastRun() {
        if (state.randoms.isEmpty()) return;
        for (String line : state.randoms) {
            String[] parts = line.split("\\|", 2);
            String[] c = parts[0].split(":");
            if (c.length != 4) continue;
            try {
                Placement p = new Placement("old", "", "", "", c[0], Integer.parseInt(c[1]), Integer.parseInt(c[2]),
                        Integer.parseInt(c[3]), BlockFace.UP, BlockFace.SOUTH, 0,
                        parts.length > 1 && !parts[1].isEmpty() ? parts[1] : null, true);
                Location l = p.location();
                if (l != null && l.isChunkLoaded()) models.restoreBlock(l.getBlock(), p.original());
                else pending.add(p);
            } catch (NumberFormatException ignored) {
            }
        }
        state.randoms.clear();
        state.save();
        pending.save();
    }

    // ======================================================================
    // hints and action bar
    // ======================================================================

    private void hintParticles() {
        if (active == null || season == null) return;
        Theme.HiddenSettings hs = active.hidden();
        Particle particle = particle(hs.hintParticle());
        if (particle == null) return;
        Object data = null;
        if (particle == Particle.DUST) data = new Particle.DustOptions(color(hs.hintColor()), 1.2f);
        int dist = Math.max(1, hs.hintDistance());
        int dist2 = dist * dist;
        int cr = (dist >> 4) + 1;
        for (Player pl : Bukkit.getOnlinePlayers()) {
            SeasonStore.Progress prog = season.progress(pl.getUniqueId());
            Location loc = pl.getLocation();
            String world = loc.getWorld().getName();
            int cx = loc.getBlockX() >> 4, cz = loc.getBlockZ() >> 4;
            for (int dx = -cr; dx <= cr; dx++) {
                for (int dz = -cr; dz <= cr; dz++) {
                    for (Placement p : placements.inChunk(world, Placement.chunkKey(cx + dx, cz + dz))) {
                        if (!p.theme().equals(active.id())) continue;
                        if (prog != null && prog.hidden.contains(p.id())) continue;
                        double ddx = p.x() + 0.5 - loc.getX(), ddy = p.y() + 0.5 - loc.getY(), ddz = p.z() + 0.5 - loc.getZ();
                        if (ddx * ddx + ddy * ddy + ddz * ddz > dist2) continue;
                        try {
                            pl.spawnParticle(particle, p.x() + 0.5, p.y() + 0.8, p.z() + 0.5, 3, 0.2, 0.2, 0.2, 0, data);
                        } catch (IllegalArgumentException ignored) {
                            return;
                        }
                    }
                }
            }
        }
    }

    private void actionBar() {
        if (active == null || season == null) return;
        int total = hiddenTotal();
        for (Player pl : Bukkit.getOnlinePlayers()) {
            if (!active.coversWorld(pl.getWorld())) continue;
            Map<String, String> vars = Messages.vars(
                    "found", Integer.toString(hiddenFound(pl.getUniqueId())),
                    "total", Integer.toString(total),
                    "count", Integer.toString(season.count(pl.getUniqueId())));
            String fmt = total > 0 ? active.actionBarFormat() : plugin.messages().raw("action-bar-no-hidden", active);
            pl.sendActionBar(Text.parse(plugin.messages().fill(fmt, active, vars)));
        }
    }

    // ======================================================================
    // helpers
    // ======================================================================

    public void playSound(Player player, Location at, String sound) {
        if (sound == null || sound.isBlank() || at == null) return;
        try {
            player.playSound(at, sound.toLowerCase(Locale.ROOT), SoundCategory.PLAYERS, 1f, 1f);
        } catch (RuntimeException ignored) {
        }
    }

    private void spawnFoundParticles(Location at, Theme t) {
        Particle particle = particle(t.effects().foundParticle());
        if (particle == null || at == null) return;
        try {
            at.getWorld().spawnParticle(particle, at.clone().add(0, 0.5, 0), t.effects().particleCount(), 0.3, 0.4, 0.3, 0.1);
        } catch (IllegalArgumentException ignored) {
        }
    }

    static Particle particle(String name) {
        if (name == null || name.isBlank() || name.equalsIgnoreCase("none")) return null;
        try {
            return Particle.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static Color color(String rgb) {
        try {
            String[] p = rgb.split(",");
            return Color.fromRGB(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()), Integer.parseInt(p[2].trim()));
        } catch (RuntimeException e) {
            return Color.RED;
        }
    }
}
