package com.dgy.ysmrendercompat;

import com.dgy.ysmrendercompat.mixin.AccessorLivingEntityRenderer;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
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
import java.util.Locale;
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

    /**
     * Icarus wings: exact binary name of Icarus's wings render layer. Icarus (2.14.1) adds it to every
     * skin's {@code PlayerRenderer} from {@code EntityRenderersEvent.AddLayers}; it is a plain
     * {@code RenderLayer}, not an {@code ICurioRenderer}, so it is replayed through
     * {@link #renderLayer} rather than {@link #renderSingleCurioItem}. Matched by full class name:
     * the simple name "WingsLayer" is not a safe key for selecting a third-party renderer.
     */
    private static final String ICARUS_WINGS_LAYER_CLASS =
            "dev.cammiescorner.icarus.client.renderers.WingsLayer";

    private static PlayerRenderer cachedPlayerRenderer;
    private static List<RenderLayer<AbstractClientPlayer, ?>> cachedLayers;

    // ── Render-state snapshot taken before / restored after a replay ───
    /**
     * Snapshot that is currently being replayed. Set right after the capture that
     * precedes the pre-flush in {@link #renderEffects} and cleared at the end of the
     * replay, so {@link #renderSingleCurioItem} can restore the same state.
     */
    private static RenderStateSnapshot currentSnapshot;

    // ── Diagnostic counters for general/logRenderState ─────────────
    private static long callsThisSecond;
    private static long framesThisSecond;
    private static long lastLogSecond = -1L;
    private static String logInShader = "null";
    private static int logInTex0 = -1;
    private static int logInTex1 = -1;
    private static int logInGlDepthFunc = -1;
    private static boolean logInGlDepthMask;
    private static boolean logInGlDepthTest;
    private static boolean logInGlBlend;
    // 1.0.11: the same two flags read with the OTHER query API (GL11.glIsEnabled), printed next to
    // the glGetBoolean readings above. If the two ever disagree again, the [state] line shows it.
    private static boolean logInGlDepthTestIsEnabled;
    private static boolean logInGlBlendIsEnabled;
    private static int logInGlBlendSrc = -1;
    private static int logInGlBlendDst = -1;
    private static boolean logInGlCull;
    // 1.0.12: what the snapshot ITSELF stored for depth test / blend, printed in the `in:` segment
    // next to the live GL readings. If the two ever disagree, capture() and the live read are not
    // looking at the same moment (or capture() failed and fell back to its field defaults), and
    // the exact restore writes back something other than what the log calls the entry state.
    // "null" means no snapshot was alive when the sample was taken.
    private static String logInSnapDepthTest = "null";
    private static String logInSnapBlend = "null";
    // out1 = sampled right after the replay ended, BEFORE the restore runs.
    private static String logOut1Shader = "null";
    private static int logOut1Tex0 = -1;
    private static int logOut1Tex1 = -1;
    private static int logOut1GlDepthFunc = -1;
    private static boolean logOut1GlDepthMask;
    private static boolean logOut1GlDepthTest;
    private static boolean logOut1GlBlend;
    private static boolean logOut1GlDepthTestIsEnabled;
    private static boolean logOut1GlBlendIsEnabled;
    private static int logOut1GlBlendSrc = -1;
    private static int logOut1GlBlendDst = -1;
    private static boolean logOut1GlCull;
    // out2 = sampled AFTER the restore ran. Acceptance criterion for 1.0.10: out2 == in.
    private static String logOut2Shader = "null";
    private static int logOut2Tex0 = -1;
    private static int logOut2Tex1 = -1;
    private static int logOut2GlDepthFunc = -1;
    private static boolean logOut2GlDepthMask;
    private static boolean logOut2GlDepthTest;
    private static boolean logOut2GlBlend;
    private static boolean logOut2GlDepthTestIsEnabled;
    private static boolean logOut2GlBlendIsEnabled;
    private static int logOut2GlBlendSrc = -1;
    private static int logOut2GlBlendDst = -1;
    private static boolean logOut2GlCull;

    // ── 1.0.13: PoseStack integrity around every third-party renderer call ──
    /**
     * Biggest "the top pose matrix moved" delta accumulated since the last {@code [state]} line was
     * printed, and the name of the renderer that produced it.
     * <p>
     * <b>Rate limited on purpose:</b> {@link #recordPoseLeak} never logs anything by itself. One
     * replay is several third-party calls per frame, and a broken renderer would produce thousands
     * of identical lines per second -- which is exactly the kind of log spam that hides the signal.
     * The value is accumulated with {@code Math.max} instead and printed once per second as the
     * {@code poseLeak=} / {@code poseLeakSrc=} fields at the <em>end</em> of the {@code [state]}
     * line, then reset to {@code 0.0} / {@code "-"}.
     */
    private static volatile float maxPoseLeakDelta;
    private static volatile String lastPoseLeakSource = "-";
    /**
     * The same accumulation for the <b>model-view matrix</b> (1.0.13), printed as {@code mvLeak=} /
     * {@code mvLeakSrc=} at the end of the {@code [state]} line and reset with the other two.
     * <p>
     * Why it is needed: the user's own instance still has {@code general/restoreModelViewMatrix=false}
     * (a leftover from the 1.0.8 A/B round), so the model-view restore has never actually run there.
     * A third-party renderer that calls {@code RenderSystem.applyModelViewMatrix()} pushes whatever
     * PoseStack is current at that moment into the model-view matrix and never puts it back, and
     * "the model drawn a second time with a slightly different transform" -- the artefact this round
     * is about -- is exactly what a stale model-view matrix produces. This probe measures it instead
     * of assuming.
     */
    private static volatile float maxMvLeakDelta;
    private static volatile String lastMvLeakSource = "-";
    /**
     * Below this, the two matrices count as the same one. Kept identical to the threshold written
     * into the 1.0.13 release notes so the log and the notes can be compared directly.
     */
    private static final float POSE_LEAK_EPSILON = 1.0E-4F;
    private static boolean warnedPoseCapture;
    private static boolean warnedPoseRestore;
    private static boolean warnedMvCapture;

    // ── Rate limiter for the forced raw-GL restore (A/B switch only) ──
    private static boolean warnedRawGlRestore;

    // ── Reflective handles for ATAHelper ───────────────────────────
    private static MethodHandle hasHaloHandle;
    private static MethodHandle hasBrokenHaloHandle;
    private static boolean reflectionInitAttempted;

    // ── Reflective handles for ATAHelper2 (RevelationFix) ──────────
    private static MethodHandle hasOdamaneHandle;

    // ── Reflective handles for CuriosFinder (Goety) ────────────────
    private static MethodHandle hasCurioItemHandle;

    // ── Reflective handles for Curios API direct rendering ─────────
    private static MethodHandle getRendererHandle;
    private static MethodHandle curioRenderHandle;

    // ── Reflective handles for generic Curios API detection ────────
    private static MethodHandle getCuriosInventoryHandle;
    private static MethodHandle lazyOptionalOrElseHandle;
    private static MethodHandle curiosIsEquippedHandle;

    // ── Reflective handles for Curios SlotResult/SlotContext (1.0.16) ──
    // ICuriosItemHandler.findCurios(Item) -> List<SlotResult>
    // SlotResult.slotContext() -> SlotContext / stack() -> ItemStack
    // SlotContext.visible() -> boolean (the per-slot render flag CuriosLayer reads)
    private static MethodHandle curiosFindCuriosHandle;
    private static MethodHandle slotResultSlotContextHandle;
    private static MethodHandle slotResultStackHandle;
    private static MethodHandle slotContextVisibleHandle;
    /** 1.0.16: the visibility-aware Curios lookup is warned about only once per JVM. */
    private static boolean warnedCurioVisibility;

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

    /**
     * Snapshot of the global {@link RenderSystem} bindings that third-party halo
     * renderers may rebind while they push their geometry into the shared buffer source.
     * <p>
     * Those renderers flush through the global {@code bufferSource}, and flushing rebinds
     * the shader and its sampler textures. YSM renders its models by relying on the state
     * that was set up beforehand, so leaked bindings end up in YSM's own draws and show up
     * as thin dotted lines running along the model's parts.
     * <p>
     * Every read and every write is wrapped in its own {@code try/catch (Throwable)} so a
     * failed snapshot can never break the render main path; warnings are rate-limited to
     * the first failure per step.
     * <p>
     * 1.0.10 adds the <b>real GL state</b> (read straight from the driver with
     * {@code org.lwjgl.opengl.GL11.glGetInteger / glGetBoolean}) to the snapshot
     * and writes those measured values back verbatim on restore.
     * <p>
     * 1.0.11 fixes how that state is <em>read</em>: the three enable flags were queried with
     * {@code GL11.glIsEnabled()} while the {@code [state]} log queried the same flags with
     * {@code GL11.glGetBoolean()}, and on the 1.0.10 test run the two returned opposite answers
     * (glIsEnabled = true = the field default, glGetBoolean = false = the real state). The
     * exact restore therefore wrote back the default instead of the measured value. All three
     * reads now use the same {@code glGetBoolean()} call as the log side, and the log prints
     * both readings side by side so a future divergence is visible in the log itself.
     * <p>
     * Why: the {@code [state]} log proved what the entry state actually is. Every one of the
     * 111 logged replays read
     * <pre>in:  glDepthTest=false glBlend=false
     * out: glDepthTest=true  glBlend=true  (what 1.0.7 / 1.0.8 / 1.0.9 wrote back)</pre>
     * so the replay handed YSM a state different from the one YSM had set up itself. 1.0.6 was
     * wrong in the other direction: it let {@code DomainOfFadeRenderer}'s trailing
     * {@code disableDepthTest()} / {@code disableBlend()} leak through as false/false. Neither
     * direction is "give it back as it was".
     * <p>
     * 1.0.7 / 1.0.8 / 1.0.9 therefore did not work for the same reason they were all written:
     * each one <em>guessed</em> the correct state (the vanilla defaults) and forced it, instead of
     * measuring the state on entry and handing exactly that back. 1.0.10 stops guessing: what is
     * measured on entry is what gets written back (state transparency).
     */
    private static class RenderStateSnapshot {
        /** Sampler slots we try to save; vanilla uses a handful, 12 is a safe ceiling. */
        private static final int TEXTURE_SLOTS = 12;

        private static boolean warnedShader;
        private static boolean warnedTexture;
        private static boolean warnedTextureMatrix;
        private static boolean warnedShaderColor;
        private static boolean warnedFogColor;
        private static boolean warnedFog;
        private static boolean warnedGlint;
        private static boolean warnedModelView;
        private static boolean warnedGlStateRead;
        private static boolean warnedExactGlState;

        private final ShaderInstance shader;
        private final int[] textures;
        private final Matrix4f textureMatrix;
        private final float[] shaderColor;
        private final float[] fogColor;
        private final float fogStart;
        private final float fogEnd;
        private final FogShape fogShape;
        private final float glintAlpha;
        private final Matrix4f modelView;

        // ── Real GL state measured on entry (1.0.10) ───────────────────
        // Assigned by capture(); the initialisers are the fallback used when a read fails, so a
        // failed query can never leave a field uninitialised. They are the vanilla defaults, which
        // is exactly what pre-1.0.10 forced unconditionally -- so the degraded path can never be
        // worse than the old behaviour.
        private boolean glDepthTest = true;
        private int glDepthFunc = 515; // GL_LEQUAL
        private boolean glDepthMask = true;
        private boolean glBlend = true;
        private int glBlendSrcRgb = 770; // GL_SRC_ALPHA
        private int glBlendDstRgb = 771; // GL_ONE_MINUS_SRC_ALPHA
        private int glBlendSrcAlpha = 1; // GL_ONE
        private int glBlendDstAlpha = 771; // GL_ONE_MINUS_SRC_ALPHA
        private boolean glCull = true;
        private int glCullFaceMode = 1029; // GL_BACK

        private RenderStateSnapshot(ShaderInstance shader, int[] textures, Matrix4f textureMatrix,
                                    float[] shaderColor, float[] fogColor,
                                    float fogStart, float fogEnd, FogShape fogShape,
                                    float glintAlpha, Matrix4f modelView) {
            this.shader = shader;
            this.textures = textures;
            this.textureMatrix = textureMatrix;
            this.shaderColor = shaderColor;
            this.fogColor = fogColor;
            this.fogStart = fogStart;
            this.fogEnd = fogEnd;
            this.fogShape = fogShape;
            this.glintAlpha = glintAlpha;
            this.modelView = modelView;
        }

        static RenderStateSnapshot capture() {
            ShaderInstance shader = null;
            try {
                shader = RenderSystem.getShader();
            } catch (Throwable t) {
                // Shader state unavailable — the shader simply is not restored.
            }

            int[] textures = new int[TEXTURE_SLOTS];
            for (int i = 0; i < TEXTURE_SLOTS; i++) {
                try {
                    textures[i] = RenderSystem.getShaderTexture(i);
                } catch (Throwable t) {
                    // Slot unavailable — -1 means "leave this sampler alone on restore".
                    textures[i] = -1;
                }
            }

            Matrix4f textureMatrix = null;
            try {
                Matrix4f current = RenderSystem.getTextureMatrix();
                if (current != null) textureMatrix = new Matrix4f(current);
            } catch (Throwable t) {
                // Texture matrix unavailable — skipped on restore.
            }

            float[] shaderColor = null;
            try {
                float[] current = RenderSystem.getShaderColor();
                if (current != null) shaderColor = current.clone();
            } catch (Throwable t) {
                // Shader colour unavailable — skipped on restore.
            }

            float[] fogColor = null;
            try {
                float[] current = RenderSystem.getShaderFogColor();
                if (current != null) fogColor = current.clone();
            } catch (Throwable t) {
                // Fog colour unavailable — skipped on restore.
            }

            float fogStart = 0.0F;
            try {
                fogStart = RenderSystem.getShaderFogStart();
            } catch (Throwable t) {
                // Fog start unavailable — skipped on restore.
            }

            float fogEnd = 0.0F;
            try {
                fogEnd = RenderSystem.getShaderFogEnd();
            } catch (Throwable t) {
                // Fog end unavailable — skipped on restore.
            }

            FogShape fogShape = null;
            try {
                fogShape = RenderSystem.getShaderFogShape();
            } catch (Throwable t) {
                // Fog shape unavailable — skipped on restore.
            }

            float glintAlpha = 0.0F;
            try {
                glintAlpha = RenderSystem.getShaderGlintAlpha();
            } catch (Throwable t) {
                // Glint alpha unavailable — skipped on restore.
            }

            Matrix4f modelView = null;
            try {
                Matrix4f current = RenderSystem.getModelViewMatrix();
                if (current != null) modelView = new Matrix4f(current);
            } catch (Throwable t) {
                // Model-view matrix unavailable — skipped on restore.
            }

            RenderStateSnapshot snapshot = new RenderStateSnapshot(shader, textures, textureMatrix,
                    shaderColor, fogColor, fogStart, fogEnd, fogShape, glintAlpha, modelView);

            // ── Real GL state, read straight from the driver (1.0.10, API fixed in 1.0.11) ──
            // These are the values that must be handed back unchanged; see the class javadoc for why
            // guessing them (as 1.0.7 / 1.0.8 / 1.0.9 did) cannot work. glGetInteger covers the
            // integer tokens and glGetBoolean the boolean ones.
            //
            // 1.0.11 BUGFIX: the three enable flags used to be read with GL11.glIsEnabled() while the
            // [state] log read the very same flags with GL11.glGetBoolean() -- and on the 1.0.10 test
            // run the two disagreed on 34/34 lines, with glIsEnabled() returning the field default
            // (true) where glGetBoolean() returned the real value (false). The restore then wrote
            // that default back, i.e. the "exact restore" handed YSM the opposite of what it measured
            // on entry. Both queries are therefore now the same call the log side uses.
            try {
                snapshot.glDepthTest = GL11.glGetBoolean(GL11.GL_DEPTH_TEST);
            } catch (Throwable t) {
                warnGlStateRead("depthTest", t);
            }
            try {
                snapshot.glDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
            } catch (Throwable t) {
                warnGlStateRead("depthFunc", t);
            }
            try {
                snapshot.glDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
            } catch (Throwable t) {
                warnGlStateRead("depthMask", t);
            }
            try {
                snapshot.glBlend = GL11.glGetBoolean(GL11.GL_BLEND);
            } catch (Throwable t) {
                warnGlStateRead("blend", t);
            }
            // GL_BLEND_SRC_RGB(32969) / GL_BLEND_DST_RGB(32968) / GL_BLEND_SRC_ALPHA(32971) /
            // GL_BLEND_DST_ALPHA(32970) are GL 1.4 tokens: in LWJGL 3 those constants live in
            // org.lwjgl.opengl.GL14, not GL11 (checked with javap -constants against both classes).
            try {
                snapshot.glBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
            } catch (Throwable t) {
                warnGlStateRead("blendSrcRgb", t);
            }
            try {
                snapshot.glBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
            } catch (Throwable t) {
                warnGlStateRead("blendDstRgb", t);
            }
            try {
                snapshot.glBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
            } catch (Throwable t) {
                warnGlStateRead("blendSrcAlpha", t);
            }
            try {
                snapshot.glBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
            } catch (Throwable t) {
                warnGlStateRead("blendDstAlpha", t);
            }
            try {
                snapshot.glCull = GL11.glGetBoolean(GL11.GL_CULL_FACE);
            } catch (Throwable t) {
                warnGlStateRead("cull", t);
            }
            try {
                snapshot.glCullFaceMode = GL11.glGetInteger(GL11.GL_CULL_FACE_MODE);
            } catch (Throwable t) {
                warnGlStateRead("cullFaceMode", t);
            }

            return snapshot;
        }

        /**
         * Puts the captured bindings back and then hands the GL state back exactly as it was
         * measured on entry (1.0.10; see the class javadoc). The 1.0.7-style forced restore now
         * only runs when {@code general/forceRawGlStateRestore} is switched on for A/B testing.
         */
        void restore() {
            if (YsmRenderCompatConfig.restoreShaderAndTextures.get()) {
                if (shader != null) {
                    try {
                        RenderSystem.setShader(() -> shader);
                    } catch (Throwable t) {
                        warnOnce("shader", t);
                    }
                }

                for (int i = 0; i < textures.length; i++) {
                    if (textures[i] == -1) continue;
                    final int sampler = i;
                    final int texture = textures[i];
                    try {
                        RenderSystem.setShaderTexture(sampler, texture);
                    } catch (Throwable t) {
                        warnOnce("textures", t);
                    }
                }

                if (textureMatrix != null) {
                    try {
                        RenderSystem.setTextureMatrix(textureMatrix);
                    } catch (Throwable t) {
                        warnOnce("textureMatrix", t);
                    }
                }

                if (shaderColor != null && shaderColor.length >= 4) {
                    try {
                        RenderSystem.setShaderColor(shaderColor[0], shaderColor[1],
                                shaderColor[2], shaderColor[3]);
                    } catch (Throwable t) {
                        warnOnce("shaderColor", t);
                    }
                }

                if (fogColor != null && fogColor.length >= 4) {
                    try {
                        RenderSystem.setShaderFogColor(fogColor[0], fogColor[1],
                                fogColor[2], fogColor[3]);
                    } catch (Throwable t) {
                        warnOnce("fogColor", t);
                    }
                }

                try {
                    RenderSystem.setShaderFogStart(fogStart);
                    RenderSystem.setShaderFogEnd(fogEnd);
                    if (fogShape != null) RenderSystem.setShaderFogShape(fogShape);
                } catch (Throwable t) {
                    warnOnce("fog", t);
                }

                try {
                    RenderSystem.setShaderGlintAlpha(glintAlpha);
                } catch (Throwable t) {
                    warnOnce("glintAlpha", t);
                }
            }

            if (YsmRenderCompatConfig.restoreModelViewMatrix.get() && modelView != null) {
                try {
                    RenderSystem.getModelViewStack().last().pose().set(modelView);
                    RenderSystem.applyModelViewMatrix();
                } catch (Throwable t) {
                    warnOnce("modelView", t);
                }
            }

            // ── 1.0.10: hand the measured entry state back verbatim ────────────
            // Before 1.0.10 this call site forced a *guessed* state (the vanilla defaults) instead;
            // the [state] logs proved that guess to be the opposite of the real entry state, which
            // is why 1.0.7 / 1.0.8 / 1.0.9 all stayed broken. See the class javadoc.
            //
            // 1.0.12 BUGFIX — dead code: the two restores are now MUTUALLY EXCLUSIVE and are never
            // run one after the other. Until 1.0.11 this method ran restoreExactGlState() first and
            // then restored the vanilla defaults unconditionally, so whenever
            // general/forceRawGlStateRestore was left on (the player's own
            // config/ysm_render_compat-client.toml still had the 1.0.9 A/B switch at true) the
            // forced block wrote depthTest=true / blend=true straight over the value the exact
            // restore had just measured and written back — the exact restore could therefore never
            // take effect in game. The player's run log is the evidence: out2 read
            // "glDepthTest=true glBlend=true" on 27/27 lines while in read "false/false" on those
            // very same 27/27 lines, i.e. out2 never once matched in. Hence: else-if, not two ifs.
            if (YsmRenderCompatConfig.exactGlStateRestore.get()) {
                restoreExactGlState();
            } else if (YsmRenderCompatConfig.forceRawGlStateRestore.get()) {
                // Only reachable while the exact restore is off: forcing the vanilla defaults is
                // the fallback (and the A/B arm), never an addition to the exact restore. The
                // switch itself is still checked inside restoreVanillaRenderState().
                restoreVanillaRenderState();
            }
        }

        /**
         * Writes the GL state measured on entry back to the driver and then resynchronises
         * {@link GlStateManager}'s cache with those same values (1.0.10).
         * <p>
         * Order matters and is deliberate:
         * <ol>
         *   <li>raw LWJGL calls ({@code GL11} / {@code GL14}) emit the real GL call unconditionally,
         *       so a stale {@link GlStateManager} cache cannot suppress it;</li>
         *   <li>the {@code GlStateManager._*} setters are then called with the same values. Each one
         *       applies when the cache had drifted and skips when it already matched — either way the
         *       cache ends up equal to what step 1 just wrote to the driver.</li>
         * </ol>
         * Covers depth test / depth function / depth write mask / blend / the four blend factors /
         * cull face. Every call is guarded on its own so one failure cannot stop the rest, and only
         * the first failure is logged.
         */
        private void restoreExactGlState() {
            // ── Step 1: real GL state, written unconditionally ──────────────
            try {
                if (glDepthTest) {
                    GL11.glEnable(GL11.GL_DEPTH_TEST);
                } else {
                    GL11.glDisable(GL11.GL_DEPTH_TEST);
                }
            } catch (Throwable t) {
                warnExactGlState("rawDepthTest", t);
            }
            try {
                GL11.glDepthFunc(glDepthFunc);
            } catch (Throwable t) {
                warnExactGlState("rawDepthFunc", t);
            }
            try {
                GL11.glDepthMask(glDepthMask);
            } catch (Throwable t) {
                warnExactGlState("rawDepthMask", t);
            }
            try {
                if (glBlend) {
                    GL11.glEnable(GL11.GL_BLEND);
                } else {
                    GL11.glDisable(GL11.GL_BLEND);
                }
            } catch (Throwable t) {
                warnExactGlState("rawBlend", t);
            }
            try {
                // glBlendFuncSeparate is GL 1.4, so it lives in GL14 rather than GL11.
                GL14.glBlendFuncSeparate(glBlendSrcRgb, glBlendDstRgb,
                        glBlendSrcAlpha, glBlendDstAlpha);
            } catch (Throwable t) {
                warnExactGlState("rawBlendFuncSeparate", t);
            }
            try {
                if (glCull) {
                    GL11.glEnable(GL11.GL_CULL_FACE);
                } else {
                    GL11.glDisable(GL11.GL_CULL_FACE);
                }
            } catch (Throwable t) {
                warnExactGlState("rawCull", t);
            }
            try {
                GL11.glCullFace(glCullFaceMode);
            } catch (Throwable t) {
                warnExactGlState("rawCullFace", t);
            }

            // ── Step 2: resync GlStateManager's cache with step 1's values ──
            try {
                if (glDepthTest) {
                    GlStateManager._enableDepthTest();
                } else {
                    GlStateManager._disableDepthTest();
                }
            } catch (Throwable t) {
                warnExactGlState("glDepthTest", t);
            }
            try {
                GlStateManager._depthFunc(glDepthFunc);
            } catch (Throwable t) {
                warnExactGlState("glDepthFunc", t);
            }
            try {
                GlStateManager._depthMask(glDepthMask);
            } catch (Throwable t) {
                warnExactGlState("glDepthMask", t);
            }
            try {
                if (glBlend) {
                    GlStateManager._enableBlend();
                } else {
                    GlStateManager._disableBlend();
                }
            } catch (Throwable t) {
                warnExactGlState("glBlend", t);
            }
            try {
                GlStateManager._blendFuncSeparate(glBlendSrcRgb, glBlendDstRgb,
                        glBlendSrcAlpha, glBlendDstAlpha);
            } catch (Throwable t) {
                warnExactGlState("glBlendFuncSeparate", t);
            }
            try {
                if (glCull) {
                    GlStateManager._enableCull();
                } else {
                    GlStateManager._disableCull();
                }
            } catch (Throwable t) {
                warnExactGlState("glCull", t);
            }
            // No cache sync for the cull FACE (GL_CULL_FACE_MODE): 1.20.1's GlStateManager has
            // _enableCull / _disableCull but no _cullFace, and GlStateManager$CullState holds only
            // the BooleanState (checked with javap against the mapped 1.20.1 jar), so there is no
            // cached copy to drift and the raw GL11.glCullFace call above is the whole fix.
        }

        /** Logs the first failed GL-state read; further failures are suppressed. */
        private static void warnGlStateRead(String what, Throwable t) {
            if (warnedGlStateRead) return;
            warnedGlStateRead = true;
            LOGGER.warn("[state] GL state read {} failed, keeping the vanilla default for it "
                    + "(further warnings suppressed): {}", what, t.toString());
        }

        /** Logs the first failed exact-restore step; further failures are suppressed. */
        private static void warnExactGlState(String what, Throwable t) {
            if (warnedExactGlState) return;
            warnedExactGlState = true;
            LOGGER.warn("[state] exact GL restore step {} failed "
                    + "(further warnings suppressed): {}", what, t.toString());
        }

        private static void warnOnce(String what, Throwable t) {
            boolean alreadyWarned;
            if ("shader".equals(what)) {
                alreadyWarned = warnedShader;
                warnedShader = true;
            } else if ("textures".equals(what)) {
                alreadyWarned = warnedTexture;
                warnedTexture = true;
            } else if ("textureMatrix".equals(what)) {
                alreadyWarned = warnedTextureMatrix;
                warnedTextureMatrix = true;
            } else if ("shaderColor".equals(what)) {
                alreadyWarned = warnedShaderColor;
                warnedShaderColor = true;
            } else if ("fogColor".equals(what)) {
                alreadyWarned = warnedFogColor;
                warnedFogColor = true;
            } else if ("fog".equals(what)) {
                alreadyWarned = warnedFog;
                warnedFog = true;
            } else if ("glintAlpha".equals(what)) {
                alreadyWarned = warnedGlint;
                warnedGlint = true;
            } else {
                alreadyWarned = warnedModelView;
                warnedModelView = true;
            }
            if (alreadyWarned) return;
            LOGGER.warn("[state] restore {} failed (further warnings suppressed): {}", what, t.toString());
        }
    }

    /**
     * 1.0.16: logs once when the visibility-aware Curios lookup cannot be used (Curios absent or
     * older API, or a runtime lookup failed). The Curios halos are then skipped instead of being
     * drawn with a guessed {@code visible=true} SlotContext -- drawing a curio the player hid is
     * exactly the bug this version fixes.
     */
    private static void warnCurioVisibilityUnavailable(String reason) {
        if (warnedCurioVisibility) return;
        warnedCurioVisibility = true;
        LOGGER.warn("GoetyLayerRenderer: Curios visibility-aware lookup unavailable ({}); curio halo replay disabled", reason);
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

            // Goety: CuriosFinder.hasCurio
            try {
                Class<?> curiosFinder = Class.forName("com.Polarice3.Goety.utils.CuriosFinder");
                MethodType mtCurio = MethodType.methodType(boolean.class, LivingEntity.class, Item.class);
                hasCurioItemHandle = lookup.findStatic(curiosFinder, "hasCurio", mtCurio);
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

            // Curios API: SlotContext type + ICurioRenderer.render()
            // 1.0.16 no longer constructs a SlotContext; render() is handed the real one from
            // SlotResult.slotContext() (see the SlotResult/SlotContext block below).
            try {
                Class<?> slotContextClass = Class.forName("top.theillusivec4.curios.api.SlotContext");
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

                LOGGER.info("GoetyLayerRenderer: generic Curios API detection initialized");
            } catch (Exception e) {
                LOGGER.warn("GoetyLayerRenderer: generic Curios API detection failed: {}", e.toString());
            }

            // 1.0.16: real SlotResult -> SlotContext visibility (Curios 5.x)
            // ICuriosItemHandler.findCurios(Item) -> List<SlotResult>; SlotResult.slotContext()
            // carries the identifier/index/cosmetic/visible Curios built from
            // ICurioStacksHandler.getRenders(), SlotContext.visible() exposes that same flag.
            try {
                Class<?> curiosHandler = Class.forName(
                        "top.theillusivec4.curios.api.type.capability.ICuriosItemHandler");
                MethodType mtFindCurios = MethodType.methodType(List.class, Item.class);
                curiosFindCuriosHandle = lookup.findVirtual(curiosHandler, "findCurios", mtFindCurios);

                Class<?> slotResult = Class.forName("top.theillusivec4.curios.api.SlotResult");
                Class<?> slotContextClass = Class.forName("top.theillusivec4.curios.api.SlotContext");
                MethodType mtSlotContext = MethodType.methodType(slotContextClass);
                slotResultSlotContextHandle = lookup.findVirtual(slotResult, "slotContext", mtSlotContext);

                MethodType mtStack = MethodType.methodType(ItemStack.class);
                slotResultStackHandle = lookup.findVirtual(slotResult, "stack", mtStack);

                MethodType mtVisible = MethodType.methodType(boolean.class);
                slotContextVisibleHandle = lookup.findVirtual(slotContextClass, "visible", mtVisible);

                LOGGER.info("GoetyLayerRenderer: Curios SlotResult/SlotContext visibility reflection initialized");
            } catch (Throwable e) {
                curiosFindCuriosHandle = null;
                slotResultSlotContextHandle = null;
                slotResultStackHandle = null;
                slotContextVisibleHandle = null;
                warnCurioVisibilityUnavailable(e.toString());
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

        // Take the render-state snapshot BEFORE the pre-flush below.
        // The pre-flush itself — and every third-party halo renderer that gets control
        // afterwards — rebinds the shader and its sampler textures while flushing
        // geometry into the shared buffer source. A snapshot taken any later could no
        // longer hold the bindings that YSM's own draw path set up before this replay.
        RenderStateSnapshot snapshot = RenderStateSnapshot.capture();
        currentSnapshot = snapshot;
        logStateEntry();

        // Flush pending geometry BEFORE handing control to third-party renderers.
        // DomainOfFadeRenderer flushes the global buffer source itself, at a point where it
        // has already disabled depth testing; anything still pending (the player model
        // included) would then be rasterised without depth testing.
        //
        // 1.0.12 — new main hypothesis: the same is already true of THIS flush. The [state] log
        // measured the entry state as depth test = false / blend = false on 27/27 lines, and at
        // this point YSM's model geometry is still sitting in the global buffer, so an
        // unconditional flush rasterises it with depth testing off: the parts overwrite each
        // other along their boundaries and show up as the dotted / dashed artefacts. 1.0.6 let
        // the third-party renderer do the flushing and 1.0.7+ does it here -- both times with
        // depth testing off, which is why neither version ever fixed it.
        // Both switches are read live from the config, so they can be A/B-tested in game
        // without a restart.
        if (YsmRenderCompatConfig.preFlushBeforeReplay.get()) {
            if (YsmRenderCompatConfig.flushWithDepthTest.get()) {
                // Write the depth state straight to the driver FIRST, then re-sync the
                // GlStateManager cache with the same values. The order must not be reversed: the
                // raw call always reaches the driver, while the _-prefixed setters skip their own
                // GL call whenever the cached value already matches, so a cache that believes
                // "depth test is already on" would swallow the fix if it went first.
                // Only depth test / depth write mask are forced here -- blend and cull are
                // deliberately left untouched, because the entry state has both of them off and
                // this block must not change what the replay hands back (the exact restore writes
                // the measured entry state back at the end either way).
                try {
                    GL11.glEnable(GL11.GL_DEPTH_TEST);
                } catch (Throwable ignored) {
                    // Best effort only: a failed driver call must never break the render path.
                }
                try {
                    GlStateManager._enableDepthTest();
                } catch (Throwable ignored) {
                    // Cache re-sync only; the raw call above has already landed.
                }
                try {
                    GL11.glDepthMask(true);
                } catch (Throwable ignored) {
                    // Best effort only: a failed driver call must never break the render path.
                }
                try {
                    GlStateManager._depthMask(true);
                } catch (Throwable ignored) {
                    // Cache re-sync only; the raw call above has already landed.
                }
            }
            mc.renderBuffers().bufferSource().endBatch();
        }
        // preFlushBeforeReplay off: no flush happens here at all and the third-party renderer's
        // own trailing flush submits the geometry instead (diagnostic A/B). The unconditional
        // endBatch() after the replay still runs, so nothing stays stuck in the buffer.

        // 1.0.13: remember the top matrix from BEFORE the replay, so it can be compared with the one
        // left behind AFTER the replay's own popPose. This is the check that catches an unbalanced
        // push/pop inside a third-party renderer: our popPose would then pop THEIR frame instead of
        // ours, our own frame would stay on the stack for the rest of the frame, and every YSM draw
        // after this replay would use it -- i.e. the same model drawn a second time, slightly offset.
        Matrix4f poseBeforeReplay = capturePose(poseStack);
        // 1.0.13: the model-view matrix is a SECOND thing a third-party renderer can damage, and it
        // is the one that matches "the model drawn again with a slightly different transform" most
        // directly (RenderSystem.applyModelViewMatrix() overwrites it from whatever PoseStack happens
        // to be current). Sampled over the same window as the PoseStack check.
        Matrix4f modelViewBeforeReplay = captureModelView();

        poseStack.pushPose();

        try {
            poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180.0F - bodyYaw));

            if (player.isCrouching() && !player.isPassenger()) {
                poseStack.translate(0.0D, 0.125D, 0.0D);
            }

            if (YsmRenderCompatConfig.vanillaModelSpace.get()) {
                // Vanilla renders layers in "model space": after setupRotations the pose stack is
                // flipped and shifted to 1.501 blocks above the entity's feet, but
                // RenderLivingEvent.Post fires after that block has been popped.
                poseStack.scale(-1.0F, -1.0F, 1.0F);
                poseStack.translate(0.0D, -1.501D, 0.0D);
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
                    Matrix4f poseBeforeLayer = null;
                    try {
                        offsets.applyTo(poseStack);
                        // 1.0.13: snapshot the offset pose this layer starts from, so the same
                        // matrix can be checked (and repaired) after the third-party layer ran.
                        poseBeforeLayer = capturePose(poseStack);
                        renderLayer(layer, poseStack, bufferSource, packedLight,
                                player, limbSwing, limbSwingAmount, partialTick,
                                ageInTicks, netHeadYaw, headPitch);
                    } catch (Exception e) {
                        LOGGER.warn("Error rendering layer {}: {}", layerName, e.toString());
                    } finally {
                        // 1.0.13: before popPose -- afterwards there is nothing left on this level
                        // to compare against or to write back.
                        checkPoseStack("layer/" + layerName, poseStack, poseBeforeLayer);
                        poseStack.popPose();
                    }
                } else if (layerName.contains("Curios")) {
                    // Do NOT render the CuriosLayer directly — it would render
                    // ALL equipped curios (robe, rings, etc.) at the halo position.
                    // Instead, render each halo-type ICurioRenderer individually.
                    renderCuriosHalos(player, poseStack, bufferSource, packedLight,
                            limbSwing, limbSwingAmount, partialTick,
                            ageInTicks, netHeadYaw, headPitch, playerRenderer);
                } else if (ICARUS_WINGS_LAYER_CLASS.equals(layer.getClass().getName())) {
                    // Icarus wings (83 icarus:*_wings items) are drawn by this plain
                    // RenderLayer, not by an ICurioRenderer. Replay the real layer so its own
                    // "wings equipped?" check, colour, model and armour-foil logic all stay upstream.
                    if (!YsmRenderCompatConfig.icarusEnabled.get()) continue;

                    // Two independently configurable states. The state input is the same
                    // one Icarus's WingEntityModel.setupAnim reads: isFallFlying() selects FLYING;
                    // everything else is "normal" here, INCLUDING crouching (upstream calls that
                    // CROUCHING for animation, but placement has only these two states).
                    // flying = elytra / wing gliding (player.isFallFlying() == true).
                    boolean flying = player.isFallFlying();
                    HaloOffsets icarusOffsets;
                    if (flying) {
                        icarusOffsets = new HaloOffsets(
                                YsmRenderCompatConfig.icarusFlyingXOffset.get(),
                                YsmRenderCompatConfig.icarusFlyingYOffset.get(),
                                YsmRenderCompatConfig.icarusFlyingZOffset.get(),
                                YsmRenderCompatConfig.icarusFlyingXRot.get(),
                                YsmRenderCompatConfig.icarusFlyingYRot.get(),
                                YsmRenderCompatConfig.icarusFlyingZRot.get(),
                                YsmRenderCompatConfig.icarusFlyingScale.get()
                        );
                    } else {
                        icarusOffsets = new HaloOffsets(
                                YsmRenderCompatConfig.icarusNormalXOffset.get(),
                                YsmRenderCompatConfig.icarusNormalYOffset.get(),
                                YsmRenderCompatConfig.icarusNormalZOffset.get(),
                                YsmRenderCompatConfig.icarusNormalXRot.get(),
                                YsmRenderCompatConfig.icarusNormalYRot.get(),
                                YsmRenderCompatConfig.icarusNormalZRot.get(),
                                YsmRenderCompatConfig.icarusNormalScale.get()
                        );
                    }

                    poseStack.pushPose();
                    Matrix4f poseBeforeIcarus = null;
                    try {
                        // WingsLayer expects the vanilla player
                        // model space. With useVanillaModelSpace=true the outer replay pose above
                        // already applied scale(-1,-1,1) + translate(0,-1.501,0); with the default
                        // false it did not, so supply exactly that transform here -- never both.
                        if (!YsmRenderCompatConfig.vanillaModelSpace.get()) {
                            poseStack.scale(-1.0F, -1.0F, 1.0F);
                            poseStack.translate(0.0D, -1.501D, 0.0D);
                        }
                        icarusOffsets.applyTo(poseStack);
                        poseBeforeIcarus = capturePose(poseStack);
                        renderLayer(layer, poseStack, bufferSource, packedLight,
                                player, limbSwing, limbSwingAmount, partialTick,
                                ageInTicks, netHeadYaw, headPitch);
                    } catch (Exception e) {
                        LOGGER.warn("Error rendering layer {}: {}", layerName, e.toString());
                    } finally {
                        checkPoseStack("layer/" + layer.getClass().getName(), poseStack, poseBeforeIcarus);
                        poseStack.popPose();
                    }
                }
                // Layers that are neither halo, Curios, nor Icarus wings are silently skipped.
            }
        } finally {
            poseStack.popPose();
        }

        // 1.0.13: the replay body is complete and its own frame has been popped, so this compares
        // against a clean level. A non-zero poseLeakSrc="replay" entry means the stack did not come
        // back to where it started -- the third-party renderers changed the top matrix and never put
        // it back, or popped a frame of ours. Measured here rather than inside the try block because
        // this is the only point where "after the replay" is unambiguously true; the layer branches
        // inside the body catch their own exceptions, so in practice this line always runs.
        checkPoseStack("replay", poseStack, poseBeforeReplay);

        // 1.0.13: the mvLeak probe over the same window. Non-zero means something inside the replay
        // left the model-view matrix changed. NOTE: this only reports -- the repair is
        // general/restoreModelViewMatrix (RenderStateSnapshot.restore() writes the stack top back and
        // then calls RenderSystem.applyModelViewMatrix(), which is what publishes it to the field),
        // and that switch is currently false in the player's own config.
        checkModelView("replay", modelViewBeforeReplay);

        // Flush the main buffer source — OdamaneHaloLayer renders to
        // Minecraft.getInstance().renderBuffers().bufferSource() internally
        // but doesn't always call endBatch(), so geometry may never be
        // submitted unless something else triggers a flush.
        //
        // 1.0.11: this flush moved from AFTER the restore to BEFORE it. Flushing rebinds the
        // shader and its sampler textures, so running it after snapshot.restore() meant the last
        // thing we did to the render state was not the restore at all — the state handed to YSM
        // was whatever the flush left behind, and out2 did not describe it. Now the order is
        // flush -> restore -> sample out2 -> return, so out2 really is the state we hand over.
        mc.renderBuffers().bufferSource().endBatch();

        // out1 — sampled straight after the replay ended (and after the flush above) and BEFORE
        // the restore, i.e. what the third-party halo renderers handed back to us.
        logStateExit1();

        try {
            snapshot.restore();
            // out2 — sampled AFTER the restore, and now with nothing between it and the return.
            // This is the 1.0.10/1.0.11 acceptance criterion: out2 must be identical to in,
            // because the exact restore writes the entry state back.
            logStateExit2();
        } finally {
            currentSnapshot = null;
        }
    }

    /**
     * A/B-only: forces a fresh set of <b>vanilla defaults</b> onto the GL state.
     * <p>
     * FantasyEnding's {@code DomainOfFadeRenderer} ends with
     * {@code RenderSystem.disableDepthTest()} / {@code disableBlend()} without restoring
     * them, and flushes the global buffer source in that state. Vanilla render types
     * re-establish their own state when a buffer is flushed, but raw draw paths (YSM's own
     * model rendering) use whatever state is current, so a leak makes hidden geometry
     * visible as thin lines along the model's parts.
     * <p>
     * <b>1.0.10 changes the default to off.</b> The {@code [state]} log shows that the real state on
     * entry is depth test = false and blend = false, i.e. the opposite of the defaults forced here —
     * so forcing them was itself the leak ("give YSM back a state it never set up"). What actually
     * repairs the leak now is the exact restore in
     * {@link RenderStateSnapshot#restoreExactGlState()}, which writes back the state measured on
     * entry. Turn this option on only to compare the two behaviours A/B.
     * <p>
     * The real GL state is written through raw LWJGL calls first — the comment on the block below
     * explains why the cached setters alone cannot do it.
     */
    private static void restoreVanillaRenderState() {
        if (YsmRenderCompatConfig.forceRawGlStateRestore.get()) {
            // ── Forced restore of the real GL state ────────────────────────────────
            // FantasyEnding's GlowRenderLayer calls GL11.glDepthFunc(513) and
            // GL11.glDepthMask(false) straight on the GL context from inside its render-type
            // setup (writing 515 / true back only in clear()), bypassing GlStateManager
            // entirely. GlStateManager's cached copy therefore keeps claiming 515 / true while
            // the driver holds 513 / false, and every later cached setter skips its real GL
            // call because it believes the requested value is already in place — so the leaked
            // state survives the ordinary 1.0.7 restore, whose setter calls all end up as
            // no-ops in exactly the desynced case.
            //
            // Verified with javap against the mapped 1.20.1 jar: the _-prefixed GlStateManager
            // methods are the CACHED implementations, not an uncached variant.
            // RenderSystem.enableDepthTest() just forwards to GlStateManager._enableDepthTest(),
            // _depthFunc / _depthMask / _blendFuncSeparate / _colorMask compare against their
            // cached field and branch past the GL call when it already matches, and
            // GlStateManager$BooleanState.setEnabled only emits GL11.glEnable/glDisable when its
            // cached flag differs. The non-underscore GlStateManager setters no longer exist in
            // 1.20.1.
            //
            // Step 1 below is therefore what actually repairs the driver state; step 2 puts the
            // cache back into agreement with it — each call there either applies (the cache had
            // drifted, so it now stores the target value) or skips (the cache already held the
            // target, and step 1 just wrote that very value to the driver), so both branches end
            // with cache == driver.
            //
            // Every call is guarded on its own so one failure can never stop the remaining ones,
            // and only the first failure is logged.

            // Step 1 — real GL state, written unconditionally so the cache cannot suppress it.
            try {
                GL11.glEnable(GL11.GL_DEPTH_TEST);
            } catch (Throwable t) {
                warnRawGlRestore("rawDepthTest", t);
            }
            try {
                GL11.glDepthFunc(515); // GL_LEQUAL
            } catch (Throwable t) {
                warnRawGlRestore("rawDepthFunc", t);
            }
            try {
                GL11.glDepthMask(true);
            } catch (Throwable t) {
                warnRawGlRestore("rawDepthMask", t);
            }
            try {
                GL11.glEnable(GL11.GL_BLEND);
            } catch (Throwable t) {
                warnRawGlRestore("rawBlend", t);
            }
            try {
                // SRC_ALPHA, ONE_MINUS_SRC_ALPHA, ONE, ONE_MINUS_SRC_ALPHA
                // glBlendFuncSeparate is GL 1.4, so it lives in GL14 rather than GL11.
                GL14.glBlendFuncSeparate(770, 771, 1, 771);
            } catch (Throwable t) {
                warnRawGlRestore("rawBlendFuncSeparate", t);
            }
            try {
                GL11.glEnable(GL11.GL_CULL_FACE);
            } catch (Throwable t) {
                warnRawGlRestore("rawCull", t);
            }
            try {
                GL11.glColorMask(true, true, true, true);
            } catch (Throwable t) {
                warnRawGlRestore("rawColorMask", t);
            }

            // Step 2 — resync GlStateManager's cache with the values step 1 just wrote.
            try {
                GlStateManager._enableDepthTest();
            } catch (Throwable t) {
                warnRawGlRestore("glDepthTest", t);
            }
            try {
                GlStateManager._depthFunc(515); // GL_LEQUAL
            } catch (Throwable t) {
                warnRawGlRestore("glDepthFunc", t);
            }
            try {
                GlStateManager._depthMask(true);
            } catch (Throwable t) {
                warnRawGlRestore("glDepthMask", t);
            }
            try {
                GlStateManager._enableBlend();
            } catch (Throwable t) {
                warnRawGlRestore("glBlend", t);
            }
            try {
                GlStateManager._blendFuncSeparate(770, 771, 1, 771);
            } catch (Throwable t) {
                warnRawGlRestore("glBlendFuncSeparate", t);
            }
            try {
                GlStateManager._enableCull();
            } catch (Throwable t) {
                warnRawGlRestore("glCull", t);
            }
            try {
                GlStateManager._colorMask(true, true, true, true);
            } catch (Throwable t) {
                warnRawGlRestore("glColorMask", t);
            }

            // 1.0.7 semantics, moved INSIDE this switch by 1.0.10 — it used to run unconditionally
            // after the block above. These five calls force the vanilla defaults, and the [state] log
            // proved the real entry state to be the opposite (glDepthTest=false / glBlend=false), so
            // they were the leak rather than the fix; they are what made 1.0.7, 1.0.8 and 1.0.9 all
            // fail despite every one of them running this block on every single replay. Kept for A/B.
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableCull();
        }
        // forceRawGlStateRestore off (the 1.0.10 default): nothing is forced here. The exact restore
        // in RenderStateSnapshot#restoreExactGlState() has already written the state measured on
        // entry back to the driver, which is what YSM must be handed back.
    }

    private static void warnRawGlRestore(String what, Throwable t) {
        if (warnedRawGlRestore) return;
        warnedRawGlRestore = true;
        LOGGER.warn("[state] forced GL restore step {} failed "
                + "(further warnings suppressed): {}", what, t.toString());
    }

    /**
     * Counts one rendered frame for the {@code general/logRenderState} diagnostics.
     * <p>
     * Called from the Forge {@code TickEvent.RenderTickEvent} listener in
     * {@code YsmRenderCompatClient} for the {@code Phase.START} phase only, which fires once
     * per client frame, so the counter can be turned into a {@code calls/frame} ratio.
     * Costs nothing at all while {@code logRenderState} is off (the default).
     */
    public static void onFrameTick() {
        if (!YsmRenderCompatConfig.logRenderState.get()) return;
        framesThisSecond++;
    }

    // ── 1.0.13: PoseStack integrity check / repair ──────────────────────────────
    // The player reports that the thin white dotted lines on the model MOVE with the camera. Nothing
    // baked into a model's own geometry or texture can behave that way; two nearly coincident
    // surfaces crossing each other can, because the crossing line depends on the viewing direction.
    // The standard cause is the model being submitted a second time with a slightly different
    // transform. On this side the only mechanism that can produce a "second pass with a different
    // transform" is a damaged PoseStack: a third-party renderer that pushes without popping (or pops
    // more often than it pushes), or that writes into the top matrix and never puts it back. Every
    // YSM draw after that point then uses the polluted matrix, i.e. the model is effectively drawn
    // again from a slightly different place.
    //
    // So: copy the top matrix before handing control to a third-party renderer, read it again
    // afterwards, and compare all 16 entries. Anything above POSE_LEAK_EPSILON is recorded (rate
    // limited, see maxPoseLeakDelta) and, while general/restorePoseStackAfterReplay is on (default),
    // written back in place.
    //
    // API verified with javap against the mapped 1.20.1 jar (com.mojang.blaze3d.vertex.PoseStack
    // also names com.mojang.blaze3d.vertex.PoseStack$Pose):
    //   public com.mojang.blaze3d.vertex.PoseStack$Pose last();
    //   public org.joml.Matrix4f pose();          (PoseStack$Pose, return type checked)
    //   public org.joml.Matrix4f(org.joml.Matrix4fc);   <- the copy constructor used below
    //   public org.joml.Matrix4f set(org.joml.Matrix4fc);
    //   public float[] get(float[]);              (Matrix4fc, the 16 elements read below)
    // NOTE: there is NO com.mojang.math.Matrix4f in 1.20.1 -- javap reports "class not found" for
    // it, and PoseStack$Pose.pose() really returns org.joml.Matrix4f (which this class already
    // imported before 1.0.13, e.g. for RenderSystem.getModelViewMatrix()).

    /**
     * Copies the top pose matrix so it can be compared after a third-party call (1.0.13).
     * Returns {@code null} when the copy is impossible (empty stack, driver/class problem); every
     * consumer treats {@code null} as "no measurement available" and does nothing.
     */
    private static Matrix4f capturePose(com.mojang.blaze3d.vertex.PoseStack poseStack) {
        try {
            return new Matrix4f(poseStack.last().pose());
        } catch (Throwable t) {
            warnPoseCapture(t);
            return null;
        }
    }

    /**
     * Compares the top pose matrix against the {@code before} copy and, when they differ by more
     * than {@link #POSE_LEAK_EPSILON}, records the leak and (while
     * {@code general/restorePoseStackAfterReplay} is on) writes the old matrix back in place (1.0.13).
     * <p>
     * Must be called <em>before</em> the matching {@code popPose()}: once the frame has been popped
     * there is no matrix left to compare or repair on this level.
     * <p>
     * An empty stack is a leak of its own kind -- a renderer that popped more frames than it pushed
     * took our frame with it. That cannot be repaired from here (there is no matrix to write back),
     * so it is recorded with an infinite delta so it can never be missed in the log.
     */
    private static void checkPoseStack(String rendererName,
                                       com.mojang.blaze3d.vertex.PoseStack poseStack,
                                       Matrix4f before) {
        if (before == null) return;

        Matrix4f after;
        try {
            after = poseStack.last().pose();
        } catch (Throwable t) {
            recordPoseLeak(rendererName + "/empty-stack", Float.POSITIVE_INFINITY);
            return;
        }

        float maxDelta = maxAbsDiff(before, after);
        if (maxDelta > POSE_LEAK_EPSILON) {
            recordPoseLeak(rendererName, maxDelta);
            if (YsmRenderCompatConfig.restorePoseStackAfterReplay.get()) {
                try {
                    after.set(before);
                } catch (Throwable t) {
                    warnPoseRestore(rendererName, t);
                }
            }
        }
    }

    /**
     * Largest absolute difference between the 16 entries of two 4x4 matrices (1.0.13).
     * <p>
     * The entries are read through {@code Matrix4fc.get(float[])}: in joml 1.10.5 the {@code m00}
     * ... {@code m33} <em>fields</em> of {@code Matrix4f} are package private, so code outside
     * {@code org.joml} cannot touch them and the accessor methods are the only option.
     * <p>
     * A NaN entry is reported as an infinite difference rather than as "no difference": NaN fails
     * every {@code >} comparison, so a matrix that has been corrupted into NaN would otherwise be
     * the one kind of damage this check silently reads as 0.0.
     */
    private static float maxAbsDiff(Matrix4f a, Matrix4f b) {
        float[] x = new float[16];
        float[] y = new float[16];
        a.get(x);
        b.get(y);
        float max = 0.0F;
        for (int i = 0; i < 16; i++) {
            float delta = Math.abs(x[i] - y[i]);
            // A NaN entry means the matrix is broken, which is a leak and not "no difference":
            // NaN fails every > comparison, so without this it would silently read as 0.0 and the
            // worst possible matrix damage would be the one case the check cannot see.
            if (Float.isNaN(delta)) delta = Float.POSITIVE_INFINITY;
            if (delta > max) max = delta;
        }
        return max;
    }

    /**
     * Accumulates one PoseStack leak into the per-second maximum printed by the {@code [state]} line
     * (1.0.13). Deliberately silent: logging here would emit one line per third-party call, and a
     * renderer that is broken on every call would drown the log. See {@link #maxPoseLeakDelta}.
     */
    private static void recordPoseLeak(String rendererName, float delta) {
        maxPoseLeakDelta = Math.max(maxPoseLeakDelta, delta);
        lastPoseLeakSource = rendererName;
    }

    /** Logs the first failed pose capture; further failures are suppressed. */
    private static void warnPoseCapture(Throwable t) {
        if (warnedPoseCapture) return;
        warnedPoseCapture = true;
        LOGGER.warn("[state] PoseStack capture failed, the PoseStack check is skipped for those calls "
                + "(further warnings suppressed): {}", t.toString());
    }

    /** Logs the first failed pose repair; further failures are suppressed. */
    private static void warnPoseRestore(String rendererName, Throwable t) {
        if (warnedPoseRestore) return;
        warnedPoseRestore = true;
        LOGGER.warn("[state] PoseStack restore for {} failed (further warnings suppressed): {}",
                rendererName, t.toString());
    }

    // ── 1.0.13: model-view matrix leak probe (mvLeak) ───────────────────────────
    // API verified with javap against the mapped 1.20.1 jar (com.mojang.blaze3d.systems.RenderSystem):
    //   public static org.joml.Matrix4f getModelViewMatrix();     -> returns the FIELD modelViewMatrix
    //   public static com.mojang.blaze3d.vertex.PoseStack getModelViewStack();
    //   public static void applyModelViewMatrix();                -> new Matrix4f(modelViewStack.last()
    //                                                                .pose()) and assigns it to the
    //                                                                modelViewMatrix field
    // i.e. the field and the stack top are two different objects, and applyModelViewMatrix() is what
    // copies one into the other. This is the honest answer to "does our restore only write the matrix
    // and skip the stack?": RenderStateSnapshot.restore() does BOTH -- it writes
    // getModelViewStack().last().pose().set(modelView) and then calls applyModelViewMatrix(), which is
    // exactly the call that publishes the stack top into the field. What stops it from working in the
    // user's instance is not a missing step but the gate: general/restoreModelViewMatrix=false.
    // The probe below records a leak; it deliberately does NOT repair it, because the repair already
    // exists and is controlled by that switch -- silently re-enabling it from here would change the
    // meaning of a switch the player set on purpose.

    /**
     * Copies {@link RenderSystem#getModelViewMatrix()} for the {@code mvLeak} probe (1.0.13).
     * Returns {@code null} when it cannot be read; every consumer then does nothing.
     */
    private static Matrix4f captureModelView() {
        try {
            Matrix4f current = RenderSystem.getModelViewMatrix();
            return current == null ? null : new Matrix4f(current);
        } catch (Throwable t) {
            warnMvCapture(t);
            return null;
        }
    }

    /**
     * Compares the current model-view matrix against the {@code before} copy and, when they differ by
     * more than {@link #POSE_LEAK_EPSILON}, records the leak under the {@code mvLeak} fields (1.0.13).
     * Measure only -- see the block comment above for why this never repairs anything itself.
     */
    private static void checkModelView(String rendererName, Matrix4f before) {
        if (before == null) return;

        Matrix4f after;
        try {
            after = RenderSystem.getModelViewMatrix();
        } catch (Throwable t) {
            recordMvLeak(rendererName + "/unreadable", Float.POSITIVE_INFINITY);
            return;
        }
        if (after == null) {
            recordMvLeak(rendererName + "/null", Float.POSITIVE_INFINITY);
            return;
        }

        float maxDelta = maxAbsDiff(before, after);
        if (maxDelta > POSE_LEAK_EPSILON) {
            recordMvLeak(rendererName, maxDelta);
        }
    }

    /**
     * Accumulates one model-view leak into the per-second maximum printed as {@code mvLeak} (1.0.13).
     * Silent on purpose, exactly like {@link #recordPoseLeak}.
     */
    private static void recordMvLeak(String rendererName, float delta) {
        maxMvLeakDelta = Math.max(maxMvLeakDelta, delta);
        lastMvLeakSource = rendererName;
    }

    /** Logs the first failed model-view capture; further failures are suppressed. */
    private static void warnMvCapture(Throwable t) {
        if (warnedMvCapture) return;
        warnedMvCapture = true;
        LOGGER.warn("[state] model-view capture failed, the mvLeak probe is skipped for those calls "
                + "(further warnings suppressed): {}", t.toString());
    }

    /**
     * Diagnostic helper for {@code general/logRenderState}. Records the shader / sampler0-1
     * bindings and the real GL readings seen when a replay starts, and prints one {@code [state]}
     * line per second carrying three samples: {@code in} (replay entry), {@code out1} (replay just
     * ended, restore not yet run) and {@code out2} (restore ran). Does nothing at all while the
     * option is off (the default). The 1.0.10 acceptance criterion is {@code out2 == in}.
     */
    private static void logStateEntry() {
        if (!YsmRenderCompatConfig.logRenderState.get()) return;

        long second = Util.getMillis() / 1000L;
        if (lastLogSecond == -1L) {
            lastLogSecond = second;
        } else if (second != lastLogSecond) {
            // A second has elapsed: report the calls and frames that started in the previous second.
            long frames = framesThisSecond;
            String callsPerFrame = String.format(Locale.ROOT, "%.1f",
                    (double) callsThisSecond / (double) Math.max(1L, frames));
            // 1.0.13: the worst PoseStack leak of the PREVIOUS second, plus who caused it. Appended
            // at the very END of the line, so the existing machine judge for `out2 == in` (which
            // walks the field names in order) sees exactly the same fields it saw before.
            // "0.0" / "-" = no third-party renderer left the top pose matrix changed in that second.
            // Anything else PROVES a third-party renderer polluted the PoseStack; Infinity means one
            // of them popped our frame away (an unbalanced pop).
            float leakDelta = maxPoseLeakDelta;
            String leakText = leakDelta > 0.0F
                    ? String.format(Locale.ROOT, "%.6g", leakDelta)
                    : "0.0";
            String leakSource = lastPoseLeakSource;
            // 1.0.13 (2nd probe): the same treatment for the model-view matrix. Appended after the
            // pose fields, i.e. still at the very end of the line, so nothing before them moves.
            float mvLeakDelta = maxMvLeakDelta;
            String mvLeakText = mvLeakDelta > 0.0F
                    ? String.format(Locale.ROOT, "%.6g", mvLeakDelta)
                    : "0.0";
            String mvLeakSource = lastMvLeakSource;
            LOGGER.info("[state] calls/s={} frames/s={} calls/frame={} "
                            + "in: shader={} tex0={} tex1={} glDepthFunc={} glDepthMask={} "
                            + "glDepthTest={} (isEnabled={}) glBlend={} (isEnabled={}) "
                            + "blendSrc={} blendDst={} glCull={} "
                            // 1.0.12: the snapshot's OWN stored values, appended to the `in:` segment
                            // only. Deliberately NOT added to out1 / out2 -- keeping those two field
                            // lists byte-identical to 1.0.11 is what lets the existing machine judge
                            // "out2 == in, field name by field name" keep working unchanged.
                            + "snapDepthTest={} snapBlend={} "
                            + "-> out1: shader={} tex0={} tex1={} glDepthFunc={} glDepthMask={} "
                            + "glDepthTest={} (isEnabled={}) glBlend={} (isEnabled={}) "
                            + "blendSrc={} blendDst={} glCull={} "
                            + "-> out2: shader={} tex0={} tex1={} glDepthFunc={} glDepthMask={} "
                            + "glDepthTest={} (isEnabled={}) glBlend={} (isEnabled={}) "
                            + "blendSrc={} blendDst={} glCull={} "
                            // 1.0.13: the two new fields go after the LAST 1.0.11 field (`glCull`)
                            // and nothing else is reordered.
                            + "poseLeak={} poseLeakSrc={} "
                            // 1.0.13: the model-view probe, appended after those two.
                            + "mvLeak={} mvLeakSrc={}",
                    callsThisSecond, frames, callsPerFrame,
                    logInShader, logInTex0, logInTex1,
                    logInGlDepthFunc, logInGlDepthMask,
                    logInGlDepthTest, logInGlDepthTestIsEnabled,
                    logInGlBlend, logInGlBlendIsEnabled,
                    logInGlBlendSrc, logInGlBlendDst, logInGlCull,
                    logInSnapDepthTest, logInSnapBlend,
                    logOut1Shader, logOut1Tex0, logOut1Tex1,
                    logOut1GlDepthFunc, logOut1GlDepthMask,
                    logOut1GlDepthTest, logOut1GlDepthTestIsEnabled,
                    logOut1GlBlend, logOut1GlBlendIsEnabled,
                    logOut1GlBlendSrc, logOut1GlBlendDst, logOut1GlCull,
                    logOut2Shader, logOut2Tex0, logOut2Tex1,
                    logOut2GlDepthFunc, logOut2GlDepthMask,
                    logOut2GlDepthTest, logOut2GlDepthTestIsEnabled,
                    logOut2GlBlend, logOut2GlBlendIsEnabled,
                    logOut2GlBlendSrc, logOut2GlBlendDst, logOut2GlCull,
                    leakText, leakSource,
                    mvLeakText, mvLeakSource);
            callsThisSecond = 0;
            framesThisSecond = 0;
            lastLogSecond = second;
            // The accumulated leaks were just reported; start the next second from a clean slate so
            // the value printed next time really is "the maximum over that one second".
            maxPoseLeakDelta = 0.0F;
            lastPoseLeakSource = "-";
            maxMvLeakDelta = 0.0F;
            lastMvLeakSource = "-";
        }
        callsThisSecond++;

        logInShader = currentShaderName();
        logInTex0 = currentShaderTexture(0);
        logInTex1 = currentShaderTexture(1);
        logInGlDepthFunc = glDepthFunc();
        logInGlDepthMask = glDepthMask();
        logInGlDepthTest = glDepthTest();
        logInGlDepthTestIsEnabled = glDepthTestIsEnabled();
        logInGlBlend = glBlend();
        logInGlBlendIsEnabled = glBlendIsEnabled();
        logInGlBlendSrc = glBlendSrcRgb();
        logInGlBlendDst = glBlendDstRgb();
        logInGlCull = glCull();
        // 1.0.12: currentSnapshot has already been assigned at this point (renderEffects sets it
        // right after capture() and only then calls this method), so these two report what the
        // snapshot really stored -- i.e. the value the exact restore will write back on the way
        // out. "null" = no snapshot is alive (a sample taken outside a replay).
        logInSnapDepthTest = snapFlagText(true);
        logInSnapBlend = snapFlagText(false);
    }

    /**
     * Text for the snapshot's own {@code glDepthTest} (depthTest = true) or {@code glBlend}
     * (depthTest = false) field, as printed by the {@code in:} segment of the {@code [state]} line
     * (1.0.12). Returns {@code "null"} while no snapshot is alive.
     */
    private static String snapFlagText(boolean depthTest) {
        RenderStateSnapshot snapshot = currentSnapshot;
        if (snapshot == null) return "null";
        return Boolean.toString(depthTest ? snapshot.glDepthTest : snapshot.glBlend);
    }

    /**
     * Diagnostic helper for {@code general/logRenderState}: sample {@code out1}, taken as soon as
     * the replay ends and <em>before</em> the state is restored — i.e. exactly what the third-party
     * halo renderers handed back.
     */
    private static void logStateExit1() {
        if (!YsmRenderCompatConfig.logRenderState.get()) return;

        logOut1Shader = currentShaderName();
        logOut1Tex0 = currentShaderTexture(0);
        logOut1Tex1 = currentShaderTexture(1);
        logOut1GlDepthFunc = glDepthFunc();
        logOut1GlDepthMask = glDepthMask();
        logOut1GlDepthTest = glDepthTest();
        logOut1GlDepthTestIsEnabled = glDepthTestIsEnabled();
        logOut1GlBlend = glBlend();
        logOut1GlBlendIsEnabled = glBlendIsEnabled();
        logOut1GlBlendSrc = glBlendSrcRgb();
        logOut1GlBlendDst = glBlendDstRgb();
        logOut1GlCull = glCull();
    }

    /**
     * Diagnostic helper for {@code general/logRenderState}: sample {@code out2}, taken
     * <em>after</em> the restore has run. This is the machine-checkable acceptance criterion of
     * 1.0.10 — {@code out2} must be identical to {@code in}, because 1.0.10 writes the state it
     * measured at replay entry back verbatim.
     */
    private static void logStateExit2() {
        if (!YsmRenderCompatConfig.logRenderState.get()) return;

        logOut2Shader = currentShaderName();
        logOut2Tex0 = currentShaderTexture(0);
        logOut2Tex1 = currentShaderTexture(1);
        logOut2GlDepthFunc = glDepthFunc();
        logOut2GlDepthMask = glDepthMask();
        logOut2GlDepthTest = glDepthTest();
        logOut2GlDepthTestIsEnabled = glDepthTestIsEnabled();
        logOut2GlBlend = glBlend();
        logOut2GlBlendIsEnabled = glBlendIsEnabled();
        logOut2GlBlendSrc = glBlendSrcRgb();
        logOut2GlBlendDst = glBlendDstRgb();
        logOut2GlCull = glCull();
    }

    // ── Real GL readings (raw LWJGL, bypassing GlStateManager's cache) ──
    // Each one returns -1 / false when the read itself fails, so a broken driver
    // query can never take the diagnostic path down with it.

    /** Real {@code GL_DEPTH_FUNC} comparison function, or -1 if the query failed. */
    private static int glDepthFunc() {
        try {
            return GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Real {@code GL_DEPTH_WRITEMASK}, or false if the query failed. */
    private static boolean glDepthMask() {
        try {
            return GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Real {@code GL_DEPTH_TEST} enable flag, or false if the query failed. */
    private static boolean glDepthTest() {
        try {
            return GL11.glGetBoolean(GL11.GL_DEPTH_TEST);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The <em>same</em> {@code GL_DEPTH_TEST} flag read with the other query API
     * ({@code GL11.glIsEnabled}), printed next to {@link #glDepthTest()} in the
     * {@code [state]} line so a divergence between the two shows up in the log itself.
     * <p>
     * This is the 1.0.11 regression guard: on 1.0.10 the snapshot used this API and the log used
     * {@code glGetBoolean}, and every one of the 34 logged lines had the two disagree
     * (isEnabled = true = field default, glGetBoolean = false = real state).
     */
    private static boolean glDepthTestIsEnabled() {
        try {
            return GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Real {@code GL_BLEND} enable flag, or false if the query failed. */
    private static boolean glBlend() {
        try {
            return GL11.glGetBoolean(GL11.GL_BLEND);
        } catch (Throwable t) {
            return false;
        }
    }

    /** The same {@code GL_BLEND} flag read with {@code GL11.glIsEnabled}; see {@link #glDepthTestIsEnabled()}. */
    private static boolean glBlendIsEnabled() {
        try {
            return GL11.glIsEnabled(GL11.GL_BLEND);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Real {@code GL_BLEND_SRC_RGB} blend factor, or -1 if the query failed.
     * <p>
     * The four blend-factor tokens are GL 1.4 state, so in LWJGL 3 their constants live in
     * {@code org.lwjgl.opengl.GL14} (32969 / 32968 / 32971 / 32970) rather than in {@code GL11}.
     */
    private static int glBlendSrcRgb() {
        try {
            return GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Real {@code GL_BLEND_DST_RGB} blend factor, or -1 if the query failed. */
    private static int glBlendDstRgb() {
        try {
            return GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Real {@code GL_CULL_FACE} enable flag, or false if the query failed. */
    private static boolean glCull() {
        try {
            return GL11.glGetBoolean(GL11.GL_CULL_FACE);
        } catch (Throwable t) {
            return false;
        }
    }

    private static String currentShaderName() {
        try {
            ShaderInstance shader = RenderSystem.getShader();
            if (shader == null) return "null";
            String name = shader.getName();
            return name == null ? "null" : name;
        } catch (Throwable t) {
            return "unavailable";
        }
    }

    private static int currentShaderTexture(int sampler) {
        try {
            return RenderSystem.getShaderTexture(sampler);
        } catch (Throwable t) {
            return -1;
        }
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
                poseStack.pushPose();
                try {
                    if (YsmRenderCompatConfig.hideDomainGeometry.get()) {
                        // Diagnostic only: push the geometry out of the camera frustum. Every
                        // state change and every buffer flush still happens exactly as usual,
                        // so what remains visible tells the two possible causes apart.
                        poseStack.translate(0.0D, 4096.0D, 0.0D);
                    }
                    renderSingleCurioItem(player, item, offsets, poseStack, bufferSource,
                            packedLight, limbSwing, limbSwingAmount, partialTick,
                            ageInTicks, netHeadYaw, headPitch, playerRenderer);
                } finally {
                    poseStack.popPose();
                }
            }
        }
    }

    /**
     * Renders a single curio item by obtaining its {@code ICurioRenderer} from the
     * Curios registry and invoking it directly, so no unrelated curios are drawn.
     * <p>
     * 1.0.16: equipped stacks are read through {@code ICuriosItemHandler.findCurios(Item)},
     * which returns every matching real stack together with the real {@code SlotContext}
     * Curios built for it. {@code SlotContext.visible()} is the per-slot render flag
     * ({@code ICurioStacksHandler.getRenders()}) that {@code CuriosLayer} itself consults,
     * so a curio hidden in the Curios GUI is skipped here as well. Each visible stack is
     * rendered with its own SlotContext; identifier/index/cosmetic/visible are never
     * reconstructed by this mod.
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
        if (getRendererHandle == null || curioRenderHandle == null
                || getCuriosInventoryHandle == null || lazyOptionalOrElseHandle == null
                || curiosFindCuriosHandle == null || slotResultSlotContextHandle == null
                || slotResultStackHandle == null || slotContextVisibleHandle == null) {
            // Curios missing, or an older API without SlotResult/SlotContext visibility:
            // fail closed rather than guessing a visible=true SlotContext.
            warnCurioVisibilityUnavailable("required Curios API handles are not available");
            return;
        }

        try {
            // 1. Get the registered ICurioRenderer for this item
            Optional<?> opt = (Optional<?>) getRendererHandle.invoke(item);
            if (opt == null || !opt.isPresent()) return;
            Object curioRenderer = opt.get();

            // 1.0.13: the name reported through poseLeakSrc when this renderer damages the
            // PoseStack. The renderer class alone is not enough (Goety reuses WearRenderer for both
            // the hat and the hat halo), so the item id is part of it.
            String poseName = "curio/" + ForgeRegistries.ITEMS.getKey(item) + "/"
                    + curioRenderer.getClass().getSimpleName();

            // 2. Read all equipped real stacks with Curios' own SlotResult contexts.
            // findCurios(Item) iterates getCurios()/getStacks() exactly like findFirstCurio,
            // but keeps every match instead of only the first one.
            List<?> slotResults;
            try {
                Object lazyOpt = getCuriosInventoryHandle.invoke(player);
                if (lazyOpt == null) return;
                Object handler = lazyOptionalOrElseHandle.invoke(lazyOpt, null);
                if (handler == null) return;
                slotResults = (List<?>) curiosFindCuriosHandle.invoke(handler, item);
            } catch (Throwable t) {
                warnCurioVisibilityUnavailable("findCurios failed: " + t);
                return;
            }
            if (slotResults == null || slotResults.isEmpty()) return;

            // 3. Render each stack whose real SlotContext is visible, with per-halo offsets.
            // Multiple visible copies are each rendered once (CuriosLayer draws them all too);
            // hidden copies are skipped; the same offsets apply to every copy.
            for (Object slotResult : slotResults) {
                if (slotResult == null) continue;

                ItemStack stack;
                Object slotContext;
                boolean visible;
                try {
                    slotContext = slotResultSlotContextHandle.invoke(slotResult);
                    if (slotContext == null) continue;
                    stack = (ItemStack) slotResultStackHandle.invoke(slotResult);
                    if (stack == null || stack.isEmpty()) continue;
                    visible = (boolean) slotContextVisibleHandle.invoke(slotContext);
                } catch (Throwable t) {
                    warnCurioVisibilityUnavailable("SlotResult lookup failed: " + t);
                    continue;
                }
                if (!visible) continue;

                poseStack.pushPose();
                Matrix4f poseBeforeCurio = null;
                try {
                    offsets.applyTo(poseStack);
                    // 1.0.13: this is the pose the third-party curio renderer is handed. Snapshot it,
                    // then compare after the call -- see checkPoseStack for why (a renderer that leaves
                    // the top matrix changed makes YSM draw the model a second time, slightly offset).
                    poseBeforeCurio = capturePose(poseStack);
                    curioRenderHandle.invoke(curioRenderer, stack, slotContext, poseStack,
                            playerRenderer, bufferSource, packedLight,
                            limbSwing, limbSwingAmount, partialTick,
                            ageInTicks, netHeadYaw, headPitch);
                } finally {
                    // 1.0.13: checked BEFORE popPose: the frame this comparison needs is the one that is
                    // about to be discarded.
                    checkPoseStack(poseName, poseStack, poseBeforeCurio);
                    poseStack.popPose();
                    // 1.0.10: both branches are now state-transparent. snapshot.restore() hands the
                    // state measured at replay entry back verbatim (and only forces the vanilla
                    // defaults when the A/B switch is on); the no-snapshot fallback cannot know the
                    // entry state, so it forces nothing either unless that same switch is on.
                    RenderStateSnapshot snapshot = currentSnapshot;
                    if (snapshot != null) {
                        snapshot.restore();
                    } else {
                        restoreVanillaRenderState();
                    }
                }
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
        getRendererHandle = null;
        curioRenderHandle = null;
        getCuriosInventoryHandle = null;
        lazyOptionalOrElseHandle = null;
        curiosIsEquippedHandle = null;
        curiosFindCuriosHandle = null;
        slotResultSlotContextHandle = null;
        slotResultStackHandle = null;
        slotContextVisibleHandle = null;
        LOGGER.debug("GoetyLayerRenderer cache invalidated");
    }
}
