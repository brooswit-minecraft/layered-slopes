package io.github.brooswitminecraft.layeredslopes;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A {@link LayeredBlock} that reacts when it loses support directly below
 * or above it. Every registered material uses this class (see
 * {@link LayeredSlopesMod#registerLayered}), not just the gravity-themed
 * ones (End stone, Sand, Gravel) -- MINECRAFT-617 asked for this mechanic
 * on any layered block, not a material-specific one. Ordinary placement/
 * stacking is unchanged from the base {@link LayeredBlock} -- only the
 * reaction to a neighbor directly below/above changing is added:
 *
 * <ul>
 *   <li>Support below (any non-air neighbor; this is deliberately simpler
 *       than a sturdy-face check, matching this feature's "neighbor support
 *       removal" framing): rests as an ordinary floor-anchored stack. This
 *       wins over everything else, including flipping an existing ceiling
 *       hang back to the floor if support below reappears.</li>
 *   <li>No support below but support above: re-anchors in place as an
 *       inverted ceiling layer, same layer count, instead of falling.</li>
 *   <li>Support neither below nor above: the whole stack falls straight
 *       down to the first non-air cell. Landing on a compatible
 *       floor-anchored stack of the *same registered block* merges into
 *       it, capped at one full block; any overflow lands in the cell above
 *       instead of being lost. Landing on anything else (a solid block, a
 *       different layered material, a ceiling-anchored stack) rests on top
 *       of it as a new floor-anchored stack instead.</li>
 * </ul>
 *
 * Settling is deferred by one tick from the triggering neighbor change
 * (the same pattern vanilla gravity blocks use) so a chain of neighbor
 * updates within a single change resolves cleanly rather than recursing.
 * The decision/merge arithmetic itself lives in {@link LayeredSupport}.
 */
public class GravityLayeredBlock extends LayeredBlock {
    public static final MapCodec<GravityLayeredBlock> CODEC = simpleCodec(GravityLayeredBlock::new);

    public GravityLayeredBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
            LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        BlockState updated = super.updateShape(state, direction, neighborState, level, pos, neighborPos);
        if ((direction == Direction.UP || direction == Direction.DOWN) && level instanceof ServerLevel serverLevel) {
            serverLevel.scheduleTick(pos, this, 1);
        }
        return updated;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockState current = level.getBlockState(pos);
        if (!current.is(this)) {
            return;
        }
        settle(level, pos, current);
    }

    private boolean isCompatibleFloorStack(BlockState state) {
        return state.is(this) && state.getValue(ANCHOR) == Anchor.FLOOR;
    }

    private void settle(ServerLevel level, BlockPos pos, BlockState state) {
        boolean supportedBelow = !level.getBlockState(pos.below()).isAir();
        boolean supportedAbove = !level.getBlockState(pos.above()).isAir();
        switch (LayeredSupport.resolve(supportedBelow, supportedAbove)) {
            case ORDINARY -> {
                if (state.getValue(ANCHOR) != Anchor.FLOOR) {
                    level.setBlockAndUpdate(pos, state.setValue(ANCHOR, Anchor.FLOOR));
                }
            }
            case LAYER_UPWARD -> {
                if (state.getValue(ANCHOR) != Anchor.CEILING) {
                    level.setBlockAndUpdate(pos, state.setValue(ANCHOR, Anchor.CEILING));
                }
            }
            case FALL -> fall(level, pos, state);
        }
    }

    private void fall(ServerLevel level, BlockPos pos, BlockState state) {
        int fallingLayers = state.getValue(LAYERS);
        BlockPos cursor = pos;
        while (cursor.getY() > level.getMinBuildHeight() && level.getBlockState(cursor.below()).isAir()) {
            cursor = cursor.below();
        }
        BlockPos obstructionPos = cursor.below();
        BlockState obstruction = level.getBlockState(obstructionPos);

        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        if (isCompatibleFloorStack(obstruction)) {
            int landingLayers = obstruction.getValue(LAYERS);
            int merged = LayeredSupport.mergedLayers(fallingLayers, landingLayers);
            int overflow = LayeredSupport.overflowLayers(fallingLayers, landingLayers);
            level.setBlock(obstructionPos, obstruction.setValue(LAYERS, merged), Block.UPDATE_ALL);
            if (overflow > 0) {
                level.setBlock(cursor, defaultBlockState().setValue(ANCHOR, Anchor.FLOOR).setValue(LAYERS, overflow),
                        Block.UPDATE_ALL);
            }
        } else {
            level.setBlock(cursor, defaultBlockState().setValue(ANCHOR, Anchor.FLOOR).setValue(LAYERS, fallingLayers),
                    Block.UPDATE_ALL);
        }
    }
}
