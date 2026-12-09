package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.github.brooswitminecraft.layeredslopes.Anchor;

/**
 * MINECRAFT-626 round 11/12: the actual mechanism behind {@link SlantedRampShapes#beginServerTick}/
 * {@link SlantedRampShapes#currentTickColdBuildNanos} -- the per-tick diagnostic {@code
 * LayeredSlopesMod} drives once per real server tick (see both classes' own doc) -- without
 * needing a real server tick or a boot: calling the real, public {@link SlantedRampShapes#build}
 * directly (on this test's own thread and, separately, on a genuinely different thread) and
 * reading the real counter it feeds.
 *
 * <p>Round 12 (self-review on PR #14 @ 482b9e8): the first version of this counter was a single
 * process-wide total, written by whatever thread happened to build a shape and read/reset at
 * tick-end -- not actually attributable to one server tick. {@link
 * #coldBuildsFromAnotherThreadAreNotAttributedToThisTick} and {@link
 * #beginServerTickResetsTheWindowRegardlessOfThePriorTicksTotal} are the two NEW tests directly
 * covering what round 12 fixed: thread attribution, and a provable per-tick window boundary.
 *
 * <p>Round 13 (self-review on PR #14 @ 29e5f7f): even with both of those fixes, a cold build
 * whose start and finish straddle a {@link SlantedRampShapes#beginServerTick} reset would still
 * get charged wholly to whichever tick happened to be current when it finished. {@link
 * #coldBuildsSpanningATickBoundaryAreExcludedNotMisattributed} and {@link
 * #nonStraddlingColdBuildsStillAttributeNormally} cover the fix -- see {@link
 * SlantedRampShapes#attributeColdBuildTime}'s own doc for why these construct the straddled
 * end-state directly rather than racing real threads.
 *
 * <p>Round 14 (self-review on PR #14 @ 7b4f257): the mirror gap -- real, correctly-attributed
 * cold-build time that nothing ever reads before the next reset was still silently erased. {@link
 * #unreadColdBuildTimeFromBeforeThisTicksResetIsExcludedNotSilentlyErased} covers the fix.
 */
class SlantedRampShapesColdBuildCounterTest {

    @Test
    void coldMissesOnTheRecordedThreadAccumulateIntoTheCurrentTick() {
        SlantedRampShapes.beginServerTick(); // records THIS (the test) thread, resets to 0

        // Non-integer corner values: every other test in this suite uses plain integers (0-16),
        // so this is guaranteed to be a genuine cache miss regardless of execution order, not an
        // accidental hit against some other test's tuple in the shared static CACHE.
        CornerHeights.ResolvedCorners corners = new CornerHeights.ResolvedCorners(2.1001, 9.1002, 5.1003, 14.1004);
        SlantedRampShapes.build(Anchor.FLOOR, corners, 7.1005); // cold miss, on the recorded thread
        long afterOneColdCall = SlantedRampShapes.currentTickColdBuildNanos();

        assertTrue(afterOneColdCall > 0,
                "a genuine cache miss on the thread beginServerTick recorded must accumulate a"
                        + " nonzero amount of cold-build time into the current tick's window");
    }

    @Test
    void cacheHitsDoNotAccumulateColdBuildTime() {
        SlantedRampShapes.beginServerTick();

        CornerHeights.ResolvedCorners corners = new CornerHeights.ResolvedCorners(3.2001, 11.2002, 6.2003, 15.2004);
        SlantedRampShapes.build(Anchor.FLOOR, corners, 8.2005); // cold -- populates the cache
        SlantedRampShapes.beginServerTick(); // start a fresh window, discarding that one miss

        for (int i = 0; i < 20; i++) {
            SlantedRampShapes.build(Anchor.FLOOR, corners, 8.2005); // same tuple every time -- all hits
        }
        long afterTwentyRepeats = SlantedRampShapes.currentTickColdBuildNanos();

        assertEquals(0L, afterTwentyRepeats,
                "repeated cache HITS for the exact same tuple must not add to the cold-build"
                        + " counter -- this diagnostic is specifically about COLD (cache-miss) cost,"
                        + " which is what actually scales with how much unvisited terrain an entity"
                        + " is touching, not raw call volume");
    }

    /**
     * The round-12 thread-attribution fix, directly exercised: a cold build that happens on a
     * DIFFERENT real thread than the one {@link SlantedRampShapes#beginServerTick} most recently
     * recorded (simulating a lighting/chunk-render worker, or any other non-main-thread caller)
     * must NOT be counted toward the current tick's window -- exactly the flaw the self-review
     * found in round 11's first version, where any thread's cold-build time landed in the same
     * ambient total.
     */
    @Test
    void coldBuildsFromAnotherThreadAreNotAttributedToThisTick() throws InterruptedException {
        SlantedRampShapes.beginServerTick(); // records THIS thread as "the tick thread"

        CornerHeights.ResolvedCorners corners = new CornerHeights.ResolvedCorners(1.3001, 10.3002, 4.3003, 13.3004);
        Thread otherThread = new Thread(() ->
                SlantedRampShapes.build(Anchor.FLOOR, corners, 6.3005)); // a genuine cold miss, off-thread
        otherThread.start();
        otherThread.join();

        long afterOffThreadColdBuild = SlantedRampShapes.currentTickColdBuildNanos();

        assertEquals(0L, afterOffThreadColdBuild,
                "a cold build on a thread OTHER than the one beginServerTick recorded must not be"
                        + " attributed to the current tick -- this is the exact round-11 flaw round"
                        + " 12 fixed (a process-wide counter written by any thread, read at tick-end)");
    }

    /**
     * The round-12 tick-window-scoping fix: {@link SlantedRampShapes#beginServerTick} must reset
     * the window to zero regardless of how large the PRIOR tick's accumulated total was --
     * proving the measurement is a real per-tick boundary, not a running total that merely gets
     * occasionally read.
     */
    @Test
    void beginServerTickResetsTheWindowRegardlessOfThePriorTicksTotal() {
        SlantedRampShapes.beginServerTick();
        CornerHeights.ResolvedCorners corners = new CornerHeights.ResolvedCorners(0.4001, 16.0, 8.4002, 12.4003);
        SlantedRampShapes.build(Anchor.FLOOR, corners, 3.4004); // cold -- a real, nonzero prior total
        assertTrue(SlantedRampShapes.currentTickColdBuildNanos() > 0,
                "sanity check: the prior tick's window must be genuinely nonzero, or the reset"
                        + " below doesn't prove anything");

        SlantedRampShapes.beginServerTick(); // the next tick's boundary
        assertEquals(0L, SlantedRampShapes.currentTickColdBuildNanos(),
                "beginServerTick must reset the window to zero for the new tick, regardless of"
                        + " how much cold-build time the PREVIOUS tick accumulated");
    }

    /**
     * MINECRAFT-626 round 13 (self-review on PR #14 @ 29e5f7f): a cold build whose start and
     * finish straddle a {@link SlantedRampShapes#beginServerTick} reset must not be silently
     * charged wholly to whichever tick happened to be current when it finished. Investigated
     * (see {@code SlantedRampShapes#COLD_BUILD_NANOS_THIS_TICK}'s own doc) whether this can
     * happen via genuine same-thread reentrancy -- it cannot, since {@code build}'s cold path has
     * no yield point and {@code beginServerTick} is only ever invoked by the thread currently
     * running the server's own tick loop -- so this test constructs the ALREADY-STRADDLED
     * end-state directly (the same thread, but the tick generation has moved on since this
     * build's own start) via {@link SlantedRampShapes#attributeColdBuildTime} -- the exact
     * decision method {@link SlantedRampShapes#build}'s cold-miss path calls -- rather than
     * attempting to reproduce the race through real timing, which (per that investigation) isn't
     * actually how this scenario arises in the first place.
     */
    @Test
    void coldBuildsSpanningATickBoundaryAreExcludedNotMisattributed() {
        SlantedRampShapes.beginServerTick(); // tick N: records this thread, generation G
        long startGeneration = SlantedRampShapes.currentGeneration(); // snapshot G, as build() would

        SlantedRampShapes.beginServerTick(); // tick N+1 begins BEFORE this "build" is attributed --
        // the exact straddle: this build's own start-generation (G) is now stale.

        SlantedRampShapes.attributeColdBuildTime(123_456_789L, Thread.currentThread(), startGeneration);

        assertEquals(0L, SlantedRampShapes.currentTickColdBuildNanos(),
                "a boundary-crossing build's time must NOT be added to the new tick's total --"
                        + " that would misattribute it to a tick it doesn't cleanly belong to");
        assertEquals(1L, SlantedRampShapes.currentTickBoundaryCrossingCount(),
                "a boundary-crossing build must be visibly counted as excluded, not silently"
                        + " dropped with no trace and not silently folded into the wrong tick");
    }

    /** The ordinary (non-straddling) case must still work after the round-13 refactor: same thread, same generation, counts normally. */
    @Test
    void nonStraddlingColdBuildsStillAttributeNormally() {
        SlantedRampShapes.beginServerTick();
        long startGeneration = SlantedRampShapes.currentGeneration();

        SlantedRampShapes.attributeColdBuildTime(50_000_000L, Thread.currentThread(), startGeneration);

        assertEquals(50_000_000L, SlantedRampShapes.currentTickColdBuildNanos(),
                "a build that starts and finishes within the SAME generation must still be added"
                        + " to the current tick's total, same as before the round-13 refactor");
        assertEquals(0L, SlantedRampShapes.currentTickBoundaryCrossingCount(),
                "a non-straddling build must not be counted as a boundary crossing");
    }

    /**
     * MINECRAFT-626 round 14 (self-review on PR #14 @ 7b4f257): the mirror image of round 13's
     * gap. Simulates another mod's {@code Pre} listener running BEFORE this class's own {@link
     * SlantedRampShapes#beginServerTick} in the SAME {@code Pre} dispatch (the exact
     * listener-ordering mechanism {@code SlantedRampShapes#COLD_BUILD_NANOS_THIS_TICK}'s own doc
     * identifies) -- that sibling listener's cold build completes ENTIRELY within the prior
     * generation (its own start/finish generations match, so round 13's own check does NOT flag
     * it), and is correctly added to the counter for that prior generation. The gap this round
     * fixes: if nothing ever read that counter before THIS class's own {@code beginServerTick}
     * then runs for the new tick, the old fix would have silently zeroed it away with no record.
     */
    @Test
    void unreadColdBuildTimeFromBeforeThisTicksResetIsExcludedNotSilentlyErased() {
        SlantedRampShapes.beginServerTick(); // tick N begins; nothing has read its total yet

        // Simulates a SIBLING Pre listener's own cold build landing in tick N's bucket, entirely
        // within generation N (both its start and finish generation match -- not a round-13
        // straddle), via the exact real production method a genuine cold build would call.
        long siblingGeneration = SlantedRampShapes.currentGeneration();
        SlantedRampShapes.attributeColdBuildTime(77_000_000L, Thread.currentThread(), siblingGeneration);

        // Nothing (no Post, no anything) reads currentTickColdBuildNanos() for tick N before the
        // NEXT Pre fires -- the exact gap the self-review found.
        SlantedRampShapes.beginServerTick(); // tick N+1 begins

        assertEquals(0L, SlantedRampShapes.currentTickColdBuildNanos(),
                "tick N+1 starts clean regardless of what happened in tick N");
        assertEquals(1L, SlantedRampShapes.currentTickBoundaryCrossingCount(),
                "tick N's real, correctly-attributed 77ms that nothing ever read must be visibly"
                        + " counted as excluded when it is erased by the next reset -- NOT silently"
                        + " discarded with no trace, which is exactly what the pre-round-14 code did");
    }
}
