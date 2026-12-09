package gg.guab.gambling;

/**
 * Pure geometry for the physical blackjack table. Coordinates are local to the
 * dealer: the origin is the dealer's feet, {@code +Z} is the direction the
 * dealer faces, {@code +X} is the dealer's left and {@code +Y} is up. Nothing
 * here touches Bukkit, so the layout maths can be unit-tested on its own.
 */
final class TableGeometry {

    /** Height of the felt above the dealer's feet (one block table). */
    static final double TABLE_TOP = 1.0;
    /** Distance between neighbouring cards on the felt. */
    static final double CARD_SPACING = 0.26;
    /** Flat card item scale; smaller than a block, like a real card. */
    static final float CARD_SCALE = 0.42f;
    /** Flat chip item scale. */
    static final float CHIP_SCALE = 0.46f;
    /** How many player positions the curved table can serve. */
    static final int SEATS = 3;

    private TableGeometry() {
    }

    record Point(double x, double y, double z) {
    }

    record Seat(int index, double angle) {
    }

    /** Seat 0 is the centre of the curve; seats 1 and 2 fan to either side. */
    static Seat seat(int index) {
        int slot = Math.floorMod(index, SEATS);
        double angle = switch (slot) {
            case 0 -> 0.0;
            case 1 -> -40.0;
            default -> 40.0;
        };
        return new Seat(slot, angle);
    }

    /**
     * A point on the felt: {@code radius}/{@code angle} place the seat sector,
     * {@code lateral} slides tangentially (card fan, chip stack, tokens) and
     * {@code height} lifts the display off the felt.
     */
    static Point felt(double radius, double angle, double lateral, double height) {
        double radians = Math.toRadians(angle);
        double x = radius * Math.sin(radians) + lateral * Math.cos(radians);
        double z = radius * Math.cos(radians) - lateral * Math.sin(radians);
        return new Point(x, TABLE_TOP + height, z);
    }

    static Point playerCard(int seatIndex, int cardIndex) {
        Seat seat = seat(seatIndex);
        return felt(2.05, seat.angle(), (cardIndex - 1) * CARD_SPACING, 0.035);
    }

    static Point dealerCard(int seatIndex, int cardIndex) {
        Seat seat = seat(seatIndex);
        return felt(1.45, seat.angle() * 0.5, (cardIndex - 1) * CARD_SPACING, 0.035);
    }

    static Point dealerTotal(int seatIndex) {
        Seat seat = seat(seatIndex);
        return felt(1.15, seat.angle() * 0.5, 0, 0.55);
    }

    static Point playerTotal(int seatIndex) {
        Seat seat = seat(seatIndex);
        return felt(2.05, seat.angle(), 0, 0.55);
    }

    static Point chips(int seatIndex, int chipIndex) {
        Seat seat = seat(seatIndex);
        return felt(2.38, seat.angle(), -0.55, 0.045 + chipIndex * 0.02);
    }

    static Point actionToken(int seatIndex, int tokenIndex) {
        Seat seat = seat(seatIndex);
        return felt(2.58, seat.angle(), (tokenIndex - 1) * 0.45, 0.035);
    }

    static Point shoe() {
        return felt(1.6, -58.0, 0, 0.05);
    }

    /** Where the player stands to use a seat, on the floor in front of the table. */
    static Point seatFeet(int seatIndex) {
        Seat seat = seat(seatIndex);
        double radians = Math.toRadians(seat.angle());
        return new Point(3.15 * Math.sin(radians), 0.0, 3.15 * Math.cos(radians));
    }

    /** Centre of the felt, used by admin/status text. */
    static Point tableCentre() {
        return new Point(0.0, TABLE_TOP, 1.8);
    }

    /**
     * Rotates a local offset into world space for a table at {@code yawDegrees}.
     * Minecraft yaw grows towards the west, so the local {@code +Z} axis maps
     * to {@code (-sin yaw, cos yaw)} and local {@code +X} to {@code (cos yaw, sin yaw)}.
     */
    static Point rotate(Point local, double yawDegrees) {
        double radians = Math.toRadians(yawDegrees);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        return new Point(
                local.x * cos - local.z * sin,
                local.y,
                local.x * sin + local.z * cos);
    }

    /**
     * Yaw for a flat card whose top points at the seat. The card is rotated
     * around X first (top towards the table's local {@code +Z}); the returned
     * yaw then turns that axis towards the player.
     */
    static double cardYaw(double tableYaw, int seatIndex) {
        return seat(seatIndex).angle() - tableYaw;
    }
}
