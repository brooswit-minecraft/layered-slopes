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

    /** One cell's contribution to a shared corner. */
    public record Cell(boolean eligible, int height) {
        public static final Cell INELIGIBLE = new Cell(false, 0);

        public Cell {
            if (eligible && (height < LayerMath.MIN_LAYERS || height > LayerMath.MAX_LAYERS)) {
                throw new IllegalArgumentException("eligible height out of range: " + height);
            }
        }

        public static Cell of(int height) {
            return new Cell(true, height);
        }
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
     * <p>Exactly two eligible cells that are diagonal to EACH OTHER (not edge-adjacent) must
     * also stay unbridged, even though two is normally enough to average: two cells that only
     * touch at this single corner point (with the two cells that would actually connect them
     * edge-wise both ineligible/air) share no real edge here, so bridging them would smooth a
     * slope across what is actually a gap (MINECRAFT-621 review: "diagonal-only 4/12 layers
     * currently average to 8 across air"). If a THIRD cell is also eligible -- completing a
     * connected L of three mutually edge-touching cells -- this is no longer the diagonal-only
     * case and bridges normally like any other 3-or-4-eligible junction.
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
        if (count == 2 && isDiagonalOnlyPair(nw, ne, sw, se)) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(Math.round(sum / (float) count));
    }

    /** True when exactly one of this junction's two diagonal pairs is eligible and nothing else. */
    private static boolean isDiagonalOnlyPair(Cell nw, Cell ne, Cell sw, Cell se) {
        boolean nwSeOnly = nw.eligible() && se.eligible() && !ne.eligible() && !sw.eligible();
        boolean neSwOnly = ne.eligible() && sw.eligible() && !nw.eligible() && !se.eligible();
        return nwSeOnly || neSwOnly;
    }
}
