package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.OptionalInt;

import org.junit.jupiter.api.Test;

import io.github.brooswitminecraft.layeredslopes.slanted.SharedCornerMath.Cell;

/**
 * Moved into the root {@code layeredslopes} module for MINECRAFT-625 (the
 * MINECRAFT-621-prototype origin of {@link SharedCornerMath} is now this exact class, reused by
 * both the root module and the {@code slanted-layered-slopes-prototype} companion that depends on
 * it) -- unchanged otherwise.
 *
 * <p>{@link SharedCornerMath} is deliberately anchor-agnostic: a {@link Cell}'s height is just a
 * number, with no notion of whether it came from a floor-anchored cell's top or a
 * ceiling-anchored cell's underside (see {@link CornerHeights}, which is what actually enforces
 * "only bridge with a neighbor sharing this cell's own anchor"). So every scenario below -- the
 * midpoint, shared-edge agreement, mixed corners, gaps, and steep-boundary cases MINECRAFT-625
 * also asks to be covered for the new ceiling/underside case -- already covers BOTH anchors at
 * once: the exact same {@link Cell}/height values this test feeds in are what {@link
 * CornerHeights} would supply for a ceiling-anchored junction too. {@link
 * SlantedLayeredGeometryTest} separately covers the one place the two anchors actually diverge:
 * which way the resulting triangle's geometric normal faces.
 */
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
        // sw is a non-companion full block / the OTHER anchor / anything ineligible: excluded entirely.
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
        // A straight edge against air/a gap is simply ineligible on that side -- true whether this
        // cell is floor- or ceiling-anchored.
        assertFalse(SharedCornerMath.edgeMidpoint(Cell.of(8), Cell.INELIGIBLE).isPresent());
        assertFalse(SharedCornerMath.junctionHeight(
                Cell.of(8), Cell.INELIGIBLE, Cell.INELIGIBLE, Cell.INELIGIBLE).isPresent());
    }

    @Test
    void fullBlockBoundaryOrActualCliffDoesNotBridge() {
        // 16 (a full-height neighbor) vs 1 (a single thin layer): a real cliff, not a slope -- for a
        // ceiling cell this is a steep boundary in hang-depth, same arithmetic either way.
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
    void diagonalOnlyPairBridges_nwSeVariant() {
        // nw and se are eligible (e.g. this cell and its diagonal neighbor); ne and sw -- the two
        // cells that would otherwise connect them edge-wise -- are both ineligible/air. Per
        // MINECRAFT-626's acceptance ("a pair that touches only diagonally when the other two
        // cells are absent" must resolve one identical vertex height), this now bridges to the
        // ordinary two-cell average, reversing the MINECRAFT-621-era carve-out.
        OptionalInt result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.INELIGIBLE, Cell.INELIGIBLE, Cell.of(12));
        assertTrue(result.isPresent());
        assertEquals(Math.round((4 + 12) / 2.0f), result.getAsInt());
    }

    @Test
    void diagonalOnlyPairBridges_neSwVariant() {
        // The mirror arrangement: ne and sw eligible, nw and se ineligible -- same diagonal-only
        // shape, rotated; must bridge identically.
        OptionalInt result = SharedCornerMath.junctionHeight(Cell.INELIGIBLE, Cell.of(4), Cell.of(12), Cell.INELIGIBLE);
        assertTrue(result.isPresent());
        assertEquals(Math.round((4 + 12) / 2.0f), result.getAsInt());
    }

    @Test
    void connectedLWithAThirdEligibleCellBridgesNormally() {
        // Same nw/se diagonal pair as above, but now ne is ALSO eligible -- a connected L of
        // three mutually touching cells. Bridges like any ordinary 3-eligible junction (average
        // of the three).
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
    void allFourEligibleBridgesNormally() {
        // A fully edge+diagonal-connected four-cell vertex -- the other half of MINECRAFT-626's
        // "a grid vertex ... should resolve one identical vertex height" requirement (the
        // diagonal-only-pair variants above cover the two-cell case); with all four present this
        // is an ordinary 4-eligible junction, one shared height every one of the four reads back.
        OptionalInt result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.of(8), Cell.of(10), Cell.of(12));
        assertTrue(result.isPresent());
        assertEquals(Math.round((4 + 8 + 10 + 12) / 4.0f), result.getAsInt());
    }

    @Test
    void cellAcceptsOneBlockOfCrossYShift() {
        // MINECRAFT-626: CornerHeights feeds Cell a neighbor's height shifted by a whole block
        // (+/-16) when the actual bridging neighbor sits one world Y away (a natural terrain
        // step) -- the validated range widened accordingly must accept this, not just a same-Y
        // [0,16] value.
        assertTrue(Cell.of(17).eligible());
        assertTrue(Cell.of(-8).eligible());
        assertTrue(Cell.of(32).eligible());
    }

    @Test
    void cellRejectsOutOfRangeEligibleHeights() {
        try {
            Cell.of(41);
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            Cell.of(-25);
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    void clampToLocalCellLeavesInRangeHeightsUnchanged() {
        // [MIN_LAYERS, MAX_LAYERS] = [1,16] is the SAME domain every real (non-shifted) height
        // already lives in throughout this codebase (LAYERS is never 0 -- see Cell's own
        // pre-existing [MIN_LAYERS,MAX_LAYERS] validation) -- 0 is not an in-range value here.
        assertEquals(1, SharedCornerMath.clampToLocalCell(1));
        assertEquals(8, SharedCornerMath.clampToLocalCell(8));
        assertEquals(16, SharedCornerMath.clampToLocalCell(16));
    }

    @Test
    void clampToLocalCellCapsAboveMaxToTheCeiling() {
        // MINECRAFT-626: a junction resolved from a neighbor one block ABOVE this cell can land
        // above this cell's own ceiling (e.g. this cell's own height 14 averaged with a shifted
        // neighbor height of 18 -- 2 sixteenths above this cell's own top -- is 16, right at the
        // boundary; anything higher than that must still cap at 16, never poke through).
        assertEquals(16, SharedCornerMath.clampToLocalCell(18));
        assertEquals(16, SharedCornerMath.clampToLocalCell(32));
    }

    @Test
    void clampToLocalCellCapsBelowMinToTheFloor() {
        // Caps at MIN_LAYERS (1), not a literal geometric 0 -- consistent with every real LAYERS
        // value already being >= 1 throughout this codebase (a layered block can never represent
        // "0 layers"), so a bridged corner never renders a fully-degenerate zero-height sliver
        // either; this is at most a 1/16-block approximation right at the extreme boundary case.
        assertEquals(1, SharedCornerMath.clampToLocalCell(-2));
        assertEquals(1, SharedCornerMath.clampToLocalCell(-16));
        assertEquals(1, SharedCornerMath.clampToLocalCell(0));
    }

    @Test
    void crossYStepTouchesNearTheSharedBoundary() {
        // The natural-terrain-step case end to end: a center cell at local height 14, and the
        // ACTUAL bridging neighbor one block higher with local height 2 (fed into this junction
        // already shifted into the center's frame: 2 + 1*16 = 18, mirroring what
        // CornerHeights.resolve(..., dy) computes). The shared junction height averages to 16 --
        // exactly the center's own ceiling, which clampToLocalCell leaves unchanged. From the
        // neighbor's own side, this same vertex resolves to (14 - 16 + 2) / 2 = 0, clamped to this
        // codebase's floor convention of 1 (see clampToLocalCellCapsBelowMinToTheFloor) -- so both
        // cells independently land within 1/16 of the single world point where a center cell's
        // ceiling meets a one-block-higher neighbor's floor, confirming they actually meet (not a
        // perfect zero-error touch, but the closest approximation either cell's own [1,16]-bounded
        // geometry can represent).
        OptionalInt centerSide = SharedCornerMath.junctionHeight(Cell.of(14), Cell.of(14), Cell.of(18), Cell.of(18));
        assertTrue(centerSide.isPresent());
        assertEquals(16, SharedCornerMath.clampToLocalCell(centerSide.getAsInt()));

        OptionalInt neighborSide = SharedCornerMath.junctionHeight(Cell.of(2), Cell.of(2), Cell.of(-2), Cell.of(-2));
        assertTrue(neighborSide.isPresent());
        assertEquals(1, SharedCornerMath.clampToLocalCell(neighborSide.getAsInt()));
    }
}
