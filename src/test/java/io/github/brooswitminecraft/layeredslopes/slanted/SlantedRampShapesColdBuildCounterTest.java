package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.github.brooswitminecraft.layeredslopes.Anchor;

/**
 * MINECRAFT-626 round 11: the actual mechanism behind {@code
 * SlantedRampShapes#drainColdBuildNanosThisTick} -- the per-tick diagnostic {@code
 * LayeredSlopesMod} reads once per server tick (see both classes' own doc) -- without needing a
 * real server tick or a boot: calling the real, public {@link SlantedRampShapes#build} directly
 * and reading the real counter it feeds.
 */
class SlantedRampShapesColdBuildCounterTest {

    @Test
    void coldMissesAccumulateAndDrainResetsToZero() {
        // Drain first so an earlier test class's leftover accumulation (this counter is a
        // shared static, and Gradle's `test` task normally runs one JVM for the whole suite)
        // doesn't leak into this assertion.
        SlantedRampShapes.drainColdBuildNanosThisTick();

        CornerHeights.ResolvedCorners corners = new CornerHeights.ResolvedCorners(2, 9, 5, 14);
        SlantedRampShapes.build(Anchor.FLOOR, corners, 7);
        long afterOneColdCall = SlantedRampShapes.drainColdBuildNanosThisTick();

        assertTrue(afterOneColdCall > 0,
                "a genuine cache miss must record a nonzero amount of cold-build time");

        long afterDraining = SlantedRampShapes.drainColdBuildNanosThisTick();
        assertEquals(0L, afterDraining,
                "draining must reset the counter to zero, not just read it");
    }

    @Test
    void cacheHitsDoNotAccumulateColdBuildTime() {
        SlantedRampShapes.drainColdBuildNanosThisTick();

        CornerHeights.ResolvedCorners corners = new CornerHeights.ResolvedCorners(3, 11, 6, 15);
        SlantedRampShapes.build(Anchor.FLOOR, corners, 8); // cold -- populates the cache
        SlantedRampShapes.drainColdBuildNanosThisTick(); // discard that one cold miss's time

        for (int i = 0; i < 20; i++) {
            SlantedRampShapes.build(Anchor.FLOOR, corners, 8); // same tuple every time -- all hits
        }
        long afterTwentyRepeats = SlantedRampShapes.drainColdBuildNanosThisTick();

        assertEquals(0L, afterTwentyRepeats,
                "repeated cache HITS for the exact same tuple must not add to the cold-build"
                        + " counter -- this diagnostic is specifically about COLD (cache-miss) cost,"
                        + " which is what actually scales with how much unvisited terrain an entity"
                        + " is touching, not raw call volume");
    }
}
