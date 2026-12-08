package io.github.brooswitminecraft.layeredslopes.slanted;

import java.util.OptionalInt;

import io.github.brooswitminecraft.layeredslopes.LayerMath;

/**
 * Pure arithmetic for a shared corner height between floor-anchored layered
 * cells, free of Minecraft types so it can be unit tested without
 * bootstrapping the game (same reason {@link LayerMath} is kept
 * Minecraft-free). Heights are in sixteenths of a block, matching
 * {@code LayeredBlock.LAYERS}.
 *
 * <p>A corner is shared by up to four touching cells (two at a straight
 * edge, four at an interior junction). Each cell is either "eligible" --
 * a floor-anchored instance of the companion block, with a known layer
 * height -- or not. An ineligible cell never contributes a height: that
 * covers ceiling-anchored layers, non-companion blocks (including ordinary
 * full blocks), air/fluid gaps, and anything else the caller didn't resolve
 * to a real height. Everything here only ever reasons about the already-
 * resolved booleans/heights a caller supplies; it never touches a world,
 * so it can never force a chunk load.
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
     * <p>Fewer than two eligible, mutually-bridgeable cells means there is
     * no real partner to smooth with here -- including the "isolated
     * layer" case, where a lone eligible cell has no eligible neighbor at
     * this corner -- so this returns empty (preserve stock profile)
     * rather than inventing a slope from one sample.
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
