package com.m13.finderskeepers.ui;

import com.m13.finderskeepers.FindersKeepers;
import com.m13.finderskeepers.hunt.SeasonStore;
import com.m13.finderskeepers.theme.Schedule;
import com.m13.finderskeepers.theme.Theme;
import com.m13.finderskeepers.util.Text;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Player screens: menu, leaderboard, stats, calendar. Java players get Paper dialogs; Bedrock
 * players (Floodgate) get the same content in chat, with clickable links in place of buttons.
 */
public final class Dialogs {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, yyyy");
    private static final ClickCallback.Options OPTIONS = ClickCallback.Options.builder()
            .uses(ClickCallback.UNLIMITED_USES).lifetime(Duration.ofMinutes(10)).build();

    private final FindersKeepers plugin;

    public Dialogs(FindersKeepers plugin) {
        this.plugin = plugin;
    }

    private record Button(String label, Consumer<Player> action) {}

    // ---------------- screens ----------------

    public void menu(Player p) {
        Theme t = plugin.hunts().active();
        List<Component> lines = new ArrayList<>();
        if (t == null) {
            lines.add(Text.parse("<gray>No hunt is running right now."));
            nextHunt().ifPresent(n -> lines.add(Text.parse("<gray>Next up: <white>" + n)));
        } else {
            SeasonStore.Season s = plugin.hunts().season();
            lines.add(Text.parse("<green>" + t.displayName() + " <gray>is on!"));
            ZonedDateTime end = plugin.hunts().endsAt();
            if (end != null) lines.add(Text.parse("<gray>Ends <white>" + DATE.format(end.minusDays(1))));
            lines.add(Component.empty());
            int total = plugin.hunts().hiddenTotal();
            if (total > 0) {
                lines.add(Text.parse("<gray>Hidden " + t.plural() + " found: <white>" + plugin.hunts().hiddenFound(p.getUniqueId())
                        + "<gray>/<white>" + total));
            }
            lines.add(Text.parse("<gray>Your " + t.plural() + " this season: <white>" + s.count(p.getUniqueId())));
            int rank = s.rank(p.getUniqueId());
            if (rank > 0) lines.add(Text.parse("<gray>Leaderboard rank: <white>#" + rank));
        }
        int claims = plugin.claims().count(p.getUniqueId());
        if (claims > 0) {
            lines.add(Component.empty());
            lines.add(Text.parse("<yellow>" + claims + " reward(s) waiting. Use Claim."));
        }
        List<Button> buttons = new ArrayList<>();
        buttons.add(new Button("Leaderboard", pl -> leaderboard(pl, null, 0)));
        buttons.add(new Button("My stats", pl -> stats(pl, pl.getUniqueId())));
        buttons.add(new Button("Calendar", this::calendar));
        if (claims > 0) buttons.add(new Button("Claim rewards", pl -> pl.performCommand("hunt claim")));
        show(p, "Finders Keepers", lines, buttons);
    }

    /** @param seasonId null = running season, else the latest season */
    public void leaderboard(Player p, String seasonId, int page) {
        SeasonStore.Season s = resolveSeason(seasonId);
        List<Component> lines = new ArrayList<>();
        if (s == null) {
            lines.add(Text.parse("<gray>No seasons yet."));
            show(p, "Leaderboard", lines, List.of(new Button("Back", this::menu)));
            return;
        }
        Theme t = plugin.themes().get(s.theme);
        String title = (t != null ? t.displayName() : s.theme) + " " + s.year;
        List<Map.Entry<UUID, SeasonStore.Progress>> ranked = s.ranked();
        int per = 10;
        int pages = Math.max(1, (ranked.size() + per - 1) / per);
        int pg = Math.max(0, Math.min(page, pages - 1));
        if (ranked.isEmpty()) lines.add(Text.parse("<gray>Nobody has found anything yet."));
        for (int i = pg * per; i < Math.min(ranked.size(), (pg + 1) * per); i++) {
            var e = ranked.get(i);
            String name = e.getValue().name != null ? e.getValue().name : String.valueOf(Bukkit.getOfflinePlayer(e.getKey()).getName());
            String colour = i == 0 ? "<gold>" : i == 1 ? "<white>" : i == 2 ? "<#cd7f32>" : "<gray>";
            lines.add(Text.parse(colour + "#" + (i + 1) + " <white>" + name + " <dark_gray>- <green>" + e.getValue().total()));
        }
        int you = s.rank(p.getUniqueId());
        if (you > 0) {
            lines.add(Component.empty());
            lines.add(Text.parse("<gray>You: <white>#" + you + " <dark_gray>- <green>" + s.count(p.getUniqueId())));
        }
        lines.add(Text.parse("<dark_gray>Page " + (pg + 1) + "/" + pages));
        List<Button> buttons = new ArrayList<>();
        String sid = s.id;
        if (pg > 0) buttons.add(new Button("Previous", pl -> leaderboard(pl, sid, pg - 1)));
        if (pg < pages - 1) buttons.add(new Button("Next", pl -> leaderboard(pl, sid, pg + 1)));
        // other seasons of this theme
        for (SeasonStore.Season other : plugin.seasons().forTheme(s.theme)) {
            if (other != s && buttons.size() < 6) buttons.add(new Button(String.valueOf(other.year), pl -> leaderboard(pl, other.id, 0)));
        }
        buttons.add(new Button("Back", this::menu));
        show(p, "Leaderboard: " + title, lines, buttons);
    }

    public void stats(Player p, UUID who) {
        String name = Optional.ofNullable(Bukkit.getOfflinePlayer(who).getName()).orElse(who.toString().substring(0, 8));
        List<Component> lines = new ArrayList<>();
        lines.add(Text.parse("<gray>All-time finds: <white>" + plugin.seasons().lifetime(who, null)));
        lines.add(Component.empty());
        boolean any = false;
        for (SeasonStore.Season s : plugin.seasons().all()) {
            int c = s.count(who);
            if (c <= 0) continue;
            any = true;
            Theme t = plugin.themes().get(s.theme);
            lines.add(Text.parse("<white>" + (t != null ? t.displayName() : s.theme) + " " + s.year
                    + " <dark_gray>- <green>" + c + " <gray>(#" + s.rank(who) + ")"));
        }
        if (!any) lines.add(Text.parse("<gray>No finds yet."));
        show(p, "Stats: " + name, lines, List.of(new Button("Back", this::menu)));
    }

    public void calendar(Player p) {
        ZonedDateTime now = plugin.hunts().now();
        List<Component> lines = new ArrayList<>();
        for (Theme t : plugin.themes().all()) {
            Schedule sch = t.schedule();
            if (!sch.enabled()) continue;
            Optional<Schedule.Window> cur = sch.current(now);
            if (cur.isPresent()) {
                lines.add(Text.parse("<green>" + t.displayName() + " <gray>now until <white>" + DATE.format(cur.get().end().minusDays(1))));
                continue;
            }
            Optional<Schedule.Window> next = sch.next(now);
            next.ifPresent(w -> lines.add(Text.parse("<white>" + t.displayName() + " <gray>" + DATE.format(w.start())
                    + " to " + DATE.format(w.end().minusDays(1)))));
            if (next.isEmpty()) lines.add(Text.parse("<white>" + t.displayName() + " <gray>dates to be announced"));
        }
        if (lines.isEmpty()) lines.add(Text.parse("<gray>No hunts scheduled."));
        show(p, "Hunt calendar", lines, List.of(new Button("Back", this::menu)));
    }

    public Optional<String> nextHunt() {
        ZonedDateTime now = plugin.hunts().now();
        Theme best = null;
        Schedule.Window bw = null;
        for (Theme t : plugin.themes().all()) {
            Optional<Schedule.Window> w = t.schedule().next(now);
            if (w.isPresent() && (bw == null || w.get().start().isBefore(bw.start()))) {
                best = t;
                bw = w.get();
            }
        }
        if (best == null) return Optional.empty();
        return Optional.of(best.displayName() + " on " + DATE.format(bw.start()));
    }

    private SeasonStore.Season resolveSeason(String id) {
        if (id != null) return plugin.seasons().get(id);
        if (plugin.hunts().season() != null) return plugin.hunts().season();
        SeasonStore.Season latest = null;
        for (SeasonStore.Season s : plugin.seasons().all()) if (latest == null || s.year > latest.year) latest = s;
        return latest;
    }

    // ---------------- rendering ----------------

    private void show(Player p, String title, List<Component> lines, List<Button> buttons) {
        if (useChat(p)) {
            p.sendMessage(Text.parse("<dark_green><st>          </st> <green><b>" + title + "</b> <dark_green><st>          "));
            for (Component c : lines) p.sendMessage(c);
            Component row = Component.empty();
            for (Button b : buttons) {
                row = row.append(Text.parse("<aqua>[" + b.label() + "]</aqua> ")
                        .clickEvent(ClickEvent.callback(a -> { if (a instanceof Player pl) b.action().accept(pl); }, OPTIONS)));
            }
            if (!buttons.isEmpty()) p.sendMessage(row);
            return;
        }
        List<DialogBody> body = new ArrayList<>();
        Component joined = Component.empty();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) joined = joined.append(Component.newline());
            joined = joined.append(lines.get(i));
        }
        body.add(DialogBody.plainMessage(joined, 300));
        List<ActionButton> actions = new ArrayList<>();
        for (Button b : buttons) {
            actions.add(ActionButton.builder(Text.parse(b.label())).width(150)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player pl) b.action().accept(pl);
                    }, OPTIONS)).build());
        }
        ActionButton close = ActionButton.builder(Text.parse("Close")).width(150).build();
        Dialog dialog = Dialog.create(f -> f.empty()
                .base(DialogBase.builder(Text.parse("<green>" + title)).canCloseWithEscape(true).body(body).build())
                .type(DialogType.multiAction(actions).columns(2).exitAction(close).build()));
        p.showDialog(dialog);
    }

    /** Bedrock players (and everyone if dialogs are switched off) get chat. */
    private boolean useChat(Player p) {
        String mode = plugin.getConfig().getString("menus.mode", "auto");
        if ("chat".equalsIgnoreCase(mode)) return true;
        if ("dialog".equalsIgnoreCase(mode)) return false;
        return isBedrock(p);
    }

    public static boolean isBedrock(Player p) {
        if (Bukkit.getPluginManager().getPlugin("floodgate") != null) {
            try {
                Class<?> api = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
                Object inst = api.getMethod("getInstance").invoke(null);
                return (boolean) api.getMethod("isFloodgatePlayer", UUID.class).invoke(inst, p.getUniqueId());
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
        }
        // Floodgate's default UUIDs for Bedrock accounts start with zeros
        return p.getUniqueId().getMostSignificantBits() == 0;
    }
}
