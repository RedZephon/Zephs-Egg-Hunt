package com.m13.finderskeepers.reward;

import com.m13.finderskeepers.FindersKeepers;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reward items that didn't fit in a player's inventory. Nothing is dropped on the ground; the
 * items wait here until the player runs {@code /hunt claim}. Saved to {@code data/claims.yml}.
 */
public final class ClaimStore {

    private final FindersKeepers plugin;
    private final File file;
    private final Map<UUID, List<ItemStack>> pending = new HashMap<>();
    private boolean dirty;

    public ClaimStore(FindersKeepers plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data/claims.yml");
    }

    public void load() {
        pending.clear();
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection s = y.getConfigurationSection("claims");
        if (s == null) return;
        for (String key : s.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                List<ItemStack> items = new ArrayList<>();
                for (Object o : s.getList(key, List.of())) if (o instanceof ItemStack is && !is.isEmpty()) items.add(is);
                if (!items.isEmpty()) pending.put(id, items);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public void add(UUID player, ItemStack item) {
        if (item == null || item.isEmpty()) return;
        pending.computeIfAbsent(player, k -> new ArrayList<>()).add(item.clone());
        dirty = true;
    }

    /** Number of item stacks waiting. */
    public int count(UUID player) {
        List<ItemStack> l = pending.get(player);
        return l == null ? 0 : l.size();
    }

    /**
     * Moves as many waiting stacks as fit into the inventory.
     *
     * @return {given, left}
     */
    public int[] claim(Player player) {
        List<ItemStack> l = pending.get(player.getUniqueId());
        if (l == null || l.isEmpty()) return new int[]{0, 0};
        int given = 0;
        Iterator<ItemStack> it = l.iterator();
        List<ItemStack> partial = new ArrayList<>();
        while (it.hasNext()) {
            ItemStack is = it.next();
            Map<Integer, ItemStack> left = player.getInventory().addItem(is.clone());
            it.remove();
            if (left.isEmpty()) {
                given++;
            } else {
                partial.addAll(left.values());
                break;
            }
        }
        l.addAll(0, partial);
        if (l.isEmpty()) pending.remove(player.getUniqueId());
        dirty = true;
        save();
        return new int[]{given, l.size()};
    }

    public void save() {
        if (!dirty) return;
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Reward items waiting for /hunt claim (inventory was full)."));
        for (Map.Entry<UUID, List<ItemStack>> e : pending.entrySet()) {
            if (!e.getValue().isEmpty()) y.set("claims." + e.getKey(), e.getValue());
        }
        try {
            file.getParentFile().mkdirs();
            y.save(file);
            dirty = false;
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save claims: " + ex.getMessage());
        }
    }
}
