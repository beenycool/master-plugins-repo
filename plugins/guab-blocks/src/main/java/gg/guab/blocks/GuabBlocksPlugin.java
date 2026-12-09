package gg.guab.blocks;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class GuabBlocksPlugin extends JavaPlugin {

    private BlocksConfig config;
    private BlockStore blocks;
    private JinxManager jinx;
    private PrankManager pranks;
    private InspectManager inspect;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.config = BlocksConfig.load(this);
        this.blocks = new BlockStore(this);
        this.jinx = new JinxManager(this);
        this.pranks = new PrankManager(this);
        this.inspect = new InspectManager(this);

        getServer().getPluginManager().registerEvents(new TriggerListener(this), this);

        PluginCommand command = getCommand("guabblocks");
        if (command != null) {
            GuabBlocksCommand executor = new GuabBlocksCommand(this);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        }
        getLogger().info("GuabBlocks ready (" + blocks.size() + " blocks, "
                + config.jinxTypes().size() + " jinx types).");
    }

    public boolean reload() {
        reloadConfig();
        this.config = BlocksConfig.load(this);
        boolean loaded = true;
        if (blocks != null) {
            loaded = blocks.reload();
        }
        if (inspect != null) {
            inspect.refreshAll();
        }
        return loaded;
    }

    @Override
    public void onDisable() {
        if (inspect != null) {
            inspect.shutdown();
        }
        if (pranks != null) {
            pranks.shutdown();
        }
        if (jinx != null) {
            jinx.shutdown();
        }
        if (blocks != null) {
            blocks.save();
        }
    }

    public BlocksConfig config() {
        return config;
    }

    public BlockStore blocks() {
        return blocks;
    }

    public PrankManager pranks() {
        return pranks;
    }

    public JinxManager jinx() {
        return jinx;
    }

    public InspectManager inspect() {
        return inspect;
    }
}
