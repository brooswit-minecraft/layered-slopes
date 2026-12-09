package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import org.junit.jupiter.api.Test;

/**
 * MINECRAFT-626 round 9 (John, v0.5.5 Zippy teardown crash): {@code LayeredBlock.getShape} calls
 * {@link SlantedSlopesConfig#isEnabled} unguarded, and a chunk-render worker thread tessellating
 * a layered block can still call it AFTER this (client-side, render-purposes) config has been
 * torn down during disconnect/shutdown -- the exact same {@code IllegalStateException: Cannot get
 * config value before config is loaded} already documented (and avoided by never calling {@code
 * isEnabled} at all) for the OTHER end of this lifecycle, block-registration time, in {@code
 * LayeredBlock#useShapeForLightOcclusion}'s own doc.
 *
 * <p>MINECRAFT-626 round 10 (Wroosbit review: round 9's {@code SPEC.isLoaded() &&
 * ENABLE_SLANTED_SLOPES.get()} fix was itself a TOCTOU race -- two separate calls, with NeoForge's
 * own unload able to land in between): {@link SlantedSlopesConfig#isEnabled} no longer touches
 * the live {@link net.neoforged.neoforge.common.ModConfigSpec} at query time AT ALL -- it reads a
 * {@code volatile boolean} field this class only ever writes from inside a config lifecycle event
 * handler (see {@code SlantedSlopesConfig}'s own class doc). The test below cannot construct a
 * real {@code ModConfigEvent}/{@code ModConfig} to drive {@link SlantedSlopesConfig#onLoad}/
 * {@link SlantedSlopesConfig#onReload} end to end -- both are FML-internal types with
 * package-private constructors (confirmed by inspection, same wall round 8/9 already hit trying
 * to construct a real {@code Block}), and {@code ModConfigSpec}'s own loaded-state setter ({@code
 * acceptConfig}) takes a SEALED interface permitting only FML's own internal implementation --
 * but what IS directly testable, and is the actual property this round's fix provides, is that
 * {@link SlantedSlopesConfig#isEnabled} is now completely DECOUPLED from whatever state the live
 * spec is in: {@link SlantedSlopesConfig#refreshFromLiveSpec} (the method {@code onLoad}/{@code
 * onReload} call) still throws exactly like the OLD {@code isEnabled} did when the spec isn't
 * loaded -- proving the live-spec hazard is still real -- while {@code isEnabled} itself, called
 * at the exact same moment, does not: it was never calling that method to begin with.
 */
class SlantedSlopesConfigTest {

    @Test
    void isEnabledNeverThrowsRegardlessOfTheLiveSpecsOwnLoadState() {
        assertFalse(SlantedSlopesConfig.SPEC.isLoaded(),
                "this test assumes a fresh, never-loaded spec -- if this fails, something else in"
                        + " this test run already loaded it, invalidating the premise");

        // The hazard this round's fix removes isEnabled() from: reading the LIVE config value
        // while the spec isn't in a loaded state still throws, exactly like the pre-round-9
        // isEnabled() did.
        assertThrows(IllegalStateException.class, SlantedSlopesConfig::refreshFromLiveSpec,
                "refreshFromLiveSpec (what onLoad/onReload call) must still throw when the live"
                        + " spec genuinely isn't loaded -- if this stops throwing, the premise this"
                        + " test is built on (that the hazard is real) is gone and isEnabled's own"
                        + " decoupling from it no longer proves anything");

        // isEnabled(), at this exact same moment, with the exact same unloaded spec -- does not
        // throw, because it never calls refreshFromLiveSpec/the live spec at all.
        assertFalse(assertDoesNotThrow(SlantedSlopesConfig::isEnabled,
                "isEnabled() must never throw regardless of the live spec's own load state -- this"
                        + " is the real v0.5.5 Zippy chunk-render-worker crash, and the TOCTOU race"
                        + " in round 9's first attempted fix (isLoaded() then get(), two separate"
                        + " calls NeoForge's own unload could land in between)"));
    }

    @Test
    void isEnabledDefaultsToTheConfigsOwnDocumentedOffDefault() {
        assertFalse(SlantedSlopesConfig.isEnabled(),
                "before any config lifecycle event has ever fired, isEnabled() must report this"
                        + " config's own documented default (off), not an arbitrary/uninitialized value");
    }

    /**
     * MINECRAFT-626 round 16: {@link SlantedSlopesConfig#collisionGridSize} follows the exact
     * same lifecycle-cached pattern as {@link SlantedSlopesConfig#isEnabled} (see that field's
     * own doc) -- never throws regardless of the live spec's load state, and reports this
     * config's own documented default before any lifecycle event has fired.
     */
    @Test
    void collisionGridSizeNeverThrowsAndDefaultsToTheConfigsOwnDocumentedDefault() {
        int size = assertDoesNotThrow(SlantedSlopesConfig::collisionGridSize,
                "collisionGridSize() must never throw regardless of the live spec's own load state,"
                        + " same as isEnabled() -- it must not touch the live ConfigValue at query time");
        assertEquals(SlantedSlopesConfig.DEFAULT_COLLISION_GRID_SIZE, size,
                "before any config lifecycle event has ever fired, collisionGridSize() must report"
                        + " this config's own documented default, not an arbitrary/uninitialized value");
    }
}
