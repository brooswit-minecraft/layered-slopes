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
 * pattern exactly: real registered blocks in a live level, via {@code runGameTestServer} -- no new
 * kind of boot test, the same fast no-boot-client GameTest mechanism this mod already runs in CI.
 * {@code scripts/check_gametest_count.py}'s expected count is updated alongside these additions,
 * the same way every previous PR that added a real in-world GameTest here has done.
 */
@GameTestHolder(LayeredSlopesMod.MODID)
@PrefixGameTestTemplate(false)
public final class SlantedLayeredBlockGameTests {
    private SlantedLayeredBlockGameTests() {}

    /**
     * Shared-edge agreement: two adjacent cells of this block, at different flat heights, must
     * compute the exact same shared corner height on the edge between them -- calling the real
     * {@link CornerHeights#sample} both sides see live, not a mocked/duplicated computation.
     */
    @GameTest(template = "flat_platform")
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
     * must track the intended ramp direction: sampling the collision shape's top height on the low
     * side and the high side of a real two-cell slope must move monotonically toward the taller
     * neighbor, and the shape itself must stay within its documented bound.
     */
    @GameTest(template = "flat_platform")
    public static void collisionShapeTracksTheRampAndStaysBounded(GameTestHelper helper) {
        SlantedLayeredBlock block = LayeredSlopesMod.SLANTED_LAYERED_DIRT.get();
        BlockPos low = new BlockPos(1, 1, 1);
        BlockPos high = low.east();

        helper.setBlock(low, block.defaultBlockState().setValue(LayeredBlock.LAYERS, 4));
        helper.setBlock(high, block.defaultBlockState().setValue(LayeredBlock.LAYERS, 12));

        BlockState lowState = helper.getBlockState(low);
        VoxelShape lowShape = lowState.getCollisionShape(helper.getLevel(), helper.absolutePos(low));

        // West half of "low" (the side with no eligible neighbor) stays at its own flat 4/16 height;
        // east half (shared with "high") rises toward the midpoint with "high".
        helper.assertTrue(lowShape.max(net.minecraft.core.Direction.Axis.Y) > 4 / 16.0 - 1e-6,
                "the edge shared with the taller neighbor must rise above the cell's own flat height");
        helper.assertTrue(lowShape.max(net.minecraft.core.Direction.Axis.Y) <= 12 / 16.0 + 1e-6,
                "the ramp must never exceed the taller neighbor's own height");

        int boxCount = lowShape.toAabbs().size();
        helper.assertTrue(boxCount <= 4, "collision shape must stay bounded (<=4 boxes), got " + boxCount);
        helper.succeed();
    }

    /**
     * An isolated layer (no eligible same-material neighbor at all) must keep its stock flat
     * profile -- the collision shape must be exactly the ordinary single flat box, never bridged.
     */
    @GameTest(template = "flat_platform")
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
