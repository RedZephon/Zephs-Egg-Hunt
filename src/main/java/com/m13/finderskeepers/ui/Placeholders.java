package com.m13.finderskeepers.ui;

import com.m13.finderskeepers.FindersKeepers;
import com.m13.finderskeepers.hunt.SeasonStore;
import com.m13.finderskeepers.theme.Theme;
import com.m13.finderskeepers.util.Text;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * %finderskeepers_...% placeholders. Season values refer to the running hunt; when nothing is
 * running they read 0 / "none".
 */
public final class Placeholders extends PlaceholderExpansion {

    private final FindersKeepers plugin;

    public Placeholders(FindersKeepers plugin) {
        this.plugin = plugin;
    }

    @Override public @NotNull String getIdentifier() { return "finderskeepers"; }
    @Override public @NotNull String getAuthor() { return "Mountain Thirteen Media"; }
    @Override public @NotNull String getVersion() { return plugin.getPluginMeta().getVersion(); }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        String p = params.toLowerCase(java.util.Locale.ROOT);
        Theme t = plugin.hunts().active();
        SeasonStore.Season s = plugin.hunts().season();
        UUID id = player == null ? null : player.getUniqueId();

        switch (p) {
            case "active": return Boolean.toString(t != null);
            case "theme": return t == null ? "none" : t.id();
            case "theme_name": return t == null ? "None" : Text.plain(Text.parse(t.displayName()));
            case "season": return s == null ? "none" : s.id;
            case "item": return t == null ? "" : t.singular();
            case "items": return t == null ? "" : t.plural();
            case "hidden_total": return Integer.toString(plugin.hunts().hiddenTotal());
            case "random_active": return Integer.toString(plugin.hunts().randomCount());
            case "season_total": return s == null ? "0" : Integer.toString(s.totalFound());
            case "players": return s == null ? "0" : Integer.toString(s.ranked().size());
            case "ends_in": return endsIn();
            case "next": return plugin.dialogs().nextHunt().orElse("none");
            default: break;
        }
        if (p.startsWith("top_")) {
            // top_<n>_name / top_<n>_count
            String[] parts = p.split("_");
            if (parts.length == 3 && s != null) {
                try {
                    int n = Integer.parseInt(parts[1]);
                    List<Map.Entry<UUID, SeasonStore.Progress>> r = s.ranked();
                    if (n < 1 || n > r.size()) return parts[2].equals("name") ? "---" : "0";
                    var e = r.get(n - 1);
                    if (parts[2].equals("name")) return e.getValue().name == null ? "?" : e.getValue().name;
                    if (parts[2].equals("count")) return Integer.toString(e.getValue().total());
                } catch (NumberFormatException ignored) {
                }
            }
            return "";
        }
        if (id == null) return "";
        switch (p) {
            case "found": return s == null ? "0" : Integer.toString(s.count(id));
            case "hidden_found": return Integer.toString(plugin.hunts().hiddenFound(id));
            case "rank": return s == null ? "0" : Integer.toString(s.rank(id));
            case "lifetime": return Integer.toString(plugin.seasons().lifetime(id, null));
            case "claims": return Integer.toString(plugin.claims().count(id));
            default: break;
        }
        if (p.startsWith("lifetime_")) return Integer.toString(plugin.seasons().lifetime(id, p.substring(9)));
        return null;
    }

    private String endsIn() {
        ZonedDateTime end = plugin.hunts().endsAt();
        if (end == null) return plugin.hunts().active() == null ? "" : "-";
        Duration d = Duration.between(plugin.hunts().now(), end);
        if (d.isNegative()) return "0m";
        long days = d.toDays(), hours = d.toHoursPart(), mins = d.toMinutesPart();
        if (days > 0) return days + "d " + hours + "h";
        if (hours > 0) return hours + "h " + mins + "m";
        return mins + "m";
    }
}
