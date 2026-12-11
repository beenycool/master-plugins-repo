package gg.guab.core;

import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class GuabCorePlugin extends JavaPlugin {

    private PointsStore points;
    private StatsStore stats;
    private PlayerPreferencesStore preferences;
    private ActivityService activity;
    private PointsHistoryLog history;
    private PackStatusService packStatus;
    private PackStatusListener packStatusListener;
    private HudChannel hudChannel;
    private HudManager hud;
    private HubService hub;
    private ProfileService profiles;
    private CoreHubTiles coreHubTiles;
    private SpleensHub spleensHub;
    private BukkitTask saveTask;
    private boolean warnedPointsLoadFailure;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        this.preferences = new PlayerPreferencesStore(
                getDataFolder().toPath().resolve("preferences"));
        getServer().getServicesManager().register(PlayerPreferencesStore.class, preferences,
                this, ServicePriority.Normal);

        // Tracks the activity that currently owns each player (pit, casino, cinema...).
        this.activity = new ActivityService();
        getServer().getServicesManager().register(ActivityService.class, activity, this,
                ServicePriority.Normal);

        // Track the server pack handshake before any listener can render HUD glyphs.
        this.packStatus = new PackStatusService();
        getServer().getServicesManager().register(PackStatusService.class, packStatus,
                this, ServicePriority.Normal);
        this.packStatusListener = new PackStatusListener(packStatus);
        getServer().getPluginManager().registerEvents(packStatusListener, this);

        this.points = new PointsStore(getDataFolder().toPath().resolve("points.yml"));
        this.points.load();
        if (this.points.loadFailed()) {
            warnedPointsLoadFailure = true;
            getLogger().severe("points.yml could not be read (" + this.points.loadError()
                    + "). The file has been preserved as points.yml.bak; the empty ledger will"
                    + " not overwrite it.");
        }
        getServer().getServicesManager().register(PointsService.class, points, this,
                ServicePriority.Normal);

        // Recent-change history: the in-memory ring is authoritative and each
        // player's file is read lazily on first access, so enable never walks the
        // history directory. A one-second coalescing window keeps async Vault
        // balance changes off the disk path; onDisable() and /guabcore save
        // flush synchronously.
        this.history = new PointsHistoryLog(
                getDataFolder().toPath().resolve("history"),
                PointsHistoryLog.DEFAULT_LIMIT,
                task -> getServer().getScheduler()
                        .runTaskLaterAsynchronously(this, task, 20L));

        this.stats = new StatsStore(getDataFolder().toPath().resolve("stats.yml"));
        this.stats.load();
        getServer().getServicesManager().register(StatsService.class, stats, this,
                ServicePriority.Normal);

        this.hudChannel = new HudChannel(this, preferences);
        getServer().getServicesManager().register(HudChannel.class, hudChannel, this,
                ServicePriority.Normal);
        getServer().getPluginManager().registerEvents(hudChannel, this);

        getServer().getPluginManager().registerEvents(new StatsListener(stats), this);
        getServer().getPluginManager().registerEvents(
                new PointsFeedbackListener(this, preferences, hudChannel), this);
        getServer().getPluginManager().registerEvents(new WorldArrivalListener(this, preferences,
                activity), this);
        getServer().getPluginManager().registerEvents(new JoinGuideListener(this), this);

        boolean hudEnabled = getConfig().getBoolean("hud.enabled", true);
        if (hudEnabled) {
            this.hud = new HudManager(this, points, stats, preferences, activity);
            this.hud.start();
        }

        // The hub is always available, even with the HUD switched off.
        this.profiles = new ProfileService(this);
        getServer().getServicesManager().register(ProfileService.class, profiles, this,
                ServicePriority.Normal);
        this.hub = new HubService(this, this::refreshHud);
        getServer().getServicesManager().register(HubService.class, hub, this,
                ServicePriority.Normal);
        getServer().getPluginManager().registerEvents(new HubClickListener(this, hub), this);
        this.coreHubTiles = new CoreHubTiles(this, hub, profiles);
        this.coreHubTiles.register();
        this.spleensHub = new SpleensHub(this, hub);
        this.spleensHub.register();

        // The welcome guide and settings work even when the HUD is disabled.
        // /settings opens the Settings page; /hud stays the quick-flip surface.
        SettingsCommand settingsCommand = new SettingsCommand(preferences, hud,
                player -> coreHubTiles.services().openSettings(player));
        bind("hud", settingsCommand);
        bind("settings", settingsCommand);

        PointsCommand pointsCommand = new PointsCommand(this, history);
        getServer().getPluginManager().registerEvents(pointsCommand, this);
        bind("points", pointsCommand);
        bind("top", pointsCommand);

        StatsCommand statsCommand = new StatsCommand(this);
        bind("stats", statsCommand);

        SpawnCommand spawnCommand = new SpawnCommand(this, preferences, activity);
        bind("spawn", spawnCommand);

        // /guab, /menu and /hub all open the hub; /spawn and /lobby teleport.
        HubCommand hubCommand = new HubCommand(hub);
        bind("guab", hubCommand);

        CoreAdminCommand coreAdmin = new CoreAdminCommand(this);
        bind("guabcore", coreAdmin);

        scheduleSaveTask();

        boolean vault = getServer().getPluginManager().getPlugin("Vault") != null
                && VaultHook.install(this, points);

        getLogger().info("GuabCore ready (" + points.size() + " balances"
                + (vault ? ", Vault economy registered" : "") + ").");
    }

    private void bind(String name, org.bukkit.command.CommandExecutor executor) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            return;
        }
        command.setExecutor(executor);
        if (executor instanceof org.bukkit.command.TabCompleter completer) {
            command.setTabCompleter(completer);
        }
    }

    @Override
    public void onDisable() {
        // Drop hub tiles first: a feature plugin disabling later must not keep a
        // clickable button pointing at code that is already gone.
        if (spleensHub != null) {
            spleensHub.unregister();
            spleensHub = null;
        }
        if (hub != null) {
            hub.unregister(this);
            try {
                getServer().getServicesManager().unregister(HubService.class, hub);
            } catch (RuntimeException exception) {
                getLogger().warning("Could not unregister the hub service: "
                        + exception.getMessage());
            }
            hub = null;
        }
        if (profiles != null) {
            try {
                getServer().getServicesManager().unregister(ProfileService.class, profiles);
            } catch (RuntimeException exception) {
                getLogger().warning("Could not unregister the profile service: "
                        + exception.getMessage());
            }
            profiles = null;
        }

        // Flush the ledgers before tearing down the HUD: a scoreboard failure during
        // shutdown must never skip the points/stats save.
        if (saveTask != null) {
            saveTask.cancel();
            saveTask = null;
        }
        if (points != null) {
            try {
                points.save();
            } catch (RuntimeException exception) {
                getLogger().severe("Could not save points.yml: " + exception.getMessage());
            }
        }
        if (stats != null) {
            try {
                stats.save();
            } catch (RuntimeException exception) {
                getLogger().severe("Could not save stats.yml: " + exception.getMessage());
            }
        }
        if (preferences != null) {
            try {
                preferences.saveAll();
            } catch (RuntimeException exception) {
                getLogger().severe("Could not save player preferences: "
                        + exception.getMessage());
            }
        }
        if (history != null) {
            try {
                // Synchronous final flush: the coalescing task is already cancelled
                // or about to be, so nothing recorded may be lost on disable.
                history.flush();
            } catch (RuntimeException exception) {
                getLogger().severe("Could not save points history: " + exception.getMessage());
            }
            history = null;
        }
        if (hud != null) {
            try {
                hud.stop();
            } catch (RuntimeException exception) {
                getLogger().warning("Could not detach the HUD cleanly: " + exception.getMessage());
            }
            hud = null;
        }
        if (hudChannel != null) {
            hudChannel.stop();
            hudChannel = null;
        }
        if (packStatusListener != null) {
            org.bukkit.event.HandlerList.unregisterAll(packStatusListener);
            packStatusListener = null;
        }
        if (packStatus != null) {
            try {
                getServer().getServicesManager().unregister(PackStatusService.class, packStatus);
            } catch (RuntimeException exception) {
                getLogger().warning("Could not unregister the pack status service: "
                        + exception.getMessage());
            }
            packStatus.clear();
            packStatus = null;
        }
        if (activity != null) {
            try {
                getServer().getServicesManager().unregister(ActivityService.class, activity);
            } catch (RuntimeException exception) {
                getLogger().warning("Could not unregister the activity service: "
                        + exception.getMessage());
            }
            activity.clearAll();
            activity = null;
        }
        getLogger().info("GuabCore disabled.");
    }

    private void scheduleSaveTask() {
        if (saveTask != null) {
            saveTask.cancel();
            saveTask = null;
        }
        int seconds = Math.max(30, getConfig().getInt("save-interval-seconds", 60));
        long ticks = seconds * 20L;
        this.saveTask = getServer().getScheduler()
                .runTaskTimerAsynchronously(this, this::saveQuietly, ticks, ticks);
    }

    /** Flush every core-owned store now; used by /guabcore save and event snapshots. */
    public void saveNow() {
        try {
            points.save();
            stats.save();
            preferences.saveAll();
        } finally {
            // The in-memory history ring is authoritative; always give it the same
            // synchronous flush, even if one of the stores above failed.
            if (history != null) {
                history.flush();
            }
        }
    }

    /** Reload config values that are read dynamically, plus the save timer. */
    public void reloadCore() {
        reloadConfig();
        scheduleSaveTask();
    }

    private void saveQuietly() {
        try {
            points.save();
        } catch (RuntimeException exception) {
            if (!warnedPointsLoadFailure || points.size() > 0) {
                getLogger().severe("Could not save points.yml: " + exception.getMessage());
            }
        }
        try {
            stats.save();
        } catch (RuntimeException exception) {
            getLogger().severe("Could not save stats.yml: " + exception.getMessage());
        }
        try {
            if (history != null) {
                history.flush();
            }
        } catch (RuntimeException exception) {
            getLogger().severe("Could not save points history: " + exception.getMessage());
        }
        // Preferences write themselves immediately on toggle; no periodic flush needed.
    }

    public PointsService points() {
        return points;
    }

    public PointsStore pointsStore() {
        return points;
    }

    public StatsService stats() {
        return stats;
    }

    public StatsStore statsStore() {
        return stats;
    }

    public PlayerPreferencesStore preferences() {
        return preferences;
    }

    public ActivityService activity() {
        return activity;
    }

    public HubService hub() {
        return hub;
    }

    /** Re-applies the player's HUD preferences after a settings save. */
    public void refreshHud(Player player) {
        if (hud != null) {
            hud.applyPreferences(player);
        }
    }

    PointsHistoryLog historyLog() {
        return history;
    }

    public PackStatusService packStatus() {
        return packStatus;
    }

    public HudChannel hudChannel() {
        return hudChannel;
    }

    public boolean hudEnabled() {
        return hud != null;
    }
}
