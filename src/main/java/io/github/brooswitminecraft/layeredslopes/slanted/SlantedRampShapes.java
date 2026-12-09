package io.github.brooswitminecraft.layeredslopes.slanted;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import io.github.brooswitminecraft.layeredslopes.Anchor;

/**
 * Builds the bounded voxel-shape approximation {@code LayeredBlock#getShape}/{@code
 * getCollisionShape} use once MINECRAFT-625's slanted reshaping is enabled -- ported from the
 * MINECRAFT-621 prototype's {@code SlantedLayeredBlock#rampShape}, generalized to cover BOTH
 * anchors (the prototype's first slice was floor-anchored only).
 *
 * <p>Not an exact ramp mesh: the cell's footprint is split into four fixed quadrant columns
 * (NW/NE/SW/SE), each one a single box whose far face is that quadrant's shared corner height
 * (falling back to this cell's own flat height where that corner didn't bridge). That keeps the
 * shape to at most four boxes regardless of neighbor configuration -- cheap for {@code
 * Level.clip} (vanilla's collider contract, the same one DIV's wheel rays use) and for player
 * collision -- while still tracking the same corner heights the render model uses.
 *
 * <p>For a floor-anchored cell each quadrant box runs from the floor (y=0) up to that quadrant's
 * corner height. For a ceiling-anchored cell it is the mirror image: each box runs from that
 * quadrant's corner height down to the ceiling (y=16), i.e. from {@code 16-height} up to 16 --
 * matching {@code LayerMath.minY(true, layers) == 16-layers}, so a fully-filled ceiling corner
 * (height 16) and a fully-filled floor corner (height 16) both resolve to the same full-height
 * box, exactly like the stock flat shapes already agree at layers=16.
 */
public final class SlantedRampShapes {
    private SlantedRampShapes() {}

    /** The ramp shape for {@code corners}, anchored as given. */
    public static VoxelShape build(Anchor anchor, CornerHeights.ResolvedCorners corners) {
        boolean ceiling = anchor.isCeiling();
        VoxelShape shape = quadrantBox(0, 0, ceiling, corners.nw());
        shape = Shapes.joinUnoptimized(shape, quadrantBox(8, 0, ceiling, corners.ne()), BooleanOp.OR);
        shape = Shapes.joinUnoptimized(shape, quadrantBox(0, 8, ceiling, corners.sw()), BooleanOp.OR);
        shape = Shapes.joinUnoptimized(shape, quadrantBox(8, 8, ceiling, corners.se()), BooleanOp.OR);
        return shape.optimize();
    }

    private static VoxelShape quadrantBox(int minX, int minZ, boolean ceiling, double height) {
        return ceiling
                ? Block.box(minX, 16 - height, minZ, minX + 8, 16, minZ + 8)
                : Block.box(minX, 0, minZ, minX + 8, height, minZ + 8);
    }
}
