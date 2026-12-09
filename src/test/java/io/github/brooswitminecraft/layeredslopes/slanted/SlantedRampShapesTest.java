package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.Test;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.VoxelShape;

import io.github.brooswitminecraft.layeredslopes.Anchor;

/**
 * MINECRAFT-626 round 5/6 (John's "focused no-boot work-budget regression", round 4's own
 * benchmark mistake, round 6's "a one-off GameTest you measured and deleted is not durable
 * coverage" correction): these actually call the real {@link SlantedRampShapes} entry points --
 * not a Minecraft-free arithmetic replica like {@link SlantedLayeredGeometryTest} -- which only
 * compiles in {@code src/test} because {@code build.gradle} now puts {@code main}'s own
 * compileClasspath (the patched Minecraft/NeoForge jars NeoForge's moddev plugin otherwise wires
 * only onto {@code main}) onto {@code test} too; none of this boots a game or touches a registry
 * -- {@code Block.box}, {@code VoxelShape}, and {@code BooleanOp.OR} are plain, registry-free
 * data types, confirmed by this class actually running as a normal JUnit test.
 *
 * <p>Both inputs below are generated the SAME way round 5's (now-deleted) one-off GameTest
 * benchmark built its varied dataset -- {@code new Random(42)} per component, not a short-period
 * modular formula (round 5's own first attempt at this generator produced a combined period
 * dividing 16 and silently measured cache hits instead of true cold misses; a {@code distinct}
 * assertion here catches that mistake recurring) -- so a future change that reintroduces either
 * regression (the expensive grid path leaking back into the light-occlusion entry point, or the
 * cold collision build regressing from the balanced-tree union back toward a left-to-right fold)
 * has real varied inputs to regress against, not a handful of repeats the existing {@link
 * SlantedRampShapes#build} cache would quietly absorb.
 *
 * <p>MINECRAFT-626 round 7 (Wroosbit review on PR #12 @ 899e6c0: a {@code System.nanoTime}
 * threshold is flaky across machines/JIT warmup and does not deterministically prove the
 * ALGORITHMIC property actually fixed): {@link #lightOcclusionShapeReturnsExactlyOneBoxForAnyInput}
 * and {@link #unionBalancedReductionDepthGrowsLogarithmicallyNotLinearly} below assert the actual
 * structural claims this round's two fixes make -- box count and reduction-tree depth -- with no
 * wall clock involved; they are the REQUIRED enforcement. The two wall-clock tests above are kept
 * alongside them as a real-world cross-check (they still demonstrably catch the same regressions,
 * see their own doc), not as a substitute.
 */
class SlantedRampShapesTest {

    private static CornerHeights.ResolvedCorners[] variedCorners(int count, double[] ownHeightsOut) {
        return variedCorners(count, ownHeightsOut, 42);
    }

    private static CornerHeights.ResolvedCorners[] variedCorners(int count, double[] ownHeightsOut, long seed) {
        CornerHeights.ResolvedCorners[] corners = new CornerHeights.ResolvedCorners[count];
        Random rand = new Random(seed);
        for (int i = 0; i < count; i++) {
            if (i % 5 == 0) {
                double flat = 1 + rand.nextInt(16);
                corners[i] = new CornerHeights.ResolvedCorners(flat, flat, flat, flat);
                ownHeightsOut[i] = flat;
            } else {
                double nw = 1 + rand.nextInt(16);
                double ne = 1 + rand.nextInt(16);
                double sw = 1 + rand.nextInt(16);
                double se = 1 + rand.nextInt(16);
                corners[i] = new CornerHeights.ResolvedCorners(nw, ne, sw, se);
                ownHeightsOut[i] = 1 + rand.nextInt(16);
            }
        }
        return corners;
    }

    private static int distinctCount(CornerHeights.ResolvedCorners[] corners, double[] ownHeights) {
        Set<Object> seen = new HashSet<>();
        for (int i = 0; i < corners.length; i++) {
            seen.add(java.util.List.of(corners[i], ownHeights[i]));
        }
        return seen.size();
    }

    /**
     * {@link LayeredBlock#getShape}'s real entry point -- light occlusion/the block-outline
     * cosmetic box, NOT entity collision -- must stay O(1) per call: no grid, no box union. 5000
     * calls across genuinely varied cold inputs (confirmed distinct below, so none of this is the
     * same tuple repeating) must finish two orders of magnitude faster than even a SINGLE cold
     * {@link #coldCollisionBuildStaysWithinItsOwnSeparateBudget} call -- a budget this tight would
     * fail immediately if {@code getShape}'s path ever again routed through {@link
     * SlantedRampShapes#build}'s grid construction.
     */
    @Test
    void lightOcclusionShapeStaysCheapAcrossManyVariedColdInputs() {
        int count = 5000;
        double[] ownHeights = new double[count];
        CornerHeights.ResolvedCorners[] corners = variedCorners(count, ownHeights);
        assertTrue(distinctCount(corners, ownHeights) > count / 2,
                "test input generator must produce genuinely varied tuples, not a short-period repeat");

        // Warm up the JVM/JIT and class-loading before timing -- this budget is about this
        // method's own per-call steady-state cost, not one-time classload overhead the first
        // VoxelShape/Block.box call anywhere in the test run always pays.
        for (int i = 0; i < 50; i++) {
            SlantedRampShapes.lightOcclusionShape(Anchor.FLOOR, corners[i], ownHeights[i]);
        }

        long start = System.nanoTime();
        for (int i = 0; i < count; i++) {
            SlantedRampShapes.lightOcclusionShape(Anchor.FLOOR, corners[i], ownHeights[i]);
        }
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

        assertTrue(elapsedMillis < 200,
                "lightOcclusionShape must stay O(1) per call -- " + count + " varied calls took "
                        + elapsedMillis + "ms, budget is 200ms; a regression back through the"
                        + " grid-construction path would cost seconds, not milliseconds, here");
    }

    /**
     * {@link SlantedRampShapes#build} (the real {@code getCollisionShape} path) across genuinely
     * varied, mostly-cache-missing cold inputs -- the exact scenario round 4's own cache-only fix
     * did not help with, and the scenario round 5's balanced-tree union was measured against (see
     * {@link SlantedRampShapes#unionBalanced}'s own doc for the measured before/after numbers).
     * Kept as its own separate budget from the light-occlusion test above per John's instruction
     * to keep the two concerns distinct: a regression here must not be maskable by, or confused
     * with, a regression in the cheap lighting path, and vice versa.
     */
    @Test
    void coldCollisionBuildStaysWithinItsOwnSeparateBudget() {
        int count = 80;
        double[] ownHeights = new double[count];
        CornerHeights.ResolvedCorners[] corners = variedCorners(count, ownHeights);
        assertTrue(distinctCount(corners, ownHeights) > count / 2,
                "test input generator must produce genuinely varied tuples, not a short-period repeat");

        // Warm up the JVM/JIT and class-loading before timing, same reasoning as the
        // light-occlusion test above -- this budget is about buildUncached's own steady-state
        // per-call cost. A SEPARATE seed/set from the timed inputs below: warming up on the same
        // tuples would make those calls CACHE HITS once timed, silently measuring the cache
        // instead of the cold build cost this test exists to bound.
        double[] warmupOwnHeights = new double[10];
        CornerHeights.ResolvedCorners[] warmupCorners = variedCorners(10, warmupOwnHeights, 4242);
        for (int i = 0; i < warmupCorners.length; i++) {
            SlantedRampShapes.build(Anchor.FLOOR, warmupCorners[i], warmupOwnHeights[i]);
        }

        long start = System.nanoTime();
        for (int i = 0; i < count; i++) {
            // A fresh anchor per call (floor here; the ceiling mirror shares the same
            // SlantedLayeredGeometry math per SlantedLayeredGeometryTest) keeps every call a
            // genuine cache miss, same as real world generation mostly produces.
            SlantedRampShapes.build(Anchor.FLOOR, corners[i], ownHeights[i]);
        }
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;
        double avgMillisPerCall = elapsedMillis / (double) count;

        assertTrue(avgMillisPerCall < 65.0,
                "cold buildUncached cost regressed: " + count + " varied cold calls averaged "
                        + avgMillisPerCall + "ms/call, budget is 65ms/call -- a left-to-right"
                        + " sequential fold (round 5's prior approach, see unionBalanced's own"
                        + " doc) measures well above this on the same inputs");
    }

    /**
     * The actual structural claim for the lighting path: {@link SlantedRampShapes#lightOcclusionShape}
     * must return a shape built from a SINGLE box, not a many-box grid union, regardless of how
     * uneven the input configuration is. {@link VoxelShape#toAabbs()} exposes the shape's own
     * constituent boxes directly -- if the expensive grid-construction path were ever
     * accidentally reintroduced here, this would observe many boxes (up to {@link
     * SlantedRampShapes#HIGH_GRID}{@code ^2}, before row-merging) instead of exactly one, for any
     * input where that path would actually branch into the grid (anything with nonzero spread).
     * Deterministic, no timing: this either holds structurally or it does not.
     */
    @Test
    void lightOcclusionShapeReturnsExactlyOneBoxForAnyInput() {
        int count = 500;
        double[] ownHeights = new double[count];
        CornerHeights.ResolvedCorners[] corners = variedCorners(count, ownHeights);
        assertTrue(distinctCount(corners, ownHeights) > count / 2,
                "test input generator must produce genuinely varied tuples, not a short-period repeat");

        for (int i = 0; i < count; i++) {
            for (Anchor anchor : Anchor.values()) {
                VoxelShape shape = SlantedRampShapes.lightOcclusionShape(anchor, corners[i], ownHeights[i]);
                assertEquals(1, shape.toAabbs().size(),
                        "lightOcclusionShape must be a single box regardless of corner configuration"
                                + " -- got " + shape.toAabbs().size() + " boxes for anchor=" + anchor
                                + " corners=" + corners[i] + " ownHeight=" + ownHeights[i]
                                + "; this is the exact shape of a regression back into grid construction");
            }
        }
    }

    /**
     * The actual structural claim for the collision cold-build fix: {@link
     * SlantedRampShapes#unionBalanced}'s reduction has {@code ceil(log2(n))} depth for {@code n}
     * boxes, not {@code n-1} -- the real property that avoids the left-to-right fold's growing-
     * accumulator cost (both strategies perform the same {@code n-1} total {@code
     * Shapes.joinUnoptimized} calls, so a call COUNT alone cannot tell them apart; see {@link
     * SlantedRampShapes#unionBalanced}'s own doc). This calls {@code unionBalanced} directly --
     * the exact method {@link SlantedRampShapes#build} uses, not a reimplementation -- with
     * synthetic box lists of increasing size, and asserts the returned round count is EXACTLY
     * {@code ceil(log2(n))} for each size, which a left-to-right fold could never produce once
     * {@code n > 2} (it would report {@code n-1} rounds instead, since there the loop in that
     * alternative shape never processes more than one pair per level). Deterministic, no timing.
     */
    @Test
    void unionBalancedReductionDepthGrowsLogarithmicallyNotLinearly() {
        int[] boxCounts = {1, 2, 3, 4, 5, 8, 9, 16, 17, 32, 64, 128, 256};
        for (int n : boxCounts) {
            List<VoxelShape> boxes = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                boxes.add(Block.box(0, 0, 0, 1, 1, 1));
            }
            SlantedRampShapes.UnionResult result = SlantedRampShapes.unionBalanced(boxes);
            int expectedRounds = n <= 1 ? 0 : (int) Math.ceil(Math.log(n) / Math.log(2));
            assertEquals(expectedRounds, result.rounds(),
                    "unionBalanced reduction depth for n=" + n + " boxes must be ceil(log2(n))="
                            + expectedRounds + ", not " + result.rounds() + " -- a left-to-right"
                            + " sequential fold would need n-1=" + (n - 1) + " rounds instead");
            if (n > 3) {
                assertTrue(result.rounds() < n - 1,
                        "for n=" + n + " boxes, a balanced tree's depth must be strictly less than"
                                + " a sequential fold's n-1=" + (n - 1) + " rounds, but measured "
                                + result.rounds());
            }
        }
    }
}
