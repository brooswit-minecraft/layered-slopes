package io.github.brooswitminecraft.layeredslopes.slanted;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

import io.github.brooswitminecraft.layeredslopes.Anchor;
import io.github.brooswitminecraft.layeredslopes.LayeredBlock;

/**
 * Samples the four shared corner heights of a {@link SlantedLayeredBlock}
 * cell from whatever neighbor state is already resident in memory.
 *
 * <p>Every lookup here is a plain {@link BlockGetter#getBlockState}, which
 * never forces a chunk to load -- an unloaded neighbor simply reads back
 * as the level's "empty"/default state (never thrown), which this class
 * then correctly treats as ineligible (preserve the stock flat profile)
 * rather than guessing a height for data it doesn't actually have.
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

    /** Computes all four shared corner heights for the cell at {@code pos}. */
    public static Corners sample(BlockGetter level, BlockPos pos, LayeredBlock block, BlockState self) {
        SharedCornerMath.Cell center = resolve(block, self);

        SharedCornerMath.Cell north = resolve(block, level.getBlockState(pos.north()));
        SharedCornerMath.Cell south = resolve(block, level.getBlockState(pos.south()));
        SharedCornerMath.Cell west = resolve(block, level.getBlockState(pos.west()));
        SharedCornerMath.Cell east = resolve(block, level.getBlockState(pos.east()));
        SharedCornerMath.Cell northWest = resolve(block, level.getBlockState(pos.north().west()));
        SharedCornerMath.Cell northEast = resolve(block, level.getBlockState(pos.north().east()));
        SharedCornerMath.Cell southWest = resolve(block, level.getBlockState(pos.south().west()));
        SharedCornerMath.Cell southEast = resolve(block, level.getBlockState(pos.south().east()));

        return new Corners(
                SharedCornerMath.junctionHeight(northWest, north, west, center),
                SharedCornerMath.junctionHeight(north, northEast, center, east),
                SharedCornerMath.junctionHeight(west, center, southWest, south),
                SharedCornerMath.junctionHeight(center, east, south, southEast));
    }
}
