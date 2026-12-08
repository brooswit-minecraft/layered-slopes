package io.github.brooswitminecraft.layeredslopes.slanted;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Entry point and registry for the Slanted Layered Slopes prototype, a separate opt-in companion
 * mod to Layered Slopes (MINECRAFT-621). Split out of the main {@code layeredslopes} mod/jar
 * (Wroosbit's CHANGES_REQUESTED review on PR #5: the prototype must be a genuinely separable
 * companion artifact, not bundled into the existing Layered Slopes release) into its own Gradle
 * subproject, with its own mod id, registry namespace and jar, depending on the root
 * {@code layeredslopes} module only for the handful of public classes it reuses
 * ({@code LayeredBlock}, {@code Anchor}, {@code LayerMath}).
 *
 * <p>Registered under this mod's own {@value #MODID} namespace -- never the root module's
 * {@code layeredslopes} or legacy {@code dynamicterrain} namespace -- so this prototype can never
 * collide with, replace, or otherwise affect anything the root module ships.
 */
@Mod(SlantedLayeredSlopesMod.MODID)
public class SlantedLayeredSlopesMod {
    public static final String MODID = "layeredslopesslanted";

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MODID);

    /**
     * Opt-in companion block that bridges shared corner heights with touching eligible
     * neighbors of this exact block (see {@link SlantedLayeredBlock}). Purely additive, new
     * content with no effect on anything the root {@code layeredslopes} module registers.
     */
    public static final DeferredBlock<SlantedLayeredBlock> SLANTED_LAYERED_DIRT =
            BLOCKS.registerBlock("slanted_layered_dirt", SlantedLayeredBlock::new,
                    BlockBehaviour.Properties.ofFullCopy(Blocks.DIRT).noOcclusion());

    /**
     * Backs {@link #SLANTED_LAYERED_DIRT}'s {@code BlockEntityRenderer} (see
     * {@link SlantedLayeredBlockEntity}) -- the only reason this block entity exists is to give
     * render code a level+pos to call {@code CornerHeights.sample} with.
     */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SlantedLayeredBlockEntity>> SLANTED_LAYERED_DIRT_BLOCK_ENTITY =
            BLOCK_ENTITIES.register("slanted_layered_dirt", () -> BlockEntityType.Builder.of(
                    SlantedLayeredBlockEntity::new, SLANTED_LAYERED_DIRT.get()).build(null));

    public static final DeferredItem<net.minecraft.world.item.BlockItem> SLANTED_LAYERED_DIRT_ITEM =
            ITEMS.registerSimpleBlockItem(SLANTED_LAYERED_DIRT);

    public SlantedLayeredSlopesMod(IEventBus modEventBus, ModContainer modContainer) {
        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        BLOCK_ENTITIES.register(modEventBus);
        modEventBus.addListener(this::addCreative);
    }

    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.NATURAL_BLOCKS) {
            event.accept(SLANTED_LAYERED_DIRT_ITEM);
        }
    }
}
