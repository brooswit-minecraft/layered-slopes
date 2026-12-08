package io.github.brooswitminecraft.layeredslopes.slanted;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import io.github.brooswitminecraft.layeredslopes.LayeredSlopesMod;

/**
 * Exists purely so {@link SlantedLayeredBlock} has a level+pos the client can hand to a
 * {@code BlockEntityRenderer} (see {@link SlantedLayeredBlockEntityRenderer}): plain static block
 * models / {@code BakedModel#getQuads} have no level or position to sample neighbors with, which
 * was exactly the blocker the stock flat render (MINECRAFT-621 review finding on PR #5) was stuck
 * on. This block entity carries no persisted data of its own -- every corner height it needs is
 * recomputed live each frame from {@link CornerHeights#sample}, the same call the collision shape
 * already makes, so there is nothing here that could ever drift out of sync with a save.
 */
public final class SlantedLayeredBlockEntity extends BlockEntity {
    public SlantedLayeredBlockEntity(BlockPos pos, BlockState state) {
        super(LayeredSlopesMod.SLANTED_LAYERED_DIRT_BLOCK_ENTITY.get(), pos, state);
    }
}
