package io.github.brooswitminecraft.layeredslopes.slanted;

import java.util.OptionalInt;

import io.github.brooswitminecraft.layeredslopes.LayerMath;

/**
 * Pure arithmetic for a shared corner height between two layered cells anchored the same way
 * (both floor, or both ceiling), free of Minecraft types so it can be unit tested without
 * bootstrapping the game (same reason {@link LayerMath} is kept Minecraft-free). Heights are in
 * sixteenths of a block, matching {@code LayeredBlock.LAYERS}.
 *
 * <p>Moved into the root {@code layeredslopes} module for MINECRAFT-625 from its MINECRAFT-621
 * origin in the {@code slanted-layered-slopes-prototype} companion subproject -- unchanged,
 * since this arithmetic was already anchor-agnostic (it only ever reasons about already-resolved
 * eligibility/height pairs a caller supplies, see {@link CornerHeights}).
 *
 * <p>A corner is shared by up to four touching cells (two at a straight
 * edge, four at an interior junction). Each cell is either "eligible" --
 * an instance of the companion block anchored the way the caller asked
 * about, with a known layer height -- or not. An ineligible cell never
 * contributes a height: that covers the OTHER anchor, non-companion
 * blocks (including ordinary full blocks), air/fluid gaps, and anything
 * else the caller didn't resolve to a real height. Everything here only
 * ever reasons about the already-resolved booleans/heights a caller
 * supplies; it never touches a world, so it can never force a chunk load.
 */
public final class SharedCornerMath {
    private SharedCornerMath() {}

    /**
     * Largest height difference (in sixteenths) between two touching
     * eligible cells that still reads as a gentle slope worth smoothing.
     * Anything steeper is an actual cliff/fall and must stay a sharp edge.
     */
    public static final int MAX_BRIDGE_DELTA = 8;

    /**
     * One cell's contribution to a shared corner. {@code height} is sixteenths, normally a raw
     * {@code LayeredBlock.LAYERS} value (always {@code [MIN_LAYERS, MAX_LAYERS]}) -- but
     * MINECRAFT-626 also feeds this a neighbor's height SHIFTED by a whole block (+/-16) when
     * {@link CornerHeights} found the actual bridging neighbor one world Y away (a natural
     * terrain step), re-expressed in the center cell's own Y frame so the two remain directly
     * comparable. The validated range below is widened accordingly (one block of shift, plus
     * {@link #MAX_BRIDGE_DELTA}'s own margin) -- still a sanity bound against genuine nonsense,
     * not the tight {@code [MIN_LAYERS, MAX_LAYERS]} invariant a same-Y value always satisfies.
     */
    public record Cell(boolean eligible, int height) {
        public static final Cell INELIGIBLE = new Cell(false, 0);
        private static final int SHIFTED_BOUND = 16 + MAX_BRIDGE_DELTA;

        public Cell {
            if (eligible && (height < LayerMath.MIN_LAYERS - SHIFTED_BOUND || height > LayerMath.MAX_LAYERS + SHIFTED_BOUND)) {
                throw new IllegalArgumentException("eligible height out of range: " + height);
            }
        }

        public static Cell of(int height) {
            return new Cell(true, height);
        }
    }

    /**
     * Caps a resolved junction/edge height to one cell's own local {@code [MIN_LAYERS,
     * MAX_LAYERS]} span. MINECRAFT-626: {@link CornerHeights}'s cross-Y neighbor search can
     * resolve a shared height expressed up to one whole block (+/-16) outside that span when the
     * actual bridging neighbor sits a block higher/lower (a natural terrain step) -- a cell can
     * only ever render/collide within its own [0,16] local range, so the shared point caps at this
     * cell's own floor/ceiling. The neighbor independently resolves and clamps the exact same
     * junction from its own side (with this cell now playing the shifted role); when the true
     * shared world height falls exactly on the boundary between the two cells, both clamp to the
     * value that actually makes them visually meet (one maxes out at its own ceiling, the other
     * bottoms out at its own floor -- the same world point when the two cells are exactly one
     * block apart). Off that exact boundary this is the closest approximation either cell's own
     * geometry can represent, not a perfect single-point meeting across the step.
     */
    public static int clampToLocalCell(int height) {
        return Math.max(LayerMath.MIN_LAYERS, Math.min(LayerMath.MAX_LAYERS, height));
    }

    /**
     * Deterministic shared height at a straight two-cell edge: the
     * midpoint of both heights, rounded to the nearest sixteenth. Empty
     * (meaning: do not bridge, each side keeps its own stock profile) when
     * either side is ineligible, or the jump between them is an actual
     * cliff rather than a slope.
     */
    public static OptionalInt edgeMidpoint(Cell a, Cell b) {
        if (!a.eligible() || !b.eligible()) {
            return OptionalInt.empty();
        }
        if (Math.abs(a.height() - b.height()) > MAX_BRIDGE_DELTA) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(Math.round((a.height() + b.height()) / 2.0f));
    }

    /**
     * Deterministic shared height at a four-way junction (the corner
     * touching this cell and its two edge neighbors and one diagonal
     * neighbor), derived from whichever of the four are eligible --
     * exactly the cells that "touch" this corner, order-independent, so
     * every one of the (up to four) participants that calls this with the
     * same four inputs agrees on the same result.
     *
     * <p>{@code nw}/{@code ne}/{@code sw}/{@code se} name positions in the 2x2 grid local to
     * THIS corner (not necessarily this cell's own compass corner -- see
     * {@link CornerHeights#sample}'s four call sites, which each rotate a different real cell
     * into each slot). {@code (nw,se)} and {@code (ne,sw)} are this junction's two diagonal
     * pairs; the other four cell pairings are edge-adjacent.
     *
     * <p>Fewer than two eligible, mutually-bridgeable cells means there is
     * no real partner to smooth with here -- including the "isolated
     * layer" case, where a lone eligible cell has no eligible neighbor at
     * this corner -- so this returns empty (preserve stock profile)
     * rather than inventing a slope from one sample.
     *
     * <p>Exactly two eligible cells that are diagonal to EACH OTHER (not edge-adjacent) DO
     * bridge to one identical vertex height, the same averaging as any other 2-eligible
     * junction -- per John's MINECRAFT-626 acceptance requirement: "At a grid vertex, eligible
     * layered blocks that touch that point should resolve one identical vertex height, including
     * a pair that touches only diagonally when the other two cells are absent." This reverses the
     * MINECRAFT-621 review's original "diagonal-only 4/12 layers currently average to 8 across
     * air" carve-out; the two cells still only meet at this single corner point, but the vertex
     * they share must now agree rather than fork into two different heights.
     */
    public static OptionalInt junctionHeight(Cell nw, Cell ne, Cell sw, Cell se) {
        int count = 0;
        int sum = 0;
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (Cell cell : new Cell[] {nw, ne, sw, se}) {
            if (!cell.eligible()) {
                continue;
            }
            count++;
            sum += cell.height();
            min = Math.min(min, cell.height());
            max = Math.max(max, cell.height());
        }
        if (count < 2 || (max - min) > MAX_BRIDGE_DELTA) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(Math.round(sum / (float) count));
    }
}
