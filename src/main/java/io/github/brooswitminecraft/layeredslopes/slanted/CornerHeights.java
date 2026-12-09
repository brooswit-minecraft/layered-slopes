package io.github.brooswitminecraft.layeredslopes.slanted;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import io.github.brooswitminecraft.layeredslopes.Anchor;
import io.github.brooswitminecraft.layeredslopes.LayeredBlock;

/**
 * Samples the four shared corner heights of a {@link LayeredBlock} cell from whatever neighbor
 * state is already resident in memory.
 *
 * <p>Moved into the root {@code layeredslopes} module for MINECRAFT-625 (reshaping the EXISTING
 * registered layered blocks in place) from its MINECRAFT-621 origin in the now-separate
 * {@code slanted-layered-slopes-prototype} companion subproject, which depends on this copy
 * rather than keeping its own. Generalized from that prototype's floor-anchored-only
 * {@code SlantedLayeredBlock} case to work for EITHER anchor: callers pass the {@link Anchor} a
 * neighbor must share with the center cell to bridge at all (see MINECRAFT-625's "neighboring
 * eligible ceiling layers must share slanted underside corners" requirement) -- a floor cell only
 * ever bridges with floor neighbors, a ceiling cell only ever bridges with ceiling neighbors,
 * never mixed, since the two anchors measure height from opposite references.
 *
 * <p>Every one of the eight neighbor lookups here (all four edge neighbors AND all four
 * diagonal ones) reads the neighbor's state through {@link #resolveLoadedState}, never a bare
 * {@link BlockGetter#getBlockState} alone. On a real {@link Level} this reads the already-cached
 * {@link LevelChunk} via {@link net.minecraft.world.level.chunk.ChunkSource#getChunkNow} and
 * reads its in-memory state directly, rather than going through {@code Level#getBlockState}'s own
 * {@code ChunkSource#getChunk} path -- a real, confirmed difference, not a style choice
 * (MINECRAFT-626 investigation of NeoForge 21.1.265's decompiled {@code ServerChunkCache}):
 * {@code ServerChunkCache#getChunk(x, z, status, requireChunk)} checks {@code
 * Thread.currentThread() != this.mainThread} BEFORE even consulting its own small chunk cache, and
 * when true (i.e. called from any thread other than the level's own, such as the async lighting
 * worker) unconditionally reschedules the real chunk fetch onto the main thread and {@code
 * CompletableFuture.join()}s on it -- regardless of whether that chunk is already fully resident.
 * That cross-thread join is exactly what deadlocked Save and Quit (MINECRAFT-626): the lighting
 * worker's shape query joined on a main-thread task that the main thread -- itself blocked
 * elsewhere during shutdown -- never got around to running. {@code ServerChunkCache#getChunkNow},
 * by contrast, is overridden specifically to return {@code null} immediately when called off the
 * main thread, never dispatching or blocking; this class relies on exactly that property, not on
 * {@link LevelReader#hasChunkAt}, which only proves the chunk is resident right now and says
 * nothing about whether the very next {@code getBlockState} call on it would take the
 * cross-thread path. {@code level} is typed as the more general {@link BlockGetter} (matching
 * {@code Block#getShape}/{@code getCollisionShape}'s own parameter type); the {@link LevelReader}
 * fallback below covers any caller that hands in some other non-{@link Level} {@link BlockGetter}
 * (e.g. a unit-test fake, or the client's render-time {@code RenderChunkRegion}, which is never
 * allowed to touch an unloaded chunk in the first place).
 *
 * <p>Corner naming follows compass points looking down at the cell from
 * above: NW/NE/SW/SE, where north is -Z and west is -X, matching
 * {@code Direction.NORTH}/{@code Direction.WEST}. Each corner is a 4-way
 * junction shared with the two edge-adjacent neighbors and the one
 * diagonal neighbor on that side.
 */
public final class CornerHeights {
    private CornerHeights() {}

    /** The four shared corner heights (sixteenths), or empty where that corner doesn't bridge. */
    public record Corners(java.util.OptionalInt nw, java.util.OptionalInt ne,
            java.util.OptionalInt sw, java.util.OptionalInt se) {
    }

    /**
     * {@link Corners} with every empty (non-bridging) corner filled in with this cell's own flat
     * height -- the single source of truth both the shape override and the client render model
     * read from, so the two paths can never disagree about what height a given corner actually
     * has (see MINECRAFT-621 review finding on PR #5: render and collision must share the exact
     * same corner profile).
     */
    public record ResolvedCorners(int nw, int ne, int sw, int se) {
    }

    /**
     * Resolves {@code corners} against {@code ownHeight}, the cell's own flat (non-bridged)
     * height. No clamping needed: {@link SharedCornerMath#junctionHeight} only ever returns a
     * value that's already representable by every participant it bridged -- this cell (always a
     * {@code dy == 0} participant in every call {@link #sample} makes) included -- so any present
     * value here is already within this cell's own {@code [0,16]} range (MINECRAFT-626 Wroosbit
     * review on PR #9: clamping a value that fell outside only ONE participant's own window used
     * to silently substitute a different, non-matching value for that side instead of leaving the
     * corner unbridged).
     */
    public static ResolvedCorners resolve(Corners corners, int ownHeight) {
        return new ResolvedCorners(
                corners.nw().orElse(ownHeight),
                corners.ne().orElse(ownHeight),
                corners.sw().orElse(ownHeight),
                corners.se().orElse(ownHeight));
    }

    /**
     * Resolves a neighbor cell's eligibility/height for bridging with {@code block}'s material at
     * {@code anchor}: it must be an instance of the exact same registered block anchored the exact
     * same way as the center cell (so a boundary against a different material, the OTHER anchor, a
     * non-layered full block, air or fluid is always ineligible -- see {@link SharedCornerMath.Cell}).
     */
    static SharedCornerMath.Cell resolve(LayeredBlock block, BlockState neighbor, Anchor anchor) {
        return resolve(block, neighbor, anchor, 0);
    }

    /**
     * {@code dy} re-expresses a neighbor found {@code dy} blocks above/below the center cell's own
     * Y into the center's frame (MINECRAFT-626: see {@link #resolveNeighbor}), so two eligible
     * cells at different world Y but the same effective world-space reference surface still
     * compare equal -- in BOTH {@link SharedCornerMath.Cell}'s {@code height} and {@code
     * windowLow}, with the SAME sign, because they are the same {@code s*height} transform
     * applied to two different base quantities (the raw height, and the cell's own {@code [0,16]}
     * span) and so must move together, not independently:
     *
     * <p>A FLOOR cell's reference surface (its top) is {@code Y*16 + height} -- i.e. {@code
     * s = +1} -- so a neighbor's height, AND its own {@code [0,16]} window, both shift by {@code
     * +dy*16} to land in the center's frame: {@code height' = height + dy*16}, {@code windowLow =
     * dy*16}.
     *
     * <p>A CEILING cell's reference surface (its underside) is {@code Y*16 + (16 - height)} --
     * i.e. {@code s = -1} -- so solving {@code centerY*16 + (16-centerHeight) = (centerY+dy)*16 +
     * (16-neighborHeight)} for what height the center frame would need gives {@code neighborHeight
     * - dy*16}, and -- confirmed by directly deriving what RANGE that shifted value can actually
     * take as {@code neighborHeight} ranges over its own real {@code [0,16]}: {@code [-dy*16,
     * -dy*16+16]}, NOT {@code [dy*16, dy*16+16]} -- the window must shift by that SAME {@code -1}
     * factor too: {@code windowLow = -dy*16}. Giving {@code height} the ceiling sign while leaving
     * {@code windowLow} unsigned (an earlier draft of this fix did exactly that) checks the
     * correctly-shifted height against the WRONG window, which can silently make every real
     * ceiling cross-Y bridge fail (or spuriously pass) depending on the specific heights involved
     * -- caught only by actually deriving and world-verifying a concrete ceiling example end to
     * end, not by pattern-matching the floor case.
     */
    private static SharedCornerMath.Cell resolve(LayeredBlock block, BlockState neighbor, Anchor anchor, int dy) {
        if (!neighbor.is(block) || neighbor.getValue(LayeredBlock.ANCHOR) != anchor) {
            return SharedCornerMath.Cell.INELIGIBLE;
        }
        int s = anchor.isCeiling() ? -1 : 1;
        return SharedCornerMath.Cell.of(neighbor.getValue(LayeredBlock.LAYERS) + s * dy * 16, s * dy * 16);
    }

    /**
     * The state at {@code pos} if it can be read without any risk of a cross-thread chunk-load
     * dispatch/join, else {@code null}. See the class doc for why a bare {@code
     * LevelReader#hasChunkAt} check is not sufficient on its own.
     */
    @Nullable
    private static BlockState resolveLoadedState(BlockGetter level, BlockPos pos) {
        if (level instanceof Level realLevel) {
            LevelChunk chunk = realLevel.getChunkSource().getChunkNow(
                    SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
            return chunk != null ? chunk.getBlockState(pos) : null;
        }
        if (level instanceof LevelReader reader && !reader.hasChunkAt(pos)) {
            return null;
        }
        return level.getBlockState(pos);
    }

    /** Y offsets (in blocks, relative to the center cell) tried for a bridging neighbor, in priority order. */
    private static final int[] NEIGHBOR_DY = {0, 1, -1};

    /**
     * Resolves the neighbor column at {@code pos}'s XZ, preferring the cell at the center's own Y
     * but also trying one block above/below (see {@link #NEIGHBOR_DY}) -- a natural terrain step
     * routinely puts the actual touching eligible layered column at an adjacent Y, never the
     * center's own (MINECRAFT-626: a natural four-column corner where two columns meet only
     * because one sits a block higher/lower than the other). Returns the FIRST eligible candidate
     * found in that order; {@link #resolve(LayeredBlock, BlockState, Anchor, int)} re-expresses
     * its height in the center's own Y frame so it stays directly comparable regardless of which
     * Y it was actually found at. Every candidate position goes through {@link #resolveLoadedState}
     * first, so an unloaded (or unsafe-to-synchronously-read) chunk -- edge, diagonal, or a
     * different Y in the same already-loaded column alike -- is always treated as ineligible
     * rather than read.
     */
    private static SharedCornerMath.Cell resolveNeighbor(BlockGetter level, BlockPos pos, LayeredBlock block, Anchor anchor) {
        for (int dy : NEIGHBOR_DY) {
            BlockPos candidate = dy == 0 ? pos : pos.above(dy);
            BlockState neighbor = resolveLoadedState(level, candidate);
            if (neighbor == null) {
                continue;
            }
            SharedCornerMath.Cell resolved = resolve(block, neighbor, anchor, dy);
            if (resolved.eligible()) {
                return resolved;
            }
        }
        return SharedCornerMath.Cell.INELIGIBLE;
    }

    /**
     * Computes all four shared corner heights for the cell at {@code pos}, bridging only with
     * neighbors anchored the same way as {@code self} (see class doc).
     */
    public static Corners sample(BlockGetter level, BlockPos pos, LayeredBlock block, BlockState self) {
        Anchor anchor = self.getValue(LayeredBlock.ANCHOR);
        SharedCornerMath.Cell center = resolve(block, self, anchor);

        SharedCornerMath.Cell north = resolveNeighbor(level, pos.north(), block, anchor);
        SharedCornerMath.Cell south = resolveNeighbor(level, pos.south(), block, anchor);
        SharedCornerMath.Cell west = resolveNeighbor(level, pos.west(), block, anchor);
        SharedCornerMath.Cell east = resolveNeighbor(level, pos.east(), block, anchor);
        SharedCornerMath.Cell northWest = resolveNeighbor(level, pos.north().west(), block, anchor);
        SharedCornerMath.Cell northEast = resolveNeighbor(level, pos.north().east(), block, anchor);
        SharedCornerMath.Cell southWest = resolveNeighbor(level, pos.south().west(), block, anchor);
        SharedCornerMath.Cell southEast = resolveNeighbor(level, pos.south().east(), block, anchor);

        return new Corners(
                SharedCornerMath.junctionHeight(northWest, north, west, center),
                SharedCornerMath.junctionHeight(north, northEast, center, east),
                SharedCornerMath.junctionHeight(west, center, southWest, south),
                SharedCornerMath.junctionHeight(center, east, south, southEast));
    }
}
