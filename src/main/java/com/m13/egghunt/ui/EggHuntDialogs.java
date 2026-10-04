package com.m13.egghunt.ui;

import com.m13.egghunt.EggHuntPlugin;
import com.m13.egghunt.managers.LeaderboardManager;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Factories for the EggHunt Paper Dialog menus.
 *
 * Top-level entry point: {@link #showMain(Player)}.
 *
 * The Paper Dialog API (1.21.6+) is used for native client-side menus.
 * Each factory returns a {@link Dialog}; navigation is implemented by
 * having a button's click handler build and show the next dialog.
 */
public final class EggHuntDialogs {

    private static final int PAGE_SIZE = 10;

    private EggHuntDialogs() {}

    // ---- Public entry points ----

    public static void showMain(Player player) {
        player.showDialog(mainMenu(player));
    }

    public static void showLeaderboard(Player player) {
        player.showDialog(leaderboard(0));
    }

    public static void showStats(Player viewer, OfflinePlayer target) {
        viewer.showDialog(stats(target));
    }

    // ---- Main menu ----

    private static Dialog mainMenu(Player viewer) {
        EggHuntPlugin plugin = EggHuntPlugin.getInstance();
        boolean admin = viewer.hasPermission("egghunt.admin");

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(button("Leaderboard", "View top egg hunters",
                (view, audience) -> open(audience, leaderboard(0))));
        buttons.add(button("My Stats", "Your collection breakdown",
                (view, audience) -> {
                    if (audience instanceof Player p) open(audience, stats(p));
                }));
        if (viewer.hasPermission("egghunt.stats.others")) {
            buttons.add(button("Player Stats", "Look up another player",
                    (view, audience) -> open(audience, playerPicker())));
        }
        buttons.add(button("Plugin Info", "About EggHunt",
                (view, audience) -> open(audience, pluginInfo())));
        if (admin) {
            buttons.add(button("Admin Tools", "Event control & cleanup",
                    (view, audience) -> open(audience, adminTools())));
        }

        Component title = Component.text("EggHunt", NamedTextColor.GOLD);
        return Dialog.create(b -> b.empty()
                .base(DialogBase.builder(title)
                        .body(List.of(
                                DialogBody.plainMessage(Component.text(
                                        "Event: " + (plugin.isEventActive() ? "ACTIVE" : "inactive"),
                                        plugin.isEventActive() ? NamedTextColor.GREEN : NamedTextColor.GRAY))
                        ))
                        .build())
                .type(DialogType.multiAction(buttons).build()));
    }

    // ---- Leaderboard (paginated) ----

    private static Dialog leaderboard(int page) {
        EggHuntPlugin plugin = EggHuntPlugin.getInstance();
        LeaderboardManager lb = plugin.getLeaderboardManager();
        List<Map.Entry<UUID, Integer>> all = lb.getAllSorted();
        int total = all.size();
        int pages = Math.max(1, (int) Math.ceil(total / (double) PAGE_SIZE));
        page = Math.max(0, Math.min(page, pages - 1));
        int from = page * PAGE_SIZE;
        int to = Math.min(from + PAGE_SIZE, total);

        List<DialogBody> body = new ArrayList<>();
        if (total == 0) {
            body.add(DialogBody.plainMessage(Component.text("No collections yet.", NamedTextColor.GRAY)));
        } else {
            for (int i = from; i < to; i++) {
                Map.Entry<UUID, Integer> e = all.get(i);
                String name = nameOf(e.getKey());
                Component line = Component.text("#" + (i + 1) + " ", NamedTextColor.YELLOW)
                        .append(Component.text(name, NamedTextColor.WHITE))
                        .append(Component.text(" — ", NamedTextColor.DARK_GRAY))
                        .append(Component.text(e.getValue() + " eggs", NamedTextColor.GREEN));
                body.add(DialogBody.plainMessage(line));
            }
        }
        body.add(DialogBody.plainMessage(Component.text(
                "Page " + (page + 1) + " / " + pages, NamedTextColor.DARK_GRAY)));

        List<ActionButton> buttons = new ArrayList<>();
        final int p = page;
        if (p > 0) {
            buttons.add(button("« Prev", "Previous page",
                    (view, audience) -> open(audience, leaderboard(p - 1))));
        }
        buttons.add(button("Back", "Return to menu",
                (view, audience) -> {
                    if (audience instanceof Player pl) open(audience, mainMenu(pl));
                }));
        if (p < pages - 1) {
            buttons.add(button("Next »", "Next page",
                    (view, audience) -> open(audience, leaderboard(p + 1))));
        }

        return Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.text("Top Egg Hunters", NamedTextColor.GOLD))
                        .body(body)
                        .build())
                .type(DialogType.multiAction(buttons).build()));
    }

    // ---- Stats ----

    private static Dialog stats(OfflinePlayer target) {
        EggHuntPlugin plugin = EggHuntPlugin.getInstance();
        LeaderboardManager lb = plugin.getLeaderboardManager();
        UUID id = target.getUniqueId();
        int admin = lb.getAdminCount(id);
        int random = lb.getRandomCount(id);
        int total = lb.getCount(id);
        String name = target.getName() != null ? target.getName() : id.toString().substring(0, 8);

        // Compute rank
        int rank = -1;
        List<Map.Entry<UUID, Integer>> sorted = lb.getAllSorted();
        for (int i = 0; i < sorted.size(); i++) {
            if (sorted.get(i).getKey().equals(id)) { rank = i + 1; break; }
        }

        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(Component.text(name, NamedTextColor.YELLOW)));
        body.add(DialogBody.plainMessage(Component.text("Total: " + total, NamedTextColor.WHITE)));
        body.add(DialogBody.plainMessage(Component.text("Admin-found: " + admin, NamedTextColor.AQUA)));
        body.add(DialogBody.plainMessage(Component.text("Random spawns: " + random, NamedTextColor.LIGHT_PURPLE)));
        if (rank > 0) {
            body.add(DialogBody.plainMessage(Component.text("Rank: #" + rank, NamedTextColor.GOLD)));
        } else {
            body.add(DialogBody.plainMessage(Component.text("Rank: unranked", NamedTextColor.GRAY)));
        }
        Long last = lb.getLastCollectionAt(id);
        if (last != null) {
            long ago = (System.currentTimeMillis() - last) / 1000L;
            body.add(DialogBody.plainMessage(Component.text(
                    "Last collected: " + formatDuration(ago) + " ago", NamedTextColor.DARK_GRAY)));
        }

        List<ActionButton> buttons = List.of(
                button("Back", "Return to menu",
                        (view, audience) -> {
                            if (audience instanceof Player pl) open(audience, mainMenu(pl));
                        })
        );

        return Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.text("Player Stats", NamedTextColor.GOLD))
                        .body(body)
                        .build())
                .type(DialogType.multiAction(buttons).build()));
    }

    // ---- Player picker ----

    private static Dialog playerPicker() {
        DialogInput nameInput = DialogInput.text("name",
                        Component.text("Player name", NamedTextColor.BLUE))
                .maxLength(16)
                .build();

        ActionButton lookup = button("Look up", "Show that player's stats",
                (view, audience) -> {
                    String name = view.getText("name");
                    if (name == null || name.isBlank()) return;
                    OfflinePlayer target = Bukkit.getOfflinePlayer(name.trim());
                    if (target.hasPlayedBefore() || target.isOnline()) {
                        open(audience, stats(target));
                    } else {
                        audience.sendMessage(
                                Component.text("Unknown player: " + name, NamedTextColor.RED));
                    }
                });

        ActionButton back = button("Back", "Return to menu",
                (view, audience) -> {
                    if (audience instanceof Player pl) open(audience, mainMenu(pl));
                });

        return Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.text("Look up a player", NamedTextColor.GOLD))
                        .inputs(List.of(nameInput))
                        .build())
                .type(DialogType.multiAction(List.of(lookup, back)).build()));
    }

    // ---- Plugin info ----

    private static Dialog pluginInfo() {
        EggHuntPlugin plugin = EggHuntPlugin.getInstance();
        int adminEggs = plugin.getAdminEggManager().count();
        int randomEggs = plugin.getPlayerEggSpawner().count();
        int unique = plugin.getLeaderboardManager().uniquePlayerCount();
        int total = plugin.getLeaderboardManager().getTotalCollected();

        List<DialogBody> body = List.of(
                DialogBody.plainMessage(Component.text("EggHunt v" + plugin.getPluginMeta().getVersion(),
                        NamedTextColor.YELLOW)),
                DialogBody.plainMessage(Component.text(
                        "Event: " + (plugin.isEventActive() ? "ACTIVE" : "inactive"),
                        plugin.isEventActive() ? NamedTextColor.GREEN : NamedTextColor.GRAY)),
                DialogBody.plainMessage(Component.text("Admin eggs in world: " + adminEggs, NamedTextColor.AQUA)),
                DialogBody.plainMessage(Component.text("Random eggs active: " + randomEggs, NamedTextColor.LIGHT_PURPLE)),
                DialogBody.plainMessage(Component.text("Unique collectors: " + unique, NamedTextColor.WHITE)),
                DialogBody.plainMessage(Component.text("Total collected: " + total, NamedTextColor.WHITE)),
                DialogBody.plainMessage(Component.text(
                        "Cooldown: " + plugin.getConfig().getInt("limits.cooldown-seconds", 3) + "s",
                        NamedTextColor.DARK_GRAY))
        );

        ActionButton back = button("Back", "Return to menu",
                (view, audience) -> {
                    if (audience instanceof Player pl) open(audience, mainMenu(pl));
                });

        return Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.text("Plugin Info", NamedTextColor.GOLD))
                        .body(body)
                        .build())
                .type(DialogType.multiAction(List.of(back)).build()));
    }

    // ---- Admin tools (dispatches to existing subcommands) ----

    private static Dialog adminTools() {
        List<ActionButton> buttons = List.of(
                runCmd("Start event", "/egghunt start"),
                runCmd("Stop event", "/egghunt stop"),
                runCmd("Wand", "/egghunt wand"),
                runCmd("Cleanup orphans", "/egghunt cleanup all"),
                runCmd("Reload config", "/egghunt reload"),
                button("Back", "Return to menu",
                        (view, audience) -> {
                            if (audience instanceof Player pl) open(audience, mainMenu(pl));
                        })
        );

        return Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.text("Admin Tools", NamedTextColor.RED))
                        .body(List.of(DialogBody.plainMessage(Component.text(
                                "Run a command. Click 'Back' to return.", NamedTextColor.GRAY))))
                        .build())
                .type(DialogType.multiAction(buttons).build()));
    }

    // ---- Helpers ----

    private static ActionButton runCmd(String label, String cmd) {
        return button(label, cmd, (view, audience) -> {
            if (audience instanceof Player p) {
                p.performCommand(cmd.startsWith("/") ? cmd.substring(1) : cmd);
            }
        });
    }

    private static ActionButton button(String label, String tooltip, ClickHandler handler) {
        return ActionButton.builder(Component.text(label))
                .tooltip(Component.text(tooltip))
                .action(DialogAction.customClick(
                        (view, audience) -> handler.handle(view, audience),
                        ClickCallback.Options.builder().build()))
                .build();
    }

    @FunctionalInterface
    private interface ClickHandler {
        void handle(io.papermc.paper.dialog.DialogResponseView view, Audience audience);
    }

    private static void open(Audience audience, Dialog next) {
        if (audience instanceof Player p) p.showDialog(next);
    }

    private static String nameOf(UUID id) {
        OfflinePlayer op = Bukkit.getOfflinePlayer(id);
        return op.getName() != null ? op.getName() : id.toString().substring(0, 8);
    }

    private static String formatDuration(long seconds) {
        if (seconds < 60) return seconds + "s";
        if (seconds < 3600) return (seconds / 60) + "m";
        if (seconds < 86400) return new DecimalFormat("0.#").format(seconds / 3600.0) + "h";
        return (seconds / 86400) + "d";
    }
}
