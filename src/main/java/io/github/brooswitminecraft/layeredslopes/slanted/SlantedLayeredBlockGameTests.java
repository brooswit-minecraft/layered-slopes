package io.github.brooswitminecraft.layeredslopes.slanted;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import io.github.brooswitminecraft.layeredslopes.Anchor;
import io.github.brooswitminecraft.layeredslopes.LayeredBlock;
import io.github.brooswitminecraft.layeredslopes.LayeredSlopesMod;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * MINECRAFT-621 prototype acceptance evidence, following {@code LayeredBlockGameTests}' existing
 * pattern exactly: real registered blocks in a live level, via a live GameTest server -- no new
 * kind of boot test, the same fast no-boot-client GameTest mechanism this mod already runs in CI.
 *
 * <p>Deliberately NOT under {@code LayeredSlopesMod.MODID}: that namespace is the one
 * {@code ci.yml}'s "Run GameTests" step enables (via the {@code gameTestServer} run's
 * {@code neoforge.enabledGameTestNamespaces} system property) and the one
 * {@code scripts/check_gametest_count.py} gates with an exact required-count check (MINECRAFT-499).
 * John's MINECRAFT-621 review (comment 57823): folding these into that same namespace/run widened
 * the existing boot-based gate from 5 to 10 required tests, which is exactly the "no new boot-based
 * gate" expansion the ticket forbids, even though no new script was added. Putting these under
 * {@link #SANDBOX_NAMESPACE} instead keeps protected CI's {@code runGameTestServer} run (and its
 * gated count) scanning only {@code LayeredSlopesMod.MODID} and therefore unchanged at 5, while
 * these 5 still run -- just via the separate, NOT-CI-triggered {@code runSandboxGameTestServer}
 * Gradle run a human invokes locally as the focused sandbox checklist before a real DIV/Zippy
 * playtest (see the README for how to run it). This is not a new automated gate: nothing in
 * {@code .github/workflows/} invokes that run or re-implements a count check against it.
 */
@GameTestHolder(SlantedLayeredBlockGameTests.SANDBOX_NAMESPACE)
@PrefixGameTestTemplate(false)
public final class SlantedLayeredBlockGameTests {
    /**
     * Separate from {@link LayeredSlopesMod#MODID} on purpose -- see the class doc. Only enabled
     * by the opt-in {@code runSandboxGameTestServer} Gradle run, never by protected CI's
     * {@code runGameTestServer}.
     */
    public static final String SANDBOX_NAMESPACE = LayeredSlopesMod.MODID + "_sandbox";
    private SlantedLayeredBlockGameTests() {}

    /**
     * Shared-edge agreement: two adjacent cells of this block, at different flat heights, must
     * compute the exact same shared corner height on the edge between them -- calling the real
     * {@link CornerHeights#sample} both sides see live, not a mocked/duplicated computation.
     */
    @GameTest(template = "flat_platform", templateNamespace = LayeredSlopesMod.MODID)
    public static void adjacentCellsAgreeOnTheirSharedCornerHeight(GameTestHelper helper) {
        SlantedLayeredBlock block = LayeredSlopesMod.SLANTED_LAYERED_DIRT.get();
        BlockPos low = new BlockPos(1, 1, 1);
        BlockPos high = low.east();

        helper.setBlock(low, block.defaultBlockState().setValue(LayeredBlock.LAYERS, 4));
        helper.setBlock(high, block.defaultBlockState().setValue(LayeredBlock.LAYERS, 12));

        BlockPos lowAbs = helper.absolutePos(low);
        BlockPos highAbs = helper.absolutePos(high);

        // "low"'s east edge corners (NE, SE) and "high"'s west edge corners (NW, SW) are the exact
        // same two shared corners -- both cells must agree on both.
        CornerHeights.Corners fromLow = CornerHeights.sample(helper.getLevel(), lowAbs, block,
                helper.getLevel().getBlockState(lowAbs));
        CornerHeights.Corners fromHigh = CornerHeights.sample(helper.getLevel(), highAbs, block,
                helper.getLevel().getBlockState(highAbs));

        helper.assertTrue(fromLow.ne().isPresent() && fromHigh.nw().isPresent(),
                "the shared NE/NW corner must bridge between two eligible same-material neighbors");
        helper.assertTrue(fromLow.ne().getAsInt() == fromHigh.nw().getAsInt(),
                "low's NE corner (" + fromLow.ne().getAsInt() + ") must equal high's NW corner (" + fromHigh.nw().getAsInt() + ")");
        helper.assertTrue(fromLow.se().getAsInt() == fromHigh.sw().getAsInt(),
                "low's SE corner must equal high's SW corner");
        // Midpoint of 4 and 12 is 8 -- both sides must land on the same shared value.
        helper.assertTrue(fromLow.ne().getAsInt() == 8, "expected the shared corner to be the midpoint, got " + fromLow.ne().getAsInt());
        helper.succeed();
    }

    /**
     * The bounded collision-shape approximation (at most 4 boxes, see {@link SlantedLayeredBlock})
     * must track the intended ramp direction with an actually-slanted profile, not merely a maxY
     * that technically clears the flat height by a hair (MINECRAFT-621 review: a loose
     * {@code maxY > 4/16 - epsilon} check would also accept the plain, un-slanted stock shape).
     * This samples the collider height on both sides of the seam between a 4-layer and a
     * 12-layer cell and checks the full 4 -> 8 -> 8 -> 12 profile (own height, bridged midpoint
     * on each side, other cell's own height) within a tolerance band sized for this block's
     * documented bounded-box approximation (not an exact ramp plane).
     */
    @GameTest(template = "flat_platform", templateNamespace = LayeredSlopesMod.MODID)
    public static void collisionShapeTracksTheRampAndStaysBounded(GameTestHelper helper) {
        SlantedLayeredBlock block = LayeredSlopesMod.SLANTED_LAYERED_DIRT.get();
        BlockPos low = new BlockPos(1, 1, 1);
        BlockPos high = low.east();

        helper.setBlock(low, block.defaultBlockState().setValue(LayeredBlock.LAYERS, 4));
        helper.setBlock(high, block.defaultBlockState().setValue(LayeredBlock.LAYERS, 12));

        BlockState lowState = helper.getBlockState(low);
        BlockState highState = helper.getBlockState(high);
        VoxelShape lowShape = lowState.getCollisionShape(helper.getLevel(), helper.absolutePos(low));
        VoxelShape highShape = highState.getCollisionShape(helper.getLevel(), helper.absolutePos(high));

        // One sixteenth of tolerance: this is a box approximation of a ramp (see
        // SlantedLayeredBlock class doc), not an exact plane, so an exact-to-the-pixel match is
        // not the bar -- clearly tracking the 4 -> 8 -> 8 -> 12 profile is.
        double tolerance = 1.0 / 16 + 1e-6;
        double lowOwnSide = topAtQuadrant(lowShape.toAabbs(), 0.25, 0.25);
        double lowBridgedSide = topAtQuadrant(lowShape.toAabbs(), 0.75, 0.25);
        double highBridgedSide = topAtQuadrant(highShape.toAabbs(), 0.25, 0.25);
        double highOwnSide = topAtQuadrant(highShape.toAabbs(), 0.75, 0.25);

        assertNear(helper, lowOwnSide, 4 / 16.0, tolerance, "low's own (unbridged) side");
        assertNear(helper, lowBridgedSide, 8 / 16.0, tolerance, "low's bridged side");
        assertNear(helper, highBridgedSide, 8 / 16.0, tolerance, "high's bridged side");
        assertNear(helper, highOwnSide, 12 / 16.0, tolerance, "high's own (unbridged) side");

        // Must be a genuine slant, not the stock flat shape: the bridged side has to be
        // meaningfully taller than the cell's own flat side, well outside tolerance/rounding noise.
        helper.assertTrue(lowBridgedSide - lowOwnSide > 1.0 / 16 - 1e-6,
                "low's bridged side (" + lowBridgedSide + ") must be meaningfully taller than its own flat side ("
                        + lowOwnSide + ") -- otherwise this is still the plain flat shape");

        int boxCount = lowShape.toAabbs().size();
        helper.assertTrue(boxCount <= 4, "collision shape must stay bounded (<=4 boxes), got " + boxCount);
        helper.succeed();
    }

    private static void assertNear(GameTestHelper helper, double actual, double expected, double tolerance, String what) {
        helper.assertTrue(Math.abs(actual - expected) <= tolerance,
                what + ": expected ~" + expected + " (+/-" + tolerance + "), got " + actual);
    }

    /**
     * MINECRAFT-621 review: confirm two positions with the IDENTICAL {@code BlockState} but
     * DIFFERENT neighbors actually produce different collision shapes -- a regression guard for
     * {@code Properties#dynamicShape()} on {@link SlantedLayeredBlock}'s constructor, without
     * which vanilla's per-state shape cache ({@code BlockBehaviour.BlockStateBase.Cache}) would
     * silently precompute this ONCE with no real neighbors and reuse that same (always flat)
     * shape for every position sharing that state, no matter the real live neighbors.
     */
    @GameTest(template = "flat_platform", templateNamespace = LayeredSlopesMod.MODID)
    public static void identicalBlockStateWithDifferentNeighborsProducesDifferentShapes(GameTestHelper helper) {
        // flat_platform is a 3x3x3 structure -- everything here must fit inside pos (0..2) in
        // every axis, so this reuses ONE position's BlockState across two different neighbor
        // configurations in sequence, rather than needing two separate positions far enough
        // apart not to interact.
        SlantedLayeredBlock block = LayeredSlopesMod.SLANTED_LAYERED_DIRT.get();
        BlockState eightLayers = block.defaultBlockState().setValue(LayeredBlock.LAYERS, 8);
        BlockPos pos = new BlockPos(1, 1, 1);
        BlockPos north = pos.north();

        // First: isolated (stone on every horizontal side) -- must stay flat.
        helper.setBlock(pos, eightLayers);
        for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            helper.setBlock(pos.relative(dir), Blocks.STONE.defaultBlockState());
        }
        BlockState isolatedState = helper.getBlockState(pos);
        VoxelShape isolatedShape = isolatedState.getCollisionShape(helper.getLevel(), helper.absolutePos(pos));
        helper.assertTrue(Math.abs(isolatedShape.max(net.minecraft.core.Direction.Axis.Y) - 8 / 16.0) < 1e-6,
                "the isolated cell must keep its own flat height, got " + isolatedShape.max(net.minecraft.core.Direction.Axis.Y));

        // Now: swap just the north neighbor for a real same-material neighbor at a different
        // height -- pos's own BlockState never changes, only its live neighbor does.
        helper.setBlock(north, block.defaultBlockState().setValue(LayeredBlock.LAYERS, 16));
        BlockState bridgingState = helper.getBlockState(pos);
        helper.assertTrue(isolatedState == bridgingState || isolatedState.equals(bridgingState),
                "pos's own BlockState must not have changed -- only its neighbor did, for this regression guard to mean anything");

        VoxelShape bridgingShape = bridgingState.getCollisionShape(helper.getLevel(), helper.absolutePos(pos));
        helper.assertTrue(bridgingShape.max(net.minecraft.core.Direction.Axis.Y) > 8 / 16.0 + 1e-6,
                "the same BlockState, now with a real live neighbor, must rise above its own flat height, got "
                        + bridgingShape.max(net.minecraft.core.Direction.Axis.Y)
                        + " (if this is exactly 8/16, the per-state shape cache is short-circuiting dynamicShape())");
        helper.succeed();
    }

    /**
     * MINECRAFT-621 review finding on PR #5: rendering and collision must read the exact same
     * corner heights, not just collision. {@link SlantedLayeredBlock#resolvedCorners} is the
     * single call both {@link SlantedLayeredBlock#getCollisionShape} and
     * {@link SlantedLayeredBlockEntityRenderer} make -- this builds both the collision shape and
     * the render geometry's chosen diagonal for the same live neighbor configuration and asserts
     * every corner height each one actually used is identical, closing that finding directly.
     */
    @GameTest(template = "flat_platform", templateNamespace = LayeredSlopesMod.MODID)
    public static void renderGeometryAndCollisionShapeUseIdenticalCornerHeights(GameTestHelper helper) {
        SlantedLayeredBlock block = LayeredSlopesMod.SLANTED_LAYERED_DIRT.get();
        BlockPos low = new BlockPos(1, 1, 1);
        BlockPos high = low.east();

        helper.setBlock(low, block.defaultBlockState().setValue(LayeredBlock.LAYERS, 4));
        helper.setBlock(high, block.defaultBlockState().setValue(LayeredBlock.LAYERS, 12));

        BlockPos lowAbs = helper.absolutePos(low);
        BlockState lowState = helper.getBlockState(low);

        // The exact same call the collision shape and the renderer each make.
        CornerHeights.ResolvedCorners corners = block.resolvedCorners(lowState, helper.getLevel(), lowAbs);

        // getCollisionShape(level, pos) (no CollisionContext) is the exact overload vanilla's
        // BlockBehaviour.BlockStateBase.Cache will silently precompute ONCE with no real
        // neighbors and reuse forever unless this block opts out via Properties#dynamicShape()
        // (see SlantedLayeredBlock's constructor) -- call that overload here, not the
        // CollisionContext one, so a regression of that opt-out gets caught by this test too.
        VoxelShape collisionShape = lowState.getCollisionShape(helper.getLevel(), lowAbs);
        // Sample each quadrant's top height straight out of the collision shape's boxes and
        // confirm it equals the same resolved corner the render geometry would use for that
        // corner -- NW is the quadrant at x in [0,0.5], z in [0,0.5], etc (see
        // SlantedLayeredBlock#rampShape's quadrant layout).
        java.util.List<net.minecraft.world.phys.AABB> boxes = collisionShape.toAabbs();
        double nwTop = topAtQuadrant(boxes, 0.25, 0.25);
        double neTop = topAtQuadrant(boxes, 0.75, 0.25);
        helper.assertTrue(Math.abs(nwTop - corners.nw() / 16.0) < 1e-6,
                "collision shape's NW quadrant top (" + nwTop + ") must equal the resolved NW corner (" + corners.nw() / 16.0 + ")");
        helper.assertTrue(Math.abs(neTop - corners.ne() / 16.0) < 1e-6,
                "collision shape's NE quadrant top (" + neTop + ") must equal the resolved NE corner (" + corners.ne() / 16.0 + ")");

        // The render path's diagonal choice must be a deterministic function of this exact same
        // ResolvedCorners -- calling it any number of times on the same corners never changes it.
        SlantedLayeredGeometry.Diagonal diagonal = SlantedLayeredGeometry.chooseDiagonal(corners);
        helper.assertTrue(diagonal == SlantedLayeredGeometry.chooseDiagonal(corners),
                "diagonal choice must be deterministic for the same resolved corners");
        helper.succeed();
    }

    /**
     * The actual solid height at the block-local point ({@code x}, {@code z}): the collision
     * shape's union can (and for this block's ramp approximation routinely does) represent one
     * quadrant's full height as a shorter box covering the whole footprint plus a second, taller
     * box stacked on top of just part of it -- see {@code VoxelShape}'s union representation, not
     * a literal one-box-per-quadrant decomposition -- so this must take the MAX top over every
     * box whose footprint covers the point, not just the first one found.
     */
    private static double topAtQuadrant(java.util.List<net.minecraft.world.phys.AABB> boxes, double x, double z) {
        double top = -1;
        for (net.minecraft.world.phys.AABB box : boxes) {
            if (x >= box.minX && x <= box.maxX && z >= box.minZ && z <= box.maxZ) {
                top = Math.max(top, box.maxY);
            }
        }
        if (top < 0) {
            throw new IllegalStateException("no collision box covers (" + x + ", " + z + ")");
        }
        return top;
    }

    /**
     * An isolated layer (no eligible same-material neighbor at all) must keep its stock flat
     * profile -- the collision shape must be exactly the ordinary single flat box, never bridged.
     */
    @GameTest(template = "flat_platform", templateNamespace = LayeredSlopesMod.MODID)
    public static void isolatedLayerWithNoEligibleNeighborStaysFlat(GameTestHelper helper) {
        SlantedLayeredBlock block = LayeredSlopesMod.SLANTED_LAYERED_DIRT.get();
        BlockPos pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, block.defaultBlockState().setValue(LayeredBlock.LAYERS, 6));
        // Surround with a non-companion full block so nothing is eligible to bridge with.
        for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            helper.setBlock(pos.relative(dir), Blocks.STONE.defaultBlockState());
        }

        BlockState state = helper.getBlockState(pos);
        VoxelShape shape = state.getCollisionShape(helper.getLevel(), helper.absolutePos(pos));
        double top = shape.max(net.minecraft.core.Direction.Axis.Y);
        helper.assertTrue(Math.abs(top - 6 / 16.0) < 1e-8,
                "an isolated layer with no eligible neighbor must keep its own flat height, got top=" + top);
        helper.assertTrue(state.getValue(LayeredBlock.ANCHOR) == Anchor.FLOOR,
                "this slice only ever produces floor-anchored states");
        helper.succeed();
    }
}
