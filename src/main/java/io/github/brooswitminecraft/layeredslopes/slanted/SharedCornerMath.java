package io.github.brooswitminecraft.layeredslopes.slanted;

import java.util.OptionalDouble;

import io.github.brooswitminecraft.layeredslopes.LayerMath;

/**
 * Pure arithmetic for a shared corner height between touching layered cells anchored the same way
 * (both floor, or both ceiling), free of Minecraft types so it can be unit tested without
 * bootstrapping the game (same reason {@link LayerMath} is kept Minecraft-free). Heights are in
 * sixteenths of a block, matching {@code LayeredBlock.LAYERS}.
 *
 * <p>Moved into the root {@code layeredslopes} module for MINECRAFT-625 from its MINECRAFT-621
 * origin in the {@code slanted-layered-slopes-prototype} companion subproject -- unchanged,
 * since this arithmetic was already anchor-agnostic (it only ever reasons about already-resolved
 * eligibility/height pairs a caller supplies, see {@link CornerHeights}).
 *
 * <p>MINECRAFT-626 round 3 (John, acceptance updates): a corner's shared height now follows a
 * three-tier precedence rule, not a plain average of whatever happens to be eligible:
 * <ol>
 *   <li>{@link Kind#FULL} wins outright: if ANY of the four touching cells is a SOLID, FULL-CUBE,
 *       non-layered block (e.g. stone, dirt, ordinary full grass -- NOT bamboo, flowers, tall
 *       grass, torches, or any other non-full-cube block; see {@link CornerHeights}'s own
 *       classification doc for the round-9 correction here, John: "only solid, full-block
 *       non-layered neighbors force full height"), every layered participant at this corner
 *       resolves to full height (16 sixteenths, in each participant's own local frame) -- this
 *       wins even when another touching cell is {@link Kind#EMPTY} (John: "FULL wins when the
 *       same corner also touches empty space").</li>
 *   <li>Else {@link Kind#EMPTY} wins: if ANY touching cell is empty -- air, OR any non-solid/
 *       non-full-cube block (bamboo, flowers, tall grass, torches, etc. -- same tier as air, not
 *       an exhaustive list, the actual test is "not a full solid cube") -- every layered
 *       participant resolves to zero height (0 sixteenths, local).</li>
 *   <li>Else (every touching cell is {@link Kind#LAYERED}, or {@link Kind#NEUTRAL} --see that
 *       constant's own doc): the ordinary equal-weight arithmetic mean of the LAYERED
 *       participants' heights, unrounded (see {@link #junctionHeight}).</li>
 * </ol>
 * A cell is either FULL, EMPTY, LAYERED (an instance of the companion block, anchored the way the
 * caller asked about, with a known height), or NEUTRAL (anything else this caller chooses not to
 * classify as FULL/EMPTY/LAYERED -- see {@link Kind#NEUTRAL}'s own doc for why that category still
 * exists and what it preserves). Everything here only ever reasons about the already-classified
 * cells a caller supplies; it never touches a world, so it can never force a chunk load.
 */
public final class SharedCornerMath {
    private SharedCornerMath() {}

    /**
     * Largest height difference (in sixteenths) between two touching
     * eligible cells that still reads as a gentle slope worth smoothing.
     * Anything steeper is an actual cliff/fall and must stay a sharp edge.
     */
    public static final int MAX_BRIDGE_DELTA = 8;

    /** A cell's full-height override value, in sixteenths (always valid in any participant's own [0,16] local frame). */
    private static final double FULL_HEIGHT = 16.0;
    /** A cell's zero-height override value, in sixteenths. */
    private static final double ZERO_HEIGHT = 0.0;

    /** What kind of cell touches this corner. */
    public enum Kind { LAYERED, FULL, EMPTY, NEUTRAL }

    /**
     * One cell's contribution to a shared corner.
     *
     * <p>For {@link Kind#LAYERED}: {@code height} is sixteenths, normally a raw {@code
     * LayeredBlock.LAYERS} value (always {@code [MIN_LAYERS, MAX_LAYERS]}) -- but MINECRAFT-626
     * also feeds this a neighbor's height SHIFTED by a whole block (+/-16) when {@link
     * CornerHeights} found the actual bridging neighbor one world Y away (a natural terrain
     * step), re-expressed in the calling cell's own Y frame so the two remain directly
     * comparable. {@code windowLow} is that same cell's own renderable {@code [0,16]} local span,
     * re-expressed in the calling frame as {@code [windowLow, windowLow + 16]} (0 for the calling
     * cell itself and for a same-Y neighbor) -- kept alongside the already-shifted {@code height}
     * (rather than folding the shift in and discarding it) because {@link #junctionHeight} needs
     * to know each LAYERED participant's own valid window, not just the shared candidate value.
     * {@code height} and {@code windowLow} always shift by the exact SAME signed amount (both
     * {@code +dy*16} for a floor neighbor, both {@code -dy*16} for a ceiling one -- see {@link
     * CornerHeights#resolve(LayeredBlock, BlockState, Anchor, BlockGetter, BlockPos, int)} for the
     * derivation of why the sign depends on the anchor). The validated {@code height} range below is widened
     * accordingly (one block of shift, plus {@link #MAX_BRIDGE_DELTA}'s own margin) -- still a
     * sanity bound against genuine nonsense, not the tight {@code [MIN_LAYERS, MAX_LAYERS]}
     * invariant a same-Y value always satisfies. {@code height}/{@code windowLow} are meaningless
     * (and ignored) for every other {@link Kind}.
     */
    public record Cell(Kind kind, int height, int windowLow) {
        /**
         * A cell this caller deliberately does not classify as FULL, EMPTY, or LAYERED --
         * preserved as its own category (distinct from {@link #FULL_BLOCK}/{@link #EMPTY_SPACE})
         * so it NEVER triggers either override, exactly like every pre-round-3 "ineligible" cell
         * in this suite's existing coverage (a different material under the OLD exact-block-match
         * eligibility rule, a mismatched anchor, or any other caller-specific reason to exclude a
         * cell from this corner's resolution without asserting it is a solid full block or empty
         * air). Round 3's three-tier override rule is additive to, not a reinterpretation of,
         * every pre-existing scenario this constant already covered.
         */
        public static final Cell NEUTRAL = new Cell(Kind.NEUTRAL, 0, 0);
        /** @deprecated kept as an alias for {@link #NEUTRAL} -- pre-round-3 call sites and tests used this name. */
        @Deprecated
        public static final Cell INELIGIBLE = NEUTRAL;
        /** A solid, FULL-CUBE, non-layered block -- wins the corner outright (see class doc). */
        public static final Cell FULL_BLOCK = new Cell(Kind.FULL, 0, 0);
        /** Air OR any non-solid/non-full-cube block -- wins the corner unless a {@link #FULL_BLOCK} is also present (see class doc). */
        public static final Cell EMPTY_SPACE = new Cell(Kind.EMPTY, 0, 0);

        private static final int SHIFTED_BOUND = 16 + MAX_BRIDGE_DELTA;

        public Cell {
            if (kind == Kind.LAYERED && (height < LayerMath.MIN_LAYERS - SHIFTED_BOUND || height > LayerMath.MAX_LAYERS + SHIFTED_BOUND)) {
                throw new IllegalArgumentException("eligible height out of range: " + height);
            }
        }

        public boolean eligible() {
            return kind == Kind.LAYERED;
        }

        /** A same-Y ({@code windowLow == 0}) LAYERED cell -- the common case: the calling cell itself, or a same-Y neighbor. */
        public static Cell of(int height) {
            return new Cell(Kind.LAYERED, height, 0);
        }

        /**
         * A LAYERED cell whose own valid local window, re-expressed in the calling frame, is
         * {@code [windowLow, windowLow + 16]}, with {@code height} already shifted into the
         * calling frame too -- by the SAME signed amount as {@code windowLow} (see the class doc
         * for why that sign depends on the anchor, so neither value can be derived from the other
         * here without the caller's anchor knowledge).
         */
        public static Cell of(int height, int windowLow) {
            return new Cell(Kind.LAYERED, height, windowLow);
        }

        /** This cell's own valid local window, re-expressed in the calling frame: {@code [windowLow, windowLow + 16]}. */
        boolean isRepresentable(double candidate) {
            return candidate >= windowLow && candidate <= windowLow + 16;
        }
    }

    /**
     * Deterministic shared height at a straight two-cell edge -- the three-tier rule applied to
     * just the two edge-adjacent cells (see {@link #junctionHeight} for the full four-cell
     * version and the rule itself; this is the degenerate two-slot case, kept for callers that
     * only ever have an edge, not a full junction, to resolve).
     */
    public static OptionalDouble edgeMidpoint(Cell a, Cell b) {
        return resolve(new Cell[] {a, b});
    }

    /**
     * Deterministic shared height at a four-way junction (the corner touching this cell and its
     * two edge neighbors and one diagonal neighbor) -- see the class doc for the full three-tier
     * precedence rule. {@code nw}/{@code ne}/{@code sw}/{@code se} name positions in the 2x2 grid
     * local to THIS corner (not necessarily this cell's own compass corner -- see {@link
     * CornerHeights#sample}'s four call sites, which each rotate a different real cell into each
     * slot). {@code (nw,se)} and {@code (ne,sw)} are this junction's two diagonal pairs; the other
     * four cell pairings are edge-adjacent. Order-independent (iterating the four slots in any
     * order can never change which tier wins or what the LAYERED-only mean comes out to, since
     * integer addition is exactly commutative/associative) -- every one of the (up to four) real
     * participants that calls this with the same four (rotated) inputs agrees on the same result.
     *
     * <p>Within the LAYERED-only mean tier: fewer than two LAYERED cells means there is no real
     * partner to smooth with here -- including the "isolated layer" case, where a lone LAYERED
     * cell has only {@link Kind#NEUTRAL} neighbors at this corner -- so this returns empty
     * (preserve stock profile) rather than inventing a slope from one sample. Exactly two LAYERED
     * cells that are diagonal to EACH OTHER (not edge-adjacent) DO bridge to one identical vertex
     * height, the same averaging as any other 2-LAYERED junction -- per John's MINECRAFT-626
     * acceptance requirement ("a pair that touches only diagonally when the other two cells are
     * absent" must resolve one identical vertex height); the two cells still only meet at this
     * single corner point, but the vertex they share must now agree rather than fork into two
     * different heights.
     *
     * <p>MINECRAFT-626 round 2 (Wroosbit review on PR #9): a LAYERED candidate average is not
     * automatically representable by every LAYERED participant just because it's within {@link
     * #MAX_BRIDGE_DELTA} of all of them -- each cell can only ever render/collide within its OWN
     * local {@code [0,16]} span (re-expressed in the calling frame as {@code
     * [windowLow, windowLow+16]}). Clamping a value that falls outside one participant's window to
     * the nearest in-range value would silently substitute a DIFFERENT value for that one cell
     * while every other participant keeps the true shared value. So instead: the candidate
     * bridges only if it is simultaneously representable by EVERY LAYERED participant's own
     * window; otherwise this returns empty.
     *
     * <p>MINECRAFT-626 round 3 (John): the mean itself is now the EXACT equal-weight arithmetic
     * mean (a {@code double}, via a single division of an exactly-accumulated integer sum by an
     * exactly-known integer count), never rounded to the nearest sixteenth -- four participants at
     * heights 4, 8, 11, and 14 must resolve to exactly 9.25, not 9. Every one of the (up to four)
     * real participants computes this SAME division (same two integer operands, order-independent
     * integer sum), so by IEEE 754's determinism guarantee (same inputs, same floating-point
     * operation, always the same output) every participant's own call to this method, however it
     * rotates the four slots, produces a bit-identical {@code double}.
     */
    public static OptionalDouble junctionHeight(Cell nw, Cell ne, Cell sw, Cell se) {
        return resolve(new Cell[] {nw, ne, sw, se});
    }

    private static OptionalDouble resolve(Cell[] cells) {
        boolean anyFull = false;
        boolean anyEmpty = false;
        int count = 0;
        int sum = 0;
        for (Cell cell : cells) {
            switch (cell.kind()) {
                case FULL -> anyFull = true;
                case EMPTY -> anyEmpty = true;
                case LAYERED -> {
                    count++;
                    sum += cell.height();
                }
                case NEUTRAL -> {
                    // Contributes nothing to either an override or the mean.
                }
            }
        }
        // FULL wins outright, even over a simultaneous EMPTY (John: "FULL wins when the same
        // corner also touches empty space") -- checked before EMPTY, unconditionally.
        if (anyFull) {
            return OptionalDouble.of(FULL_HEIGHT);
        }
        if (anyEmpty) {
            return OptionalDouble.of(ZERO_HEIGHT);
        }
        // No cliff-delta cutoff here (MINECRAFT-626 round 3): John's own worked example (4, 8, 11,
        // 14) spans 10 sixteenths, over the OLD MAX_BRIDGE_DELTA=8 cutoff, and "with only layered
        // neighbors, keep the exact equal-weight average" names no magnitude exception. A real
        // cliff is now represented structurally, by a FULL/EMPTY neighbor at the corner (handled
        // above), not by how far apart two LAYERED heights happen to be.
        if (count < 2) {
            return OptionalDouble.empty();
        }
        double candidate = sum / (double) count;
        for (Cell cell : cells) {
            if (cell.eligible() && !cell.isRepresentable(candidate)) {
                return OptionalDouble.empty();
            }
        }
        return OptionalDouble.of(candidate);
    }
}
