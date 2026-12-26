package com.dgy.ysmrendercompat;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

/**
 * Client-side initialization and event registration.
 * <p>
 * Registers a listener for {@link RenderLivingEvent.Post} to replay
 * halo render layers from the vanilla {@link PlayerRenderer} on top of
 * players rendered by non-vanilla renderers (e.g. YSM).
 * Supports GoetyRevelation, Goety, and FantasyEnding halos.
 */
@OnlyIn(Dist.CLIENT)
public class YsmRenderCompatClient {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static boolean initialized = false;

    public static void init() {
        if (initialized) return;
        initialized = true;

        boolean goetyLoaded = ModList.get().isLoaded("goety_revelation");
        boolean ysmLoaded = ModList.get().isLoaded("yes_steve_model");
        boolean fantasyLoaded = ModList.get().isLoaded("fantasy_ending");

        LOGGER.info("GoetyRevelation: {}, YSM: {}, FantasyEnding: {}", goetyLoaded, ysmLoaded, fantasyLoaded);

        // Register on the Forge EVENT_BUS (not mod bus) for render events
        MinecraftForge.EVENT_BUS.addListener(YsmRenderCompatClient::onRenderLivingPost);

        // Register resource reload listener to invalidate cached layers
        MinecraftForge.EVENT_BUS.addListener(YsmRenderCompatClient::onAddReloadListener);

        // Frame counter for the general/logRenderState calls-per-frame diagnostic
        MinecraftForge.EVENT_BUS.addListener(YsmRenderCompatClient::onRenderTick);

        LOGGER.info("YSM Render Compat initialized");

        // 1.0.13: report every general-section switch that differs from its default, exactly once.
        // If the config is not loaded yet at this point, the call does nothing and the render tick
        // below retries it -- either way the line appears once, and never twice.
        YsmRenderCompatConfig.logNonDefaultGeneralSwitches();
    }

    /**
     * Fired after every living entity is rendered.
     * If a non-vanilla renderer (e.g. YSM) handled the player, we replay
     * halo layers from the vanilla PlayerRenderer to restore mod-added effects.
     */
    private static void onRenderLivingPost(RenderLivingEvent.Post event) {
        // Only handle players
        if (!(event.getEntity() instanceof AbstractClientPlayer player)) return;

        // Skip if the vanilla PlayerRenderer handled this player (layers already ran)
        if (event.getRenderer() instanceof PlayerRenderer) return;

        // 1.0.15: before the replay runs, record who actually triggered it. 1.0.14 left a contradiction
        // (lerPlayer = 0, i.e. no LivingEntityRenderer.render call ever saw the local player, yet the
        // halo is visible on the local player), so "which entity, which renderer class, is it the local
        // player" has to be read at the one place that knows: here. Logging only - nothing below changes.
        try {
            boolean evtIsLocalPlayer = event.getEntity() == Minecraft.getInstance().player;
            ReRenderProbe.evtEntity = ReRenderProbe.triggerLabel(event.getEntity());
            ReRenderProbe.evtRenderer = ReRenderProbe.rendererFullName(event.getRenderer());
            ReRenderProbe.evtIsPlayer = evtIsLocalPlayer;
            ReRenderProbe.countReplay(evtIsLocalPlayer);
        } catch (Throwable t) {
            ReRenderProbe.probeError(t);
        }

        // Replay halo render layers on top of the custom-rendered model
        GoetyLayerRenderer.renderEffects(
                player,
                event.getPoseStack(),
                event.getMultiBufferSource(),
                event.getPackedLight(),
                event.getPartialTick()
        );
    }

    /**
     * Feeds the frame counter used by {@code general/logRenderState}.
     * <p>
     * {@link TickEvent.RenderTickEvent} fires twice per client frame; only the
     * {@link TickEvent.Phase#START} pass is counted so {@code frames/s} is the real frame rate
     * and {@code calls/frame} stays meaningful.
     */
    private static void onRenderTick(TickEvent.RenderTickEvent event) {
        // 1.0.13 fallback for the startup config self-check: if client setup ran before the config was
        // loaded, this prints it on the first frame instead. Guarded inside, so it happens once.
        YsmRenderCompatConfig.logNonDefaultGeneralSwitches();
        if (event.phase != TickEvent.Phase.START) return;
        GoetyLayerRenderer.onFrameTick();
        // 1.0.14: same once-per-frame hook feeds the whole-entity re-render probe (see ReRenderProbe).
        ReRenderProbe.onFrameTick();
    }

    /**
     * Clear cached layers on resource reload so they're recreated with fresh models.
     */
    private static void onAddReloadListener(AddReloadListenerEvent event) {
        GoetyLayerRenderer.invalidateCache();
        LOGGER.debug("GoetyLayerRenderer cache invalidated due to resource reload");
    }
}
