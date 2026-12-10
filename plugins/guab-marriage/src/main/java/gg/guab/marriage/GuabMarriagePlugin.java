package gg.guab.marriage;

import gg.guab.core.ProfileService;
import gg.guab.core.YamlFiles;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

public final class GuabMarriagePlugin extends JavaPlugin {

    private MarriageConfig config;
    private MarriageStore store;
    private MarriageItems items;
    private MarriageService service;
    private WeddingScene scene;
    private ProfileService profiles;

    @Override
    public void onEnable() {
        registerRingCommand();
        saveDefaultConfig();
        migrateConfig();
        this.config = MarriageConfig.load(getConfig());
        if (!config.enabled()) {
            getLogger().info("GuabMarriage is disabled in config.yml; no items or listeners were registered.");
            return;
        }

        this.store = new MarriageStore(new File(getDataFolder(), "marriages.yml").toPath(), getLogger());
        this.items = new MarriageItems(this);
        refreshEngagementRingShopEntry();
        this.scene = new WeddingScene(this);
        this.service = new MarriageService(this, store, items);

        scene.cleanupOrphans();
        getServer().getPluginManager().registerEvents(new MarriageListener(this, service, items), this);
        registerProfileSection();

        getLogger().info("GuabMarriage ready (" + store.size() + " couples, item-only flow).");
    }

    /**
     * Adds the read-only marriage block to the core Profile page. GuabCore
     * owns the page; a missing service only means the section is unavailable.
     */
    private void registerProfileSection() {
        this.profiles = getServer().getServicesManager().load(ProfileService.class);
        if (profiles == null) {
            getLogger().info("GuabCore has no ProfileService; the Marriage profile section is unavailable.");
            return;
        }
        profiles.register(this, new MarriageProfile(this));
    }

    private void registerRingCommand() {
        PluginCommand command = getCommand("marriagering");
        if (command == null) {
            getLogger().warning("plugin.yml has no marriagering command; ring recovery is unavailable.");
            return;
        }
        MarriageRingCommand executor = new MarriageRingCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    /**
     * Keeps the recoverable SShop entry current. A fresh install gets the file
     * on its first start; an existing copy is only rewritten when the item
     * definition (PDC, model, lore) changed.
     */
    private void refreshEngagementRingShopEntry() {
        Path path = new File(getDataFolder(), EngagementRingShopEntry.FILE_NAME).toPath();
        try {
            if (EngagementRingShopEntry.refresh(path, items)) {
                getLogger().info("Wrote the SShop Engagement Ring entry to " + path + ".");
            }
        } catch (IOException | RuntimeException exception) {
            getLogger().warning("Could not write the SShop Engagement Ring entry: "
                    + exception.getMessage());
        }
    }

    /** Writes the entry unconditionally for {@code /marriagering export}. */
    public Path exportEngagementRingShopEntry() throws IOException {
        if (items == null) {
            throw new IllegalStateException("Marriage items are not initialised.");
        }
        return EngagementRingShopEntry.write(
                new File(getDataFolder(), EngagementRingShopEntry.FILE_NAME).toPath(), items);
    }

    /** Reloads config.yml and marriages.yml, keeping in-memory couples if the store is bad. */
    public boolean reload() {
        reloadConfig();
        migrateConfig();
        this.config = MarriageConfig.load(getConfig());
        if (store == null) {
            return true;
        }
        return store.reload();
    }

    /**
     * Upgrades an existing config.yml in place. {@code saveDefaultConfig()}
     * only writes a missing file, so the live server's old values would
     * otherwise survive every update. The write is atomic; if it fails the
     * migrated values still apply for this run and the error is logged.
     */
    private void migrateConfig() {
        if (!(getConfig() instanceof YamlConfiguration yaml)) {
            getLogger().warning("config.yml is not a YAML configuration; skipping migration.");
            return;
        }
        MarriageConfigMigration.Result result = MarriageConfigMigration.apply(yaml);
        if (!result.changed()) {
            return;
        }
        Path path = new File(getDataFolder(), "config.yml").toPath();
        try {
            YamlFiles.writeAtomic(path, yaml);
        } catch (IOException exception) {
            getLogger().warning("Could not save migrated config.yml: "
                    + exception.getMessage() + " (migrated values are active until restart).");
        }
        getLogger().info(result.summary());
    }

    @Override
    public void onDisable() {
        if (profiles != null) {
            profiles.unregister(this);
            profiles = null;
        }
        if (service != null) {
            service.shutdown();
        }
        if (store != null) {
            store.save();
        }
    }

    public MarriageConfig config() {
        return config;
    }

    public MarriageStore store() {
        return store;
    }

    public MarriageItems items() {
        return items;
    }

    public MarriageService service() {
        return service;
    }

    public WeddingScene scene() {
        return scene;
    }
}
