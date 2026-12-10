package gg.guab.marriage;

import gg.guab.core.ActivityService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Spouse PvP and activity restrictions. Marriage is peaceful everywhere except
 * the arenas that explicitly opt out of it: Creeper PvP (battle pit), darts and
 * the cinema.
 *
 * <p>{@link ActivityService} is resolved through Bukkit's services manager so a
 * server running an older GuabCore still loads. A missing service means no
 * restrictions, which is the safe fallback for a cosmetic plugin.</p>
 */
public final class MarriagePvp {

    private MarriagePvp() {
    }

    /** The shared activity service, or null when GuabCore did not register it. */
    static ActivityService activity() {
        return Bukkit.getServicesManager().load(ActivityService.class);
    }

    /** True when the player is in an activity where spouse damage is allowed. */
    public static boolean spouseCombatZone(Player player) {
        return player != null && spouseCombatZone(player.getUniqueId());
    }

    public static boolean spouseCombatZone(UUID player) {
        ActivityService service = activity();
        if (service == null || player == null) {
            return false;
        }
        return service.isActive(player, ActivityService.Activity.BATTLE_PIT)
                || service.isActive(player, ActivityService.Activity.DARTS)
                || service.isActive(player, ActivityService.Activity.CINEMA);
    }

    /**
     * True while the Creeper Pit owns the player's inventory. The pit keeps a
     * pre-session saved inventory (including the bound ring) and restores it
     * when the player leaves, so marriage must not repair or replace the ring
     * from the live kit mid-session.
     */
    public static boolean inBattlePit(Player player) {
        return player != null && inBattlePit(player.getUniqueId());
    }

    public static boolean inBattlePit(UUID player) {
        ActivityService service = activity();
        return service != null && player != null
                && service.isActive(player, ActivityService.Activity.BATTLE_PIT);
    }

    /** Spouses may damage each other only when either one is in a combat zone. */
    public static boolean spouseDamageAllowed(Player victim, Player damager) {
        return spouseCombatZone(victim) || spouseCombatZone(damager);
    }

    /** Ring travel is blocked while either spouse is busy in a minigame or venue. */
    public static boolean travelBlocked(Player player) {
        return spouseCombatZone(player);
    }
}
