package io.github.brooswitminecraft.layeredslopes;

/**
 * Pure support/fall arithmetic shared by every gravity-aware layered block
 * ({@link GravityLayeredBlock}), free of Minecraft types so it can be unit
 * tested without bootstrapping the game (same reason {@link LayerMath} is
 * kept Minecraft-free). Callers supply presence/absence of a neighbor
 * directly below/above as plain booleans; this class only decides what
 * follows from that signal, and how a falling stack's layers combine with
 * whatever it lands on. Material (End stone, Sand, Gravel, ...) is entirely
 * the caller's concern -- this class knows nothing about any one of them.
 */
public final class LayeredSupport {
    private LayeredSupport() {}

    /** What an unsupported (or newly supported) stack should do. */
    public enum Action {
        /** Supported below: rest as an ordinary floor-anchored stack. */
        ORDINARY,
        /** No support below, but support above: hang as an inverted ceiling layer. */
        LAYER_UPWARD,
        /** Supported neither below nor above: the stack falls. */
        FALL
    }

    /**
     * Support below always wins and restores the ordinary floor anchor,
     * regardless of the current anchor -- the symmetric counterpart of
     * {@code LAYER_UPWARD}. Otherwise, support above hangs the stack from
     * the ceiling instead of letting it fall. With neither, it falls.
     */
    public static Action resolve(boolean supportedBelow, boolean supportedAbove) {
        if (supportedBelow) {
            return Action.ORDINARY;
        }
        if (supportedAbove) {
            return Action.LAYER_UPWARD;
        }
        return Action.FALL;
    }

    /**
     * Layers the landing cell ends up with once a falling stack merges into
     * a compatible stack already there, capped at one full block.
     */
    public static int mergedLayers(int fallingLayers, int landingLayers) {
        return Math.min(LayerMath.MAX_LAYERS, fallingLayers + landingLayers);
    }

    /**
     * Layers left over once the landing cell is full, to be placed in the
     * cell above instead of lost. Zero when everything fit.
     */
    public static int overflowLayers(int fallingLayers, int landingLayers) {
        return Math.max(0, fallingLayers + landingLayers - LayerMath.MAX_LAYERS);
    }
}
