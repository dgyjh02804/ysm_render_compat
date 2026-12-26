package com.dgy.ysmrendercompat.mixin;

import com.dgy.ysmrendercompat.ReRenderProbe;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.0.14 probe, channel 3: counts <em>every</em> call to {@code LivingEntityRenderer.render}, no
 * matter who makes it. Channels 1 and 2 only see FantasyEnding's own doorways; this one is deliberately
 * blind to the caller, so "somebody drew the player's model a second time" is measurable even if it
 * happens through a path nobody thought of.
 * <p>
 * Unlike the other two probes this targets a Minecraft class, so it uses the normal remapping setup -
 * same shape as the existing {@code AccessorLivingEntityRenderer}, no {@code remap = false} anywhere:
 * the refmap turns {@code render} into its SRG name at runtime (javap on the runtime jar:
 * {@code m_7392_(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V}).
 * <p>
 * The handler is <b>not</b> static, and that is required, not a style choice: Mixin refuses a static
 * handler for an instance target ("'static' modifier of handler method does not match target"), and a
 * non-static handler is what makes {@code this} - the actual renderer instance - reachable. That is
 * the field that answers "is it the vanilla {@code PlayerRenderer}, or YSM's own renderer, that is
 * being asked to draw the player".
 * <p>
 * Counting only, inside {@code try/catch (Throwable)}: this sits at the head of the hot path for every
 * living entity on screen, so it must be cheap and it must never throw.
 */
@Mixin(LivingEntityRenderer.class)
public class LivingEntityRendererProbeMixin {

    /**
     * {@code LivingEntityRenderer.render(LivingEntity, float, float, PoseStack, MultiBufferSource, int)}.
     * <p>
     * Reads: {@code ler/s} = all living entities per second, {@code lerPlayer} = the local player per
     * second. In third person the vanilla path legitimately calls this once per frame for the local
     * player, so {@code lerPlayer} on its own is not proof of a second pass - what matters is its size
     * against the frame rate, or how it changes between the two runs (halo item worn / removed).
     */
    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V", at = @At("HEAD"))
    private void ysmrc$probeLivingEntityRendererRender(LivingEntity entity, float entityYaw, float partialTick,
                                                        PoseStack poseStack, MultiBufferSource buffers,
                                                        int packedLight, CallbackInfo ci) {
        try {
            ReRenderProbe.lerTotal++;
            if (entity == Minecraft.getInstance().player) {
                ReRenderProbe.lerPlayer++;
                ReRenderProbe.lastRendererClass = "ler:" + ReRenderProbe.className(this);
                ReRenderProbe.lastEntity = ReRenderProbe.entityName(entity);
            }
        } catch (Throwable t) {
            ReRenderProbe.probeError(t);
        }
    }
}
