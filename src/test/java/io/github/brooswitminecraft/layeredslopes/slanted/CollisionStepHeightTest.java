package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * MINECRAFT-626 round 11 (John, v0.5.6 Zippy "W-only" data): with Slanted ON, climbing a slope
 * near a crest (X~104) took ~3x more SERVER TICKS than flat movement, with "small/repeated
 * advances" right at the crest -- a SYMPTOM consistent with (among other possible causes) a
 * collision box-step exceeding vanilla's auto-step height (0.6 blocks / 9.6 sixteenths): an
 * entity can only climb that much per tick, so a staircase of boxes with any single riser taller
 * than that would force multiple ticks per riser instead of one smooth climb.
 *
 * <p>This test checks that specific hypothesis against the REAL production grid-box
 * decomposition {@link SlantedRampShapes#build} uses (not a reimplementation): it computes,
 * using the exact same {@link SlantedLayeredGeometry#heightAt} function and the exact same
 * grid-resolution choice ({@link SlantedRampShapes#spread}/{@link SlantedRampShapes#LOW_GRID}/
 * {@link SlantedRampShapes#HIGH_GRID}/{@link SlantedRampShapes#LOW_SPREAD_THRESHOLD}) {@code
 * buildUncached} itself uses, the height at every grid box's own center, across a broad sweep of
 * corner/own-height combinations spanning the full {@code [0,16]} range (including the FULL/
 * EMPTY override extremes) -- both WITHIN a single cell's grid, and ACROSS the shared boundary
 * between two adjacent cells of the SAME material at the SAME Y level (the shared edge pinned to
 * the identical value for both cells, matching {@code CornerHeights}' real bridging guarantee) --
 * and asserts the worst adjacent-box height delta found anywhere stays under the vanilla
 * auto-step threshold.
 *
 * <p><b>What this bounds, and what it does NOT (John's correction, round 12 -- read before citing
 * this result anywhere):</b> the worst step found, across this whole sweep, is nowhere close to
 * the 9.6-sixteenth threshold -- so collision-step height stays bounded for every SAME-LEVEL,
 * shared-edge, single-material configuration this sweep covers. It does NOT exercise a material
 * JOIN between two different registered blocks (e.g. sandstone meeting stone -- this test only
 * ever varies CORNER HEIGHT, never the block identity on either side of a boundary), and it does
 * NOT exercise staggered-Y supports (one cell's collision column sitting a block above or below
 * its neighbor's, the cross-Y bridging case {@link io.github.brooswitminecraft.layeredslopes.slanted.CornerHeights}
 * handles separately). This result does NOT rule out the specific Zippy crest John reported,
 * which may involve either of those untested characteristics -- it bounds collision-step height
 * for the cases actually covered here, nothing more.
 */
class CollisionStepHeightTest {

    private static final double AUTO_STEP_SIXTEENTHS = 0.6 * 16.0;
    private static final double[] CORNER_VALUES = {0, 1, 4, 6, 8, 10, 12, 15, 16};
    private static final double[] Z_ROWS = {0.05, 0.3, 0.5, 0.7, 0.95};

    private static double[] gridHeights(CornerHeights.ResolvedCorners corners, double ownHeight, double zFraction) {
        double spread = SlantedRampShapes.spread(corners, ownHeight);
        if (spread == 0.0) {
            return new double[] {ownHeight, ownHeight};
        }
        int grid = spread <= SlantedRampShapes.LOW_SPREAD_THRESHOLD ? SlantedRampShapes.LOW_GRID : SlantedRampShapes.HIGH_GRID;
        double cellSize = 16.0 / grid;
        double[] heights = new double[grid];
        for (int i = 0; i < grid; i++) {
            double centerXFraction = (i * cellSize + cellSize / 2) / 16.0;
            heights[i] = SlantedLayeredGeometry.heightAt(centerXFraction, zFraction,
                    corners.nw(), corners.ne(), corners.sw(), corners.se(), ownHeight);
        }
        return heights;
    }

    private static double maxAdjacentStep(double[] heights) {
        double worst = 0.0;
        for (int i = 0; i + 1 < heights.length; i++) {
            worst = Math.max(worst, Math.abs(heights[i + 1] - heights[i]));
        }
        return worst;
    }

    /**
     * Every within-cell adjacent grid-box step, across a broad sweep of corner/own-height
     * combinations (including the FULL/EMPTY override extremes 0 and 16).
     */
    @Test
    void withinCellAdjacentBoxStepsStayUnderTheAutoStepThreshold() {
        double worst = 0.0;
        for (double nw : CORNER_VALUES) {
            for (double ne : CORNER_VALUES) {
                for (double sw : CORNER_VALUES) {
                    for (double se : CORNER_VALUES) {
                        for (double own : CORNER_VALUES) {
                            CornerHeights.ResolvedCorners corners = new CornerHeights.ResolvedCorners(nw, ne, sw, se);
                            for (double zFraction : Z_ROWS) {
                                worst = Math.max(worst, maxAdjacentStep(gridHeights(corners, own, zFraction)));
                            }
                        }
                    }
                }
            }
        }
        assertTrue(worst < AUTO_STEP_SIXTEENTHS,
                "worst within-cell adjacent-box step across this sweep was " + worst
                        + " sixteenths (" + (worst / 16.0) + " blocks), budget is "
                        + AUTO_STEP_SIXTEENTHS + " sixteenths (0.6 blocks) -- a step this large"
                        + " would force multi-tick auto-stepping, matching the crest-stutter symptom");
    }

    /**
     * One "walking from one block into the next" case -- SAME level, SAME material on both
     * sides, with the shared edge pinned to the SAME value for both cells (matching {@code
     * CornerHeights}' real bridging guarantee -- confirmed separately by {@code
     * SlantedLayeredGeometryTest#sharedEdgeAgreesBetweenTwoCellsWithDifferentOwnHeightsForFloor}/
     * {@code ...ForCeiling}), checking the step right at that boundary: cell A's last grid box
     * center against cell B's first grid box center, exactly one real-world step apart. This
     * does NOT cover a material join (different registered blocks on either side) or a
     * staggered-Y boundary (the neighbor's collision column a block above/below this cell's own)
     * -- see this class's own doc for why neither is ruled out by this test.
     */
    @Test
    void crossCellBoundaryAdjacentBoxStepsStayUnderTheAutoStepThreshold() {
        double[] smallerSweep = {0, 8, 16};
        double worst = 0.0;
        for (double aNw : smallerSweep) {
            for (double aSw : smallerSweep) {
                for (double aOwn : smallerSweep) {
                    for (double sharedNe : smallerSweep) {
                        for (double sharedSe : smallerSweep) {
                            for (double bNe : smallerSweep) {
                                for (double bSe : smallerSweep) {
                                    for (double bOwn : smallerSweep) {
                                        CornerHeights.ResolvedCorners cellA =
                                                new CornerHeights.ResolvedCorners(aNw, sharedNe, aSw, sharedSe);
                                        CornerHeights.ResolvedCorners cellB =
                                                new CornerHeights.ResolvedCorners(sharedNe, bNe, sharedSe, bSe);
                                        for (double zFraction : new double[] {0.1, 0.5, 0.9}) {
                                            double[] aHeights = gridHeights(cellA, aOwn, zFraction);
                                            double[] bHeights = gridHeights(cellB, bOwn, zFraction);
                                            double step = Math.abs(bHeights[0] - aHeights[aHeights.length - 1]);
                                            worst = Math.max(worst, step);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        assertTrue(worst < AUTO_STEP_SIXTEENTHS,
                "worst cross-cell-boundary adjacent-box step across this sweep was " + worst
                        + " sixteenths (" + (worst / 16.0) + " blocks), budget is "
                        + AUTO_STEP_SIXTEENTHS + " sixteenths (0.6 blocks)");
    }
}
