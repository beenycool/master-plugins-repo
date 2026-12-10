package gg.guab.minigames;

import org.bukkit.GameMode;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.UUID;

/**
 * Turns the kit's creeper eggs and TNT into live, credited ordnance.
 *
 * <p>Both the creeper and the primed TNT carry the placer's UUID in their
 * persistent data container. Explosion damage is then attributed back to that
 * player, which is what makes the kill feed, streak and points work for
 * explosion kills.</p>
 */
public final class CreeperCombat implements Listener {

    private final GuabMinigamesPlugin plugin;
    private final BattlePit pit;
    private final CreeperArena arena;
    private final NamespacedKey ownerKey;
    private BukkitTask auraTask;

    public CreeperCombat(GuabMinigamesPlugin plugin, BattlePit pit, CreeperArena arena) {
        this.plugin = plugin;
        this.pit = pit;
        this.arena = arena;
        this.ownerKey = new NamespacedKey(plugin, "creeper-owner");
    }

    public void start() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        auraTask = plugin.getServer().getScheduler()
                .runTaskTimer(plugin, this::tickAura, 20L, 10L);
    }

    public void stop() {
        if (auraTask != null) {
            auraTask.cancel();
            auraTask = null;
        }
    }

    /** A faint cyan ring marks fighters as charged creeper carriers. */
    private void tickAura() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!pit.inPit(player) || !arena.isArenaWorld(player.getWorld())) {
                continue;
            }
            Location base = player.getLocation();
            World world = base.getWorld();
            for (int step = 0; step < 8; step++) {
                double angle = Math.PI * 2.0 * step / 8.0;
                world.spawnParticle(Particle.DUST,
                        base.getX() + Math.cos(angle) * 0.75,
                        base.getY() + 0.1,
                        base.getZ() + Math.sin(angle) * 0.75,
                        1, 0.0, 0.0, 0.0, 0.0,
                        new Particle.DustOptions(Color.AQUA, 1.0f));
            }
        }
    }

    /**
     * Launches a charged creeper from a spawn egg with a short, visible fuse.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEggUse(PlayerInteractEvent event) {
        // RIGHT_CLICK fires once per hand; only the main-hand event may launch
        // an egg, otherwise a single click consumes two eggs.
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_AIR
                && event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.CREEPER_SPAWN_EGG) {
            return;
        }
        Player player = event.getPlayer();
        if (!pit.inPit(player) || !arena.isArenaWorld(player.getWorld())) {
            return;
        }
        Location spawn = eggSpawn(player, event);
        if (spawn == null) {
            return;
        }
        event.setCancelled(true);
        event.setUseItemInHand(Event.Result.DENY);

        World world = spawn.getWorld();
        int fuse = arena.fuseTicks();
        Creeper creeper = world.spawn(spawn, Creeper.class, entity -> {
            entity.setPowered(true);
            // Prime explicitly instead of ignite(): ignite() can re-prime with a
            // zero/next-tick fuse on some Paper builds, which makes an egg look
            // like it detonates instantly. Set the max first, then ignite, then
            // stamp the real fuse.
            entity.setMaxFuseTicks(fuse);
            // CraftCreeper#setFuseTicks writes the *elapsed* swell counter, not
            // the remaining fuse. Starting it at the max makes the creeper
            // detonate on the next tick; start at 0 and let it swell for `fuse`.
            entity.setFuseTicks(0);
            entity.setIgnited(true);
            entity.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING,
                    player.getUniqueId().toString());
        });
        if (creeper == null) {
            return;
        }
        creeper.setMaxFuseTicks(fuse);
        creeper.setFuseTicks(0);

        world.playSound(spawn, Sound.ENTITY_CREEPER_PRIMED, SoundCategory.PLAYERS, 1.0f, 1.2f);
        consume(player, event.getHand(), Material.CREEPER_SPAWN_EGG);
    }

    private Location eggSpawn(Player player, PlayerInteractEvent event) {
        Block clicked = event.getClickedBlock();
        if (clicked != null) {
            Block target = clicked.getRelative(event.getBlockFace() == null
                    ? BlockFace.UP : event.getBlockFace());
            if (!target.isPassable() && target.getRelative(BlockFace.UP).isPassable()) {
                target = target.getRelative(BlockFace.UP);
            }
            // Avoid dropping the creeper into the hole left by the interaction.
            if (!target.isPassable()) {
                return null;
            }
            return target.getLocation().add(0.5, 0.0, 0.5);
        }
        Location eye = player.getEyeLocation();
        Location target = eye.add(eye.getDirection().multiply(2.0));
        target.setY(Math.floor(target.getY()));
        return target;
    }

    /**
     * A placed TNT block never actually places: it is replaced by primed TNT
     * credited to the placer, so the kill feed can name them.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTntPlace(BlockPlaceEvent event) {
        if (event.getBlockPlaced().getType() != Material.TNT) {
            return;
        }
        Player player = event.getPlayer();
        if (!pit.inPit(player) || !arena.isArenaWorld(event.getBlock().getWorld())) {
            return;
        }
        event.setCancelled(true);
        Block block = event.getBlockPlaced();
        Location spawn = block.getLocation().add(0.5, 0.0, 0.5);
        World world = spawn.getWorld();

        TNTPrimed tnt = world.spawn(spawn, TNTPrimed.class, entity -> {
            entity.setSource(player);
            entity.setFuseTicks(arena.tntFuseTicks());
            entity.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING,
                    player.getUniqueId().toString());
        });
        if (tnt == null) {
            return;
        }
        tnt.setFuseTicks(arena.tntFuseTicks());
        world.playSound(spawn, Sound.ENTITY_TNT_PRIMED, SoundCategory.PLAYERS, 1.0f, 1.0f);
        consume(player, event.getHand(), Material.TNT);
    }

    /** Attributes creeper/TNT explosion damage to the owner for the kill credit. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplosionDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim) || !pit.inPit(victim)) {
            return;
        }
        UUID owner = ownerOf(event.getDamager());
        if (owner == null || owner.equals(victim.getUniqueId())) {
            return;
        }
        if (pit.isProtected(victim.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        pit.recordAttacker(victim.getUniqueId(), owner);
    }

    /** The player behind an entity, projectile or owned explosive, or {@code null}. */
    public UUID ownerOf(Entity entity) {
        if (entity instanceof Player player) {
            return player.getUniqueId();
        }
        if (entity instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            return shooter.getUniqueId();
        }
        if (entity instanceof TNTPrimed tnt && tnt.getSource() instanceof Player source) {
            return source.getUniqueId();
        }
        String raw = entity.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /** Called by the pit after an attributed kill: top up and heal. */
    public void onKill(Player killer) {
        if (killer == null || !pit.inPit(killer)) {
            return;
        }
        CreeperKit.restock(plugin, killer);
        plugin.actionBar(killer, net.kyori.adventure.text.Component.text(
                        "Kill restock  +8 HP", net.kyori.adventure.text.format.NamedTextColor.GREEN),
                gg.guab.core.HudChannel.PRIORITY_CRITICAL, 40);
    }

    private void consume(Player player, EquipmentSlot hand, Material material) {
        if (player.getGameMode() == GameMode.CREATIVE) {
            return;
        }
        var inventory = player.getInventory();
        if (hand == EquipmentSlot.OFF_HAND) {
            ItemStack offHand = inventory.getItemInOffHand();
            if (offHand != null && offHand.getType() == material) {
                if (offHand.getAmount() <= 1) {
                    inventory.setItemInOffHand(null);
                } else {
                    offHand.setAmount(offHand.getAmount() - 1);
                }
                return;
            }
        } else {
            int held = inventory.getHeldItemSlot();
            ItemStack heldStack = inventory.getItem(held);
            if (heldStack != null && heldStack.getType() == material) {
                consumeSlot(inventory, held, heldStack);
                return;
            }
        }
        // The event item is a copy, and the real stack may live elsewhere.
        // Clear the slot that actually holds it instead of the held slot.
        int slots = Math.min(36, inventory.getSize());
        for (int index = 0; index < slots; index++) {
            ItemStack candidate = inventory.getItem(index);
            if (candidate != null && candidate.getType() == material) {
                consumeSlot(inventory, index, candidate);
                return;
            }
        }
    }

    private static void consumeSlot(PlayerInventory inventory, int slot, ItemStack stack) {
        if (stack.getAmount() <= 1) {
            inventory.setItem(slot, null);
        } else {
            stack.setAmount(stack.getAmount() - 1);
        }
    }
}
