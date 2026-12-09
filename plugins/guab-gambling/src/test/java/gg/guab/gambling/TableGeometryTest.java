package gg.guab.gambling;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TableGeometryTest {

    @Test
    void seatsFanOutAndWrap() {
        assertEquals(0.0, TableGeometry.seat(0).angle());
        assertEquals(-40.0, TableGeometry.seat(1).angle());
        assertEquals(40.0, TableGeometry.seat(2).angle());
        assertEquals(0, TableGeometry.seat(3).index());
        assertEquals(-40.0, TableGeometry.seat(-2).angle());
    }

    @Test
    void dealerCardsSitCloserToTheDealerThanPlayerCards() {
        for (int seat = 0; seat < TableGeometry.SEATS; seat++) {
            double dealerRadius = Math.hypot(
                    TableGeometry.dealerCard(seat, 0).x(),
                    TableGeometry.dealerCard(seat, 0).z());
            double playerRadius = Math.hypot(
                    TableGeometry.playerCard(seat, 0).x(),
                    TableGeometry.playerCard(seat, 0).z());
            assertTrue(dealerRadius < playerRadius,
                    "dealer row should be nearer the middle of the table");
        }
    }

    @Test
    void cardsOnTheFeltSitJustAboveTheTableTop() {
        TableGeometry.Point card = TableGeometry.playerCard(0, 0);
        assertEquals(TableGeometry.TABLE_TOP + 0.035, card.y(), 1.0e-9);
        assertTrue(card.z() > 1.0, "the centre seat is in front of the dealer");
    }

    @Test
    void cardFanKeepsNeighbouringCardsApart() {
        TableGeometry.Point first = TableGeometry.playerCard(0, 0);
        TableGeometry.Point second = TableGeometry.playerCard(0, 1);
        double gap = Math.hypot(first.x() - second.x(), first.z() - second.z());
        assertEquals(TableGeometry.CARD_SPACING, gap, 1.0e-9);
        assertNotEquals(first.x(), second.x());
    }

    @Test
    void chipStackSitsBesideTheBettingCircleAndRises() {
        TableGeometry.Point bottom = TableGeometry.chips(0, 0);
        TableGeometry.Point top = TableGeometry.chips(0, 3);
        assertTrue(top.y() > bottom.y());
        assertTrue(Math.hypot(bottom.x(), bottom.z()) > 2.0);
    }

    @Test
    void actionTokensAreSpreadAcrossTheFelt() {
        double left = TableGeometry.actionToken(0, 0).x();
        double middle = TableGeometry.actionToken(0, 1).x();
        double right = TableGeometry.actionToken(0, 2).x();
        assertTrue(left < middle);
        assertTrue(middle < right);
    }

    @Test
    void seatFeetAreOnTheFloorOutsideTheTable() {
        TableGeometry.Point seat = TableGeometry.seatFeet(0);
        assertEquals(0.0, seat.y(), 1.0e-9);
        assertTrue(Math.hypot(seat.x(), seat.z()) > 2.8);
    }

    @Test
    void theShoeSitsOnTheFeltNotTheDealerHole() {
        TableGeometry.Point shoe = TableGeometry.shoe();
        double radius = Math.hypot(shoe.x(), shoe.z());
        assertTrue(radius > 1.15, "shoe must clear the dealer-side trim");
        assertTrue(radius < 2.8, "shoe must stay on the tabletop");
        assertEquals(TableGeometry.TABLE_TOP + 0.05, shoe.y(), 1.0e-9);
    }

    @Test
    void rotatingByZeroYawKeepsLocalOffsets() {
        TableGeometry.Point rotated = TableGeometry.rotate(new TableGeometry.Point(1, 2, 3), 0);
        assertEquals(1.0, rotated.x(), 1.0e-9);
        assertEquals(2.0, rotated.y(), 1.0e-9);
        assertEquals(3.0, rotated.z(), 1.0e-9);
    }

    @Test
    void rotatingAQuarterTurnMapsForwardToWest() {
        // Minecraft yaw 90 faces west (-X), which is the table's local +Z.
        TableGeometry.Point rotated = TableGeometry.rotate(new TableGeometry.Point(0, 0, 1), 90);
        assertEquals(-1.0, rotated.x(), 1.0e-9);
        assertEquals(0.0, rotated.z(), 1.0e-9);
    }

    @Test
    void cardYawTurnsTheCardTowardsItsSeat() {
        assertEquals(0.0, TableGeometry.cardYaw(0, 0));
        assertEquals(40.0, TableGeometry.cardYaw(0, 2));
        assertEquals(-50.0, TableGeometry.cardYaw(90, 2), 1.0e-9);
    }
}
