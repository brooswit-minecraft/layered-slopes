package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.OptionalDouble;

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
        OptionalDouble result = SharedCornerMath.edgeMidpoint(Cell.of(12), Cell.of(4));
        assertTrue(result.isPresent());
        assertEquals(8, result.getAsDouble());
    }

    @Test
    void midpointIsTheExactUnroundedValue() {
        // MINECRAFT-626 round 3 (John): (11 + 4) / 2 = 7.5 exactly -- never rounded.
        assertEquals(7.5, SharedCornerMath.edgeMidpoint(Cell.of(11), Cell.of(4)).getAsDouble());
    }

    @Test
    void fourWayMixedHeightJunctionAveragesAllFourEligibleHeights() {
        // Average of 4,8,10,12 = 8.5 exactly -- never rounded (MINECRAFT-626 round 3).
        OptionalDouble result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.of(8), Cell.of(10), Cell.of(12));
        assertTrue(result.isPresent());
        assertEquals(8.5, result.getAsDouble());
    }

    @Test
    void junctionWithOneIneligibleNeighborDerivesFromTheRemainingEligibleCellsOnly() {
        // sw is a non-companion full block / the OTHER anchor / anything ineligible: excluded entirely.
        OptionalDouble result = SharedCornerMath.junctionHeight(Cell.of(8), Cell.of(10), Cell.INELIGIBLE, Cell.of(12));
        assertTrue(result.isPresent());
        assertEquals((8 + 10 + 12) / 3.0, result.getAsDouble());
    }

    @Test
    void isolatedLayerWithNoEligibleNeighborDoesNotBridge() {
        // Only one eligible cell touches this corner -- nothing to smooth with.
        OptionalDouble result = SharedCornerMath.junctionHeight(
                Cell.of(8), Cell.INELIGIBLE, Cell.INELIGIBLE, Cell.INELIGIBLE);
        assertFalse(result.isPresent());
    }

    @Test
    void gapOrAirNeighborDoesNotBridge() {
        // A straight edge against a NEUTRAL (not specifically air) gap is simply ineligible on
        // that side -- true whether this cell is floor- or ceiling-anchored. Real air now has its
        // own override (see emptyNeighborOverridesToZeroHeight below) -- this case models
        // anything this caller chooses not to classify as FULL/EMPTY/LAYERED instead.
        assertFalse(SharedCornerMath.edgeMidpoint(Cell.of(8), Cell.INELIGIBLE).isPresent());
        assertFalse(SharedCornerMath.junctionHeight(
                Cell.of(8), Cell.INELIGIBLE, Cell.INELIGIBLE, Cell.INELIGIBLE).isPresent());
    }

    @Test
    void steepAllLayeredHeightDifferenceStillBridgesToTheExactMean() {
        // MINECRAFT-626 round 3 (John): a real cliff is now represented structurally, by a
        // FULL/EMPTY neighbor at the corner (see fullNeighborOverridesToFullHeight/
        // emptyNeighborOverridesToZeroHeight) -- NOT by how far apart two LAYERED heights happen
        // to be. 16 (a full-height LAYERED cell) vs 1 (a single thin LAYERED cell), with no
        // FULL/EMPTY neighbor present, now bridges to the plain mean regardless of the old
        // MAX_BRIDGE_DELTA cutoff -- this was the OLD "actual cliff" case, now superseded.
        assertEquals(8.5, SharedCornerMath.edgeMidpoint(Cell.of(16), Cell.of(1)).getAsDouble());
        assertEquals(8.5, SharedCornerMath.junctionHeight(Cell.of(16), Cell.of(16), Cell.of(1), Cell.of(1)).getAsDouble());
    }

    @Test
    void mixedCornerStillBridgesRegardlessOfSpread() {
        // Confirms the all-LAYERED mean no longer has a magnitude cutoff at all (see
        // steepAllLayeredHeightDifferenceStillBridgesToTheExactMean's doc).
        OptionalDouble result = SharedCornerMath.junctionHeight(Cell.of(16), Cell.INELIGIBLE, Cell.of(9), Cell.of(10));
        assertTrue(result.isPresent());
    }

    @Test
    void diagonalOnlyPairBridges_nwSeVariant() {
        // nw and se are eligible (e.g. this cell and its diagonal neighbor); ne and sw -- the two
        // cells that would otherwise connect them edge-wise -- are both ineligible/air. Per
        // MINECRAFT-626's acceptance ("a pair that touches only diagonally when the other two
        // cells are absent" must resolve one identical vertex height), this now bridges to the
        // ordinary two-cell average, reversing the MINECRAFT-621-era carve-out.
        OptionalDouble result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.INELIGIBLE, Cell.INELIGIBLE, Cell.of(12));
        assertTrue(result.isPresent());
        assertEquals(8.0, result.getAsDouble());
    }

    @Test
    void diagonalOnlyPairBridges_neSwVariant() {
        // The mirror arrangement: ne and sw eligible, nw and se ineligible -- same diagonal-only
        // shape, rotated; must bridge identically.
        OptionalDouble result = SharedCornerMath.junctionHeight(Cell.INELIGIBLE, Cell.of(4), Cell.of(12), Cell.INELIGIBLE);
        assertTrue(result.isPresent());
        assertEquals(8.0, result.getAsDouble());
    }

    /**
     * MINECRAFT-626 round 3 (Tayne's live interim playtest of v0.5.2): a real four-column corner
     * at X/Z (802,433) looked like it still "stepped." The four top blocks there (via F3) are:
     * ordinary vanilla grass (a solid, non-empty, non-layered FULL block) at (801,76,432) and
     * (802,77,433), and our own layered grass at (802,77,432) (10 layers) and (801,77,433) (13
     * layers), both floor-anchored, both at the SAME Y. John's superseding acceptance update
     * (round 3) makes this corner's correct resolution FULL height (16), not the plain average of
     * the two layered cells (11.5, this test's original, now-corrected expectation) -- a FULL
     * neighbor overrides the whole corner, including every LAYERED participant at it. This is
     * exactly why Tayne still saw a step after confirming the two layered cells agreed with EACH
     * OTHER (round 3's earlier, now-superseded finding): they still didn't match the ADJACENT
     * FULL block's own height.
     */
    @Test
    void realWorldMixedFullBlockAndLayeredCornerOverridesToFullHeight() {
        OptionalDouble result = SharedCornerMath.junctionHeight(Cell.FULL_BLOCK, Cell.of(10), Cell.of(13), Cell.FULL_BLOCK);
        assertTrue(result.isPresent(), "a FULL neighbor must override the corner, not leave it unbridged");
        assertEquals(16.0, result.getAsDouble());
    }

    @Test
    void fullNeighborOverridesToFullHeight() {
        // One FULL neighbor is enough to override, regardless of how many LAYERED cells are also
        // present and what their own heights are.
        OptionalDouble result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.of(8), Cell.of(2), Cell.FULL_BLOCK);
        assertTrue(result.isPresent());
        assertEquals(16.0, result.getAsDouble());
    }

    @Test
    void emptyNeighborOverridesToZeroHeight() {
        // With no FULL neighbor present, an EMPTY (air) neighbor overrides to zero height instead.
        OptionalDouble result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.of(8), Cell.of(2), Cell.EMPTY_SPACE);
        assertTrue(result.isPresent());
        assertEquals(0.0, result.getAsDouble());
    }

    @Test
    void fullOverrideWinsOverASimultaneousEmptyNeighborRegardlessOfIterationOrder() {
        // John: "FULL wins when the same corner also touches empty space" -- both orderings of
        // the same two overriding neighbors must agree on FULL, not EMPTY and not "undetermined."
        OptionalDouble order1 = SharedCornerMath.junctionHeight(Cell.FULL_BLOCK, Cell.EMPTY_SPACE, Cell.of(4), Cell.of(8));
        OptionalDouble order2 = SharedCornerMath.junctionHeight(Cell.EMPTY_SPACE, Cell.FULL_BLOCK, Cell.of(8), Cell.of(4));
        assertTrue(order1.isPresent() && order2.isPresent());
        assertEquals(16.0, order1.getAsDouble());
        assertEquals(16.0, order2.getAsDouble());
    }

    @Test
    void overrideIsSymmetricAcrossEveryLayeredParticipantAtTheCorner() {
        // Every LAYERED cell touching an overridden corner must independently resolve to the SAME
        // overridden height -- simulated here the same way CornerHeights.sample's four rotated
        // calls would each see the same FULL neighbor from their own slot.
        Cell full = Cell.FULL_BLOCK, a = Cell.of(3), b = Cell.of(9), c = Cell.of(15);
        OptionalDouble fromA = SharedCornerMath.junctionHeight(a, full, b, c);
        OptionalDouble fromB = SharedCornerMath.junctionHeight(full, b, c, a);
        OptionalDouble fromC = SharedCornerMath.junctionHeight(b, c, a, full);
        assertEquals(16.0, fromA.getAsDouble());
        assertEquals(16.0, fromB.getAsDouble());
        assertEquals(16.0, fromC.getAsDouble());
    }

    /**
     * MINECRAFT-626 round 3 (John): the all-LAYERED mean itself must be the EXACT equal-weight
     * mean, not rounded to the nearest sixteenth -- four participants at 4, 8, 11, and 14 must
     * resolve to exactly 9.25, John's own explicit non-integral worked example.
     */
    @Test
    void allLayeredJunctionUsesTheExactUnroundedMean() {
        OptionalDouble result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.of(8), Cell.of(11), Cell.of(14));
        assertTrue(result.isPresent());
        assertEquals(9.25, result.getAsDouble());
    }

    @Test
    void exactMeanIsBitIdenticalRegardlessOfWhichSlotEachParticipantOccupies() {
        // Same four heights as above, rotated into every slot the way CornerHeights.sample's four
        // real call sites would -- every rotation must agree on the exact same 9.25, not merely
        // something close to it.
        OptionalDouble a = SharedCornerMath.junctionHeight(Cell.of(4), Cell.of(8), Cell.of(11), Cell.of(14));
        OptionalDouble b = SharedCornerMath.junctionHeight(Cell.of(14), Cell.of(4), Cell.of(8), Cell.of(11));
        OptionalDouble c = SharedCornerMath.junctionHeight(Cell.of(11), Cell.of(14), Cell.of(4), Cell.of(8));
        OptionalDouble d = SharedCornerMath.junctionHeight(Cell.of(8), Cell.of(11), Cell.of(14), Cell.of(4));
        assertEquals(9.25, a.getAsDouble());
        assertEquals(a.getAsDouble(), b.getAsDouble());
        assertEquals(a.getAsDouble(), c.getAsDouble());
        assertEquals(a.getAsDouble(), d.getAsDouble());
    }

    @Test
    void connectedLWithAThirdEligibleCellBridgesNormally() {
        // Same nw/se diagonal pair as above, but now ne is ALSO eligible -- a connected L of
        // three mutually touching cells. Bridges like any ordinary 3-eligible junction (average
        // of the three).
        OptionalDouble result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.of(8), Cell.INELIGIBLE, Cell.of(12));
        assertTrue(result.isPresent());
        assertEquals((4 + 8 + 12) / 3.0, result.getAsDouble());
    }

    @Test
    void connectedLViaTheOtherConnectingCellAlsoBridgesNormally() {
        // Same diagonal pair, connected instead via sw this time.
        OptionalDouble result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.INELIGIBLE, Cell.of(8), Cell.of(12));
        assertTrue(result.isPresent());
        assertEquals((4 + 8 + 12) / 3.0, result.getAsDouble());
    }

    @Test
    void allFourEligibleBridgesNormally() {
        // A fully edge+diagonal-connected four-cell vertex -- the other half of MINECRAFT-626's
        // "a grid vertex ... should resolve one identical vertex height" requirement (the
        // diagonal-only-pair variants above cover the two-cell case); with all four present this
        // is an ordinary 4-eligible junction, one shared height every one of the four reads back.
        OptionalDouble result = SharedCornerMath.junctionHeight(Cell.of(4), Cell.of(8), Cell.of(10), Cell.of(12));
        assertTrue(result.isPresent());
        assertEquals(8.5, result.getAsDouble());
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

    /**
     * MINECRAFT-626 (Wroosbit review on PR #9): a cross-Y bridge must resolve to EXACTLY one
     * world-space vertex for both participants, never a clamped approximation that lets one side
     * land 1/16 of a block off from the other. {@code junctionHeight}/{@code edgeMidpoint} now
     * enforce this directly -- a candidate only bridges if it's representable by EVERY eligible
     * cell's own window ({@link Cell#isRepresentable}) -- rather than {@code CornerHeights}
     * clamping a value that fell outside just one side's window after the fact. This end-to-end
     * case is the natural-terrain-step scenario from the original finding: a center cell at local
     * height 14, and the ACTUAL bridging neighbor one block higher with local height 2. Computed
     * independently from each side (mirroring the two separate {@code CornerHeights.sample} calls
     * each cell would make) and converted to world sixteenths via each anchor's own reference-
     * surface formula ({@code Y*16 + height} for floor, {@code Y*16 + (16 - height)} for ceiling)
     * to confirm they land on the exact same world point, not just within rounding of it.
     */
    @Test
    void crossYStepResolvesToExactlyOneWorldHeightForFloor() {
        int centerY = 5, neighborY = 6; // neighbor one block ABOVE center (dy = +1 for floor)
        int centerOwnHeight = 14, neighborOwnHeight = 2;

        // Center's own corner: its own flat height, plus the neighbor re-expressed in its frame
        // (floor: height' = height + dy*16 = 2 + 16 = 18; window' = dy*16 = 16).
        OptionalDouble centerCorner = SharedCornerMath.junctionHeight(
                Cell.of(centerOwnHeight), Cell.of(centerOwnHeight), Cell.of(neighborOwnHeight + 16, 16), Cell.of(neighborOwnHeight + 16, 16));
        assertTrue(centerCorner.isPresent());

        // Neighbor's own corner: its own flat height, plus the center re-expressed in ITS frame
        // (dy = -1 relative to the neighbor: height' = height - 16 = 14 - 16 = -2; window' = -16).
        OptionalDouble neighborCorner = SharedCornerMath.junctionHeight(
                Cell.of(neighborOwnHeight), Cell.of(neighborOwnHeight), Cell.of(centerOwnHeight - 16, -16), Cell.of(centerOwnHeight - 16, -16));
        assertTrue(neighborCorner.isPresent());

        double centerWorld = centerY * 16 + centerCorner.getAsDouble();
        double neighborWorld = neighborY * 16 + neighborCorner.getAsDouble();
        assertEquals(centerWorld, neighborWorld, "floor cross-Y bridge must meet at exactly one world height");
        assertEquals(96, centerWorld);
    }

    @Test
    void crossYStepResolvesToExactlyOneWorldHeightForCeiling() {
        // Unlike the floor case, reusing the SAME (14,2) pair does not work here: ceiling's -1
        // sign flips which pairing stays within MAX_BRIDGE_DELTA, catching a real would-be bug in
        // an earlier draft of this test (not of the production code) the hard way -- it tripped
        // the ordinary cliff-delta check, not the new window check. Re-derived from scratch so
        // that BOTH the cliff delta and the exact-boundary window land correctly: center height 2,
        // neighbor height 14 (centerOwnHeight + neighborOwnHeight == 16 is what makes center's own
        // computed corner land exactly on the window boundary 0).
        int centerY = 5, neighborY = 6; // neighbor one block ABOVE center (dy = +1)
        int centerOwnHeight = 2, neighborOwnHeight = 14;

        // Ceiling's sign is -1: height' = height - dy*16 = 14 - 16 = -2; window' = -dy*16 = -16.
        OptionalDouble centerCorner = SharedCornerMath.junctionHeight(
                Cell.of(centerOwnHeight), Cell.of(centerOwnHeight), Cell.of(neighborOwnHeight - 16, -16), Cell.of(neighborOwnHeight - 16, -16));
        assertTrue(centerCorner.isPresent());

        // From the neighbor's side, dy = -1 relative to it, still ceiling sign -1:
        // height' = height - (-1)*16 = 2 + 16 = 18; window' = -(-1)*16 = 16.
        OptionalDouble neighborCorner = SharedCornerMath.junctionHeight(
                Cell.of(neighborOwnHeight), Cell.of(neighborOwnHeight), Cell.of(centerOwnHeight + 16, 16), Cell.of(centerOwnHeight + 16, 16));
        assertTrue(neighborCorner.isPresent());

        double centerWorld = centerY * 16 + (16 - centerCorner.getAsDouble());
        double neighborWorld = neighborY * 16 + (16 - neighborCorner.getAsDouble());
        assertEquals(centerWorld, neighborWorld, "ceiling cross-Y bridge must meet at exactly one world height");
        assertEquals(96, centerWorld);
    }

    @Test
    void crossYCandidateOutsideOneParticipantsWindowStaysUnbridged() {
        // MINECRAFT-626 (Wroosbit review): the bug this replaces -- a candidate that the OLD
        // clamp would have silently substituted a different value for one side -- must now
        // resolve to unbridged instead, even when the cliff-delta check alone would have allowed
        // it through. Center height 16 (its own ceiling already) and a shifted neighbor height of
        // 18 differ by only 2 (well under MAX_BRIDGE_DELTA), so the OLD check alone would not have
        // caught this: candidate = (16+16+18+18)/4 = 17, which is within MAX_BRIDGE_DELTA of every
        // cell but falls OUTSIDE the center's own [0,16] window (17 > 16) -- exactly the case a
        // clamp would have silently rounded down to 16 for the center while the neighbor kept 18.
        OptionalDouble result = SharedCornerMath.junctionHeight(Cell.of(16), Cell.of(16), Cell.of(18, 16), Cell.of(18, 16));
        assertFalse(result.isPresent());
    }
}
