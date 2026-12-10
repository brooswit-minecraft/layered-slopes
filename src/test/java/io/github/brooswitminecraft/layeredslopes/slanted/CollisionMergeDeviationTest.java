package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import io.github.brooswitminecraft.layeredslopes.Anchor;

/**
 * MINECRAFT-626 round 15: {@link SlantedRampShapes#MAX_MERGED_RISER_SIXTEENTHS}'s own doc
 * explains the real tradeoff its value was chosen against -- fewer/taller merged risers fix
 * vanilla's real step-up stutter ({@link SandstoneRampMovementTest}), but widen how far a merged
 * box's own committed height can sit from the true fan surface elsewhere in its footprint, the
 * exact concern round 3 rejected {@link SlantedRampShapes#LOW_GRID} over. This is the permanent
 * enforcement of the OTHER side of that tradeoff: across a broad sweep of corner configurations,
 * the real {@link SlantedRampShapes#build} output's worst-case deviation from the true surface
 * must stay comfortably under round 3's own already-rejected {@code LOW_GRID} bound (~2.44
 * sixteenths).
 *
 * <p>The real collision TOP at any given point is the MAX across every box actually covering it
 * -- {@code VoxelShape#optimize()} can restructure a union into overlapping-footprint stacked
 * slabs (round 7's own note on this), so checking any single box's own height in isolation can
 * silently undercount the real deviation; {@link #collisionTopAt} computes it the same way a
 * real collision query effectively would.
 */
class CollisionMergeDeviationTest {

    /**
     * Round 3's own already-rejected {@code LOW_GRID} worst-case deviation -- the bound this
     * round's merge must stay comfortably under, not approach. Shared with {@link
     * SlantedRampShapes#FIDELITY_GUARD_SIXTEENTHS} (round 17's per-cell fallback escalates
     * against this exact same number) so the two can never silently drift apart.
     */
    private static final double REJECTED_LOW_GRID_DEVIATION_SIXTEENTHS = SlantedRampShapes.FIDELITY_GUARD_SIXTEENTHS;

    private static double collisionTopAt(List<AABB> boxes, double xf, double zf) {
        double top = 0;
        for (AABB box : boxes) {
            if (xf >= box.minX && xf <= box.maxX && zf >= box.minZ && zf <= box.maxZ) {
                top = Math.max(top, box.maxY);
            }
        }
        return top;
    }

    @Test
    void mergedCollisionStaysWellUnderTheRejectedLowGridDeviationBound() {
        double[] vals = {0, 4, 8, 12, 16};
        double worst = 0;
        double[] worstCfg = null;
        for (double nw : vals) {
            for (double ne : vals) {
                for (double sw : vals) {
                    for (double se : vals) {
                        for (double own : vals) {
                            CornerHeights.ResolvedCorners corners = new CornerHeights.ResolvedCorners(nw, ne, sw, se);
                            VoxelShape shape = SlantedRampShapes.build(Anchor.FLOOR, corners, own);
                            List<AABB> boxes = shape.toAabbs();
                            for (double xf = 0.05; xf < 1.0; xf += 0.1) {
                                for (double zf = 0.05; zf < 1.0; zf += 0.1) {
                                    double collisionTop = collisionTopAt(boxes, xf, zf);
                                    double trueHeightBlocks = SlantedLayeredGeometry.heightAt(xf, zf, nw, ne, sw, se, own) / 16.0;
                                    double devSixteenths = Math.abs(collisionTop - trueHeightBlocks) * 16.0;
                                    if (devSixteenths > worst) {
                                        worst = devSixteenths;
                                        worstCfg = new double[] {nw, ne, sw, se, own, xf, zf};
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        assertTrue(worst < REJECTED_LOW_GRID_DEVIATION_SIXTEENTHS,
                "worst merged-collision deviation from the true fan surface across this sweep was "
                        + worst + " sixteenths at cfg=" + java.util.Arrays.toString(worstCfg)
                        + ", budget is " + REJECTED_LOW_GRID_DEVIATION_SIXTEENTHS
                        + " sixteenths (round 3's own already-rejected LOW_GRID bound) -- "
                        + "MAX_MERGED_RISER_SIXTEENTHS may need to come back down");
    }
}
