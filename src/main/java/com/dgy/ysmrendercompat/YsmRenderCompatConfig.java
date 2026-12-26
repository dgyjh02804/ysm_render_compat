package com.dgy.ysmrendercompat;

import com.mojang.logging.LogUtils;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side configuration for the YSM Render Compat mod.
 * <p>
 * Provides independent X/Y/Z position offsets, X/Y/Z rotation angles and a
 * render scale (size multiplier) for each halo type so users can fine-tune
 * placement, orientation and size.
 * <p>
 * Position offsets are in pixels (1 block = 16 pixels).
 * Rotation angles are in degrees.
 * Scale is a size multiplier (1.0 = original size, range 0.1 ~ 10.0).
 */
@OnlyIn(Dist.CLIENT)
public class YsmRenderCompatConfig {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Guards {@link #logNonDefaultGeneralSwitches()} so the self-check prints exactly once. */
    private static boolean generalSwitchLogDone;

    public static final ForgeConfigSpec CLIENT_SPEC;

    // ── general ────────────────────────────────────────────────────
    public static ForgeConfigSpec.BooleanValue vanillaModelSpace;
    public static ForgeConfigSpec.BooleanValue restoreShaderAndTextures;
    public static ForgeConfigSpec.BooleanValue restoreModelViewMatrix;
    public static ForgeConfigSpec.BooleanValue exactGlStateRestore;
    public static ForgeConfigSpec.BooleanValue forceRawGlStateRestore;
    public static ForgeConfigSpec.BooleanValue hideDomainGeometry;
    public static ForgeConfigSpec.BooleanValue logRenderState;
    // 1.0.12 — the two gates around the pre-flush that runs before the halo replay.
    public static ForgeConfigSpec.BooleanValue preFlushBeforeReplay;
    public static ForgeConfigSpec.BooleanValue flushWithDepthTest;
    // 1.0.13 — repair the PoseStack when a third-party renderer leaves the top matrix changed.
    public static ForgeConfigSpec.BooleanValue restorePoseStackAfterReplay;

    // ── ascension_halo ─────────────────────────────────────────────
    public static ForgeConfigSpec.BooleanValue ascensionHaloEnabled;
    public static ForgeConfigSpec.DoubleValue ascensionHaloScale;
    public static ForgeConfigSpec.DoubleValue ascensionHaloXOffset;
    public static ForgeConfigSpec.DoubleValue ascensionHaloYOffset;
    public static ForgeConfigSpec.DoubleValue ascensionHaloZOffset;
    public static ForgeConfigSpec.DoubleValue ascensionHaloXRot;
    public static ForgeConfigSpec.DoubleValue ascensionHaloYRot;
    public static ForgeConfigSpec.DoubleValue ascensionHaloZRot;

    // ── broken_halo ────────────────────────────────────────────────
    public static ForgeConfigSpec.BooleanValue brokenHaloEnabled;
    public static ForgeConfigSpec.DoubleValue brokenHaloScale;
    public static ForgeConfigSpec.DoubleValue brokenHaloXOffset;
    public static ForgeConfigSpec.DoubleValue brokenHaloYOffset;
    public static ForgeConfigSpec.DoubleValue brokenHaloZOffset;
    public static ForgeConfigSpec.DoubleValue brokenHaloXRot;
    public static ForgeConfigSpec.DoubleValue brokenHaloYRot;
    public static ForgeConfigSpec.DoubleValue brokenHaloZRot;

    // ── halo_of_the_end ────────────────────────────────────────────
    public static ForgeConfigSpec.BooleanValue haloOfTheEndEnabled;
    public static ForgeConfigSpec.DoubleValue haloOfTheEndScale;
    public static ForgeConfigSpec.DoubleValue haloOfTheEndXOffset;
    public static ForgeConfigSpec.DoubleValue haloOfTheEndYOffset;
    public static ForgeConfigSpec.DoubleValue haloOfTheEndZOffset;
    public static ForgeConfigSpec.DoubleValue haloOfTheEndXRot;
    public static ForgeConfigSpec.DoubleValue haloOfTheEndYRot;
    public static ForgeConfigSpec.DoubleValue haloOfTheEndZRot;

    // ── unholy_hat ─────────────────────────────────────────────────
    public static ForgeConfigSpec.BooleanValue unholyHatEnabled;
    public static ForgeConfigSpec.DoubleValue unholyHatScale;
    public static ForgeConfigSpec.DoubleValue unholyHatXOffset;
    public static ForgeConfigSpec.DoubleValue unholyHatYOffset;
    public static ForgeConfigSpec.DoubleValue unholyHatZOffset;
    public static ForgeConfigSpec.DoubleValue unholyHatXRot;
    public static ForgeConfigSpec.DoubleValue unholyHatYRot;
    public static ForgeConfigSpec.DoubleValue unholyHatZRot;

    // ── unholy_hat_halo ────────────────────────────────────────────
    public static ForgeConfigSpec.BooleanValue unholyHatHaloEnabled;
    public static ForgeConfigSpec.DoubleValue unholyHatHaloScale;
    public static ForgeConfigSpec.DoubleValue unholyHatHaloXOffset;
    public static ForgeConfigSpec.DoubleValue unholyHatHaloYOffset;
    public static ForgeConfigSpec.DoubleValue unholyHatHaloZOffset;
    public static ForgeConfigSpec.DoubleValue unholyHatHaloXRot;
    public static ForgeConfigSpec.DoubleValue unholyHatHaloYRot;
    public static ForgeConfigSpec.DoubleValue unholyHatHaloZRot;

    // ── the_domain_of_fade ──────────────────────────────────────────
    public static ForgeConfigSpec.BooleanValue domainOfFadeEnabled;
    public static ForgeConfigSpec.DoubleValue domainOfFadeScale;
    public static ForgeConfigSpec.DoubleValue domainOfFadeXOffset;
    public static ForgeConfigSpec.DoubleValue domainOfFadeYOffset;
    public static ForgeConfigSpec.DoubleValue domainOfFadeZOffset;
    public static ForgeConfigSpec.DoubleValue domainOfFadeXRot;
    public static ForgeConfigSpec.DoubleValue domainOfFadeYRot;
    public static ForgeConfigSpec.DoubleValue domainOfFadeZRot;

    // ── icarus ──────────────────────────────────────────────────────
    public static ForgeConfigSpec.BooleanValue icarusEnabled;

    // ── icarus.normal (player.isFallFlying() == false; includes crouching) ──
    public static ForgeConfigSpec.DoubleValue icarusNormalScale;
    public static ForgeConfigSpec.DoubleValue icarusNormalXOffset;
    public static ForgeConfigSpec.DoubleValue icarusNormalYOffset;
    public static ForgeConfigSpec.DoubleValue icarusNormalZOffset;
    public static ForgeConfigSpec.DoubleValue icarusNormalXRot;
    public static ForgeConfigSpec.DoubleValue icarusNormalYRot;
    public static ForgeConfigSpec.DoubleValue icarusNormalZRot;

    // ── icarus.flying (player.isFallFlying() == true; elytra / wing gliding) ──
    public static ForgeConfigSpec.DoubleValue icarusFlyingScale;
    public static ForgeConfigSpec.DoubleValue icarusFlyingXOffset;
    public static ForgeConfigSpec.DoubleValue icarusFlyingYOffset;
    public static ForgeConfigSpec.DoubleValue icarusFlyingZOffset;
    public static ForgeConfigSpec.DoubleValue icarusFlyingXRot;
    public static ForgeConfigSpec.DoubleValue icarusFlyingYRot;
    public static ForgeConfigSpec.DoubleValue icarusFlyingZRot;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment("YSM Render Compat - Client Settings",
                "Adjust halo positions, rotations and sizes if effects appear at the wrong location, angle or scale.",
                "Position offsets are in pixels (1 block = 16 pixels).",
                "Rotation angles are in degrees.",
                "Scale is a size multiplier: 1.0 = original size, 2.0 = twice as large, 0.5 = half size.",
                "",
                "Coordinate system (Minecraft world space):",
                "  X = left(-) / right(+)",
                "  Y = up(+) / down(-)",
                "  Z = forward(+) / back(-)",
                "  X-rotation = pitch (positive = look down, negative = look up)",
                "  Y-rotation = yaw (positive = turn right, negative = turn left)",
                "  Z-rotation = roll (positive = tilt right, negative = tilt left)");

        buildGeneralSection(builder);
        buildAscensionHaloSection(builder);
        buildBrokenHaloSection(builder);
        buildHaloOfTheEndSection(builder);
        buildUnholyHatSection(builder);
        buildUnholyHatHaloSection(builder);
        buildDomainOfFadeSection(builder);
        buildIcarusSection(builder);

        CLIENT_SPEC = builder.build();
    }

    private static void buildGeneralSection(ForgeConfigSpec.Builder builder) {
        builder.push("general");
        builder.comment("General rendering options.");

        vanillaModelSpace = builder.comment(
                "EXPERIMENTAL: replay halos in the vanilla model-space coordinate system (mirror + 1.501 block lift).",
                "Vanilla flips and shifts the pose stack before drawing its layers: scale(-1, -1, 1) followed by",
                "translate(0, -1.501, 0). RenderLivingEvent.Post fires after that pose block has been popped again,",
                "so the compat layer has to re-apply it itself.",
                "When enabled, all per-halo position/rotation offsets should be set to 0 (0 = exactly vanilla).",
                "Default false = legacy behaviour, the existing offset values keep their current meaning.")
                .define("useVanillaModelSpace", false);

        restoreShaderAndTextures = builder.comment(
                "Restore the shader, sampler textures, texture matrix, shader colour, fog and glint alpha",
                "that were bound before the halo replay.",
                "Third-party halo renderers flush their geometry into the global buffer source and rebind the",
                "shader plus its sampler textures while doing so. YSM draws its models with the bindings that",
                "are already set up, so those leaked bindings pollute YSM's own draws and show up as thin",
                "dotted lines along the model's parts.",
                "Default true. Turn off only for A/B testing.")
                .define("restoreShaderAndTextures", true);

        restoreModelViewMatrix = builder.comment(
                "Restore the model-view matrix that was current before the halo replay.",
                "Some renderers call RenderSystem.applyModelViewMatrix(), which overwrites the model-view",
                "matrix with the PoseStack that happens to be current at that moment. YSM's own draw path",
                "depends on the matrix it set up earlier, so the overwrite pollutes its subsequent draws.",
                "Default true. Turn off only for A/B testing.")
                .define("restoreModelViewMatrix", true);

        exactGlStateRestore = builder.comment(
                "Restore the REAL GL state that was measured on entry, verbatim (1.0.10 fix, default true).",
                "This is the correct way round: the state that the replay found on entry is exactly the state",
                "the replay must hand back, and 1.0.7 / 1.0.8 / 1.0.9 all failed because they each forced a",
                "*guessed* state instead of the measured one.",
                "What the [state] diagnostics proved (111/111 logged replays):",
                "  in:  glDepthTest=false glBlend=false",
                "  out: glDepthTest=true  glBlend=true   <- what 1.0.7-1.0.9 wrote back",
                "so the replay handed YSM a state that differed from the one YSM had set up itself. Going the",
                "other way is just as wrong: 1.0.6 leaked DomainOfFadeRenderer's disableDepthTest()/disableBlend()",
                "into false/false. Neither direction is 'hand it back as it was'.",
                "What is captured on entry and written back on exit:",
                "  depth test enable / depth function / depth write mask / blend enable / the four blend factors",
                "  (srcRGB, dstRGB, srcAlpha, dstAlpha) / cull face enable / cull face mode.",
                "How it is written back, in this order:",
                "  1. raw LWJGL calls (org.lwjgl.opengl.GL11 / GL14) emit the GL call unconditionally;",
                "  2. the GlStateManager._* setters are called with the same values so the cache agrees with the",
                "     driver again (they apply when the cache had drifted and skip when it already matched --",
                "     either way cache == driver afterwards, because step 1 wrote that exact value).",
                "NOTE (verified with javap against the mapped 1.20.1 jar): the _-prefixed GlStateManager methods",
                "are NOT an uncached variant -- they ARE the cached ones. RenderSystem.enableDepthTest() simply",
                "forwards to GlStateManager._enableDepthTest(), and the non-underscore GlStateManager setters no",
                "longer exist in 1.20.1. GlStateManager._depthFunc / _depthMask / _blendFuncSeparate skip their",
                "GL call whenever the cached value already matches, and BooleanState.setEnabled only emits",
                "GL11.glEnable/glDisable when its cached flag differs.",
                "NOTE: there is no cached setter for the cull FACE (GL_CULL_FACE_MODE) in 1.20.1 -- javap lists",
                "_enableCull / _disableCull but no _cullFace, and GlStateManager$CullState holds only the",
                "BooleanState -- so the raw GL11.glCullFace call is the complete fix for it.",
                "Default true.")
                .define("exactGlStateRestore", true);

        forceRawGlStateRestore = builder.comment(
                "A/B switch, default false (was true in 1.0.9).",
                "When on, it FORCES a fresh set of *vanilla defaults* on top of the exact restore:",
                "depth test on / depthFunc 515 / depthMask true / blend on / blendFuncSeparate(770,771,1,771) /",
                "cull on / colour mask all true, plus the pre-1.0.10 RenderSystem.enableDepthTest() /",
                "depthMask(true) / enableBlend() / defaultBlendFunc() / enableCull() block.",
                "The [state] logs show that these defaults are the WRONG direction here -- the real state on",
                "entry is depth test = false and blend = false -- which is exactly why 1.0.7, 1.0.8 and 1.0.9",
                "never fixed the white lines even though each of them ran this block unconditionally. It is kept",
                "only so the two behaviours can still be compared A/B. Leave it off unless you are testing.")
                .define("forceRawGlStateRestore", false);

        hideDomainGeometry = builder.comment(
                "Diagnostic switch, default false.",
                "Before the FantasyEnding the_domain_of_fade renderer is invoked, the pose stack is translated",
                "by (0, 4096, 0) so its geometry lands completely outside the camera frustum. Every state change",
                "and every buffer flush it performs still happens exactly as before -- only the visible geometry",
                "moves away. Use it to separate the two possible causes of the thin white dotted lines:",
                "  white lines still present -> the cause is a side effect of calling the renderer;",
                "  white lines disappear     -> the cause is the geometry the renderer draws.",
                "Other halo branches are not affected. Default false = the geometry is drawn where it belongs.")
                .define("hideDomainGeometry", false);

        logRenderState = builder.comment(
                "Diagnostic switch, default false.",
                "When enabled, prints one [state] line per second through the normal mod logger:",
                "how many replay calls and how many frames happened in that second plus the derived",
                "calls/frame ratio, then the render state seen when entering the replay and the state seen",
                "TWICE on the way out. Each sample reports the shader name and the sampler0 / sampler1 texture",
                "ids AND the real GL readings (glDepthFunc / glDepthMask / glDepthTest / glBlend / blendSrc /",
                "blendDst / glCull), taken with raw org.lwjgl.opengl.GL11.glGetInteger / glGetBoolean so they",
                "show what the driver actually holds rather than what GlStateManager believes.",
                "The two exit samples are:",
                "  out1 = the replay just finished, BEFORE the restore runs (what the halo renderers handed back);",
                "  out2 = AFTER the restore runs (what YSM is handed back).",
                "Acceptance criterion for 1.0.10: out2 must be identical to in. If it is not, the exact restore",
                "did not put the entry state back and the fix did not work.",
                "Field order per sample: shader= tex0= tex1= glDepthFunc= glDepthMask= glDepthTest= glBlend=",
                "blendSrc= blendDst= glCull= (blendSrc / blendDst are the srcRGB / dstRGB blend factors).",
                "Default false = no log output at all.")
                .define("logRenderState", false);

        preFlushBeforeReplay = builder.comment(
                "Whether the halo replay first flushes the global buffer source (1.0.12, default true).",
                "The replay runs from RenderLivingEvent.Post, i.e. after YSM's custom player renderer has handed",
                "its geometry to the shared buffer source but before anything has submitted it. Flushing there",
                "commits whatever is still pending -- the player model included.",
                "WHY it exists: the pre-flush used to be unconditional, and it happens in whatever GL state the",
                "YSM renderer left behind (the [state] log measured depth test = false / blend = false on entry,",
                "27/27 lines). Geometry submitted without depth testing is rasterised in submission order, so the",
                "model's parts overwrite each other along their boundaries -- the dotted / dashed artefacts the",
                "player sees. Turning this OFF skips the pre-flush completely and lets the third-party renderer's",
                "own trailing flush submit the geometry instead (diagnostic A/B; the buffer is still flushed by",
                "the trailing endBatch() after the replay).",
                "Default true = keep the pre-flush. Takes effect immediately, no restart needed.")
                .define("preFlushBeforeReplay", true);

        flushWithDepthTest = builder.comment(
                "Whether the pre-flush is preceded by forcing depth testing back on (1.0.12, default true).",
                "Only applies while preFlushBeforeReplay is on; when the pre-flush is skipped this option does",
                "nothing at all.",
                "The entry state measured by the [state] log is depth test = false (27/27 lines, and out2 = in",
                "since 1.0.12 really restores it), while the player model is still sitting in the global buffer",
                "at this point. Flushing in that state rasterises the model without depth testing, which is",
                "exactly the dotted / dashed artefact along the model's parts.",
                "Order used here is raw GL first, then the GlStateManager cache: the raw call always reaches the",
                "driver, and the _-prefixed setter then only re-syncs the cache (it skips its own GL call when",
                "the cached value already matches, which is fine because the raw write has already landed).",
                "Only depth test + depth write mask are touched -- blend and cull are deliberately left alone.",
                "The entry state is written back afterwards by the exact restore as usual.",
                "Default true. Takes effect immediately, no restart needed.")
                .define("flushWithDepthTest", true);

        restorePoseStackAfterReplay = builder.comment(
                "Repair the PoseStack when a third-party halo / curio renderer corrupts it (1.0.13, default true).",
                "WHY: the player reports that the thin white dotted lines on the model MOVE when the camera turns.",
                "Geometry or a texture that is baked into the model cannot do that -- two nearly coincident",
                "surfaces interpenetrating can, because where they cross depends on the viewing direction. The",
                "classic cause is the model being drawn a second time with a slightly different transform.",
                "The only mechanism on this side that can produce a 'second pass with a different transform' is",
                "the replay leaving the PoseStack damaged: a third-party renderer pushes without popping (or pops",
                "too often), or writes straight into the top matrix and never puts it back. Every YSM draw that",
                "runs after that then uses the polluted matrix.",
                "WHAT IS CHECKED: before and after every call into a third-party renderer the top pose matrix is",
                "copied and compared element by element (16 entries, maximum absolute difference). More than",
                "1.0E-4 counts as 'not the same matrix'. The same check also wraps the whole replay body, which",
                "catches an unbalanced push/pop (our own popPose would otherwise land on the wrong frame).",
                "WHEN ON: the top matrix measured before the call is written back in place.",
                "The measurement itself always runs and is reported through the poseLeak / poseLeakSrc fields at",
                "the end of the [state] line (see general/logRenderState), so this can be diagnosed without",
                "turning this repair off. Anything above 0.0 there proves a third-party renderer polluted the",
                "PoseStack. Takes effect immediately, no restart needed.")
                .define("restorePoseStackAfterReplay", true);

        builder.pop();
    }

    private static void buildAscensionHaloSection(ForgeConfigSpec.Builder builder) {
        builder.push("ascension_halo");
        builder.comment("Position & rotation for the Ascension Halo (goety_revelation:ascension_halo).",
                "The standard golden halo granted by the Ascension ability.");

        ascensionHaloEnabled = builder.comment("Whether to render this halo.").define("enabled", true);
        ascensionHaloScale = builder.comment("Render scale multiplier.", "1.0 = original size, 2.0 = twice as large, 0.5 = half size.").defineInRange("scale", 1.0D, 0.1D, 10.0D);

        builder.push("position");
        ascensionHaloXOffset = builder.comment("Horizontal offset (pixels).").defineInRange("xOffset", 0.0D, -128.0D, 128.0D);
        ascensionHaloYOffset = builder.comment("Vertical offset (pixels).").defineInRange("yOffset", 30.0D, 0.0D, 128.0D);
        ascensionHaloZOffset = builder.comment("Forward/back offset (pixels).").defineInRange("zOffset", -8.0D, -128.0D, 128.0D);
        builder.pop();

        builder.push("rotation");
        ascensionHaloXRot = builder.comment("X-axis rotation (degrees). Positive = tilt downward, negative = tilt upward.").defineInRange("xRot", -90.0D, -180.0D, 180.0D);
        ascensionHaloYRot = builder.comment("Y-axis rotation (degrees).").defineInRange("yRot", 0.0D, -180.0D, 180.0D);
        ascensionHaloZRot = builder.comment("Z-axis rotation (degrees).").defineInRange("zRot", 0.0D, -180.0D, 180.0D);
        builder.pop();

        builder.pop();
    }

    private static void buildBrokenHaloSection(ForgeConfigSpec.Builder builder) {
        builder.push("broken_halo");
        builder.comment("Position & rotation for the Broken Ascension Halo (goety_revelation:broken_halo).");

        brokenHaloEnabled = builder.comment("Whether to render this halo.").define("enabled", true);
        brokenHaloScale = builder.comment("Render scale multiplier.", "1.0 = original size, 2.0 = twice as large, 0.5 = half size.").defineInRange("scale", 1.0D, 0.1D, 10.0D);

        builder.push("position");
        brokenHaloXOffset = builder.comment("Horizontal offset (pixels).").defineInRange("xOffset", 0.0D, -128.0D, 128.0D);
        brokenHaloYOffset = builder.comment("Vertical offset (pixels).").defineInRange("yOffset", 30.0D, 0.0D, 128.0D);
        brokenHaloZOffset = builder.comment("Forward/back offset (pixels).").defineInRange("zOffset", -8.0D, -128.0D, 128.0D);
        builder.pop();

        builder.push("rotation");
        brokenHaloXRot = builder.comment("X-axis rotation (degrees).").defineInRange("xRot", -90.0D, -180.0D, 180.0D);
        brokenHaloYRot = builder.comment("Y-axis rotation (degrees).").defineInRange("yRot", 0.0D, -180.0D, 180.0D);
        brokenHaloZRot = builder.comment("Z-axis rotation (degrees).").defineInRange("zRot", 0.0D, -180.0D, 180.0D);
        builder.pop();

        builder.pop();
    }

    private static void buildHaloOfTheEndSection(ForgeConfigSpec.Builder builder) {
        builder.push("halo_of_the_end");
        builder.comment("Position & rotation for the Halo of the End (goety_revelation:halo_of_the_end).");

        haloOfTheEndEnabled = builder.comment("Whether to render this halo.").define("enabled", true);
        haloOfTheEndScale = builder.comment("Render scale multiplier.", "1.0 = original size, 2.0 = twice as large, 0.5 = half size.").defineInRange("scale", 1.0D, 0.1D, 10.0D);

        builder.push("position");
        haloOfTheEndXOffset = builder.comment("Horizontal offset (pixels).").defineInRange("xOffset", 0.0D, -128.0D, 128.0D);
        haloOfTheEndYOffset = builder.comment("Vertical offset (pixels).").defineInRange("yOffset", 20.0D, 0.0D, 128.0D);
        haloOfTheEndZOffset = builder.comment("Forward/back offset (pixels).").defineInRange("zOffset", -5.0D, -128.0D, 128.0D);
        builder.pop();

        builder.push("rotation");
        haloOfTheEndXRot = builder.comment("X-axis rotation (degrees).").defineInRange("xRot", 0.0D, -180.0D, 180.0D);
        haloOfTheEndYRot = builder.comment("Y-axis rotation (degrees).").defineInRange("yRot", 0.0D, -180.0D, 180.0D);
        haloOfTheEndZRot = builder.comment("Z-axis rotation (degrees).").defineInRange("zRot", 180.0D, -180.0D, 180.0D);
        builder.pop();

        builder.pop();
    }

    private static void buildUnholyHatSection(ForgeConfigSpec.Builder builder) {
        builder.push("unholy_hat");
        builder.comment("Position & rotation for the Unholy Hat halo (goety:unholy_hat).",
                "The cursed halo from the base Goety mod.");

        unholyHatEnabled = builder.comment("Whether to render this halo.").define("enabled", true);
        unholyHatScale = builder.comment("Render scale multiplier.", "1.0 = original size, 2.0 = twice as large, 0.5 = half size.").defineInRange("scale", 1.0D, 0.1D, 10.0D);

        builder.push("position");
        unholyHatXOffset = builder.comment("Horizontal offset (pixels).").defineInRange("xOffset", 0.0D, -128.0D, 128.0D);
        unholyHatYOffset = builder.comment("Vertical offset (pixels).").defineInRange("yOffset", 22.0D, 0.0D, 128.0D);
        unholyHatZOffset = builder.comment("Forward/back offset (pixels).").defineInRange("zOffset", 0.0D, -128.0D, 128.0D);
        builder.pop();

        builder.push("rotation");
        unholyHatXRot = builder.comment("X-axis rotation (degrees).").defineInRange("xRot", 0.0D, -180.0D, 180.0D);
        unholyHatYRot = builder.comment("Y-axis rotation (degrees).").defineInRange("yRot", 0.0D, -180.0D, 180.0D);
        unholyHatZRot = builder.comment("Z-axis rotation (degrees).").defineInRange("zRot", 180.0D, -180.0D, 180.0D);
        builder.pop();

        builder.pop();
    }

    private static void buildUnholyHatHaloSection(ForgeConfigSpec.Builder builder) {
        builder.push("unholy_hat_halo");
        builder.comment("Position & rotation for the Unholy Hat Halo (goety:unholy_hat_halo).",
                "The halo-only variant from the base Goety mod.");

        unholyHatHaloEnabled = builder.comment("Whether to render this halo.").define("enabled", true);
        unholyHatHaloScale = builder.comment("Render scale multiplier.", "1.0 = original size, 2.0 = twice as large, 0.5 = half size.").defineInRange("scale", 1.0D, 0.1D, 10.0D);

        builder.push("position");
        unholyHatHaloXOffset = builder.comment("Horizontal offset (pixels).").defineInRange("xOffset", 0.0D, -128.0D, 128.0D);
        unholyHatHaloYOffset = builder.comment("Vertical offset (pixels).").defineInRange("yOffset", 22.0D, 0.0D, 128.0D);
        unholyHatHaloZOffset = builder.comment("Forward/back offset (pixels).").defineInRange("zOffset", 0.0D, -128.0D, 128.0D);
        builder.pop();

        builder.push("rotation");
        unholyHatHaloXRot = builder.comment("X-axis rotation (degrees).").defineInRange("xRot", 0.0D, -180.0D, 180.0D);
        unholyHatHaloYRot = builder.comment("Y-axis rotation (degrees).").defineInRange("yRot", 0.0D, -180.0D, 180.0D);
        unholyHatHaloZRot = builder.comment("Z-axis rotation (degrees).").defineInRange("zRot", 180.0D, -180.0D, 180.0D);
        builder.pop();

        builder.pop();
    }

    private static void buildDomainOfFadeSection(ForgeConfigSpec.Builder builder) {
        builder.push("the_domain_of_fade");
        builder.comment("Position & rotation for The Domain of Fade (fantasy_ending:the_domain_of_fade).",
                "A back-slot curios item from FantasyEnding that renders a cosmic halo effect.");

        domainOfFadeEnabled = builder.comment("Whether to render this effect.").define("enabled", true);
        domainOfFadeScale = builder.comment("Render scale multiplier.", "1.0 = original size, 2.0 = twice as large, 0.5 = half size.").defineInRange("scale", 1.0D, 0.1D, 10.0D);

        builder.push("position");
        domainOfFadeXOffset = builder.comment("Horizontal offset (pixels).").defineInRange("xOffset", 0.0D, -128.0D, 128.0D);
        domainOfFadeYOffset = builder.comment("Vertical offset (pixels).").defineInRange("yOffset", 20.0D, 0.0D, 128.0D);
        domainOfFadeZOffset = builder.comment("Forward/back offset (pixels).").defineInRange("zOffset", 2.0D, -128.0D, 128.0D);
        builder.pop();

        builder.push("rotation");
        domainOfFadeXRot = builder.comment("X-axis rotation (degrees). Positive = tilt downward, negative = tilt upward.").defineInRange("xRot", 0.0D, -180.0D, 180.0D);
        domainOfFadeYRot = builder.comment("Y-axis rotation (degrees).").defineInRange("yRot", 0.0D, -180.0D, 180.0D);
        domainOfFadeZRot = builder.comment("Z-axis rotation (degrees).").defineInRange("zRot", 180.0D, -180.0D, 180.0D);
        builder.pop();

        builder.pop();
    }

    private static void buildIcarusSection(ForgeConfigSpec.Builder builder) {
        builder.push("icarus");
        builder.comment("Position, rotation & scale for Icarus wings (dev.cammiescorner.icarus.client.renderers.WingsLayer).",
                "Optional: only takes effect when Icarus is installed and the player wears wings.",
                "YSM player models differ from the vanilla model, so the wings may need manual alignment here.",
                "Two independent states, chosen per frame from player.isFallFlying():",
                "  normal = fall-flying is false -- includes crouching;",
                "  flying = fall-flying is true  -- elytra / wing gliding (WingEntityModel State.FLYING).",
                "Each state has its own scale, position and rotation settings below.");

        icarusEnabled = builder.comment("Whether to replay the Icarus wings layer.").define("enabled", true);

        builder.push("normal");
        builder.comment("Normal state: player.isFallFlying() is false. This INCLUDES crouching",
                "(Icarus's WingEntityModel uses IDLE/CROUCHING/FLYING for animation, but placement",
                "configuration deliberately has only the two states normal and flying).");
        icarusNormalScale = builder.comment("Render scale multiplier.", "1.0 = original size, 2.0 = twice as large, 0.5 = half size.").defineInRange("scale", 1.0D, 0.1D, 10.0D);
        builder.push("position");
        icarusNormalXOffset = builder.comment("Horizontal offset (pixels).").defineInRange("xOffset", 0.0D, -128.0D, 128.0D);
        icarusNormalYOffset = builder.comment("Vertical offset (pixels).").defineInRange("yOffset", -7.0D, -128.0D, 128.0D);
        icarusNormalZOffset = builder.comment("Forward/back offset (pixels).").defineInRange("zOffset", 0.0D, -128.0D, 128.0D);
        builder.pop();
        builder.push("rotation");
        icarusNormalXRot = builder.comment("X-axis rotation (degrees). Positive = tilt downward, negative = tilt upward.").defineInRange("xRot", 0.0D, -180.0D, 180.0D);
        icarusNormalYRot = builder.comment("Y-axis rotation (degrees).").defineInRange("yRot", 0.0D, -180.0D, 180.0D);
        icarusNormalZRot = builder.comment("Z-axis rotation (degrees).").defineInRange("zRot", 0.0D, -180.0D, 180.0D);
        builder.pop();
        builder.pop();

        builder.push("flying");
        builder.comment("Flying state: player.isFallFlying() is true (elytra / wing gliding).",
                "Icarus's WingEntityModel.setupAnim selects State.FLYING on this same isFallFlying() check.");
        icarusFlyingScale = builder.comment("Render scale multiplier.", "1.0 = original size, 2.0 = twice as large, 0.5 = half size.").defineInRange("scale", 1.0D, 0.1D, 10.0D);
        builder.push("position");
        icarusFlyingXOffset = builder.comment("Horizontal offset (pixels).").defineInRange("xOffset", 0.0D, -128.0D, 128.0D);
        icarusFlyingYOffset = builder.comment("Vertical offset (pixels).").defineInRange("yOffset", 2.0D, -128.0D, 128.0D);
        icarusFlyingZOffset = builder.comment("Forward/back offset (pixels).").defineInRange("zOffset", 0.0D, -128.0D, 128.0D);
        builder.pop();
        builder.push("rotation");
        icarusFlyingXRot = builder.comment("X-axis rotation (degrees). Positive = tilt downward, negative = tilt upward.").defineInRange("xRot", 0.0D, -180.0D, 180.0D);
        icarusFlyingYRot = builder.comment("Y-axis rotation (degrees).").defineInRange("yRot", 0.0D, -180.0D, 180.0D);
        icarusFlyingZRot = builder.comment("Z-axis rotation (degrees).").defineInRange("zRot", 0.0D, -180.0D, 180.0D);
        builder.pop();
        builder.pop();

        builder.pop();
    }

    public static void register() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, CLIENT_SPEC);
    }

    // ── 1.0.13: startup self-check for the general-section boolean switches ──
    /**
     * Prints, exactly once per game start, every {@code general}-section boolean switch whose value
     * differs from its default: {@code [config] non-default: key=value, key=value} — or
     * {@code [config] all defaults} when none of them was changed.
     * <p>
     * WHY this exists: twice now a fix of ours was silently switched off by a leftover A/B switch that
     * the player had turned on in an earlier test round and never turned back:
     * <ul>
     *   <li>1.0.12 — {@code forceRawGlStateRestore=true} (left over from the 1.0.9 A/B run) ran the
     *       forced-defaults block AFTER the exact restore and overwrote the measured entry state, so
     *       the exact restore could never take effect: {@code out2} read true/true while {@code in}
     *       read false/false on all 27 logged lines.</li>
     *   <li>1.0.13 — {@code restoreModelViewMatrix=false} (left over from the 1.0.8 A/B run) turns the
     *       model-view restore off entirely, which is one of the candidate causes of the "model drawn
     *       a second time, slightly offset" artefact this round is about.</li>
     * </ul>
     * In both cases the log said nothing and the code looked correct, so a whole round could be spent
     * on a fix that was never running. One line at startup removes that failure mode.
     * <p>
     * Safe to call more than once and from anywhere: while the config is not loaded yet,
     * {@code ForgeConfigSpec$ConfigValue.get()} throws (verified: Forge checks
     * {@code spec.isLoaded()} first), so this method logs nothing, leaves the guard unset and is
     * simply retried by the next caller.
     */
    public static void logNonDefaultGeneralSwitches() {
        if (generalSwitchLogDone) return;

        List<String> nonDefault = new ArrayList<>();
        try {
            collectIfNonDefault(nonDefault, "useVanillaModelSpace", vanillaModelSpace, false);
            collectIfNonDefault(nonDefault, "restoreShaderAndTextures", restoreShaderAndTextures, true);
            collectIfNonDefault(nonDefault, "restoreModelViewMatrix", restoreModelViewMatrix, true);
            collectIfNonDefault(nonDefault, "exactGlStateRestore", exactGlStateRestore, true);
            collectIfNonDefault(nonDefault, "forceRawGlStateRestore", forceRawGlStateRestore, false);
            collectIfNonDefault(nonDefault, "hideDomainGeometry", hideDomainGeometry, false);
            collectIfNonDefault(nonDefault, "logRenderState", logRenderState, false);
            collectIfNonDefault(nonDefault, "preFlushBeforeReplay", preFlushBeforeReplay, true);
            collectIfNonDefault(nonDefault, "flushWithDepthTest", flushWithDepthTest, true);
            collectIfNonDefault(nonDefault, "restorePoseStackAfterReplay", restorePoseStackAfterReplay, true);
        } catch (Throwable t) {
            // Config not loaded yet -- report nothing, stay unset, and let the next call try again.
            return;
        }

        generalSwitchLogDone = true;
        if (nonDefault.isEmpty()) {
            LOGGER.info("[config] all defaults");
        } else {
            LOGGER.info("[config] non-default: {}", String.join(", ", nonDefault));
        }
    }

    /** Appends {@code key=value} when the switch was set to something other than its default. */
    private static void collectIfNonDefault(List<String> out, String key,
                                            ForgeConfigSpec.BooleanValue value, boolean defaultValue) {
        boolean actual = value.get();
        if (actual != defaultValue) {
            out.add(key + "=" + actual);
        }
    }
}
