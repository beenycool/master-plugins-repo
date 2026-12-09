package gg.guab.rickroll;

import gg.guab.core.ActivityService;
import gg.guab.core.HudChannel;
import gg.guab.core.PlayerPreferencesStore;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.UUID;

public final class GuabRickrollPlugin extends JavaPlugin {

    private RickrollConfig config;
    private Cinema cinema;
    private PackManager packs;
    private ShowManager shows;
    private BlockStore blocks;
    private Lyrics lyrics;
    private TriggerListener triggers;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.lyrics = loadLyrics();
        reload();
        this.blocks = new BlockStore(this);
        this.cinema = new Cinema(this);
        this.cinema.world();
        this.packs = new PackManager(this);
        this.shows = new ShowManager(this);
        this.triggers = new TriggerListener(this);

        getServer().getPluginManager().registerEvents(this.triggers, this);
        getServer().getPluginManager().registerEvents(this.packs, this);

        PluginCommand command = getCommand("rickroll");
        if (command != null) {
            command.setExecutor(new RickrollCommand(this));
        }
        getLogger().info("GuabRickroll ready (" + config.frameCount() + " frames, " + config.fps() + " fps).");
    }

    public void reload() {
        reloadConfig();
        this.config = RickrollConfig.load(this);
        this.lyrics = loadLyrics();
        if (this.blocks != null) {
            this.blocks.reload();
        }
        if (this.packs != null) {
            this.packs.reload();
        }
        if (this.cinema != null) {
            this.cinema.reload();
        }
        if (this.shows != null) {
            this.shows.reload();
        }
        if (this.triggers != null) {
            this.triggers.reloadConfig();
        }
    }

    private Lyrics loadLyrics() {
        File local = new File(getDataFolder(), "lyrics.txt");
        if (local.isFile()) {
            try (InputStream input = Files.newInputStream(local.toPath())) {
                return Lyrics.load(input);
            } catch (IOException exception) {
                getLogger().warning("Could not read " + local.getPath() + ": " + exception.getMessage()
                        + "; falling back to the bundled lyrics.");
            }
        }
        return Lyrics.load(getResource("lyrics.txt"));
    }

    @Override
    public void onDisable() {
        if (shows != null) {
            shows.stopAll();
        }
        // Belt-and-braces: stopAll closes each show's lease, but never leave one
        // behind if a show failed to clean up.
        ActivityService service = activity();
        if (service != null) {
            service.clear(this);
        }
        if (cinema != null) {
            cinema.cleanup();
        }
    }

    public RickrollConfig config() {
        return config;
    }

    public Cinema cinema() {
        return cinema;
    }

    public PackManager packs() {
        return packs;
    }

    public ShowManager shows() {
        return shows;
    }

    public BlockStore blocks() {
        return blocks;
    }

    public Lyrics lyrics() {
        return lyrics;
    }

    public TriggerListener triggers() {
        return triggers;
    }

    /** The shared activity ledger, or {@code null} while GuabCore is still starting. */
    public ActivityService activity() {
        return Bukkit.getServicesManager().load(ActivityService.class);
    }

    /**
     * Whether a minigame activity, the cinema or the deprecated world list owns
     * this player and natural triggers must leave them alone.
     */
    public boolean rickrollSuppressed(Player player) {
        UUID id = player.getUniqueId();
        ActivityService service = activity();
        ActivityService.Activity activity = service == null
                ? null
                : service.active(id).map(lease -> lease.activity()).orElse(null);
        boolean suppressRickroll = service != null
                && service.suppresses(id, ActivityService.ActivityFlags::suppressRickroll);
        return TriggerRules.suppressed(activity, suppressRickroll, player.getWorld().getName(),
                config.ignoreWorlds());
    }

    private PlayerPreferencesStore preferences() {
        var registration = getServer().getServicesManager().getRegistration(PlayerPreferencesStore.class);
        return registration == null ? null : registration.getProvider();
    }

    /** Opted-out players never get natural block triggers; staff can still run /rickroll test. */
    public boolean rickrollOptOut(Player player) {
        PlayerPreferencesStore store = preferences();
        return store != null && store.rickrollOptOut(player.getUniqueId());
    }

    /** Reduced motion skips the camera dolly and flashing effects, but keeps the film and lyrics. */
    public boolean rickrollReducedMotion(Player player) {
        PlayerPreferencesStore store = preferences();
        return store != null && store.rickrollReducedMotion(player.getUniqueId());
    }

    public HudChannel hudChannel() {
        var registration = getServer().getServicesManager().getRegistration(HudChannel.class);
        return registration == null ? null : registration.getProvider();
    }
}
