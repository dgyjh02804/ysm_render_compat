package com.dgy.ysmrendercompat.mixin;

import com.dgy.ysmrendercompat.ReRenderProbe;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.0.14 probe, channel 1: counts FantasyEnding's whole-entity re-render tools.
 * <p>
 * Target is a third-party class that is not on this project's compile classpath (the mod is optional),
 * so it is named as a string and every reference here is {@code remap = false}: the target's own
 * descriptors already use the runtime class names, nothing about them may be rewritten.
 * <p>
 * Descriptors were read off the shipped jar with javap, not guessed - and the descriptor is not
 * optional here, because {@code RendererUtils} declares <em>two</em> methods called {@code render}:
 * <pre>
 *   (LivingEntityRenderer;LivingEntity;FFPoseStack;MultiBufferSource;I)V      &lt;- counted here
 *   (ItemStack;ItemDisplayContext;ZPoseStack;MultiBufferSource;IIBakedModel;)V &lt;- the item one
 * </pre>
 * The other target method, {@code renderEntity}, has no overload, but is given its full descriptor too
 * so both injections read the same way.
 * <p>
 * Both target methods are static, so Mixin requires the handlers to be static as well ("'static'
 * modifier of handler method does not match target" otherwise). The bodies only count; each one is
 * wrapped in {@code try/catch (Throwable)} so a probe failure can never break rendering.
 */
@Mixin(targets = "com.mega.uom.client.render.RendererUtils", remap = false)
public class RendererUtilsProbeMixin {

    /**
     * {@code RendererUtils.render(LivingEntityRenderer, LivingEntity, float, float, PoseStack,
     * MultiBufferSource, int)} - draws a whole living entity through the vanilla renderer.
     */
    @Inject(method = "render(Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V", at = @At("HEAD"), remap = false)
    private static void ysmrc$probeRendererUtilsRenderLiving(LivingEntityRenderer renderer, LivingEntity entity,
                                                             float entityYaw, float partialTick, PoseStack poseStack,
                                                             MultiBufferSource buffers, int packedLight,
                                                             CallbackInfo ci) {
        try {
            ReRenderProbe.ferTotal++;
            ReRenderProbe.ferLiving++;
            ReRenderProbe.ferThisFrame++;
            if (entity == Minecraft.getInstance().player) {
                ReRenderProbe.ferPlayer++;
                ReRenderProbe.lastRendererClass = "rer:" + ReRenderProbe.className(renderer);
                ReRenderProbe.lastEntity = ReRenderProbe.entityName(entity);
            }
        } catch (Throwable t) {
            ReRenderProbe.probeError(t);
        }
    }

    /**
     * {@code RendererUtils.renderEntity(EntityRenderer, Entity, float, PoseStack, MultiBufferSource,
     * int)} - the generic variant. A living entity drawn through this one is counted as {@code entity},
     * not as {@code living} (the two counters are separate on purpose, so the log says which entry
     * point FantasyEnding actually used).
     */
    @Inject(method = "renderEntity(Lnet/minecraft/client/renderer/entity/EntityRenderer;Lnet/minecraft/world/entity/Entity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V", at = @At("HEAD"), remap = false)
    private static void ysmrc$probeRendererUtilsRenderEntity(EntityRenderer renderer, Entity entity,
                                                             float partialTick, PoseStack poseStack,
                                                             MultiBufferSource buffers, int packedLight,
                                                             CallbackInfo ci) {
        try {
            ReRenderProbe.ferTotal++;
            ReRenderProbe.ferEntity++;
            ReRenderProbe.ferThisFrame++;
            if (entity == Minecraft.getInstance().player) {
                ReRenderProbe.ferPlayer++;
                ReRenderProbe.lastRendererClass = "rer:" + ReRenderProbe.className(renderer);
                ReRenderProbe.lastEntity = ReRenderProbe.entityName(entity);
            }
        } catch (Throwable t) {
            ReRenderProbe.probeError(t);
        }
    }
}
