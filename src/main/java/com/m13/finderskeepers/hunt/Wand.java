package com.m13.finderskeepers.hunt;

import com.m13.finderskeepers.FindersKeepers;
import com.m13.finderskeepers.Messages;
import com.m13.finderskeepers.model.Heads;
import com.m13.finderskeepers.model.ModelSpec;
import com.m13.finderskeepers.theme.Theme;
import com.m13.finderskeepers.theme.Tier;
import com.m13.finderskeepers.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.List;

/**
 * The admin wand for hiding presents. Right-click a block to hide a present on it (or on the
 * wall); left-click a present to remove it. Works for themes that aren't running yet: the
 * holder sees a preview of every hidden present nearby.
 */
public final class Wand {

    private final FindersKeepers plugin;
    private final NamespacedKey themeKey;
    private final NamespacedKey tierKey;

    public Wand(FindersKeepers plugin) {
        this.plugin = plugin;
        this.themeKey = new NamespacedKey(plugin, "wand_theme");
        this.tierKey = new NamespacedKey(plugin, "wand_tier");
    }

    public ItemStack create(Theme theme, String tier) {
        ItemStack is = ItemStack.of(Material.BLAZE_ROD);
        ItemMeta meta = is.getItemMeta();
        String tierLabel = tier == null ? "random tier" : tier;
        meta.displayName(Text.parse("<!i><gold>Finders Keepers Wand <gray>(" + theme.id() + ", " + tierLabel + ")"));
        meta.lore(List.of(
                Text.parse("<!i><gray>Right-click a block: hide a " + theme.singular()),
                Text.parse("<!i><gray>Left-click a " + theme.singular() + ": remove it")));
        meta.setEnchantmentGlintOverride(true);
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(themeKey, PersistentDataType.STRING, theme.id());
        pdc.set(tierKey, PersistentDataType.STRING, tier == null ? "" : tier);
        is.setItemMeta(meta);
        return is;
    }

    /** Theme id on the wand, or null if the item isn't a wand. */
    public String themeOf(ItemStack is) {
        if (is == null || is.getType() != Material.BLAZE_ROD || !is.hasItemMeta()) return null;
        return is.getItemMeta().getPersistentDataContainer().get(themeKey, PersistentDataType.STRING);
    }

    public String tierOf(ItemStack is) {
        String t = is.getItemMeta().getPersistentDataContainer().get(tierKey, PersistentDataType.STRING);
        return t == null || t.isEmpty() ? null : t;
    }

    /** Hides a present on/against {@code clicked}. */
    public void place(Player player, ItemStack wand, Block clicked, BlockFace face) {
        Theme theme = plugin.themes().get(themeOf(wand));
        if (theme == null) {
            player.sendMessage(Text.parse("<red>This wand's theme isn't loaded."));
            return;
        }
        Block target;
        BlockFace headFace;
        if (clicked.isReplaceable() && !clicked.isLiquid()) {
            target = clicked;
            headFace = BlockFace.UP;
        } else {
            target = clicked.getRelative(face);
            headFace = face == BlockFace.DOWN ? BlockFace.UP : face;
        }
        if (!(target.getType().isAir() || (target.isReplaceable() && !target.isLiquid()))) {
            player.sendMessage(Text.parse("<red>There's no room there."));
            return;
        }
        String key = Placement.blockKey(target.getLocation());
        if (plugin.placements().at(key) != null || plugin.hunts().randomAt(key) != null) {
            player.sendMessage(Text.parse("<red>There's already a present there."));
            return;
        }
        String tierKey = tierOf(wand);
        Tier tier = tierKey == null ? theme.randomTier() : theme.tier(tierKey);
        if (tier == null) tier = theme.randomTier();
        String model = tier.randomModel();
        boolean furniture = ModelSpec.parse(model) instanceof ModelSpec.Furniture;
        if (furniture) headFace = BlockFace.UP;
        float yaw = (player.getLocation().getYaw() + 180f) % 360f;
        String original = target.getType().isAir() ? null : target.getBlockData().getAsString();
        Placement p = new Placement(nextId(theme.id()), theme.id(), tier.key(), model, target.getWorld().getName(),
                target.getX(), target.getY(), target.getZ(), headFace, Heads.rotationFromYaw(player.getLocation().getYaw()),
                yaw, original, false);
        plugin.placements().add(p);
        plugin.placements().save(theme.id());
        plugin.pending().cancel(p.world(), p.x(), p.y(), p.z());

        boolean running = plugin.hunts().isActive(theme.id());
        if (running) {
            if (!plugin.models().materialize(p)) {
                player.sendMessage(Text.parse("<red>Saved, but the model couldn't be shown. Check the console."));
            }
        } else {
            preview(player, p);
        }
        player.sendMessage(Text.parse(plugin.messages().fill(
                "<green>Hid {tier} <green>#" + p.id() + " <gray>(" + plugin.placements().count(theme.id()) + " {items} hidden"
                        + (running ? ")" : ", shows when the hunt starts)"),
                theme, Messages.vars("tier", tier.name()))));
    }

    /** Removes the present the player is looking at (within 6 blocks). */
    public boolean removeLookedAt(Player player, ItemStack wand) {
        Placement p = lookedAt(player);
        if (p == null) return false;
        remove(player, p);
        return true;
    }

    public void remove(Player player, Placement p) {
        boolean wasShown = plugin.hunts().isActive(p.theme());
        if (wasShown) plugin.models().dematerialize(p);
        else {
            Location l = p.location();
            if (l != null) {
                // the preview was a fake block; show the real one again
                player.sendBlockChange(l, l.getBlock().getBlockData());
                // a head left behind by an earlier run
                plugin.models().restoreBlock(l.getBlock(), p.original());
            }
        }
        plugin.placements().remove(p);
        plugin.placements().save(p.theme());
        plugin.seasons().forgetHidden(p.theme(), p.id());
        plugin.seasons().saveDirty();
        player.sendMessage(Text.parse("<yellow>Removed " + p.theme() + " present #" + p.id()
                + " <gray>(" + plugin.placements().count(p.theme()) + " left)"));
    }

    /** Steps along the player's view looking for a present block (works on preview blocks too). */
    public Placement lookedAt(Player player) {
        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection().normalize().multiply(0.1);
        Location at = eye.clone();
        String world = player.getWorld().getName();
        String last = null;
        for (int i = 0; i < 60; i++) {
            at.add(dir);
            String key = Placement.blockKey(world, at.getBlockX(), at.getBlockY(), at.getBlockZ());
            if (key.equals(last)) continue;
            last = key;
            Placement p = plugin.placements().at(key);
            if (p != null) return p;
            Block b = at.getBlock();
            if (b.getType().isOccluding()) break;
        }
        return null;
    }

    /** Fake blocks and markers for presents of a theme that isn't running. */
    public void preview(Player player, Placement p) {
        Location l = p.location();
        if (l == null || !l.getWorld().equals(player.getWorld())) return;
        ModelSpec spec = ModelSpec.parse(p.model());
        if (spec instanceof ModelSpec.Head head) {
            String b64 = Heads.texture(head, plugin.getLogger());
            if (b64 != null) {
                var data = Heads.blockData(p.face(), p.rotation());
                player.sendBlockChange(l, data);
                player.sendBlockUpdate(l, Heads.fakeSkull(data, b64));
            }
        }
        player.spawnParticle(Particle.END_ROD, p.x() + 0.5, p.y() + 0.6, p.z() + 0.5, 4, 0.15, 0.25, 0.15, 0);
    }

    /** Every couple of seconds: preview nearby presents to wand holders whose theme isn't running. */
    public void startPreviewTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player pl : Bukkit.getOnlinePlayers()) {
                ItemStack hand = pl.getInventory().getItemInMainHand();
                String theme = themeOf(hand);
                if (theme == null || plugin.hunts().isActive(theme)) continue;
                Location loc = pl.getLocation();
                int cx = loc.getBlockX() >> 4, cz = loc.getBlockZ() >> 4;
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        for (Placement p : plugin.placements().inChunk(pl.getWorld().getName(), Placement.chunkKey(cx + dx, cz + dz))) {
                            if (p.theme().equals(theme)) preview(pl, p);
                        }
                    }
                }
            }
        }, 40L, 40L);
    }

    private String nextId(String theme) {
        int max = 0;
        for (Placement p : plugin.placements().forTheme(theme)) {
            try {
                max = Math.max(max, Integer.parseInt(p.id()));
            } catch (NumberFormatException ignored) {
            }
        }
        return Integer.toString(max + 1);
    }
}
