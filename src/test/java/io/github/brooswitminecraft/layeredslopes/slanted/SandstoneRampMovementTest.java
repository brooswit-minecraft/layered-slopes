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
 * transitioning into full stone -- walked with a real vanilla-size player AABB through VANILLA'S
 * OWN real step-up algorithm ({@link RealMovementStepUpSimulator}, reflection into {@code
 * Entity}'s real private static helpers, not a reimplementation).
 *
 * <p>Round 16 (John's implementation direction): the fix shipped here is the configurable
 * collision grid resolution ({@link SlantedSlopesConfig#collisionGridSize}, default {@value
 * SlantedSlopesConfig#DEFAULT_COLLISION_GRID_SIZE}), not round 15's riser-merge alone -- see
 * {@link #gridSizeComparisonAcrossBothAxes} for the real measured comparison across grid sizes
 * 2/3/4 (and the original fixed {@code 16}, with and without the round-15 merge) that justified
 * this. That comparison surfaced a real gap round 15's merge alone did not cover: it only merges
 * consecutive COLUMNS within one Z-row, so it helps an X-rising climb but does nothing for a
 * Z-rising one -- confirmed by measuring a Z-rising ramp built FRESH from the real production
 * code (never by rotating already-built X-axis boxes, which would not actually exercise the real
 * corner-resolution/grid-decomposition code path for a Z-oriented configuration) and finding the
 * SAME 40-tick stutter streak the merge-only fix left completely unaddressed. The configurable
 * grid, being a uniform resolution change rather than a directional merge, fixes both axes
 * identically.
 *
 * <p>Round 17 (John's decision, after round 16 found the coarse grids that fix movement ALL fail
 * the existing broad-sweep fidelity guard on degenerate single-cell configurations -- flat
 * corners against a sharply different {@code ownHeight} -- while the grids that satisfy that
 * guard bring back some of the original stutter): {@link SlantedRampShapes#effectiveGrid} escalates
 * ONLY the one cell whose own spread risks the guard, past the configured default, using a cheap
 * per-cell check (no sweep) rather than a sampling pass. Round 15's merge is no longer relied on
 * in production (it is not just inert at the coarse default -- a real measurement found it
 * actively WORSENS an escalated cell's own deviation, see {@link SlantedRampShapes#buildUncached}'s
 * own doc); {@link #gridSizeComparisonAcrossBothAxes} still exercises it directly for comparison,
 * and {@link #escalatedCellDoesNotIntroduceATransitionSnag} confirms the escalation itself (and the
 * boundary between an escalated cell and its normal neighbors) does not reintroduce a snag.
 *

 * <p>Every forward/non-crest check below centers the player's Z position within the single
 * 1-block-wide cell footprint (Z=0.5, not Z=0) -- an earlier version of this suite started the
 * player's 0.6-wide AABB AT the cell's own Z edge, so half the player's real footprint had no
 * collision coverage at all. Centering was required to even see the true severity of the
 * original bug: the SAME scenario measured a 40-tick stutter streak when centered, not the
 * 15-16-tick streak an edge-biased sample happened to show.
 */
class SandstoneRampMovementTest {

    @BeforeAll
    static void bootstrap() {
        VanillaRegistryBootstrap.ensure();
    }

    private static CornerHeights.ResolvedCorners cellCornersX(double westEdge, double eastEdge) {
        return new CornerHeights.ResolvedCorners(westEdge, eastEdge, westEdge, eastEdge);
    }

    private static CornerHeights.ResolvedCorners cellCornersZ(double northEdge, double southEdge) {
        return new CornerHeights.ResolvedCorners(northEdge, northEdge, southEdge, southEdge);
    }

    private static double junctionOf(int a, int b) {
        return SharedCornerMath.junctionHeight(SharedCornerMath.Cell.of(a), SharedCornerMath.Cell.of(b),
                SharedCornerMath.Cell.of(a), SharedCornerMath.Cell.of(b)).orElseThrow();
    }

    private static double junctionWithFull(int a) {
        return SharedCornerMath.junctionHeight(SharedCornerMath.Cell.of(a), SharedCornerMath.Cell.FULL_BLOCK,
                SharedCornerMath.Cell.of(a), SharedCornerMath.Cell.FULL_BLOCK).orElseThrow();
    }

    private record WalkResult(int ticks, double finalX, double finalZ, double finalY, boolean stalled, int longestSlowStreak) {
    }

    private static WalkResult walk(List<VoxelShape> shapes, double startX, double startZ, double startY,
            Vec3 desiredPerTick, boolean alongX, double distance) {
        AABB[] holder = {RealMovementStepUpSimulator.playerAabb(startX, startZ).move(0, startY, 0)};
        double x = startX;
        double z = startZ;
        int ticks = 0;
        boolean stalled = false;
        int longestSlowStreak = 0;
        int currentSlowStreak = 0;
        double slowThreshold = Math.hypot(desiredPerTick.x, desiredPerTick.z) * 0.5;
        double endExclusive = alongX ? startX + distance : startZ + distance;
        while ((alongX ? x < endExclusive : z < endExclusive) && ticks < 300) {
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

    /** The real X-rising 4/8/12-into-stone ramp, built via the REAL production config-default grid (not an explicit test value). */
    private static List<VoxelShape> realXRisingRampShapesAtDefaultGrid() {
        double j1 = junctionOf(4, 8);
        double j2 = junctionOf(8, 12);
        double j3 = junctionWithFull(12);
        VoxelShape c102 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersX(4, j1), 4);
        VoxelShape c103 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersX(j1, j2), 8);
        VoxelShape c104 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersX(j2, j3), 12);
        VoxelShape stone = Block.box(0, 0, 0, 16, 16, 16);
        return List.of(c102.move(102, 0, 0), c103.move(103, 0, 0), c104.move(104, 0, 0), stone.move(105, 0, 0));
    }

    /** The SAME ramp rising along Z instead -- built FRESH via the real production code with Z-oriented corners, not by rotating the X-axis boxes above. */
    private static List<VoxelShape> realZRisingRampShapesAtDefaultGrid() {
        double j1 = junctionOf(4, 8);
        double j2 = junctionOf(8, 12);
        double j3 = junctionWithFull(12);
        VoxelShape c102 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersZ(4, j1), 4);
        VoxelShape c103 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersZ(j1, j2), 8);
        VoxelShape c104 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersZ(j2, j3), 12);
        VoxelShape stone = Block.box(0, 0, 0, 16, 16, 16);
        return List.of(c102.move(0, 0, 102), c103.move(0, 0, 103), c104.move(0, 0, 104), stone.move(0, 0, 105));
    }

    private static List<VoxelShape> flatOffRampShapesAlongX() {
        VoxelShape off102 = Block.box(0, 0, 0, 16, 4, 16).move(102, 0, 0);
        VoxelShape off103 = Block.box(0, 0, 0, 16, 8, 16).move(103, 0, 0);
        VoxelShape off104 = Block.box(0, 0, 0, 16, 12, 16).move(104, 0, 0);
        VoxelShape offStone = Block.box(0, 0, 0, 16, 16, 16).move(105, 0, 0);
        return List.of(off102, off103, off104, offStone);
    }

    /**
     * The real production default (collision grid resolution {@link
     * SlantedSlopesConfig#DEFAULT_COLLISION_GRID_SIZE}) must cross the real ramp in the SAME
     * number of ticks as Slanted OFF, centered in the fixture, not noticeably more.
     */
    @Test
    void forwardCrossingAtTheConfigDefaultTakesTheSameTicksAsSlantedOff() {
        WalkResult on = walk(realXRisingRampShapesAtDefaultGrid(), 102.2, 0.5, 0, new Vec3(0.2, 0, 0), true, 3.4);
        WalkResult off = walk(flatOffRampShapesAlongX(), 102.2, 0.5, 0, new Vec3(0.2, 0, 0), true, 3.4);

        assertTrue(!on.stalled(), "Slanted ON must not stall crossing the real ramp");
        assertEquals(off.ticks(), on.ticks(),
                "Slanted ON (config-default grid) took " + on.ticks() + " ticks to cross the real"
                        + " 4/8/12-into-stone ramp vs Slanted OFF's " + off.ticks() + " ticks for the"
                        + " identical distance, centered in the fixture");
        assertEquals(0, on.longestSlowStreak(), "no consecutive-tick stutter should remain at the config default");
    }

    /**
     * The SAME real production default, but climbing along Z instead of X -- the ramp rebuilt
     * fresh via the real production code with Z-oriented corners (see this class's own doc for
     * why rotating the X-axis boxes would not have actually tested this). Round 15's merge alone
     * left this direction completely unfixed (measured 45 ticks, a 40-tick stutter streak,
     * identical to the pre-round-15 X-axis bug); the config-default grid fixes it the same way it
     * fixes X.
     */
    @Test
    void forwardCrossingAlongZAtTheConfigDefaultTakesTheSameTicksAsSlantedOff() {
        WalkResult onZ = walk(realZRisingRampShapesAtDefaultGrid(), 0.5, 102.2, 0, new Vec3(0, 0, 0.2), false, 3.4);
        WalkResult offX = walk(flatOffRampShapesAlongX(), 102.2, 0.5, 0, new Vec3(0.2, 0, 0), true, 3.4);

        assertTrue(!onZ.stalled(), "Slanted ON must not stall crossing the real ramp along Z");
        assertEquals(offX.ticks(), onZ.ticks(),
                "Slanted ON (config-default grid), climbing along Z, took " + onZ.ticks() + " ticks"
                        + " to cross the real ramp vs the flat-box baseline's " + offX.ticks()
                        + " ticks for the identical distance -- before round 16, the round-15"
                        + " merge-only fix left this direction completely unfixed (45 ticks, a"
                        + " 40-tick stutter streak)");
        assertEquals(0, onZ.longestSlowStreak(), "no consecutive-tick stutter should remain climbing along Z at the config default");
    }

    /**
     * Collision height against the REAL VISUAL surface approaching the seam -- not just final
     * feet-height after landing on stone. Samples several points within the cell closest to the
     * stone transition (X104) as X approaches the seam, comparing the real collision TOP (the
     * MAX over every box actually covering that point -- {@code optimize()} can restructure a
     * union into overlapping-footprint stacked slabs, round 7's own note) against {@link
     * SlantedLayeredGeometry#heightAt}, the exact same pure function the render fan itself reads
     * (round 9/10's render/collision agreement guarantee) -- at the config-default grid.
     */
    @Test
    void collisionTracksTheVisualSurfaceApproachingTheSeamAtTheConfigDefault() {
        double j2 = junctionOf(8, 12);
        double j3 = junctionWithFull(12);
        VoxelShape cell104 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersX(j2, j3), 12);
        List<AABB> boxes = cell104.toAabbs();

        double worstDeviationSixteenths = 0;
        for (double xf = 0.5; xf < 1.0; xf += 0.05) {
            double zf = 0.5;
            double collisionTopSixteenths = collisionTopAt(boxes, xf, zf) * 16.0;
            double trueHeightSixteenths = SlantedLayeredGeometry.heightAt(xf, zf, j2, j3, j2, j3, 12);
            worstDeviationSixteenths = Math.max(worstDeviationSixteenths, Math.abs(collisionTopSixteenths - trueHeightSixteenths));
        }
        assertTrue(worstDeviationSixteenths < 2.44,
                "collision-vs-visual deviation approaching the seam (X104, several points before"
                        + " X105) must stay comfortably under round 3's own already-rejected"
                        + " LOW_GRID bound (~2.44 sixteenths); measured " + worstDeviationSixteenths);
    }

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
    void reverseCrossingDoesNotStall() {
        List<VoxelShape> shapes = realXRisingRampShapesAtDefaultGrid();
        // Starts resting on the stone block's own top (1.0 block) -- not y=0, which would start
        // the player embedded in solid ground and produce meaningless collision results. Note:
        // this harness has no gravity, so a reverse (descending) walk is not a genuine second
        // uphill test -- see forwardCrossingAlongZAtTheConfigDefaultTakesTheSameTicksAsSlantedOff
        // for that; this is still a legitimate, if easier, check that descending does not stall.
        WalkResult reverse = walk(shapes, 105.6, 0.5, 1.0, new Vec3(-0.2, 0, 0), true, -3.4);

        assertTrue(!reverse.stalled(), "walking the ramp in reverse (descending) must not stall");
        assertEquals(0, reverse.longestSlowStreak(), "no stutter streak walking the ramp in reverse");
    }

    @Test
    void diagonalCrossingDoesNotStall() {
        // Tiled 3-wide in Z so a genuinely diagonal path has real collision coverage to drift
        // into, not just the single-Z-row footprint the forward/reverse checks use.
        double j1 = junctionOf(4, 8);
        double j2 = junctionOf(8, 12);
        double j3 = junctionWithFull(12);
        VoxelShape c102 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersX(4, j1), 4);
        VoxelShape c103 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersX(j1, j2), 8);
        VoxelShape c104 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersX(j2, j3), 12);
        VoxelShape stone = Block.box(0, 0, 0, 16, 16, 16);
        List<VoxelShape> shapes = new ArrayList<>();
        for (int z = 0; z < 3; z++) {
            shapes.add(c102.move(102, 0, z));
            shapes.add(c103.move(103, 0, z));
            shapes.add(c104.move(104, 0, z));
            shapes.add(stone.move(105, 0, z));
        }

        WalkResult diagonal = walk(shapes, 102.2, 1, 0, new Vec3(0.14, 0, 0.1), true, 3.4);

        assertTrue(!diagonal.stalled(), "a diagonal path across the ramp must not stall");
        assertTrue(diagonal.longestSlowStreak() <= 2,
                "at most a couple of brief, isolated slow ticks are tolerated for a genuinely"
                        + " diagonal path (never purely axis-aligned with any single row's risers) --"
                        + " not a sustained stutter streak; measured " + diagonal.longestSlowStreak());
    }

    /**
     * A gentle, non-crest slope (layers 8/9, no FULL-override full-block transition) must move
     * exactly as smoothly as it always did, centered in the fixture -- this round's fix must not
     * regress the common case while fixing the crest edge case.
     */
    @Test
    void nonCrestGentleSlopeControlIsUnaffected() {
        double c1 = junctionOf(8, 9);
        VoxelShape g200 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersX(8, c1), 8).move(200, 0, 0);
        VoxelShape g201 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersX(c1, 9), 9).move(201, 0, 0);
        VoxelShape g202 = Block.box(0, 0, 0, 16, 9, 16).move(202, 0, 0);

        WalkResult control = walk(List.of(g200, g201, g202), 200.2, 0.5, 0, new Vec3(0.2, 0, 0), true, 1.4);

        assertTrue(!control.stalled(), "a gentle non-crest slope must not stall");
        assertEquals(0, control.longestSlowStreak(), "a gentle non-crest slope must show no stutter streak");
    }

    /**
     * No sinking: after crossing uphill, the player's resting Y must match the real top of the
     * surface they end on -- the full stone block's own top (1.0 block), not something below it.
     */
    @Test
    void crossingTheRampDoesNotEndWithThePlayerSunkBelowTheRealSurface() {
        WalkResult forward = walk(realXRisingRampShapesAtDefaultGrid(), 102.2, 0.5, 0, new Vec3(0.2, 0, 0), true, 3.4);
        assertEquals(1.0, forward.finalY(), 1e-6,
                "after crossing onto the stone block, the player's resting Y must be exactly its"
                        + " real top (1.0 block) -- not sunk below it");
    }

    /**
     * The real comparison John asked for: grid sizes 2/3/4 (round 16's actual configurable
     * values) against BOTH axes, plus the original fixed grid 16 with and without round 15's
     * merge as a reference point (not the thing being shipped). {@code mergeTolerance=0.0}
     * isolates "does the grid size ALONE fix this" from "does the round-15 merge contribute
     * anything on top of a given grid size."
     *
     * <p>Measured (see this ticket's own comments for the full table): grid 2/3/4 all cross both
     * axes in the SAME tick count as Slanted OFF, with or without the merge -- the merge is
     * inert at these coarse resolutions. The original fixed grid 16, UNMERGED, measured a 40-tick
     * stutter streak on BOTH axes (45 ticks total, vs. OFF's 17) -- worse than this round's
     * earlier, edge-biased measurement (28 ticks) found, because that measurement was not
     * centered in the fixture. Grid 16 WITH round 15's merge fixes the X axis (18 ticks) but
     * leaves Z completely unfixed (45 ticks, 40-tick streak) -- the merge only operates within
     * one Z-row's own X columns, so it cannot help a Z-oriented climb at all.
     */
    @Test
    void gridSizeComparisonAcrossBothAxes() {
        double j1 = junctionOf(4, 8);
        double j2 = junctionOf(8, 12);
        double j3 = junctionWithFull(12);
        VoxelShape stone = Block.box(0, 0, 0, 16, 16, 16);
        List<VoxelShape> offShapes = flatOffRampShapesAlongX();

        for (int grid : new int[] {2, 3, 4}) {
            for (double mergeTolerance : new double[] {0.0, SlantedRampShapes.MAX_MERGED_RISER_SIXTEENTHS}) {
                VoxelShape x102 = SlantedRampShapes.buildWithGrid(Anchor.FLOOR, cellCornersX(4, j1), 4, grid, mergeTolerance);
                VoxelShape x103 = SlantedRampShapes.buildWithGrid(Anchor.FLOOR, cellCornersX(j1, j2), 8, grid, mergeTolerance);
                VoxelShape x104 = SlantedRampShapes.buildWithGrid(Anchor.FLOOR, cellCornersX(j2, j3), 12, grid, mergeTolerance);
                List<VoxelShape> xShapes = List.of(x102.move(102, 0, 0), x103.move(103, 0, 0),
                        x104.move(104, 0, 0), stone.move(105, 0, 0));
                WalkResult xResult = walk(xShapes, 102.2, 0.5, 0, new Vec3(0.2, 0, 0), true, 3.4);

                VoxelShape z102 = SlantedRampShapes.buildWithGrid(Anchor.FLOOR, cellCornersZ(4, j1), 4, grid, mergeTolerance);
                VoxelShape z103 = SlantedRampShapes.buildWithGrid(Anchor.FLOOR, cellCornersZ(j1, j2), 8, grid, mergeTolerance);
                VoxelShape z104 = SlantedRampShapes.buildWithGrid(Anchor.FLOOR, cellCornersZ(j2, j3), 12, grid, mergeTolerance);
                List<VoxelShape> zShapes = List.of(z102.move(0, 0, 102), z103.move(0, 0, 103),
                        z104.move(0, 0, 104), stone.move(0, 0, 105));
                WalkResult zResult = walk(zShapes, 0.5, 102.2, 0, new Vec3(0, 0, 0.2), false, 3.4);

                WalkResult offResult = walk(offShapes, 102.2, 0.5, 0, new Vec3(0.2, 0, 0), true, 3.4);

                assertTrue(!xResult.stalled() && !zResult.stalled(),
                        "grid=" + grid + " mergeTolerance=" + mergeTolerance + " must not stall on either axis");
                assertEquals(offResult.ticks(), xResult.ticks(),
                        "grid=" + grid + " mergeTolerance=" + mergeTolerance + " X-axis ticks ("
                                + xResult.ticks() + ") must match Slanted OFF's (" + offResult.ticks() + ")");
                assertEquals(offResult.ticks(), zResult.ticks(),
                        "grid=" + grid + " mergeTolerance=" + mergeTolerance + " Z-axis ticks ("
                                + zResult.ticks() + ") must match Slanted OFF's (" + offResult.ticks() + ")");
            }
        }
    }

    /**
     * Round 17: the degenerate single-cell configuration round 16's sweep found exceeding the
     * fidelity guard at every movement-smooth grid (2-6) -- flat corners (0) against a fully
     * opposite {@code ownHeight} (16) -- must now pass at the production config default via
     * {@link SlantedRampShapes#effectiveGrid}'s escalation, without needing to raise the
     * configured default itself.
     */
    @Test
    void syntheticDegenerateSpikePassesTheFidelityGuardAtTheConfigDefault() {
        CornerHeights.ResolvedCorners flatCorners = new CornerHeights.ResolvedCorners(0, 0, 0, 0);
        double ownHeight = 16;

        int configuredGrid = SlantedSlopesConfig.collisionGridSize();
        int escalated = SlantedRampShapes.effectiveGrid(flatCorners, ownHeight, configuredGrid);
        assertTrue(escalated > configuredGrid,
                "this configuration's spread (16) must actually trigger escalation past the"
                        + " configured default (" + configuredGrid + "); escalation reported " + escalated);

        VoxelShape spike = SlantedRampShapes.build(Anchor.FLOOR, flatCorners, ownHeight);
        List<AABB> boxes = spike.toAabbs();
        double worstDeviationSixteenths = 0;
        for (double xf = 0.05; xf < 1.0; xf += 0.05) {
            for (double zf = 0.05; zf < 1.0; zf += 0.05) {
                double collisionTopSixteenths = collisionTopAt(boxes, xf, zf) * 16.0;
                double trueHeightSixteenths = SlantedLayeredGeometry.heightAt(xf, zf, 0, 0, 0, 0, ownHeight);
                worstDeviationSixteenths = Math.max(worstDeviationSixteenths, Math.abs(collisionTopSixteenths - trueHeightSixteenths));
            }
        }
        assertTrue(worstDeviationSixteenths < 2.44,
                "the escalated synthetic spike's own worst-case deviation must stay under round 3's"
                        + " already-rejected LOW_GRID bound (~2.44 sixteenths); measured " + worstDeviationSixteenths
                        + " at escalated grid " + escalated);
    }

    /**
     * Round 17: a cell that escalates past the configured default sits directly between two
     * ordinary cells that stay at the configured default -- the escalation and the resolution
     * boundary it creates must not themselves introduce a NEW snag on a path that crosses it.
     * Built from the real production ramp (corners stay the real, continuous junction values
     * shared with each neighbor) with the MIDDLE cell's {@code ownHeight} swapped to an extreme
     * outlier (16) so only that one cell's spread crosses the escalation threshold -- confirmed
     * below via {@link SlantedRampShapes#effectiveGrid} before walking it.
     */
    @Test
    void escalatedCellDoesNotIntroduceATransitionSnag() {
        double j1 = junctionOf(4, 8);
        double j2 = junctionOf(8, 12);
        int configuredGrid = SlantedSlopesConfig.collisionGridSize();

        CornerHeights.ResolvedCorners spikeCorners = cellCornersX(j1, j2);
        assertTrue(SlantedRampShapes.effectiveGrid(spikeCorners, 16, configuredGrid) > configuredGrid,
                "the middle cell's own configuration (corners " + j1 + "/" + j2 + " against ownHeight 16)"
                        + " must actually trigger escalation for this test to exercise the transition");

        VoxelShape c102 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersX(4, j1), 4);
        VoxelShape c103Spike = SlantedRampShapes.build(Anchor.FLOOR, spikeCorners, 16);
        VoxelShape c104 = SlantedRampShapes.build(Anchor.FLOOR, cellCornersX(j2, 12), 12);
        List<VoxelShape> shapes = List.of(c102.move(102, 0, 0), c103Spike.move(103, 0, 0), c104.move(104, 0, 0));

        WalkResult crossing = walk(shapes, 102.2, 0.5, 0, new Vec3(0.2, 0, 0), true, 2.4);

        assertTrue(!crossing.stalled(), "crossing a cell escalated past the configured default must not stall");
        assertEquals(0, crossing.longestSlowStreak(),
                "crossing into/out of an escalated cell must not show a stutter streak the"
                        + " resolution boundary itself introduced; measured streak "
                        + crossing.longestSlowStreak());
    }
}
