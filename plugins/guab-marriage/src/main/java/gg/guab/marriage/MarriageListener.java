package gg.guab.marriage;

import org.bukkit.Location;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Wolf;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;

/**
 * Item entry points and the small lifecycle hooks. The two rings are the whole
 * player interface; there are no player command listeners, only the separate
 * admin ring-recovery command.
 */
public final class MarriageListener implements Listener {

    private final GuabMarriagePlugin plugin;
    private final MarriageService service;
    private final MarriageItems items;

    public MarriageListener(GuabMarriagePlugin plugin, MarriageService service, MarriageItems items) {
        this.plugin = plugin;
        this.service = service;
        this.items = items;
    }

    // --------------------------------------------------------------- spouse pvp

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpouseDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        Player damager = resolvePlayerDamager(event.getDamager());
        if (damager == null) {
            return;
        }
        if (victim.getUniqueId().equals(damager.getUniqueId())) {
            return;
        }
        MarriageRecord record = plugin.store().find(victim.getUniqueId());
        if (record == null || !record.involves(damager.getUniqueId())) {
            return;
        }
        // Peaceful everywhere except the arenas that opt out of spouse protection.
        if (!MarriagePvp.spouseDamageAllowed(victim, damager)) {
            event.setCancelled(true);
        }
    }

    /**
     * Resolves direct hits, arrows/splash potions, TNT (the igniter), lingering
     * potion clouds and tamed wolves back to the owning player. Unattributed
     * damage (a natural explosion, redstone TNT) is left alone.
     */
    private Player resolvePlayerDamager(Entity entity) {
        if (entity instanceof Player direct) {
            return direct;
        }
        if (entity instanceof Projectile projectile
                && projectile.getShooter() instanceof Player shooter) {
            return shooter;
        }
        if (entity instanceof TNTPrimed tnt && tnt.getSource() != null) {
            return resolvePlayerDamager(tnt.getSource());
        }
        if (entity instanceof AreaEffectCloud cloud
                && cloud.getSource() instanceof Entity thrower) {
            return resolvePlayerDamager(thrower);
        }
        if (entity instanceof Wolf wolf && wolf.getOwner() instanceof Player owner) {
            return owner;
        }
        return null;
    }

    // ------------------------------------------------------------------ rings

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRingInteract(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (!(event.getRightClicked() instanceof Player target)) {
            return;
        }
        Player player = event.getPlayer();
        if (items.isEngagementRing(player.getInventory().getItemInMainHand())) {
            event.setCancelled(true);
            service.proposeWithRing(player, target);
            return;
        }
        if (items.isWeddingRing(player.getInventory().getItemInMainHand())) {
            event.setCancelled(true);
            service.kiss(player, target);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRingUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Action action = event.getAction();
        boolean sneaking = event.getPlayer().isSneaking();
        if (action == Action.RIGHT_CLICK_BLOCK) {
            if (!sneaking) {
                return;
            }
        } else if (action != Action.RIGHT_CLICK_AIR) {
            return;
        }
        if (!items.isWeddingRing(event.getItem())) {
            return;
        }
        event.setCancelled(true);
        service.useRing(event.getPlayer(), sneaking);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBoundRingDrop(PlayerDropItemEvent event) {
        if (service.protectsFromDrop(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }

    // -------------------------------------------------------------- lifecycle

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        service.handleDeath(event);
        plugin.scene().abort(event.getEntity());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        service.handleRespawn(event);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        service.handleJoin(event.getPlayer());
        plugin.scene().restoreFrozen(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        service.handleQuit(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location to = event.getTo();
        if (to == null) {
            return;
        }
        service.handleMove(event.getPlayer(), to);
    }

    // ---------------------------------------------------------- wedding scene

    /** Wedding guests are scenery, not traders or name-tag targets. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onGuestInteract(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof Villager && plugin.scene().isGuest(event.getRightClicked())) {
            event.setCancelled(true);
        }
        if (event.getRightClicked() instanceof Mannequin && plugin.scene().isPreview(event.getRightClicked())) {
            event.setCancelled(true);
        }
    }

    /** The preview mannequin is scenery, not something the player can stab. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPreviewDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Mannequin && plugin.scene().isPreview(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSceneDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player
                && plugin.config().scene().protectCouple()
                && plugin.scene().protects(player)) {
            event.setCancelled(true);
        }
    }
}
