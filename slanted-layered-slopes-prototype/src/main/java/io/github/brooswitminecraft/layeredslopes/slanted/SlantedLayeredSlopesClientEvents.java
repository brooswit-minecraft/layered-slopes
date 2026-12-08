package io.github.brooswitminecraft.layeredslopes.slanted;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/**
 * Client-only registration for this companion mod: the neighbor-aware block entity renderer that
 * gives {@link SlantedLayeredBlock} its shared-corner render geometry. Split out of the root
 * {@code layeredslopes} module's {@code ClientEvents} along with the rest of this prototype
 * (MINECRAFT-621, Wroosbit's separable-companion-mod review finding on PR #5).
 */
@EventBusSubscriber(modid = SlantedLayeredSlopesMod.MODID, value = Dist.CLIENT)
public final class SlantedLayeredSlopesClientEvents {
    private SlantedLayeredSlopesClientEvents() {}

    @SubscribeEvent
    public static void blockEntityRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(SlantedLayeredSlopesMod.SLANTED_LAYERED_DIRT_BLOCK_ENTITY.get(),
                SlantedLayeredBlockEntityRenderer::new);
    }
}
