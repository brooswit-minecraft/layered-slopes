package io.github.brooswitminecraft.layeredslopes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import io.github.brooswitminecraft.layeredslopes.slanted.CornerHeights;

/**
 * MINECRAFT-499 acceptance evidence: real runtime proof (not just compile-time) that the
 * extracted layered block family loads and behaves correctly standalone, under this mod's own
 * {@code dynamicterrain} legacy registry namespace. {@code ci.yml}'s "Run GameTests" step runs
 * {@code ./gradlew runGameTestServer}, which boots a real NeoForge server with only this mod
 * installed -- the run succeeding at all is itself the standalone-load/classloading evidence;
 * {@code scripts/check_gametest_count.py} then fails closed unless every test below is named as
 * having actually run and passed, so a silently-empty or crashed run cannot read as success.
 */
@GameTestHolder(LayeredSlopesMod.MODID)
@PrefixGameTestTemplate(false)
public final class LayeredBlockGameTests {
    private LayeredBlockGameTests() {}

    /**
     * Placement and stacking through the REAL decision-making methods (not a direct state
     * mutation): each click builds a real {@link BlockPlaceContext} from a real right-click
     * simulation and calls this block's own {@code getStateForPlacement}/{@code canBeReplaced} --
     * the exact same methods {@link BlockItem#useOn} dispatches to -- rather than hardcoding
     * {@code LAYERS} via {@code setValue} (self-review 52615's finding on the original version).
     *
     * <p>Root cause of the recursion in earlier attempts (John's CI diagnostic on run
     * 42665888135's full stack trace): {@code DirectionalPlaceContext} overrides
     * {@code replacingClickedOnBlock()} to COMPUTE it by calling {@code canPlace()}, which calls
     * {@code state.canBeReplaced(this)} -- our override -- which calls
     * {@code context.replacingClickedOnBlock()} again. Regular {@code BlockPlaceContext} has no
     * such cycle: that flag is a plain field set once in the constructor.
     *
     * <p>Root cause of the position mismatch in every attempt, confirmed with real logged data
     * (not a guessed offset, per John's 52644) on run 42667344681: clicking an AIR cell directly
     * does NOT resolve the placement target to that same cell -- {@code BlockPlaceContext}
     * resolves it to {@code hitPos.relative(clickedFace)}, a clean single-axis shift, meaning air
     * is not treated as "replace in place" at construction. This is exactly the real interaction a
     * player performs anyway: to place the FIRST layer you click the solid floor BELOW the empty
     * cell, face up, and the game places the new block in the cell above. Every later click (the
     * cell now holds our own LayeredBlock, which {@code canBeReplaced} genuinely allows replacing
     * in place) targets the cell itself directly, face up, with no shift.
     */
    @GameTest(template = "flat_platform")
    public static void placingAndStackingLayersUpdatesTheLayersProperty(GameTestHelper helper) {
        LayeredBlock block = LayeredSlopesMod.LAYERED_STONE.get();
        BlockPos pos = new BlockPos(1, 1, 1);
        BlockPos absolute = helper.absolutePos(pos);
        ItemStack stack = new ItemStack(block.asItem());

        // Explicitly establish air before the fresh-placement scenario (John's 52644): don't
        // assume the template leaves this cell empty, assert it.
        helper.setBlock(pos, Blocks.AIR.defaultBlockState());
        log(helper, "scenario1-air", pos, absolute, helper.getLevel().getBlockState(absolute));

        // Scenario 1: click the solid floor below, face up -- the real interaction a player
        // performs to place the first layer. canBeReplaced/getStateForPlacement are called for
        // every one of the 16 layers below, not just once.
        //
        // Run 42667880916's logged data overturned the "click the neighbor below" theory: clicking
        // `absolute.below()` resolved getClickedPos() to exactly that input, with NO shift at all
        // (replacingClickedOnBlock=true even for that solid floor block) -- this BlockPlaceContext
        // construction path simply never shifts position away from whatever BlockHitResult is
        // given. So the correct, and simpler, click target for every layer is the cell itself.
        for (int expectedLayers = LayerMath.MIN_LAYERS; expectedLayers <= LayerMath.MAX_LAYERS; expectedLayers++) {
            BlockPlaceContext context = placeContextAt(helper, stack, absolute);
            BlockState existing = helper.getLevel().getBlockState(context.getClickedPos());
            LayeredSlopesMod.LOGGER.info(
                    "layer {}: clickedPos={} replacingClickedOnBlock={} existing={}",
                    expectedLayers, context.getClickedPos(), context.replacingClickedOnBlock(), existing);
            helper.assertTrue(context.getClickedPos().equals(absolute),
                    "layer " + expectedLayers + ": expected clicked pos " + absolute + ", got " + context.getClickedPos());
            if (expectedLayers > LayerMath.MIN_LAYERS) {
                helper.assertTrue(block.canBeReplaced(existing, context),
                        "layer " + expectedLayers + ": expected to be able to stack onto " + (expectedLayers - 1) + " existing layers");
            }
            BlockState placed = block.getStateForPlacement(context);
            helper.assertTrue(placed != null && placed.getValue(LayeredBlock.LAYERS) == expectedLayers,
                    "layer " + expectedLayers + ": expected getStateForPlacement to report " + expectedLayers
                            + " layers, got " + (placed == null ? "null" : placed.getValue(LayeredBlock.LAYERS)));
            helper.getLevel().setBlock(absolute, placed, 3);
        }

        // One more click at full height must be rejected: the block stays unchanged.
        BlockPlaceContext rejectedContext = placeContextAt(helper, stack, absolute);
        BlockState existingFull = helper.getLevel().getBlockState(absolute);
        helper.assertTrue(!block.canBeReplaced(existingFull, rejectedContext),
                "a full 16-layer block must reject further stacking");
        helper.assertTrue(existingFull.getValue(LayeredBlock.LAYERS) == LayerMath.MAX_LAYERS,
                "the full block must stay at " + LayerMath.MAX_LAYERS + " layers after the rejected click");

        helper.assertTrue(existingFull.getCollisionShape(helper.getLevel(), absolute).bounds().maxY >= 0.99,
                "a full 16-layer block's collision shape must reach the top of the cell");
        helper.succeed();
    }

    private static void log(GameTestHelper helper, String label, BlockPos relative, BlockPos absolute, BlockState state) {
        LayeredSlopesMod.LOGGER.info("{}: relative={} absolute={} state={}", label, relative, absolute, state);
    }

    private static BlockPlaceContext placeContextAt(GameTestHelper helper, ItemStack stack, BlockPos hitPos) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(hitPos), Direction.UP, hitPos, false);
        UseOnContext useOnContext = new UseOnContext(helper.getLevel(), null, InteractionHand.MAIN_HAND, stack, hit);
        return new BlockPlaceContext(useOnContext);
    }

    /** Drops: breaking a layered block drops exactly as many items as it had layers. */
    @GameTest(template = "flat_platform")
    public static void breakingALayeredBlockDropsOneItemPerLayer(GameTestHelper helper) {
        BlockPos pos = new BlockPos(1, 1, 1);
        int layers = 5;
        helper.setBlock(pos, LayeredSlopesMod.LAYERED_STONE.get().defaultBlockState()
                .setValue(LayeredBlock.LAYERS, layers));
        // helper.destroyBlock(pos) passes dropBlock=false (it's meant for test-prep cleanup, not
        // simulating a player mining); call the level directly with dropBlock=true to actually
        // get loot, confirmed live by the first CI run of this test: "got 0" with destroyBlock.
        helper.getLevel().destroyBlock(helper.absolutePos(pos), true);

        helper.succeedWhen(() -> {
            BlockPos absolute = helper.absolutePos(pos);
            int totalDropped = helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                            new AABB(absolute).inflate(1.5))
                    .stream()
                    .filter(e -> e.getItem().is(LayeredSlopesMod.LAYERED_STONE.get().asItem()))
                    .mapToInt(e -> e.getItem().getCount())
                    .sum();
            helper.assertTrue(totalDropped == layers,
                    "expected " + layers + " dropped layered-stone items, got " + totalDropped);
        });
    }

    /**
     * Pathfinding regression (Wroosbit review 52656): a thin layered block (below the walkable
     * threshold) must stay pathfindable for land mobs, exactly like vanilla snow; a thick one must
     * not, matching {@link LayeredBlock}'s own documented contract (mirrors vanilla
     * {@code SnowLayerBlock}'s {@code layers < 5} of 8, scaled to 16). Calls the real
     * {@code isPathfindable} override through a live {@code BlockState} in a running level, not a
     * synthetic mock.
     */
    @GameTest(template = "flat_platform")
    public static void thinLayersStayPathfindableThickOnesDoNot(GameTestHelper helper) {
        LayeredBlock block = LayeredSlopesMod.LAYERED_STONE.get();
        BlockPos pos = new BlockPos(1, 1, 1);

        helper.setBlock(pos, block.defaultBlockState().setValue(LayeredBlock.LAYERS, 7));
        BlockState thin = helper.getBlockState(pos);
        helper.assertTrue(LayerMath.isWalkable(7), "LayerMath should consider 7 layers walkable");
        helper.assertTrue(thin.isPathfindable(PathComputationType.LAND),
                "7 layers (below the walkable threshold) must stay pathfindable for land mobs");

        helper.setBlock(pos, block.defaultBlockState().setValue(LayeredBlock.LAYERS, 9));
        BlockState thick = helper.getBlockState(pos);
        helper.assertTrue(!LayerMath.isWalkable(9), "LayerMath should consider 9 layers not walkable");
        helper.assertTrue(!thick.isPathfindable(PathComputationType.LAND),
                "9 layers (at/above the walkable threshold) must not be pathfindable for land mobs");

        helper.assertTrue(!thick.isPathfindable(PathComputationType.WATER),
                "a layered block must never be water-pathfindable");
        helper.assertTrue(!thick.isPathfindable(PathComputationType.AIR),
                "a layered block must never be air-pathfindable");
        helper.succeed();
    }

    /** Compatibility contract (MINECRAFT-499): the pre-split registry name must still resolve, now to this mod's block. */
    @GameTest(template = "flat_platform")
    public static void legacyDynamicterrainRegistryNameStillResolves(GameTestHelper helper) {
        ResourceLocation legacyId = ResourceLocation.fromNamespaceAndPath(
                LayeredSlopesMod.LEGACY_NAMESPACE, "layered_dirt");
        Block resolved = BuiltInRegistries.BLOCK.get(legacyId);
        helper.assertTrue(resolved == LayeredSlopesMod.LAYERED_DIRT.get(),
                "dynamicterrain:layered_dirt must resolve to this mod's LAYERED_DIRT for existing saves to keep working");
        helper.assertTrue(resolved instanceof LayeredBlock, "the resolved block must actually be a LayeredBlock");
        helper.succeed();
    }

    @GameTest(template = "flat_platform")
    public static void dirtPathConversionPreservesItsFifteenLayerStartingHeight(GameTestHelper helper) {
        BlockState path = Blocks.DIRT_PATH.defaultBlockState();
        var layered = LayeredSlopesMod.LAYERED_DIRT_PATH.get();
        var id = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("dynamicterrain", "layered_dirt_path");
        helper.assertTrue(net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(id) == layered,
                "additive path registry ID must exist without moving other terrain IDs");
        helper.assertTrue(LayeredBlock.floorLayerCount(path) == 15, "a vanilla path is not a full block");
        helper.assertTrue(LayeredBlock.floorLayerCount(Blocks.DIRT.defaultBlockState()) == 16,
                "ordinary full bases must retain their original semantics");
        helper.assertTrue(layered.withFloorLayerDelta(path, 0) == path, "no-op must preserve vanilla dirt path");
        BlockPos relative = new BlockPos(2, 2, 2);
        BlockPos absolute = helper.absolutePos(relative);
        helper.setBlock(relative.below(), Blocks.STONE.defaultBlockState());
        for (int delta : new int[] {-1, 0, 1}) {
            int layers = 15 + delta;
            BlockState result = layered.withFloorLayerDelta(path, delta);
            helper.setBlock(relative, result);
            // MINECRAFT-626 round 3: with Slanted enabled, an EMPTY (air) neighbor at any of the
            // four corners (including a diagonal) now overrides that corner to zero height
            // outright -- this test's own point is the layer-count/collision-height conversion
            // math, not Slanted geometry, so surround with the SAME material at the SAME height
            // on all eight sides to keep every corner purely LAYERED (average of matching
            // heights == that same height, leaving the assertion below valid regardless of
            // whether Slanted is enabled).
            if (delta != 0) {
                for (BlockPos neighborPos : new BlockPos[] {
                    relative.north(), relative.south(), relative.east(), relative.west(),
                    relative.north().east(), relative.north().west(), relative.south().east(), relative.south().west(),
                }) {
                    helper.setBlock(neighborPos, result);
                }
            }
            BlockState placed = helper.getLevel().getBlockState(absolute);
            if (delta != 0) {
                helper.assertTrue(placed.is(layered) && placed.getValue(LayeredBlock.LAYERS) == layers
                        && placed.getValue(LayeredBlock.ANCHOR) == Anchor.FLOOR, "wrong converted path state");
            } else {
                helper.assertTrue(placed.is(Blocks.DIRT_PATH), "no-op path must stay vanilla");
            }
            double collisionTop = placed.getCollisionShape(helper.getLevel(), absolute).max(Direction.Axis.Y);
            helper.assertTrue(Math.abs(collisionTop - layers / 16.0) < 1e-8, "path collision height must match layers");
        }
        helper.succeed();
    }

    /**
     * MINECRAFT-626 round 9 (John, post-v0.5.5 Zippy preview correctness pass): the three-tier
     * corner rule's "full height" override previously fired for ANY non-air, non-layered
     * neighbor -- wrongly including bamboo, flowers, and anything else non-solid. Only a SOLID,
     * FULL-CUBE neighbor may force full height; everything else non-layered (air, bamboo, a
     * flower, ...) is EMPTY, same tier (see {@link CornerHeights}'s own classification doc for
     * the fix itself). This exercises the real classification through {@link
     * LayeredBlock#resolvedCorners} -- the same method {@code getShape}/{@code getCollisionShape}
     * both read -- for BOTH anchors, isolating the shared NE corner of a 2x2 footprint (north,
     * northEast, center, east; the other four corners/neighbors are read by {@code
     * resolvedCorners} too but never asserted on here, so their arbitrary template-default values
     * don't matter) against: a solid full cube (stone, FULL), air (EMPTY), bamboo (EMPTY, NOT
     * FULL -- non-solid), a flower (EMPTY, NOT FULL -- non-solid), and a mixed junction with one
     * solid and one non-solid neighbor (FULL wins, matching the existing full-beats-empty
     * precedence). {@code resolvedCorners} does not itself gate on {@link
     * io.github.brooswitminecraft.layeredslopes.slanted.SlantedSlopesConfig#isEnabled}, so this
     * needs no config toggling to exercise the real classification.
     */
    @GameTest(template = "flat_platform")
    public static void fullHeightOverrideOnlyAppliesToSolidFullCubeNeighbors(GameTestHelper helper) {
        for (Anchor anchor : Anchor.values()) {
            assertNeCorner(helper, anchor, Blocks.STONE.defaultBlockState(), 16.0,
                    "a solid full cube (stone) neighbor must force full height");
            assertNeCorner(helper, anchor, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 0.0,
                    "an air neighbor must force empty height");
            assertNeCorner(helper, anchor, Blocks.BAMBOO.defaultBlockState(), 0.0,
                    "bamboo (non-solid, non-full-cube) must resolve as empty, not full");
            assertNeCorner(helper, anchor, Blocks.DANDELION.defaultBlockState(), 0.0,
                    "a flower (non-solid, non-full-cube) must resolve as empty, not full");
            assertMixedSolidAndNonSolidNeCornerPrefersFull(helper, anchor);
        }
        helper.succeed();
    }

    private static final BlockPos NE_CORNER_CENTER = new BlockPos(1, 1, 1);

    private static void assertNeCorner(GameTestHelper helper, Anchor anchor, BlockState eastNeighbor, double expectedNe, String message) {
        LayeredBlock block = LayeredSlopesMod.LAYERED_STONE.get();
        BlockState baseline = block.defaultBlockState().setValue(LayeredBlock.ANCHOR, anchor).setValue(LayeredBlock.LAYERS, 8);
        helper.setBlock(NE_CORNER_CENTER, baseline);
        helper.setBlock(NE_CORNER_CENTER.north(), baseline);
        helper.setBlock(NE_CORNER_CENTER.north().east(), baseline);
        helper.setBlock(NE_CORNER_CENTER.east(), eastNeighbor);
        assertResolvedNeCorner(helper, block, expectedNe, "[" + anchor + "] " + message);
    }

    private static void assertMixedSolidAndNonSolidNeCornerPrefersFull(GameTestHelper helper, Anchor anchor) {
        LayeredBlock block = LayeredSlopesMod.LAYERED_STONE.get();
        BlockState baseline = block.defaultBlockState().setValue(LayeredBlock.ANCHOR, anchor).setValue(LayeredBlock.LAYERS, 8);
        helper.setBlock(NE_CORNER_CENTER, baseline);
        helper.setBlock(NE_CORNER_CENTER.north(), Blocks.DANDELION.defaultBlockState());
        helper.setBlock(NE_CORNER_CENTER.north().east(), baseline);
        helper.setBlock(NE_CORNER_CENTER.east(), Blocks.STONE.defaultBlockState());
        assertResolvedNeCorner(helper, block, 16.0,
                "[" + anchor + "] a mixed junction with one solid and one non-solid neighbor must resolve full (solid wins)");
    }

    private static void assertResolvedNeCorner(GameTestHelper helper, LayeredBlock block, double expectedNe, String message) {
        BlockPos absoluteCenter = helper.absolutePos(NE_CORNER_CENTER);
        BlockState centerState = helper.getLevel().getBlockState(absoluteCenter);
        CornerHeights.ResolvedCorners corners = block.resolvedCorners(centerState, helper.getLevel(), absoluteCenter);
        helper.assertTrue(Math.abs(corners.ne() - expectedNe) < 1e-9,
                message + " -- expected NE corner=" + expectedNe + " but got " + corners.ne());
    }
}
