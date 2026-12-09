package io.github.brooswitminecraft.layeredslopes.slanted;

import net.neoforged.neoforge.common.ModConfigSpec;

import io.github.brooswitminecraft.layeredslopes.LayeredBlock;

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
 *
 * <p>MINECRAFT-626 round 9 (John, v0.5.5 Zippy teardown crash): {@link LayeredBlock#getShape}
 * calling {@link #isEnabled} unguarded already had ONE documented lifecycle hazard --
 * {@code LayeredBlock#useShapeForLightOcclusion}'s own doc explains why THAT call site is
 * deliberately never gated on this config at all, because {@code RegisterEvent} fires before
 * common configs load, so reading the config that early throws {@code IllegalStateException:
 * Cannot get config value before config is loaded}. This is the SAME exception, but at the OTHER
 * end of the lifecycle: a chunk-render worker thread can still be mid-tessellation of a layered
 * block during client disconnect/shutdown, racing past the point where this (client-side, for
 * render purposes) config has already been torn down -- {@code getShape} calling {@link
 * #isEnabled} at exactly that moment hits the identical exception, just because the config is no
 * longer loaded rather than not yet loaded. {@link ModConfigSpec#isLoaded()} is NeoForge's own
 * answer to "is it currently safe to read this spec's values" -- {@link #isEnabled} now checks it
 * first and returns {@code false} (the stock flat shape, i.e. acting as if the feature were
 * disabled) for EITHER edge of the lifecycle, before-load and after-teardown alike, rather than
 * letting the underlying {@code ConfigValue#get} throw. A transient tessellation that races config
 * teardown doesn't need the slanted shape to be correct -- the chunk is about to be discarded
 * along with the rest of the client state anyway -- so silently falling back to flat for that one
 * query is harmless, unlike letting the exception propagate and crash the render thread.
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

    /**
     * Whether in-place slanted reshaping is currently enabled. Safe to call from either side, and
     * safe to call at ANY point in this config's lifecycle -- before it has first loaded, while
     * loaded, or after it has been unloaded/torn down -- returning {@code false} (never enabled)
     * rather than throwing whenever {@link ModConfigSpec#isLoaded()} says the value isn't
     * currently readable. See this class's own doc for why "not loaded" safely means "treat as
     * disabled" here, not an error.
     */
    public static boolean isEnabled() {
        return SPEC.isLoaded() && ENABLE_SLANTED_SLOPES.get();
    }
}
