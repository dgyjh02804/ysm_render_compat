package com.dgy.ysmrendercompat.mixin;

import com.dgy.ysmrendercompat.ReRenderProbe;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.0.14 probe, channel 2: counts FantasyEnding's client render hook.
 * <p>
 * {@code ClientHooks.afterLevelBeforeRenderStackModify} runs while an entity's render stack is being
 * built, which is the place where anything FantasyEnding adds around a living entity's render has to
 * pass through. It fires for every living entity, hence the separate {@code hookPlayer} counter: the
 * question is only ever about the local player.
 * <p>
 * Same rule as the other third-party target: string target, {@code remap = false}, and a static
 * handler because the target method is static. javap on the shipped jar gives
 * {@code (Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;FZLnet/minecraft/world/entity/LivingEntity;)V}
 * (the generic {@code <T extends LivingEntity>} erases to {@code LivingEntity}). The {@code boolean}
 * parameter's meaning is unknown from the descriptor alone - it is captured positionally and not used.
 * <p>
 * The body only counts, inside {@code try/catch (Throwable)}: this runs in the middle of a render pass,
 * so throwing here would take the game down with it.
 */
@Mixin(targets = "com.mega.uom.event.eventhandler.client.ClientHooks", remap = false)
public class ClientHooksProbeMixin {

    /**
     * {@code ClientHooks.afterLevelBeforeRenderStackModify(PoseStack, LivingEntityRenderer, float,
     * boolean, LivingEntity)}.
     */
    @Inject(method = "afterLevelBeforeRenderStackModify(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;FZLnet/minecraft/world/entity/LivingEntity;)V", at = @At("HEAD"), remap = false)
    private static void ysmrc$probeAfterLevelBeforeRenderStackModify(PoseStack poseStack, LivingEntityRenderer renderer,
                                                                    float partialTick, boolean flag,
                                                                    LivingEntity entity, CallbackInfo ci) {
        try {
            ReRenderProbe.hookTotal++;
            if (entity == Minecraft.getInstance().player) {
                ReRenderProbe.hookPlayer++;
                ReRenderProbe.lastRendererClass = "hook:" + ReRenderProbe.className(renderer);
                ReRenderProbe.lastEntity = ReRenderProbe.entityName(entity);
            }
        } catch (Throwable t) {
            ReRenderProbe.probeError(t);
        }
    }
}
