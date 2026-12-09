package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import io.github.brooswitminecraft.layeredslopes.Anchor;

/**
 * MINECRAFT-626 round 15 (John, authorized a fix after the reproduction investigation): the REAL
 * crest configuration from comment 57981 -- sandstone layered cells at layer counts 4/8/12
 * (world X 102/103/104) transitioning into full stone at X105 -- walked with a real vanilla-size
 * player AABB through VANILLA'S OWN real step-up algorithm ({@link RealMovementStepUpSimulator},
 * reflection into {@code Entity}'s real private static helpers, not a reimplementation).
 *
 * <p>Before this round's fix, this exact scenario measured 15-16 consecutive ticks advancing only
 * 1/16 block each near X103.76-104.7 (28 ticks total to cross, vs. Slanted OFF's 17) -- see the
 * investigation comments on this ticket for that reproduction's own numbers. {@link
 * SlantedRampShapes#MAX_MERGED_RISER_SIXTEENTHS}'s own doc explains the fix and how its value was
 * chosen; these tests are the permanent, enforced version of the same real movement check that
 * found the bug, verified to fail on the UNFIXED code before the fix landed (reverted {@code
 * MAX_MERGED_RISER_SIXTEENTHS} to a value too small to engage this round's merge in each test
 * while developing it, confirmed the forward-crossing test failed, then restored the fix).
 */
class SandstoneRampMovementTest {

    @BeforeAll
    static void bootstrap() {
        VanillaRegistryBootstrap.ensure();
    }

    private static CornerHeights.ResolvedCorners cellCorners(double westEdge, double eastEdge) {
        return new CornerHeights.ResolvedCorners(westEdge, eastEdge, westEdge, eastEdge);
    }

    /** The real 4/8/12-into-stone ramp's corner junctions, computed via the real production SharedCornerMath, not hand-derived. */
    private record Ramp(VoxelShape cell102, VoxelShape cell103, VoxelShape cell104, VoxelShape stone) {
        List<VoxelShape> tiledAcrossZ(int tiles) {
            List<VoxelShape> shapes = new ArrayList<>();
            for (int z = 0; z < tiles; z++) {
                shapes.add(cell102.move(102, 0, z));
                shapes.add(cell103.move(103, 0, z));
                shapes.add(cell104.move(104, 0, z));
                shapes.add(stone.move(105, 0, z));
            }
            return shapes;
        }
    }

    private static Ramp realSandstoneRamp() {
        double j1 = SharedCornerMath.junctionHeight(SharedCornerMath.Cell.of(4), SharedCornerMath.Cell.of(8),
                SharedCornerMath.Cell.of(4), SharedCornerMath.Cell.of(8)).orElseThrow();
        double j2 = SharedCornerMath.junctionHeight(SharedCornerMath.Cell.of(8), SharedCornerMath.Cell.of(12),
                SharedCornerMath.Cell.of(8), SharedCornerMath.Cell.of(12)).orElseThrow();
        double j3 = SharedCornerMath.junctionHeight(SharedCornerMath.Cell.of(12), SharedCornerMath.Cell.FULL_BLOCK,
                SharedCornerMath.Cell.of(12), SharedCornerMath.Cell.FULL_BLOCK).orElseThrow();
        return new Ramp(
                SlantedRampShapes.build(Anchor.FLOOR, cellCorners(4, j1), 4),
                SlantedRampShapes.build(Anchor.FLOOR, cellCorners(j1, j2), 8),
                SlantedRampShapes.build(Anchor.FLOOR, cellCorners(j2, j3), 12),
                Block.box(0, 0, 0, 16, 16, 16));
    }

    private record WalkResult(int ticks, double finalX, double finalZ, double finalY, boolean stalled, int longestSlowStreak) {
    }

    /**
     * {@code slowFraction} of the intended step counts as "slow" for streak-detection -- a tick
     * landing meaningfully under the intended step, not just ordinary floating-point slack.
     */
    private static WalkResult walk(List<VoxelShape> shapes, double startX, double startZ, double startY,
            double endXExclusive, Vec3 desiredPerTick) {
        AABB[] holder = {RealMovementStepUpSimulator.playerAabb(startX, startZ).move(0, startY, 0)};
        double x = startX;
        double z = startZ;
        int ticks = 0;
        boolean stalled = false;
        int longestSlowStreak = 0;
        int currentSlowStreak = 0;
        double slowThreshold = Math.hypot(desiredPerTick.x, desiredPerTick.z) * 0.5;
        while ((desiredPerTick.x > 0 ? x < endXExclusive : x > endXExclusive) && ticks < 300) {
            Vec3 allowed = RealMovementStepUpSimulator.tick(holder, desiredPerTick, shapes);
            x += allowed.x;
            z += allowed.z;
            ticks++;
            double actualMagnitude = Math.hypot(allowed.x, allowed.z);
            if (actualMagnitude < slowThreshold) {
                currentSlowStreak++;
                longestSlowStreak = Math.max(longestSlowStreak, currentSlowStreak);
            } else {
                currentSlowStreak = 0;
            }
            if (Math.abs(allowed.x) < 1e-9 && Math.abs(allowed.y) < 1e-9 && Math.abs(allowed.z) < 1e-9) {
                stalled = true;
                break;
            }
        }
        return new WalkResult(ticks, x, z, holder[0].minY, stalled, longestSlowStreak);
    }

    /**
     * The actual reproduction, now the permanent regression: walking the real ramp forward (the
     * direction John's report measured) must take the SAME number of ticks as Slanted OFF, not
     * noticeably more -- OFF's own real tick count for this exact distance is the honest
     * baseline, not an arbitrary constant.
     */
    @Test
    void forwardCrossingTakesTheSameTicksAsSlantedOff() {
        Ramp ramp = realSandstoneRamp();
        WalkResult on = walk(ramp.tiledAcrossZ(1), 102.2, 0, 0, 105.6, new Vec3(0.2, 0, 0));

        VoxelShape off102 = Block.box(0, 0, 0, 16, 4, 16).move(102, 0, 0);
        VoxelShape off103 = Block.box(0, 0, 0, 16, 8, 16).move(103, 0, 0);
        VoxelShape off104 = Block.box(0, 0, 0, 16, 12, 16).move(104, 0, 0);
        VoxelShape offStone = Block.box(0, 0, 0, 16, 16, 16).move(105, 0, 0);
        WalkResult off = walk(List.of(off102, off103, off104, offStone), 102.2, 0, 0, 105.6, new Vec3(0.2, 0, 0));

        assertTrue(!on.stalled(), "Slanted ON must not stall crossing the real ramp");
        assertEquals(off.ticks(), on.ticks(),
                "Slanted ON took " + on.ticks() + " ticks to cross the real 4/8/12-into-stone ramp"
                        + " vs Slanted OFF's " + off.ticks() + " ticks for the identical distance --"
                        + " before this round's fix this was 28 vs 17");
        assertEquals(0, on.longestSlowStreak(),
                "no consecutive-tick stutter (a run of ticks each advancing under half the"
                        + " intended step) should remain -- before the fix this was a 15-16-tick streak");
    }

    @Test
    void reverseCrossingDoesNotStall() {
        Ramp ramp = realSandstoneRamp();
        // Starts resting on the stone block's own top (1.0 block) -- not y=0, which would start
        // the player embedded in solid ground and produce meaningless collision results.
        WalkResult reverse = walk(ramp.tiledAcrossZ(1), 105.6, 0, 1.0, 102.2, new Vec3(-0.2, 0, 0));

        assertTrue(!reverse.stalled(), "walking the ramp in reverse (descending) must not stall");
        assertEquals(0, reverse.longestSlowStreak(), "no stutter streak walking the ramp in reverse");
    }

    @Test
    void diagonalCrossingDoesNotStall() {
        Ramp ramp = realSandstoneRamp();
        // Tiled 3-wide in Z so a genuinely diagonal path has real collision coverage to drift
        // into, not just the single-Z-row footprint the forward/reverse checks use.
        WalkResult diagonal = walk(ramp.tiledAcrossZ(3), 102.2, 1, 0, 105.6, new Vec3(0.14, 0, 0.1));

        assertTrue(!diagonal.stalled(), "a diagonal path across the ramp must not stall");
        assertTrue(diagonal.longestSlowStreak() <= 2,
                "at most a couple of brief, isolated slow ticks are tolerated for a genuinely"
                        + " diagonal path (never purely axis-aligned with any single row's risers) --"
                        + " not a sustained stutter streak; measured " + diagonal.longestSlowStreak());
    }

    /**
     * A gentle, non-crest slope (layers 8/9/10, no FULL-override full-block transition) must move
     * exactly as smoothly as it always did -- this round's fix must not regress the common case
     * while fixing the crest edge case.
     */
    @Test
    void nonCrestGentleSlopeControlIsUnaffected() {
        double c1 = SharedCornerMath.junctionHeight(SharedCornerMath.Cell.of(8), SharedCornerMath.Cell.of(9),
                SharedCornerMath.Cell.of(8), SharedCornerMath.Cell.of(9)).orElseThrow();
        double c2 = SharedCornerMath.junctionHeight(SharedCornerMath.Cell.of(9), SharedCornerMath.Cell.of(10),
                SharedCornerMath.Cell.of(9), SharedCornerMath.Cell.of(10)).orElseThrow();
        VoxelShape g200 = SlantedRampShapes.build(Anchor.FLOOR, cellCorners(8, c1), 8).move(200, 0, 0);
        VoxelShape g201 = SlantedRampShapes.build(Anchor.FLOOR, cellCorners(c1, c2), 9).move(201, 0, 0);
        VoxelShape g202 = SlantedRampShapes.build(Anchor.FLOOR, cellCorners(c2, 10), 10).move(202, 0, 0);
        VoxelShape g203 = Block.box(0, 0, 0, 16, 10, 16).move(203, 0, 0);

        WalkResult control = walk(List.of(g200, g201, g202, g203), 200.2, 0, 0, 203.6, new Vec3(0.2, 0, 0));

        assertTrue(!control.stalled(), "a gentle non-crest slope must not stall");
        assertEquals(0, control.longestSlowStreak(), "a gentle non-crest slope must show no stutter streak");
    }

    /**
     * No sinking: after crossing uphill, the player's resting Y must match the real top of the
     * surface they end on -- the full stone block's own top (1.0 block), not something below it.
     * Forward (climbing) only: this harness models vanilla's real HORIZONTAL step-up collision
     * resolution ({@link RealMovementStepUpSimulator}), not gravity/falling -- a reverse
     * (descending) walk has nothing pulling the player DOWN onto a lower surface here, so it
     * would float at its starting height regardless of any real "sinking" question, which is a
     * different vanilla mechanism this round's fix does not touch.
     */
    @Test
    void crossingTheRampDoesNotEndWithThePlayerSunkBelowTheRealSurface() {
        Ramp ramp = realSandstoneRamp();
        WalkResult forward = walk(ramp.tiledAcrossZ(1), 102.2, 0, 0, 105.6, new Vec3(0.2, 0, 0));
        assertEquals(1.0, forward.finalY(), 1e-6,
                "after crossing onto the stone block, the player's resting Y must be exactly its"
                        + " real top (1.0 block) -- not sunk below it");
    }
}
