package gg.guab.items;

import gg.guab.core.ActivityService;
import gg.guab.core.HubService;
import gg.guab.core.HudChannel;
import gg.guab.core.HudContextService;
import gg.guab.core.PlayerPreferencesStore;
import gg.guab.core.ProfileService;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

public final class GuabItemsPlugin extends JavaPlugin {

    private ItemsConfig config;
    private BeerRegistry beer;
    private ItemFactory items;
    private Cooldowns cooldowns;
    private ItemsHub itemsHub;
    private PubManager pub;
    private PubQuiz quiz;
    private MenuShelves menuShelves;
    private BeerTapListener beerTap;
    private Bartender bartender;
    private BeerDrinkListener beerDrink;
    private ItemListener itemListener;
    private ProfileService profiles;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.config = ItemsConfig.load(this);
        this.beer = new BeerRegistry(this);
        this.items = new ItemFactory(this);
        this.cooldowns = new Cooldowns();

        this.pub = new PubManager(this);
        this.pub.start();
        this.quiz = new PubQuiz(this);
        this.quiz.start();
        this.profiles = getServer().getServicesManager().load(ProfileService.class);
        if (profiles != null) {
            profiles.register(this, new ItemsProfile(this));
        }
        getServer().getServicesManager().register(
                HudContextService.class, new PubHudContext(this), this, ServicePriority.Normal);
        this.menuShelves = new MenuShelves(this);
        this.bartender = new Bartender(this);
        this.bartender.start();

        this.beerTap = new BeerTapListener(this);
        this.beerDrink = new BeerDrinkListener(this);
        this.itemListener = new ItemListener(this);
        getServer().getPluginManager().registerEvents(itemListener, this);
        getServer().getPluginManager().registerEvents(beerTap, this);
        getServer().getPluginManager().registerEvents(beerDrink, this);
        getServer().getPluginManager().registerEvents(menuShelves, this);
        getServer().getPluginManager().registerEvents(new PubProtection(this), this);

        this.itemsHub = new ItemsHub(this);
        this.itemsHub.register();

        PluginCommand command = getCommand("guabitems");
        if (command != null) {
            GuabItemsCommand executor = new GuabItemsCommand(this);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        }
        PubCommand pubCommand = new PubCommand(this);
        for (String name : new String[]{"pints", "quiz", "beer", "pub"}) {
            PluginCommand pubExecutor = getCommand(name);
            if (pubExecutor != null) {
                pubExecutor.setExecutor(pubCommand);
                pubExecutor.setTabCompleter(pubCommand);
            }
        }

        getLogger().info("GuabItems ready (wind charge power=" + config.windChargePower()
                + ", cloud step charges=" + config.cloudStepCharges()
                + ", " + PubText.pints(pub.totalPints()) + " served, "
                + beer.all().size() + " beers listed).");
    }

    public PubManager pub() {
        return pub;
    }

    public PubQuiz quiz() {
        return quiz;
    }

    public BeerRegistry beer() {
        return beer;
    }

    public BeerDrinkListener beerDrink() {
        return beerDrink;
    }

    /** The core hub service, or null when GuabCore predates the hub. */
    public HubService hubService() {
        var registration = getServer().getServicesManager().getRegistration(HubService.class);
        return registration == null ? null : registration.getProvider();
    }

    public void reload() {
        reloadConfig();
        this.config = ItemsConfig.load(this);
        beer.load();
        pub.reload();
        quiz.reloadQuestions();
        menuShelves.reload();
        bartender.reload();
    }

    public ItemsConfig config() {
        return config;
    }

    public ItemFactory items() {
        return items;
    }

    public Cooldowns cooldowns() {
        return cooldowns;
    }

    public MenuShelves menuShelves() {
        return menuShelves;
    }

    public BeerTapListener beerTap() {
        return beerTap;
    }

    /** Shared action-bar channel from GuabCore, or null during early startup. */
    public HudChannel hudChannel() {
        var registration = getServer().getServicesManager().getRegistration(HudChannel.class);
        return registration == null ? null : registration.getProvider();
    }

    /** Shared player preferences, or null during early startup. */
    public PlayerPreferencesStore preferences() {
        var registration = getServer().getServicesManager()
                .getRegistration(PlayerPreferencesStore.class);
        return registration == null ? null : registration.getProvider();
    }

    @Override
    public void onDisable() {
        if (profiles != null) {
            profiles.unregister(this);
            profiles = null;
        }
        if (itemsHub != null) {
            itemsHub.unregister();
            itemsHub = null;
        }
        if (bartender != null) {
            bartender.stop();
            bartender = null;
        }
        if (beerDrink != null) {
            beerDrink.stop();
            beerDrink = null;
        }
        if (itemListener != null) {
            itemListener.stop();
            itemListener = null;
        }
        if (menuShelves != null) {
            menuShelves.stop();
            menuShelves = null;
        }
        if (quiz != null) {
            quiz.stop();
            quiz = null;
        }
        if (pub != null) {
            pub.stop();
            pub = null;
        }
        // Backstop for any lease a crash or an unexpected exit path left open.
        ActivityService activity = getServer().getServicesManager().load(ActivityService.class);
        if (activity != null) {
            activity.clear(this);
        }
        getLogger().info("GuabItems disabled.");
    }
}
