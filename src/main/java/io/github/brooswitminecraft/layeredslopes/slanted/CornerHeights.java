package io.github.brooswitminecraft.layeredslopes.slanted;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;

import io.github.brooswitminecraft.layeredslopes.Anchor;
import io.github.brooswitminecraft.layeredslopes.LayeredBlock;

/**
 * Samples the four shared corner heights of a {@link SlantedLayeredBlock}
 * cell from whatever neighbor state is already resident in memory.
 *
 * <p>Every one of the eight neighbor lookups here (all four edge neighbors AND all four
 * diagonal ones) is gated on {@link LevelReader#hasChunkAt} first, never a bare
 * {@link BlockGetter#getBlockState} alone: on a real server, a position whose chunk isn't
 * loaded must read back as ineligible (preserve the stock flat profile) rather than risk
 * forcing that chunk to load just to decide whether to bridge a corner -- see MINECRAFT-621
 * review: "use a non-loading read on the server, including when only the fourth (diagonal)
 * chunk is absent." {@code level} is typed as the more general {@link BlockGetter} (matching
 * {@code Block#getShape}/{@code getCollisionShape}'s own parameter type), so the loaded check is
 * skipped only for a caller that hands in some other non-{@link LevelReader} {@link BlockGetter}
 * (e.g. a unit-test fake with no chunks to load in the first place) -- every real server/client
 * level is a {@link LevelReader}.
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
     * height -- the single source of truth both {@link SlantedLayeredBlock}'s collision shape and
     * {@link SlantedLayeredBlockEntityRenderer}'s render geometry read from, so the two paths can
     * never disagree about what height a given corner actually has (see MINECRAFT-621 review
     * finding on PR #5: render and collision must share the exact same corner profile).
     */
    public record ResolvedCorners(int nw, int ne, int sw, int se) {
    }

    /** Resolves {@code corners} against {@code ownHeight}, the cell's own flat (non-bridged) height. */
    public static ResolvedCorners resolve(Corners corners, int ownHeight) {
        return new ResolvedCorners(
                corners.nw().orElse(ownHeight),
                corners.ne().orElse(ownHeight),
                corners.sw().orElse(ownHeight),
                corners.se().orElse(ownHeight));
    }

    /**
     * Resolves a neighbor cell's eligibility/height for bridging with
     * {@code block}'s material: it must be a floor-anchored instance of
     * the exact same registered block (so a boundary against a different
     * material, a ceiling layer, a non-companion full block, air or
     * fluid is always ineligible -- see {@link SharedCornerMath.Cell}).
     */
    static SharedCornerMath.Cell resolve(LayeredBlock block, BlockState neighbor) {
        if (!neighbor.is(block) || neighbor.getValue(LayeredBlock.ANCHOR) != Anchor.FLOOR) {
            return SharedCornerMath.Cell.INELIGIBLE;
        }
        return SharedCornerMath.Cell.of(neighbor.getValue(LayeredBlock.LAYERS));
    }

    /** True unless {@code level} is a real {@link LevelReader} whose chunk at {@code pos} isn't loaded. */
    private static boolean isLoaded(BlockGetter level, BlockPos pos) {
        return !(level instanceof LevelReader reader) || reader.hasChunkAt(pos);
    }

    /**
     * Resolves the neighbor cell at {@code pos}, first checking {@link #isLoaded} so an unloaded
     * chunk -- edge or diagonal alike -- is always treated as ineligible rather than read.
     */
    private static SharedCornerMath.Cell resolveNeighbor(BlockGetter level, BlockPos pos, LayeredBlock block) {
        if (!isLoaded(level, pos)) {
            return SharedCornerMath.Cell.INELIGIBLE;
        }
        return resolve(block, level.getBlockState(pos));
    }

    /** Computes all four shared corner heights for the cell at {@code pos}. */
    public static Corners sample(BlockGetter level, BlockPos pos, LayeredBlock block, BlockState self) {
        SharedCornerMath.Cell center = resolve(block, self);

        SharedCornerMath.Cell north = resolveNeighbor(level, pos.north(), block);
        SharedCornerMath.Cell south = resolveNeighbor(level, pos.south(), block);
        SharedCornerMath.Cell west = resolveNeighbor(level, pos.west(), block);
        SharedCornerMath.Cell east = resolveNeighbor(level, pos.east(), block);
        SharedCornerMath.Cell northWest = resolveNeighbor(level, pos.north().west(), block);
        SharedCornerMath.Cell northEast = resolveNeighbor(level, pos.north().east(), block);
        SharedCornerMath.Cell southWest = resolveNeighbor(level, pos.south().west(), block);
        SharedCornerMath.Cell southEast = resolveNeighbor(level, pos.south().east(), block);

        return new Corners(
                SharedCornerMath.junctionHeight(northWest, north, west, center),
                SharedCornerMath.junctionHeight(north, northEast, center, east),
                SharedCornerMath.junctionHeight(west, center, southWest, south),
                SharedCornerMath.junctionHeight(center, east, south, southEast));
    }
}
