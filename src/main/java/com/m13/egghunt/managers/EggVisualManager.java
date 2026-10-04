package com.m13.egghunt.managers;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.events.PacketEvent;
import com.comphenix.protocol.utility.MinecraftReflection;
import com.comphenix.protocol.wrappers.WrappedDataValue;
import com.comphenix.protocol.wrappers.WrappedDataWatcher;
import com.m13.egghunt.EggHuntPlugin;
import com.m13.egghunt.models.AdminEgg;
import com.nexomc.nexo.api.NexoItems;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Uses ProtocolLib to intercept outgoing ENTITY_METADATA packets.
 * When the entity is a tracked admin egg and the receiving player
 * has claimed it, swaps the displayed ItemStack to the claimed egg texture.
 *
 * CRITICAL: The metadata serializer expects NMS ItemStack, not Bukkit.
 * We convert via MinecraftReflection.getMinecraftItemStack().
 *
 * ItemDisplay entities store their displayed item at metadata index 23.
 */
public class EggVisualManager {

    private static final int ITEM_DISPLAY_INDEX = 23;

    private final EggHuntPlugin plugin;
    private final ProtocolManager protocolManager;
    private ItemStack claimedBukkitItem;
    private Object claimedNmsItem; // net.minecraft.world.item.ItemStack

    public EggVisualManager(EggHuntPlugin plugin) {
        this.plugin = plugin;
        this.protocolManager = ProtocolLibrary.getProtocolManager();
        loadClaimedItem();
        registerListener();
    }

    private void loadClaimedItem() {
        String claimedId = plugin.getConfig().getString("claimed-egg-id", "claimed_easter_egg");
        var builder = NexoItems.itemFromId(claimedId);
        if (builder != null) {
            claimedBukkitItem = builder.build();
            // Convert to NMS ItemStack for packet use
            claimedNmsItem = MinecraftReflection.getMinecraftItemStack(claimedBukkitItem);
        } else {
            plugin.getLogger().warning("Claimed egg Nexo item not found: " + claimedId
                    + ". Claimed eggs will not change appearance.");
            claimedBukkitItem = null;
            claimedNmsItem = null;
        }
    }

    /**
     * Register a packet listener that intercepts outgoing ENTITY_METADATA.
     * For admin egg entities where the player has claimed it,
     * swap the displayed item in the metadata to the claimed egg.
     */
    private void registerListener() {
        protocolManager.addPacketListener(new PacketAdapter(
                plugin, ListenerPriority.NORMAL,
                PacketType.Play.Server.ENTITY_METADATA
        ) {
            @Override
            public void onPacketSending(PacketEvent event) {
                try {
                    if (event.isCancelled()) return;
                    if (claimedNmsItem == null) return;

                    int entityId = event.getPacket().getIntegers().read(0);
                    AdminEggManager adminManager = EggVisualManager.this.plugin.getAdminEggManager();
                    if (adminManager == null) return;

                    AdminEgg egg = adminManager.getByEntityId(entityId);
                    if (egg == null) return;

                    Player player = event.getPlayer();
                    if (!egg.hasClaimed(player.getUniqueId())) return;

                    // Clone the packet so we don't modify it for other players
                    PacketContainer packet = event.getPacket().deepClone();
                    event.setPacket(packet);

                    List<WrappedDataValue> values = packet.getDataValueCollectionModifier().read(0);
                    if (values == null) return;

                    // Find and replace the item at index 23
                    List<WrappedDataValue> modified = new ArrayList<>();
                    for (WrappedDataValue value : values) {
                        if (value.getIndex() == ITEM_DISPLAY_INDEX) {
                            // NMS ItemStack, not Bukkit
                            modified.add(new WrappedDataValue(
                                    ITEM_DISPLAY_INDEX,
                                    WrappedDataWatcher.Registry.getItemStackSerializer(false),
                                    MinecraftReflection.getMinecraftItemStack(claimedBukkitItem.clone())
                            ));
                        } else {
                            modified.add(value);
                        }
                    }
                    packet.getDataValueCollectionModifier().write(0, modified);
                } catch (Exception e) {
                    // Never let a packet error disconnect the player
                    plugin.getLogger().warning("EggVisual packet error: " + e.getMessage());
                }
            }
        });
    }

    /**
     * Force-send a metadata packet to a specific player to swap
     * the visual after claiming.
     */
    public void sendClaimedVisual(Player player, AdminEgg egg) {
        if (claimedNmsItem == null) return;

        try {
            PacketContainer packet = new PacketContainer(PacketType.Play.Server.ENTITY_METADATA);
            packet.getIntegers().write(0, egg.entityId());

            List<WrappedDataValue> values = new ArrayList<>();
            values.add(new WrappedDataValue(
                    ITEM_DISPLAY_INDEX,
                    WrappedDataWatcher.Registry.getItemStackSerializer(false),
                    MinecraftReflection.getMinecraftItemStack(claimedBukkitItem.clone())
            ));
            packet.getDataValueCollectionModifier().write(0, values);

            protocolManager.sendServerPacket(player, packet);
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to send claimed visual to " + player.getName()
                    + ": " + e.getMessage());
        }
    }

    /**
     * Re-send claimed visuals for all admin eggs to a player.
     * Called on join after entities are loaded.
     */
    public void applyAllForPlayer(Player player) {
        AdminEggManager adminManager = plugin.getAdminEggManager();
        if (adminManager == null) return;

        for (AdminEgg egg : adminManager.allEggs()) {
            if (egg.hasClaimed(player.getUniqueId())) {
                sendClaimedVisual(player, egg);
            }
        }
    }

    public void reload() {
        loadClaimedItem();
    }

    public boolean isClaimedItemLoaded() {
        return claimedNmsItem != null;
    }

    public void shutdown() {
        protocolManager.removePacketListeners(plugin);
    }
}
