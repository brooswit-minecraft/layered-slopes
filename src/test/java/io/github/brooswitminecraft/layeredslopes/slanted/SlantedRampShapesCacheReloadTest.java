package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import net.minecraft.world.phys.shapes.VoxelShape;

import io.github.brooswitminecraft.layeredslopes.Anchor;

/**
 * MINECRAFT-626 round 18 (Wroosbit review on PR #15 @ d9812ba, confirming exactly the concern
 * John raised when requesting review -- "whether the configured resolution is applied on reload
 * without stale cached shapes"): {@link SlantedRampShapes}'s per-configuration cache was keyed
 * on {@code (anchor, corners, ownHeight)} alone, with {@link SlantedSlopesConfig#collisionGridSize}
 * nowhere in the key -- a cell already cached under one resolution kept returning that STALE
 * shape forever after an admin reloaded the config to a different resolution, since the cache
 * key never changed to signal the old entry no longer applies.
 *
 * <p>The fix ({@link SlantedRampShapes#build}'s own doc) folds the configured grid into the cache
 * key, read exactly once per call so the key and the actual built shape can never disagree. This
 * test exercises the REAL cache ({@link SlantedRampShapes#build}, not a reimplementation) against
 * the real field {@link SlantedSlopesConfig#onLoad}/{@link SlantedSlopesConfig#onReload} are the
 * only production writers of -- {@code cachedCollisionGridSize} is set directly here, package-
 * private for exactly this reason (see its own doc).
 *
 * <p><b>Scope (round 18, John's re-review @ e8e796b):</b> this proves rebuilding the same geometry
 * after the PUBLISHED config FIELD changes value, in-process, picks up the new resolution rather
 * than a stale cached shape -- the actual cache-correctness bug that was found. It does NOT
 * exercise, and must not be cited as covering, NeoForge's real {@code ConfigEvent}/{@code
 * ModConfigEvent} delivery, {@code ConfigSync}'s network transmission, or whether an already-
 * connected client actually receives and reflects a server-side reload live. Those remain
 * untested here: a real {@code ModConfigEvent}/{@code ModConfig} cannot be constructed from a
 * plain unit test (the same wall round 9/10 already hit, reconfirmed in round 18 --
 * {@code ModConfigSpec#acceptConfig} takes a sealed interface only FML's own internal
 * implementation can supply), so this test drives the one field a real reload would actually
 * change, directly, rather than the delivery mechanism that would normally change it.
 */
class SlantedRampShapesCacheReloadTest {

    @BeforeAll
    static void bootstrap() {
        VanillaRegistryBootstrap.ensure();
    }

    /**
     * Builds the SAME geometry before and after a simulated lifecycle reload that changes the
     * configured grid, and asserts the second build actually reflects the NEW resolution -- not a
     * shape stale-cached from the first build's resolution. The corners/ownHeight chosen here have
     * a modest spread (4), nowhere near {@link SlantedRampShapes#FIDELITY_GUARD_SIXTEENTHS}'s
     * escalation threshold at either grid used below, so {@link SlantedRampShapes#effectiveGrid}
     * does not escalate past whatever is configured and this test's expected shapes
     * ({@code buildWithGrid} at the exact configured grid, no escalation) are a direct, honest
     * comparison -- not coincidentally passing because escalation happened to override the
     * configured value on one side only.
     */
    @Test
    void changingTheConfiguredGridAtRuntimeIsReflectedOnTheNextBuildNotAStaleCachedShape() {
        CornerHeights.ResolvedCorners corners = new CornerHeights.ResolvedCorners(4, 8, 4, 8);
        double ownHeight = 4;
        int originalGrid = SlantedSlopesConfig.collisionGridSize();
        int reloadedGrid = originalGrid == 5 ? 7 : 5;

        try {
            VoxelShape beforeReload = SlantedRampShapes.build(Anchor.FLOOR, corners, ownHeight);
            VoxelShape expectedBefore = SlantedRampShapes.buildWithGrid(Anchor.FLOOR, corners, ownHeight, originalGrid, 0.0);
            assertEquals(expectedBefore.toAabbs(), beforeReload.toAabbs(),
                    "sanity check: build() must match the grid actually configured before any reload");

            // The real field a real onLoad/onReload -> refreshFromLiveSpec would update -- driven
            // directly since the real ModConfigEvent/ModConfig cannot be constructed here.
            SlantedSlopesConfig.cachedCollisionGridSize = reloadedGrid;

            VoxelShape afterReload = SlantedRampShapes.build(Anchor.FLOOR, corners, ownHeight);
            VoxelShape expectedAfter = SlantedRampShapes.buildWithGrid(Anchor.FLOOR, corners, ownHeight, reloadedGrid, 0.0);

            assertNotEquals(expectedBefore.toAabbs(), expectedAfter.toAabbs(),
                    "this test is only meaningful if the two configured resolutions actually produce"
                            + " different shapes for this corner configuration");
            assertEquals(expectedAfter.toAabbs(), afterReload.toAabbs(),
                    "after the configured grid changes, build() for the SAME (anchor, corners,"
                            + " ownHeight) must rebuild at the NEW resolution -- round 18's bug was a"
                            + " cache key that did not include grid size at all, so this would"
                            + " previously have silently returned the shape cached under the OLD"
                            + " resolution instead");
        } finally {
            SlantedSlopesConfig.cachedCollisionGridSize = originalGrid;
        }
    }
}
