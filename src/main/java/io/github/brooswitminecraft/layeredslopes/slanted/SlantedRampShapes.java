package io.github.brooswitminecraft.layeredslopes.slanted;

import java.util.concurrent.ExecutionException;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import io.github.brooswitminecraft.layeredslopes.Anchor;

/**
 * Builds the bounded voxel-shape approximation {@code LayeredBlock#getShape}/{@code
 * getCollisionShape} use once MINECRAFT-625's slanted reshaping is enabled -- ported from the
 * MINECRAFT-621 prototype's {@code SlantedLayeredBlock#rampShape}, generalized to cover BOTH
 * anchors (the prototype's first slice was floor-anchored only).
 *
 * <p>MINECRAFT-626 round 3 (Wroosbit review on PR #10): John's acceptance requires render and
 * collision to track the SAME surface -- the old single-box-per-quadrant approximation (one box
 * per quadrant, reaching only that quadrant's own outer corner) tracked the four resolved
 * corners but not the round-3 eight-triangle cap FAN's center vertex or edge midpoints, so it
 * silently diverged from what the render model now draws. This decomposes the footprint into a
 * {@value #GRID} x {@value #GRID} grid of boxes instead, each sampling {@link
 * SlantedLayeredGeometry#heightAt} -- the SAME pure function the render fan's own vertex geometry
 * describes (see that method's own doc for why a flat-shaded triangle's GPU-interpolated
 * interior and this barycentric evaluation are the same surface, not two independently-derived
 * approximations) -- at each box's own footprint CENTER. A box cannot tilt to exactly match a
 * triangle, so this is still an approximation, closer than the old one in exchange for more boxes
 * (matching the general pattern vanilla's own sloped-looking collision shapes, like stairs, use:
 * a small number of axis-aligned boxes approximating a non-axis-aligned visual, not an exact
 * mesh).
 *
 * <p>MINECRAFT-626 round 3 (John's follow-up correction): sampling only at each box's own center
 * proves nothing about how far that box can drift from the true surface ELSEWHERE within its own
 * footprint. {@code SlantedLayeredGeometryTest#maxDeviationOfTheGridBoxApproximationFromTheTrueFanSurface}
 * densely samples many points inside each box and measures the actual worst-case gap for several
 * corner configurations, including a deliberately steep/uneven one (round 3 also removed the old
 * {@code MAX_BRIDGE_DELTA} cliff cutoff for the all-LAYERED mean, so corners this far apart are a
 * real reachable case, not just a hypothetical). At {@code GRID=4} the measured worst case was
 * ~2.44 sixteenths (~0.15 of a block) -- large enough to plausibly feel like a step. {@value
 * #GRID} was chosen after actually measuring several grid sizes: {@code GRID=16} brings the same
 * worst case down to ~0.6 sixteenths (~4% of a block, well under one LAYERS unit -- this mod's own
 * smallest meaningful height granularity everywhere else), small enough that a vehicle wheel or a
 * walking player should not feel it as a snag, at the cost of more boxes per shape query (this
 * feature stays an explicit opt-in preview; {@code dynamicShape()} already accepts a real per-query
 * cost over vanilla's cached default, documented on {@code LayeredBlock}'s own constructor).
 * {@code SlantedLayeredGeometryTest#sharedEdgeAgreesBetweenTwoCellsWithDifferentOwnHeightsForFloor}/
 * {@code ...ForCeiling} separately confirm that two adjacent cells' fan surfaces agree exactly
 * along their shared edge (not just that each cell's own box approximation matches its own fan),
 * for both anchors.
 *
 * <p>For a floor-anchored cell each box runs from the floor (y=0) up to its sampled height. For a
 * ceiling-anchored cell it is the mirror image: each box runs from its sampled height down to the
 * ceiling (y=16), i.e. from {@code 16-height} up to 16 -- matching {@code LayerMath.minY(true,
 * layers) == 16-layers}, so a fully-filled ceiling corner (height 16) and a fully-filled floor
 * corner (height 16) both resolve to the same full-height box, exactly like the stock flat shapes
 * already agree at layers=16.
 */
public final class SlantedRampShapes {
    private SlantedRampShapes() {}

    /** Boxes per axis (so {@value #GRID} * {@value #GRID} boxes total) the footprint is decomposed into. */
    public static final int GRID = 16;

    /**
     * MINECRAFT-626 round 4 (John, post-release v0.5.3 Zippy preview): this {@code GRID x GRID}
     * box union plus {@link VoxelShape#optimize()} is real, measurable per-call CPU cost (John's
     * own JVM samples pinned it to this class's {@code Shapes.joinUnoptimized} loop and {@code
     * optimize()} specifically), and {@link LayeredBlock#getShape}/{@code getCollisionShape} are
     * called far more often than just real player collision checks -- light occlusion and chunk
     * smoothing during world generation query a layered block's shape too, for every such block
     * near spawn, well before any player ever joins. {@link #build} is a pure function of {@code
     * (anchor, corners, ownHeight)} -- the exact three inputs this cache key captures, each
     * already an exactly-computed, order-independent value (round 3's exact-mean change made
     * {@code ResolvedCorners} a plain {@code double} record with ordinary bit-identical equality,
     * not a derived/rounded approximation that could silently miss on what should be "the same"
     * configuration) -- so memoizing the built {@link VoxelShape} per distinct configuration turns
     * most real calls into a cache hit instead of a fresh 256-box rebuild: natural terrain
     * generates long stretches of cells sharing the same or a small number of recurring resolved
     * corner profiles (flat ground, a shared slope angle), not a unique profile per block.
     * Bounded (not unbounded) to cap worst-case memory if a world somehow generates an unusually
     * wide spread of distinct configurations.
     */
    private static final Cache<ShapeKey, VoxelShape> CACHE = CacheBuilder.newBuilder().maximumSize(4096).build();

    private record ShapeKey(Anchor anchor, CornerHeights.ResolvedCorners corners, double ownHeight) {
    }

    /** The ramp shape for {@code corners}, anchored as given, with this cell's own unadjusted {@code ownHeight} (the fan's center vertex). */
    public static VoxelShape build(Anchor anchor, CornerHeights.ResolvedCorners corners, double ownHeight) {
        ShapeKey key = new ShapeKey(anchor, corners, ownHeight);
        try {
            return CACHE.get(key, () -> buildUncached(anchor, corners, ownHeight));
        } catch (ExecutionException e) {
            throw new IllegalStateException("failed to build slanted ramp shape for " + key, e.getCause());
        }
    }

    private static VoxelShape buildUncached(Anchor anchor, CornerHeights.ResolvedCorners corners, double ownHeight) {
        boolean ceiling = anchor.isCeiling();
        double cellSize = 16.0 / GRID;
        VoxelShape shape = Shapes.empty();
        for (int ix = 0; ix < GRID; ix++) {
            for (int iz = 0; iz < GRID; iz++) {
                double minX = ix * cellSize;
                double minZ = iz * cellSize;
                double centerXFraction = (minX + cellSize / 2) / 16.0;
                double centerZFraction = (minZ + cellSize / 2) / 16.0;
                double height = SlantedLayeredGeometry.heightAt(centerXFraction, centerZFraction,
                        corners.nw(), corners.ne(), corners.sw(), corners.se(), ownHeight);
                VoxelShape box = ceiling
                        ? Block.box(minX, 16 - height, minZ, minX + cellSize, 16, minZ + cellSize)
                        : Block.box(minX, 0, minZ, minX + cellSize, height, minZ + cellSize);
                shape = Shapes.joinUnoptimized(shape, box, BooleanOp.OR);
            }
        }
        return shape.optimize();
    }
}
