package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.OptionalInt;

import org.junit.jupiter.api.Test;

import io.github.brooswitminecraft.layeredslopes.slanted.SharedCornerMath.Cell;

class SharedCornerMathTest {

    @Test
    void straightTwoHeightJoinUsesTheMidpoint() {
        OptionalInt result = SharedCornerMath.edgeMidpoint(Cell.of(12), Cell.of(4));
        assertTrue(result.isPresent());
        assertEquals(8, result.getAsInt());
    }

    @Test
    void midpointRoundsToTheNearestSixteenth() {
        // (11 + 4) / 2 = 7.5 -> rounds to 8.
        assertEquals(8, SharedCornerMath.edgeMidpoint(Cell.of(11), Cell.of(4)).getAsInt());
    }

    @Test
    void fourWayMixedHeightJunctionAveragesAllFourEligibleHeights() {
        // All four within MAX_BRIDGE_DELTA of each other: average of 4,8,10,12 = 8.5 -> 9 (or 8, both
        // acceptable roundings) -- assert the exact deterministic value this implementation produces.
        OptionalInt result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.of(8), Cell.of(10), Cell.of(12));
        assertTrue(result.isPresent());
        assertEquals(Math.round((4 + 8 + 10 + 12) / 4.0f), result.getAsInt());
    }

    @Test
    void junctionWithOneIneligibleNeighborDerivesFromTheRemainingEligibleCellsOnly() {
        // sw is a non-companion full block / ceiling layer / anything ineligible: excluded entirely.
        OptionalInt result = SharedCornerMath.junctionHeight(Cell.of(8), Cell.of(10), Cell.INELIGIBLE, Cell.of(12));
        assertTrue(result.isPresent());
        assertEquals(Math.round((8 + 10 + 12) / 3.0f), result.getAsInt());
    }

    @Test
    void isolatedLayerWithNoEligibleNeighborDoesNotBridge() {
        // Only one eligible cell touches this corner -- nothing to smooth with.
        OptionalInt result = SharedCornerMath.junctionHeight(
                Cell.of(8), Cell.INELIGIBLE, Cell.INELIGIBLE, Cell.INELIGIBLE);
        assertFalse(result.isPresent());
    }

    @Test
    void gapOrAirNeighborDoesNotBridge() {
        // A straight edge against air/a gap is simply ineligible on that side.
        assertFalse(SharedCornerMath.edgeMidpoint(Cell.of(8), Cell.INELIGIBLE).isPresent());
        assertFalse(SharedCornerMath.junctionHeight(
                Cell.of(8), Cell.INELIGIBLE, Cell.INELIGIBLE, Cell.INELIGIBLE).isPresent());
    }

    @Test
    void fullBlockBoundaryOrActualCliffDoesNotBridge() {
        // 16 (a full-height neighbor) vs 1 (a single thin layer): a real cliff, not a slope.
        assertFalse(SharedCornerMath.edgeMidpoint(Cell.of(16), Cell.of(1)).isPresent());
        assertFalse(SharedCornerMath.junctionHeight(Cell.of(16), Cell.of(16), Cell.of(1), Cell.of(1)).isPresent());
    }

    @Test
    void mixedCornerStaysWithinDeltaStillBridges() {
        // Confirms the delta check is about the eligible subset's own spread, not every input.
        OptionalInt result = SharedCornerMath.junctionHeight(Cell.of(16), Cell.INELIGIBLE, Cell.of(9), Cell.of(10));
        assertTrue(result.isPresent());
    }

    @Test
    void diagonalOnlyPairDoesNotBridge_nwSeVariant() {
        // nw and se are eligible (e.g. this cell and its diagonal neighbor); ne and sw -- the two
        // cells that would actually connect them edge-wise -- are both ineligible/air. Averaging
        // these across what is really a gap would be a phantom slope (MINECRAFT-621 review:
        // "diagonal-only 4/12 layers currently average to 8 across air").
        assertFalse(SharedCornerMath.junctionHeight(Cell.of(4), Cell.INELIGIBLE, Cell.INELIGIBLE, Cell.of(12)).isPresent());
    }

    @Test
    void diagonalOnlyPairDoesNotBridge_neSwVariant() {
        // The mirror arrangement: ne and sw eligible, nw and se ineligible -- same diagonal-only
        // shape, rotated.
        assertFalse(SharedCornerMath.junctionHeight(Cell.INELIGIBLE, Cell.of(4), Cell.of(12), Cell.INELIGIBLE).isPresent());
    }

    @Test
    void connectedLWithAThirdEligibleCellBridgesNormally() {
        // Same nw/se diagonal pair as above, but now ne (one of the two cells that would
        // connect them edge-wise) is ALSO eligible -- a real connected L of three mutually
        // touching cells, not a diagonal-only gap. This must bridge like any ordinary
        // 3-eligible junction (average of the three), not stay flat.
        OptionalInt result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.of(8), Cell.INELIGIBLE, Cell.of(12));
        assertTrue(result.isPresent());
        assertEquals(Math.round((4 + 8 + 12) / 3.0f), result.getAsInt());
    }

    @Test
    void connectedLViaTheOtherConnectingCellAlsoBridgesNormally() {
        // Same diagonal pair, connected instead via sw this time.
        OptionalInt result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.INELIGIBLE, Cell.of(8), Cell.of(12));
        assertTrue(result.isPresent());
        assertEquals(Math.round((4 + 8 + 12) / 3.0f), result.getAsInt());
    }

    @Test
    void allFourEligibleIsNeverTreatedAsDiagonalOnly() {
        // With all four present there is no "only a diagonal pair" shape to misfire on.
        OptionalInt result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.of(8), Cell.of(10), Cell.of(12));
        assertTrue(result.isPresent());
    }

    @Test
    void cellRejectsOutOfRangeEligibleHeights() {
        try {
            Cell.of(17);
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
