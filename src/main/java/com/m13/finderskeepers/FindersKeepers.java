package com.m13.finderskeepers;

import com.m13.finderskeepers.command.HuntCommand;
import com.m13.finderskeepers.hunt.HuntManager;
import com.m13.finderskeepers.hunt.HuntState;
import com.m13.finderskeepers.hunt.PendingRemovals;
import com.m13.finderskeepers.hunt.PlacementStore;
import com.m13.finderskeepers.hunt.SeasonStore;
import com.m13.finderskeepers.hunt.Wand;
import com.m13.finderskeepers.listener.CraftEngineListener;
import com.m13.finderskeepers.listener.PresentListener;
import com.m13.finderskeepers.listener.WandListener;
import com.m13.finderskeepers.model.CraftEngineHook;
import com.m13.finderskeepers.model.ModelService;
import com.m13.finderskeepers.reward.ClaimStore;
import com.m13.finderskeepers.reward.Economy;
import com.m13.finderskeepers.reward.RewardService;
import com.m13.finderskeepers.theme.Theme;
import com.m13.finderskeepers.theme.ThemeRegistry;
import com.m13.finderskeepers.ui.Dialogs;
import com.m13.finderskeepers.ui.Placeholders;
import com.m13.finderskeepers.util.ConfigFiles;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.Set;

/**
 * Finders Keepers: seasonal hunts (Christmas presents, Easter eggs, Halloween, Lunar New Year)
 * that start and stop on their own from a calendar.
 *
 * <p>Other plugins (TreasureTrails) can ask {@link #isEventActive()} / {@link #isEventActive(String)}
 * by reflection, after looking the plugin up by name.
 */
public final class FindersKeepers extends JavaPlugin {

    private static FindersKeepers instance;

    private Messages messages;
    private ThemeRegistry themes;
    private PlacementStore placements;
    private PendingRemovals pending;
    private SeasonStore seasons;
    private ClaimStore claims;
    private ModelService models;
    private RewardService rewards;
    private HuntState state;
    private HuntManager hunts;
    private Wand wand;
    private Dialogs dialogs;

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        ConfigFiles.mergeMissing(this, "config.yml", new File(getDataFolder(), "config.yml"), Set.of());
        reloadConfig();

        messages = new Messages(this);
        messages.load();
        themes = new ThemeRegistry(this);
        themes.load();
        placements = new PlacementStore(this);
        placements.loadAll();
        pending = new PendingRemovals(this);
        pending.load();
        seasons = new SeasonStore(this);
        seasons.loadAll();
        claims = new ClaimStore(this);
        claims.load();
        models = new ModelService(this);
        rewards = new RewardService(this, claims);
        state = new HuntState(this);
        state.load();
        hunts = new HuntManager(this, state, placements, pending, seasons, models, rewards);
        wand = new Wand(this);
        dialogs = new Dialogs(this);

        getServer().getPluginManager().registerEvents(new PresentListener(this), this);
        getServer().getPluginManager().registerEvents(new WandListener(this), this);
        if (CraftEngineHook.available()) {
            getServer().getPluginManager().registerEvents(new CraftEngineListener(this), this);
            getLogger().info("CraftEngine found: furniture presents enabled.");
        }

        HuntCommand cmd = new HuntCommand(this);
        PluginCommand pc = getCommand("hunt");
        if (pc != null) {
            pc.setExecutor(cmd);
            pc.setTabCompleter(cmd);
        }

        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new Placeholders(this).register();
            getLogger().info("PlaceholderAPI placeholders registered (%finderskeepers_...%).");
        }

        wand.startPreviewTask();
        // wait a tick so worlds and other plugins (CraftEngine, HeadDatabase) are ready
        getServer().getScheduler().runTask(this, hunts::startup);
    }

    @Override
    public void onDisable() {
        if (hunts != null) hunts.shutdown();
        if (placements != null) placements.saveDirty();
        if (seasons != null) seasons.saveDirty();
        if (claims != null) claims.save();
        if (pending != null) pending.save();
        instance = null;
    }

    /** /hunt reload */
    public void reloadAll() {
        reloadConfig();
        ConfigFiles.mergeMissing(this, "config.yml", new File(getDataFolder(), "config.yml"), Set.of());
        reloadConfig();
        messages.load();
        themes.load();
        Economy.reset();
        hunts.reloaded();
    }

    // ---------------- API ----------------

    public static FindersKeepers getInstance() {
        return instance;
    }

    /** True while any hunt is running. */
    public static boolean isEventActive() {
        return instance != null && instance.hunts != null && instance.hunts.active() != null;
    }

    /**
     * True while the given theme's hunt is running. Accepts a theme id ({@code christmas}) and,
     * for older callers, {@code egghunt} as an alias for {@code easter}.
     */
    public static boolean isEventActive(String theme) {
        if (!isEventActive()) return false;
        if (theme == null || theme.isBlank()) return true;
        String t = theme.trim().toLowerCase(java.util.Locale.ROOT);
        if (t.equals("egghunt") || t.equals("egg-hunt")) t = "easter";
        return instance.hunts.isActive(t);
    }

    /** The running theme, or null. */
    public Theme activeTheme() {
        return hunts == null ? null : hunts.active();
    }

    // ---------------- services ----------------

    public Messages messages() { return messages; }
    public ThemeRegistry themes() { return themes; }
    public PlacementStore placements() { return placements; }
    public PendingRemovals pending() { return pending; }
    public SeasonStore seasons() { return seasons; }
    public ClaimStore claims() { return claims; }
    public ModelService models() { return models; }
    public RewardService rewards() { return rewards; }
    public HuntManager hunts() { return hunts; }
    public Wand wand() { return wand; }
    public Dialogs dialogs() { return dialogs; }
}
