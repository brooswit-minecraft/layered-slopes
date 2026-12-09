package io.github.brooswitminecraft.layeredslopes.slanted;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Opt-in switch for MINECRAFT-625: reshaping EXISTING registered layered blocks ({@code
 * LayeredBlock}/{@code LayeredGrassBlock}/{@code GravityLayeredBlock}) in place with shared-corner
 * slopes, instead of their stock flat per-layer-count profile. Off by default -- this is a
 * behavior change to blocks every world already has, not new content, so it must be a deliberate
 * opt-in (see the ticket: "Implementation must be opt-in ... but once enabled it must act
 * AUTOMATICALLY on existing eligible blocks -- no per-block manual opt-in").
 *
 * <p>Read on both sides (collision shaping is server-authoritative, rendering is client-only), so
 * this is a {@code COMMON} config, synced like any other NeoForge common config.
 */
public final class SlantedSlopesConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLE_SLANTED_SLOPES;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        ENABLE_SLANTED_SLOPES = builder
                .comment("When true, every existing layered block (floor- and ceiling-anchored alike) bridges "
                        + "shared corner heights with its touching eligible neighbors of the same registered "
                        + "block and anchor, rendering and colliding as a slope instead of a flat per-layer-count "
                        + "box. No new blocks, items, or IDs are added either way; this only changes the shape "
                        + "and appearance of blocks that already exist. Off by default.")
                .define("enableSlantedSlopes", false);
        SPEC = builder.build();
    }

    private SlantedSlopesConfig() {}

    /** Whether in-place slanted reshaping is currently enabled. Safe to call from either side. */
    public static boolean isEnabled() {
        return ENABLE_SLANTED_SLOPES.get();
    }
}
