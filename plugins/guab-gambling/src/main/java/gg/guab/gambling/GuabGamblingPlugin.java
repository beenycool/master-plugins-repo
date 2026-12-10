package gg.guab.gambling;

import gg.guab.core.HudContextService;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

public final class GuabGamblingPlugin extends JavaPlugin {

    private CasinoConfig config;
    private CasinoVenue venue;
    private CasinoTableLeases leases;
    private TableSeats seats;
    private Blackjack blackjack;
    private BlackjackDealer dealer;
    private BlackjackTableView table;
    private CasinoCommand casinoCommand;
    private CasinoHub casinoHub;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.config = CasinoConfig.load(this);
        this.venue = new CasinoVenue(this);
        // The lease holder needs to know whether a hand is still live so a
        // world change cannot drop the table activity mid-hand. Create the
        // hand manager first; it is only started later in onEnable.
        this.blackjack = new Blackjack(this);
        this.seats = new TableSeats(TableGeometry.SEATS);
        this.leases = new CasinoTableLeases(this, this.blackjack::hasHand);
        getServer().getPluginManager().registerEvents(leases, this);

        PluginCommand command = getCommand("casino");
        if (command != null) {
            this.casinoCommand = new CasinoCommand(this);
            command.setExecutor(casinoCommand);
            command.setTabCompleter(casinoCommand);
        }

        // MineGames resolves station worlds during its own enable, so make sure the
        // casino world exists first. It also keeps the venue warm between events.
        try {
            venue.world();
            // The table blocks are part of the venue, so place them on boot too;
            // a full /casino build is only needed to repaint the whole hall.
            venue.buildBlackjackTable();
        } catch (RuntimeException exception) {
            getLogger().warning("Could not pre-load the casino world: " + exception.getMessage());
        }

        this.blackjack.start();
        this.dealer = new BlackjackDealer(this, blackjack, new BlackjackBetDialog(this, blackjack));
        this.dealer.start();
        this.table = new BlackjackTableView(this, blackjack, dealer);
        this.blackjack.setViewListener(table::onViewChanged);
        BlackjackCommand blackjackExecutor = new BlackjackCommand(this, blackjack, dealer);
        PluginCommand blackjackCommand = getCommand("blackjack");
        if (blackjackCommand != null) {
            blackjackCommand.setExecutor(blackjackExecutor);
            blackjackCommand.setTabCompleter(blackjackExecutor);
        }
        getServer().getPluginManager().registerEvents(new CasinoGuard(venue), this);
        getServer().getPluginManager().registerEvents(dealer, this);
        getServer().getPluginManager().registerEvents(table, this);

        // The tile is retired with the venue and off unless hub.tile is enabled.
        // When off, no CasinoHub is constructed, so there is no tile and no
        // guab:casino custom-click listener either.
        syncHubTile();

        getServer().getServicesManager().register(
                HudContextService.class, new CasinoHudContext(this), this, ServicePriority.Normal);

        getLogger().info("GuabGambling ready (casino " + (config.enabled() ? "open" : "closed") + ").");
    }

    public void reload() {
        reloadConfig();
        this.config = CasinoConfig.load(this);
        this.venue = new CasinoVenue(this);
        syncHubTile();
        if (dealer != null) {
            dealer.reload();
        }
        if (table != null) {
            table.rerenderAll();
        }
    }

    /**
     * Keeps the retired Casino tile in step with {@code hub.tile}. Off drops the
     * tile and its custom-click listener; on rebuilds them when core exposes the
     * hub service.
     */
    private void syncHubTile() {
        if (!getConfig().getBoolean("hub.tile", false)) {
            if (casinoHub != null) {
                casinoHub.unregister();
                casinoHub = null;
            }
            return;
        }
        if (casinoHub == null) {
            this.casinoHub = new CasinoHub(this, casinoCommand);
        }
        casinoHub.register();
    }

    public CasinoConfig config() {
        return config;
    }

    public CasinoVenue venue() {
        return venue;
    }

    /** The casino-table activity leases; null only during onDisable. */
    CasinoTableLeases leases() {
        return leases;
    }

    /** Hand-to-seat assignments; null only during onDisable. */
    TableSeats seats() {
        return seats;
    }

    public Blackjack blackjack() {
        return blackjack;
    }

    public BlackjackDealer dealer() {
        return dealer;
    }

    public BlackjackTableView table() {
        return table;
    }

    @Override
    public void onDisable() {
        if (casinoHub != null) {
            casinoHub.unregister();
            casinoHub = null;
        }
        if (table != null) {
            table.stop();
            table = null;
        }
        if (dealer != null) {
            dealer.stop();
            dealer = null;
        }
        if (blackjack != null) {
            blackjack.stop();
            blackjack = null;
        }
        if (leases != null) {
            leases.stop();
            leases = null;
        }
        if (seats != null) {
            seats.clear();
            seats = null;
        }
    }
}
