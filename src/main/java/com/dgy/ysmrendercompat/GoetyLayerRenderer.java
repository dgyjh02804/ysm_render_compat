package com.dgy.ysmrendercompat;

import com.dgy.ysmrendercompat.mixin.AccessorLivingEntityRenderer;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Core rendering bridge that re-plays halo render layers from the vanilla
 * {@link PlayerRenderer} on top of YSM-customized player models.
 * <p>
 * Each halo type has its own configurable position offset (X/Y/Z pixels),
 * rotation (X/Y/Z degrees) and render scale (size multiplier) via
 * {@link YsmRenderCompatConfig}.
 */
@OnlyIn(Dist.CLIENT)
public class GoetyLayerRenderer {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static PlayerRenderer cachedPlayerRenderer;
    private static List<RenderLayer<AbstractClientPlayer, ?>> cachedLayers;

    // ── Reflective handles for ATAHelper ───────────────────────────
    private static MethodHandle hasHaloHandle;
    private static MethodHandle hasBrokenHaloHandle;
    private static boolean reflectionInitAttempted;

    // ── Reflective handles for ATAHelper2 (RevelationFix) ──────────
    private static MethodHandle hasOdamaneHandle;

    // ── Reflective handles for CuriosFinder (Goety) ────────────────
    private static MethodHandle hasCurioItemHandle;
    private static MethodHandle findCurioHandle;

    // ── Reflective handles for Curios API direct rendering ─────────
    private static MethodHandle getRendererHandle;
    private static MethodHandle slotContextCtorHandle;
    private static MethodHandle curioRenderHandle;

    // ── Reflective handles for generic Curios API detection ────────
    private static MethodHandle getCuriosInventoryHandle;
    private static MethodHandle lazyOptionalOrElseHandle;
    private static MethodHandle curiosIsEquippedHandle;
    private static MethodHandle curiosFindFirstHandle;
    private static MethodHandle slotResultStackHandle;

    public static boolean hasAnyGoetyEffect(AbstractClientPlayer player) {
        return true;
    }

    /**
     * Holds the X/Y/Z pixel offsets, X/Y/Z rotation angles and render scale
     * (size multiplier) for a halo type.
     * <p>
     * The transform order is translate → rotate → scale, so the pixel offsets
     * keep their original meaning (offsets are NOT affected by the scale) and
     * the scale only affects the halo's own geometry.
     */
    private static class HaloOffsets {
        final double xPixels, yPixels, zPixels;
        final double xRotDeg, yRotDeg, zRotDeg;
        final double scale;

        HaloOffsets(double xPixels, double yPixels, double zPixels,
                    double xRotDeg, double yRotDeg, double zRotDeg,
                    double scale) {
            this.xPixels = xPixels;
            this.yPixels = yPixels;
            this.zPixels = zPixels;
            this.xRotDeg = xRotDeg;
            this.yRotDeg = yRotDeg;
            this.zRotDeg = zRotDeg;
            this.scale = scale;
        }

        void applyTo(com.mojang.blaze3d.vertex.PoseStack poseStack) {
            poseStack.translate(xPixels / 16.0D, yPixels / 16.0D, zPixels / 16.0D);
            if (xRotDeg != 0.0D) poseStack.mulPose(com.mojang.math.Axis.XP.rotationDegrees((float) xRotDeg));
            if (yRotDeg != 0.0D) poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees((float) yRotDeg));
            if (zRotDeg != 0.0D) poseStack.mulPose(com.mojang.math.Axis.ZP.rotationDegrees((float) zRotDeg));
            if (scale != 1.0D) poseStack.scale((float) scale, (float) scale, (float) scale);
        }
    }

    private static void initReflection() {
        if (reflectionInitAttempted) return;
        reflectionInitAttempted = true;
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();

            // GoetyRevelation: ATAHelper.hasHalo / hasBrokenHalo
            try {
                Class<?> ataHelper = Class.forName("z1gned.goetyrevelation.util.ATAHelper");
                MethodType mt = MethodType.methodType(boolean.class, LivingEntity.class);
                hasHaloHandle = lookup.findStatic(ataHelper, "hasHalo", mt);
                hasBrokenHaloHandle = lookup.findStatic(ataHelper, "hasBrokenHalo", mt);
                LOGGER.info("GoetyLayerRenderer: ATAHelper reflection initialized");
            } catch (Exception e) {
                LOGGER.warn("GoetyLayerRenderer: ATAHelper reflection failed: {}", e.toString());
            }

            // RevelationFix: ATAHelper2.hasOdamane
            try {
                Class<?> ataHelper2 = Class.forName("com.mega.revelationfix.util.entity.ATAHelper2");
                MethodType mtOdamane = MethodType.methodType(boolean.class, net.minecraft.world.entity.Entity.class);
                hasOdamaneHandle = lookup.findStatic(ataHelper2, "hasOdamane", mtOdamane);
                LOGGER.info("GoetyLayerRenderer: ATAHelper2.hasOdamane reflection initialized");
            } catch (Exception e) {
                LOGGER.warn("GoetyLayerRenderer: ATAHelper2 reflection failed: {}", e.toString());
            }

            // Goety: CuriosFinder.hasCurio / findCurio
            try {
                Class<?> curiosFinder = Class.forName("com.Polarice3.Goety.utils.CuriosFinder");
                MethodType mtCurio = MethodType.methodType(boolean.class, LivingEntity.class, Item.class);
                hasCurioItemHandle = lookup.findStatic(curiosFinder, "hasCurio", mtCurio);
                MethodType mtFind = MethodType.methodType(ItemStack.class, LivingEntity.class, Item.class);
                findCurioHandle = lookup.findStatic(curiosFinder, "findCurio", mtFind);
                LOGGER.info("GoetyLayerRenderer: CuriosFinder reflection initialized");
            } catch (Exception e) {
                LOGGER.warn("GoetyLayerRenderer: CuriosFinder reflection failed: {}", e.toString());
            }

            // Curios API: CuriosRendererRegistry.getRenderer(Item) → Optional<ICurioRenderer>
            try {
                Class<?> registry = Class.forName("top.theillusivec4.curios.api.client.CuriosRendererRegistry");
                MethodType mtGet = MethodType.methodType(Optional.class, Item.class);
                getRendererHandle = lookup.findStatic(registry, "getRenderer", mtGet);
                LOGGER.info("GoetyLayerRenderer: CuriosRendererRegistry reflection initialized");
            } catch (Exception e) {
                LOGGER.warn("GoetyLayerRenderer: CuriosRendererRegistry reflection failed: {}", e.toString());
            }

            // Curios API: SlotContext constructor + ICurioRenderer.render()
            try {
                Class<?> slotContextClass = Class.forName("top.theillusivec4.curios.api.SlotContext");
                MethodType mtCtor = MethodType.methodType(void.class, String.class, LivingEntity.class,
                        int.class, boolean.class, boolean.class);
                slotContextCtorHandle = lookup.findConstructor(slotContextClass, mtCtor);

                Class<?> iCurioRenderer = Class.forName("top.theillusivec4.curios.api.client.ICurioRenderer");
                Class<?> renderLayerParent = Class.forName("net.minecraft.client.renderer.entity.RenderLayerParent");
                Class<?> multiBufferSource = Class.forName("net.minecraft.client.renderer.MultiBufferSource");
                MethodType mtRender = MethodType.methodType(void.class,
                        ItemStack.class, slotContextClass, com.mojang.blaze3d.vertex.PoseStack.class,
                        renderLayerParent, multiBufferSource, int.class,
                        float.class, float.class, float.class, float.class, float.class, float.class);
                curioRenderHandle = lookup.findVirtual(iCurioRenderer, "render", mtRender);
                LOGGER.info("GoetyLayerRenderer: ICurioRenderer direct rendering initialized");
            } catch (Exception e) {
                LOGGER.warn("GoetyLayerRenderer: ICurioRenderer reflection failed: {}", e.toString());
            }

            // Curios API: generic Curios item detection (works for any mod's curios)
            // CuriosApi.getCuriosInventory(LivingEntity) -> LazyOptional<ICuriosItemHandler>
            // LazyOptional.orElse(null) -> ICuriosItemHandler | null
            // ICuriosItemHandler.isEquipped(Item) -> boolean
            try {
                Class<?> curiosApi = Class.forName("top.theillusivec4.curios.api.CuriosApi");
                MethodType mtGetInv = MethodType.methodType(
                        net.minecraftforge.common.util.LazyOptional.class, LivingEntity.class);
                getCuriosInventoryHandle = lookup.findStatic(curiosApi, "getCuriosInventory", mtGetInv);

                Class<?> lazyOptional = net.minecraftforge.common.util.LazyOptional.class;
                MethodType mtOrElse = MethodType.methodType(Object.class, Object.class);
                lazyOptionalOrElseHandle = lookup.findVirtual(lazyOptional, "orElse", mtOrElse);

                Class<?> curiosHandler = Class.forName(
                        "top.theillusivec4.curios.api.type.capability.ICuriosItemHandler");
                MethodType mtIsEquipped = MethodType.methodType(boolean.class, Item.class);
                curiosIsEquippedHandle = lookup.findVirtual(curiosHandler, "isEquipped", mtIsEquipped);

                // ICuriosItemHandler.findFirstCurio(Item) -> Optional<SlotResult>
                MethodType mtFindFirst = MethodType.methodType(Optional.class, Item.class);
                curiosFindFirstHandle = lookup.findVirtual(curiosHandler, "findFirstCurio", mtFindFirst);

                // SlotResult.stack() -> ItemStack
                Class<?> slotResult = Class.forName("top.theillusivec4.curios.api.SlotResult");
                MethodType mtStack = MethodType.methodType(ItemStack.class);
                slotResultStackHandle = lookup.findVirtual(slotResult, "stack", mtStack);

                LOGGER.info("GoetyLayerRenderer: generic Curios API detection initialized");
            } catch (Exception e) {
                LOGGER.warn("GoetyLayerRenderer: generic Curios API detection failed: {}", e.toString());
            }
        } catch (Exception e) {
            LOGGER.warn("GoetyLayerRenderer: reflection initialization failed: {}", e.toString());
        }
    }

    private static boolean hasHalo(LivingEntity entity) {
        initReflection();
        if (hasHaloHandle == null) return false;
        try { return (boolean) hasHaloHandle.invoke(entity); } catch (Throwable t) { return false; }
    }

    private static boolean hasBrokenHalo(LivingEntity entity) {
        initReflection();
        if (hasBrokenHaloHandle == null) return false;
        try { return (boolean) hasBrokenHaloHandle.invoke(entity); } catch (Throwable t) { return false; }
    }

    /**
     * Checks whether the entity wears a {@code halo_of_the_end} via
     * {@code ATAHelper2.hasOdamane(Entity)} from RevelationFix.
     */
    private static boolean hasOdamane(LivingEntity entity) {
        initReflection();
        if (hasOdamaneHandle == null) return false;
        try { return (boolean) hasOdamaneHandle.invoke(entity); } catch (Throwable t) { return false; }
    }

    /**
     * Checks whether the entity wears an unholy hat in a Curios slot
     * via {@code CuriosFinder.hasCurio(LivingEntity, Item)} from Goety.
     */
    private static boolean hasUnholyHat(LivingEntity entity) {
        initReflection();
        if (hasCurioItemHandle == null) return false;
        Item unholyHat = ForgeRegistries.ITEMS.getValue(new ResourceLocation("goety", "unholy_hat"));
        if (unholyHat == null) return false;
        try { return (boolean) hasCurioItemHandle.invoke(entity, unholyHat); } catch (Throwable t) { return false; }
    }

    /**
     * Checks whether the entity wears an unholy hat halo (halo-only variant)
     * via {@code CuriosFinder.hasCurio(LivingEntity, Item)} from Goety.
     */
    private static boolean hasUnholyHatHalo(LivingEntity entity) {
        initReflection();
        if (hasCurioItemHandle == null) return false;
        Item hatHalo = ForgeRegistries.ITEMS.getValue(new ResourceLocation("goety", "unholy_hat_halo"));
        if (hatHalo == null) return false;
        try { return (boolean) hasCurioItemHandle.invoke(entity, hatHalo); } catch (Throwable t) { return false; }
    }

    /**
     * Generic Curios item detection via the Curios API directly (no Goety dependency).
     * Works for any Curios item from any mod.
     */
    private static boolean hasCurioGeneric(LivingEntity entity, Item item) {
        initReflection();
        if (getCuriosInventoryHandle == null || lazyOptionalOrElseHandle == null
                || curiosIsEquippedHandle == null) return false;
        try {
            Object lazyOpt = getCuriosInventoryHandle.invoke(entity);
            if (lazyOpt == null) return false;
            Object handler = lazyOptionalOrElseHandle.invoke(lazyOpt, null);
            if (handler == null) return false;
            return (boolean) curiosIsEquippedHandle.invoke(handler, item);
        } catch (Throwable t) { return false; }
    }

    /**
     * Checks whether the entity wears a {@code the_domain_of_fade} from FantasyEnding.
     */
    private static boolean hasDomainOfFade(LivingEntity entity) {
        Item item = ForgeRegistries.ITEMS.getValue(
                new ResourceLocation("fantasy_ending", "the_domain_of_fade"));
        if (item == null) return false;
        // Try Goety's CuriosFinder first (more robust), fall back to generic Curios API
        if (hasCurioItemHandle != null) {
            try { return (boolean) hasCurioItemHandle.invoke(entity, item); } catch (Throwable t) { /* fallback */ }
        }
        return hasCurioGeneric(entity, item);
    }

    /**
     * Generic Curios ItemStack lookup via the Curios API directly (no Goety dependency).
     * Used as a fallback when Goety's {@code CuriosFinder.findCurio} is unavailable.
     */
    private static ItemStack findCurioGeneric(LivingEntity entity, Item item) {
        if (getCuriosInventoryHandle == null || lazyOptionalOrElseHandle == null
                || curiosFindFirstHandle == null || slotResultStackHandle == null)
            return ItemStack.EMPTY;
        try {
            Object lazyOpt = getCuriosInventoryHandle.invoke(entity);
            if (lazyOpt == null) return ItemStack.EMPTY;
            Object handler = lazyOptionalOrElseHandle.invoke(lazyOpt, null);
            if (handler == null) return ItemStack.EMPTY;
            Optional<?> opt = (Optional<?>) curiosFindFirstHandle.invoke(handler, item);
            if (opt == null || !opt.isPresent()) return ItemStack.EMPTY;
            return (ItemStack) slotResultStackHandle.invoke(opt.get());
        } catch (Throwable t) { return ItemStack.EMPTY; }
    }

    public static void renderEffects(
            AbstractClientPlayer player,
            com.mojang.blaze3d.vertex.PoseStack poseStack,
            net.minecraft.client.renderer.MultiBufferSource bufferSource,
            int packedLight,
            float partialTick
    ) {
        List<RenderLayer<AbstractClientPlayer, ?>> layers = getCachedLayers();
        if (layers == null || layers.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return;

        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        if (dispatcher == null) return;

        EntityRenderer<?> renderer = dispatcher.getRenderer(mc.player);
        if (!(renderer instanceof PlayerRenderer playerRenderer)) return;

        @SuppressWarnings("unchecked")
        AccessorLivingEntityRenderer<AbstractClientPlayer, EntityModel<AbstractClientPlayer>> accessor =
                (AccessorLivingEntityRenderer<AbstractClientPlayer, EntityModel<AbstractClientPlayer>>) (Object) playerRenderer;

        @SuppressWarnings("unchecked")
        PlayerModel<AbstractClientPlayer> playerModel =
                (PlayerModel<AbstractClientPlayer>) accessor.getModel();

        if (playerModel == null) return;

        float limbSwing = player.walkAnimation.position(partialTick);
        float limbSwingAmount = player.walkAnimation.speed(partialTick);
        if (player.isBaby()) limbSwingAmount *= 3.0F;
        if (limbSwingAmount > 1.0F) limbSwingAmount = 1.0F;

        float ageInTicks = player.tickCount + partialTick;

        float headYaw = Mth.rotLerp(partialTick, player.yHeadRotO, player.yHeadRot);
        float bodyYaw = Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot);
        float netHeadYaw = headYaw - bodyYaw;

        float headPitch = Mth.lerp(partialTick, player.xRotO, player.getXRot());

        playerModel.setupAnim(player, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);

        if (player.isCrouching()) {
            playerModel.riding = player.isPassenger();
        }

        poseStack.pushPose();

        try {
            poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180.0F - bodyYaw));

            if (player.isCrouching() && !player.isPassenger()) {
                poseStack.translate(0.0D, 0.125D, 0.0D);
            }

            if (player.isBaby()) {
                poseStack.scale(0.5F, 0.5F, 0.5F);
                poseStack.translate(0.0D, 1.0D, 0.0D);
            }

            for (RenderLayer<AbstractClientPlayer, ?> layer : layers) {
                String layerName = layer.getClass().getSimpleName();
                HaloOffsets offsets = null;

                if (layerName.contains("Halo")) {
                    if (hasBrokenHalo(player)) {
                        if (!YsmRenderCompatConfig.brokenHaloEnabled.get()) continue;
                        offsets = new HaloOffsets(
                                YsmRenderCompatConfig.brokenHaloXOffset.get(),
                                YsmRenderCompatConfig.brokenHaloYOffset.get(),
                                YsmRenderCompatConfig.brokenHaloZOffset.get(),
                                YsmRenderCompatConfig.brokenHaloXRot.get(),
                                YsmRenderCompatConfig.brokenHaloYRot.get(),
                                YsmRenderCompatConfig.brokenHaloZRot.get(),
                                YsmRenderCompatConfig.brokenHaloScale.get()
                        );
                    } else if (hasHalo(player)) {
                        if (!YsmRenderCompatConfig.ascensionHaloEnabled.get()) continue;
                        offsets = new HaloOffsets(
                                YsmRenderCompatConfig.ascensionHaloXOffset.get(),
                                YsmRenderCompatConfig.ascensionHaloYOffset.get(),
                                YsmRenderCompatConfig.ascensionHaloZOffset.get(),
                                YsmRenderCompatConfig.ascensionHaloXRot.get(),
                                YsmRenderCompatConfig.ascensionHaloYRot.get(),
                                YsmRenderCompatConfig.ascensionHaloZRot.get(),
                                YsmRenderCompatConfig.ascensionHaloScale.get()
                        );
                    }
                    // If neither halo type, offsets stays null → skip.

                    if (offsets == null) continue;

                    poseStack.pushPose();
                    try {
                        offsets.applyTo(poseStack);
                        renderLayer(layer, poseStack, bufferSource, packedLight,
                                player, limbSwing, limbSwingAmount, partialTick,
                                ageInTicks, netHeadYaw, headPitch);
                    } catch (Exception e) {
                        LOGGER.warn("Error rendering layer {}: {}", layerName, e.toString());
                    } finally {
                        poseStack.popPose();
                    }
                } else if (layerName.contains("Curios")) {
                    // Do NOT render the CuriosLayer directly — it would render
                    // ALL equipped curios (robe, rings, etc.) at the halo position.
                    // Instead, render each halo-type ICurioRenderer individually.
                    renderCuriosHalos(player, poseStack, bufferSource, packedLight,
                            limbSwing, limbSwingAmount, partialTick,
                            ageInTicks, netHeadYaw, headPitch, playerRenderer);
                }
                // Non-halo, non-curios layers are silently skipped.
            }
        } finally {
            poseStack.popPose();
        }

        // Flush the main buffer source — OdamaneHaloLayer renders to
        // Minecraft.getInstance().renderBuffers().bufferSource() internally
        // but doesn't always call endBatch(), so geometry may never be
        // submitted unless something else triggers a flush.
        mc.renderBuffers().bufferSource().endBatch();
    }

    @SuppressWarnings("unchecked")
    private static <T extends LivingEntity> void renderLayer(
            RenderLayer<T, ?> layer,
            com.mojang.blaze3d.vertex.PoseStack poseStack,
            net.minecraft.client.renderer.MultiBufferSource bufferSource,
            int packedLight,
            T entity,
            float limbSwing, float limbSwingAmount, float partialTick,
            float ageInTicks, float netHeadYaw, float headPitch
    ) {
        layer.render(poseStack, bufferSource, packedLight, entity,
                limbSwing, limbSwingAmount, partialTick,
                ageInTicks, netHeadYaw, headPitch);
    }

    /**
     * Renders Curios-based halos directly via their {@code ICurioRenderer}
     * instead of going through the broad {@code CuriosLayer} which would also
     * render unrelated curios (robe, rings, etc.).
     */
    private static void renderCuriosHalos(
            AbstractClientPlayer player,
            com.mojang.blaze3d.vertex.PoseStack poseStack,
            net.minecraft.client.renderer.MultiBufferSource bufferSource,
            int packedLight,
            float limbSwing, float limbSwingAmount, float partialTick,
            float ageInTicks, float netHeadYaw, float headPitch,
            PlayerRenderer playerRenderer
    ) {
        // halo_of_the_end
        if (YsmRenderCompatConfig.haloOfTheEndEnabled.get() && hasOdamane(player)) {
            Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("goety_revelation", "halo_of_the_end"));
            if (item != null) {
                HaloOffsets offsets = new HaloOffsets(
                        YsmRenderCompatConfig.haloOfTheEndXOffset.get(),
                        YsmRenderCompatConfig.haloOfTheEndYOffset.get(),
                        YsmRenderCompatConfig.haloOfTheEndZOffset.get(),
                        YsmRenderCompatConfig.haloOfTheEndXRot.get(),
                        YsmRenderCompatConfig.haloOfTheEndYRot.get(),
                        YsmRenderCompatConfig.haloOfTheEndZRot.get(),
                        YsmRenderCompatConfig.haloOfTheEndScale.get()
                );
                renderSingleCurioItem(player, item, offsets, poseStack, bufferSource,
                        packedLight, limbSwing, limbSwingAmount, partialTick,
                        ageInTicks, netHeadYaw, headPitch, playerRenderer);
            }
        }

        // unholy_hat
        if (YsmRenderCompatConfig.unholyHatEnabled.get() && hasUnholyHat(player)) {
            Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("goety", "unholy_hat"));
            if (item != null) {
                HaloOffsets offsets = new HaloOffsets(
                        YsmRenderCompatConfig.unholyHatXOffset.get(),
                        YsmRenderCompatConfig.unholyHatYOffset.get(),
                        YsmRenderCompatConfig.unholyHatZOffset.get(),
                        YsmRenderCompatConfig.unholyHatXRot.get(),
                        YsmRenderCompatConfig.unholyHatYRot.get(),
                        YsmRenderCompatConfig.unholyHatZRot.get(),
                        YsmRenderCompatConfig.unholyHatScale.get()
                );
                renderSingleCurioItem(player, item, offsets, poseStack, bufferSource,
                        packedLight, limbSwing, limbSwingAmount, partialTick,
                        ageInTicks, netHeadYaw, headPitch, playerRenderer);
            }
        }

        // unholy_hat_halo (halo-only variant)
        if (YsmRenderCompatConfig.unholyHatHaloEnabled.get() && hasUnholyHatHalo(player)) {
            Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("goety", "unholy_hat_halo"));
            if (item != null) {
                HaloOffsets offsets = new HaloOffsets(
                        YsmRenderCompatConfig.unholyHatHaloXOffset.get(),
                        YsmRenderCompatConfig.unholyHatHaloYOffset.get(),
                        YsmRenderCompatConfig.unholyHatHaloZOffset.get(),
                        YsmRenderCompatConfig.unholyHatHaloXRot.get(),
                        YsmRenderCompatConfig.unholyHatHaloYRot.get(),
                        YsmRenderCompatConfig.unholyHatHaloZRot.get(),
                        YsmRenderCompatConfig.unholyHatHaloScale.get()
                );
                renderSingleCurioItem(player, item, offsets, poseStack, bufferSource,
                        packedLight, limbSwing, limbSwingAmount, partialTick,
                        ageInTicks, netHeadYaw, headPitch, playerRenderer);
            }
        }

        // the_domain_of_fade (FantasyEnding)
        if (YsmRenderCompatConfig.domainOfFadeEnabled.get() && hasDomainOfFade(player)) {
            Item item = ForgeRegistries.ITEMS.getValue(
                    new ResourceLocation("fantasy_ending", "the_domain_of_fade"));
            if (item != null) {
                HaloOffsets offsets = new HaloOffsets(
                        YsmRenderCompatConfig.domainOfFadeXOffset.get(),
                        YsmRenderCompatConfig.domainOfFadeYOffset.get(),
                        YsmRenderCompatConfig.domainOfFadeZOffset.get(),
                        YsmRenderCompatConfig.domainOfFadeXRot.get(),
                        YsmRenderCompatConfig.domainOfFadeYRot.get(),
                        YsmRenderCompatConfig.domainOfFadeZRot.get(),
                        YsmRenderCompatConfig.domainOfFadeScale.get()
                );
                renderSingleCurioItem(player, item, offsets, poseStack, bufferSource,
                        packedLight, limbSwing, limbSwingAmount, partialTick,
                        ageInTicks, netHeadYaw, headPitch, playerRenderer);
            }
        }
    }

    /**
     * Renders a single curio item by obtaining its {@code ICurioRenderer} from the
     * Curios registry and invoking it directly, so no unrelated curios are drawn.
     */
    private static void renderSingleCurioItem(
            AbstractClientPlayer player,
            Item item,
            HaloOffsets offsets,
            com.mojang.blaze3d.vertex.PoseStack poseStack,
            net.minecraft.client.renderer.MultiBufferSource bufferSource,
            int packedLight,
            float limbSwing, float limbSwingAmount, float partialTick,
            float ageInTicks, float netHeadYaw, float headPitch,
            PlayerRenderer playerRenderer
    ) {
        if (getRendererHandle == null
                || slotContextCtorHandle == null || curioRenderHandle == null) return;

        try {
            // 1. Get the ItemStack from the player's curios inventory
            // Prefer Goety's CuriosFinder, fall back to generic Curios API
            ItemStack stack;
            if (findCurioHandle != null) {
                stack = (ItemStack) findCurioHandle.invoke(player, item);
            } else {
                stack = findCurioGeneric(player, item);
            }
            if (stack == null || stack.isEmpty()) return;

            // 2. Get the registered ICurioRenderer for this item
            Optional<?> opt = (Optional<?>) getRendererHandle.invoke(item);
            if (opt == null || !opt.isPresent()) return;
            Object curioRenderer = opt.get();

            // 3. Build a minimal SlotContext (head slot, index 0)
            Object slotContext = slotContextCtorHandle.invoke("head", player, 0, false, true);

            // 4. Render with per-halo offsets
            poseStack.pushPose();
            try {
                offsets.applyTo(poseStack);
                curioRenderHandle.invoke(curioRenderer, stack, slotContext, poseStack,
                        playerRenderer, bufferSource, packedLight,
                        limbSwing, limbSwingAmount, partialTick,
                        ageInTicks, netHeadYaw, headPitch);
            } finally {
                poseStack.popPose();
            }
        } catch (Throwable t) {
            LOGGER.warn("Error rendering single curio {}: {}", item, t.toString());
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<RenderLayer<AbstractClientPlayer, ?>> getCachedLayers() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return null;

        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        if (dispatcher == null) return null;

        EntityRenderer<?> renderer = dispatcher.getRenderer(mc.player);
        if (!(renderer instanceof PlayerRenderer playerRenderer)) {
            cachedPlayerRenderer = null;
            cachedLayers = null;
            return null;
        }

        if (cachedPlayerRenderer != playerRenderer) {
            cachedPlayerRenderer = playerRenderer;

            AccessorLivingEntityRenderer<AbstractClientPlayer, EntityModel<AbstractClientPlayer>> accessor =
                    (AccessorLivingEntityRenderer<AbstractClientPlayer, EntityModel<AbstractClientPlayer>>) (Object) playerRenderer;
            List<RenderLayer<AbstractClientPlayer, EntityModel<AbstractClientPlayer>>> rawLayers = accessor.getLayers();

            cachedLayers = new ArrayList(rawLayers);

            LOGGER.info("Cached {} render layers from PlayerRenderer: {}",
                    cachedLayers.size(),
                    cachedLayers.stream().map(l -> l.getClass().getSimpleName()).toList());
        }

        return cachedLayers;
    }

    public static void invalidateCache() {
        cachedPlayerRenderer = null;
        cachedLayers = null;
        reflectionInitAttempted = false;
        hasHaloHandle = null;
        hasBrokenHaloHandle = null;
        hasOdamaneHandle = null;
        hasCurioItemHandle = null;
        findCurioHandle = null;
        getRendererHandle = null;
        slotContextCtorHandle = null;
        curioRenderHandle = null;
        getCuriosInventoryHandle = null;
        lazyOptionalOrElseHandle = null;
        curiosIsEquippedHandle = null;
        curiosFindFirstHandle = null;
        slotResultStackHandle = null;
        LOGGER.debug("GoetyLayerRenderer cache invalidated");
    }
}
