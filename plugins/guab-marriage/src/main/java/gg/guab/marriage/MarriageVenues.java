package gg.guab.marriage;

import gg.guab.core.ActivityService;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Pure destination rules for the couple home, ring travel and ping.
 *
 * <p>Venue worlds own a disposable arena or a live venue. A couple home must
 * never be placed inside one, and the ring must not drop a player into one
 * unless they already hold that venue's activity lease (the casino table, the
 * battle pit or the cinema seat). Keeping the rule here, free of Bukkit, means
 * the destination table can be tested without a server.</p>
 */
public final class MarriageVenues {

    public static final String CREEPER_WORLD = "guab_creeper";
    public static final String CINEMA_WORLD = "guab_cinema";
    public static final String CASINO_WORLD = "guab_casino";

    private static final Set<String> VENUE_WORLDS = Set.of(
            CREEPER_WORLD, CINEMA_WORLD, CASINO_WORLD);

    private MarriageVenues() {
    }

    /** True for a venue world, ignoring case and surrounding whitespace. */
    public static boolean isVenueWorld(String world) {
        return world != null && VENUE_WORLDS.contains(world.trim().toLowerCase(Locale.ROOT));
    }

    /** A couple home may live anywhere except a disposable arena or venue world. */
    public static boolean homeAllowed(String world) {
        return world != null && !world.isBlank() && !isVenueWorld(world);
    }

    /** The activity that owns a venue world, or null for ordinary worlds. */
    public static ActivityService.Activity activityFor(String world) {
        if (world == null) {
            return null;
        }
        return switch (world.trim().toLowerCase(Locale.ROOT)) {
            case CREEPER_WORLD -> ActivityService.Activity.BATTLE_PIT;
            case CINEMA_WORLD -> ActivityService.Activity.CINEMA;
            case CASINO_WORLD -> ActivityService.Activity.CASINO_TABLE;
            default -> null;
        };
    }

    /**
     * A traveller is a participant when they already hold the matching venue
     * lease. That makes in-venue movement safe while refusing an unauthorised
     * ring drop into a pit, cinema or casino.
     */
    public static boolean isParticipant(ActivityService service, UUID player, String world) {
        ActivityService.Activity activity = activityFor(world);
        return service != null && player != null && activity != null
                && service.isActive(player, activity);
    }

    /** Ring travel/ping may enter an ordinary world, or a venue the traveller already owns. */
    public static boolean travelIntoAllowed(ActivityService service, UUID traveller, String destinationWorld) {
        if (!isVenueWorld(destinationWorld)) {
            return true;
        }
        return isParticipant(service, traveller, destinationWorld);
    }

    /** True when any activity currently owns the player, including a quiet lease. */
    public static boolean hasLiveActivity(ActivityService service, UUID player) {
        return service != null && player != null && service.active(player).isPresent();
    }
}
