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
 * this MUST be a {@code SERVER}-type config, not {@code COMMON}: NeoForge's {@code
 * ConfigSync.syncConfigs()} only transmits {@code ModConfig.Type.SERVER} configs to connecting
 * clients -- {@code COMMON} configs are each side's own local file and are never synced at all
 * (confirmed against NeoForge's own {@code ConfigSync} source; see PR #7 review, second round).
 * Registering this as {@code COMMON} let a dedicated server enable the feature while every
 * connected client silently kept rendering with its own local (default-off) value -- the server
 * would collide with slopes while clients rendered flat boxes, or vice versa. Registered as
 * {@code SERVER} in {@code LayeredSlopesMod}, the authoritative value lives on the server and
 * NeoForge overlays the synced value into this same in-memory {@link ModConfigSpec} on every
 * connected client, so {@link #isEnabled()} -- called fresh on every query, never cached -- reads
 * the server's value on both sides once synced, with no separate client-only copy to drift out of
 * sync. In a single-player/integrated-server game there is nothing to sync (client and server are
 * the same process), so the local value simply applies directly, same as before.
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
