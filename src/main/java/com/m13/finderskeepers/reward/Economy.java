package com.m13.finderskeepers.reward;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.lang.reflect.Method;

/**
 * Vault economy reached by reflection, so the plugin builds and runs without Vault on the
 * classpath. On this server CMI provides the Vault economy.
 */
public final class Economy {

    private static Object provider;
    private static Method deposit;
    private static Method success;
    private static Method format;

    private Economy() {}

    public static synchronized boolean available() {
        if (provider != null) return true;
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) return false;
        try {
            Class<?> eco = Class.forName("net.milkbowl.vault.economy.Economy");
            RegisteredServiceProvider<?> rsp = Bukkit.getServicesManager().getRegistration(eco);
            if (rsp == null) return false;
            provider = rsp.getProvider();
            deposit = eco.getMethod("depositPlayer", OfflinePlayer.class, double.class);
            format = eco.getMethod("format", double.class);
            Class<?> resp = Class.forName("net.milkbowl.vault.economy.EconomyResponse");
            success = resp.getMethod("transactionSuccess");
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            provider = null;
            return false;
        }
    }

    public static synchronized boolean deposit(OfflinePlayer player, double amount) {
        if (!available()) return false;
        try {
            Object r = deposit.invoke(provider, player, amount);
            return Boolean.TRUE.equals(success.invoke(r));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    public static synchronized String format(double amount) {
        if (available()) {
            try {
                return String.valueOf(format.invoke(provider, amount));
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
        }
        return amount == Math.rint(amount) ? Long.toString((long) amount) : String.format("%.2f", amount);
    }

    public static synchronized void reset() {
        provider = null;
    }
}
