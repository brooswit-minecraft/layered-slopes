package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * <p>These call the real {@link SlantedSlopesConfig#isEnabled}/{@link SlantedSlopesConfig#SPEC}
 * (not a reimplementation) -- {@code ModConfigSpec} is a plain NeoForge library class, not a
 * registry type, so this needs none of the Minecraft registry/FML bootstrap round 8 found a real
 * {@code Block} needs; it compiles and runs here only because {@code build.gradle} already puts
 * {@code main}'s Minecraft/NeoForge classpath onto {@code test} too (round 5/6).
 *
 * <p>Both ends of the documented lifecycle are covered: a never-loaded spec (this class's own
 * static state, fresh in this JVM, covers the ALREADY-documented block-registration-time case --
 * {@code useShapeForLightOcclusion} itself still never calls {@code isEnabled} and so needs no
 * separate test of its own; its existing doc explains why, and that reasoning is untouched by
 * this round) and a spec explicitly torn down via the real {@code
 * ModConfigSpec#acceptConfig(null)} NeoForge itself calls on unload (covers the NEW teardown
 * case this round fixes). Mechanically both leave the spec in the identical "not loaded" state
 * -- {@link net.neoforged.neoforge.common.ModConfigSpec#isLoaded} only checks null -- but both
 * are asserted explicitly and by name so neither lifecycle moment can silently regress on its
 * own if a future change special-cased one of them.
 */
class SlantedSlopesConfigTest {

    @Test
    void isEnabledReturnsFalseBeforeTheConfigHasEverLoaded() {
        assertFalse(SlantedSlopesConfig.SPEC.isLoaded(),
                "this test assumes a fresh, never-loaded spec -- if this fails, something else in"
                        + " this test run already loaded it, invalidating the premise");
        assertFalse(assertDoesNotThrow(SlantedSlopesConfig::isEnabled,
                "isEnabled() must not throw before the config has ever loaded (the already-"
                        + "documented block-registration-time hazard)"));
    }

    @Test
    void isEnabledReturnsFalseAfterTheConfigIsToreDownDuringClientDisconnect() {
        // The real NeoForge teardown signal -- ModConfigSpec#acceptConfig(null) -- not a private
        // field hack, so this exercises the actual call shape a config-unload event produces.
        SlantedSlopesConfig.SPEC.acceptConfig(null);
        assertFalse(SlantedSlopesConfig.SPEC.isLoaded(),
                "acceptConfig(null) must leave the spec in a not-loaded state");
        assertFalse(assertDoesNotThrow(SlantedSlopesConfig::isEnabled,
                "isEnabled() must not throw after the config has been torn down mid-session --"
                        + " this is the real v0.5.5 Zippy chunk-render-worker crash"));
    }
}
