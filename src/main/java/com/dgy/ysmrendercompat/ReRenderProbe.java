package com.dgy.ysmrendercompat;

import com.mojang.logging.LogUtils;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;

/**
 * 1.0.14 "is somebody drawing the local player a second time?" probe.
 * <p>
 * The white dotted lines the user sees on the model move with the camera. Geometry or a texture baked
 * into the model cannot do that; two nearly coincident surfaces crossing each other can, because the
 * crossing line depends on the viewing direction. The standard cause is the model being submitted a
 * second time with a slightly different transform. 1.0.13 ruled our own side out (poseLeak / mvLeak
 * stayed 0.0 for the whole session), so the second pass has to come from FantasyEnding.
 * <p>
 * This class only holds counters. Three channels increment them, one per render path that could be
 * responsible for a second pass:
 * <ul>
 *   <li><b>fer</b> - FantasyEnding's own whole-entity re-render tools,
 *       {@code com.mega.uom.client.render.RendererUtils.render} / {@code renderEntity}
 *       (see {@code RendererUtilsProbeMixin});</li>
 *   <li><b>hook</b> - FantasyEnding's client render hook
 *       {@code com.mega.uom.event.eventhandler.client.ClientHooks.afterLevelBeforeRenderStackModify}
 *       (see {@code ClientHooksProbeMixin});</li>
 *   <li><b>ler</b> - <em>any</em> call to {@code LivingEntityRenderer.render}, whoever makes it
 *       (see {@code LivingEntityRendererProbeMixin}).</li>
 * </ul>
 * Each channel counts every call and, separately, the calls whose entity is the local player:
 * {@code ferPlayer} / {@code hookPlayer} / {@code lerPlayer} {@code > 0} means somebody is drawing the
 * local player through that path every frame. The three channels exist because "which component does
 * it" is exactly what a single counter cannot tell apart.
 * <p>
 * While {@code general/logRenderState} is on, one line is printed per second:
 * <pre>[fe] reRender/s={} living={} entity={} fePlayer={} hook/s={} hookPlayer={} ler/s={} lerPlayer={} lastRenderer={} lastEntity={} evtEntity={} evtRenderer={} evtIsPlayer={} replayPlayer/s={} replayOther/s={}</pre>
 * Every number is a per-second delta (same shape as {@code calls/s} on the {@code [state]} line), and
 * {@code lastRenderer} / {@code lastEntity} describe the last local-player call in that second, tagged
 * with the channel that saw it ({@code rer:} / {@code hook:} / {@code ler:}); a {@code -} in both means
 * not one of the three paths was called in that second.
 * <p>
 * 1.0.15 appended five fields that describe <em>the event that ran our replay</em> (see
 * {@link #evtEntity}): {@code evtEntity} / {@code evtRenderer} / {@code evtIsPlayer} hold the last
 * replay of that second, {@code replayPlayer/s} / {@code replayOther/s} count them. All five read
 * {@code -} / {@code 0} when no replay ran, which is itself the answer to "is our replay doing
 * anything at all".
 * <p>
 * Cost while the option is off: one store per frame plus three increments on paths that are already
 * doing far more work. Nothing here allocates except the log line itself.
 */
@OnlyIn(Dist.CLIENT)
public final class ReRenderProbe {

    private static final Logger LOGGER = LogUtils.getLogger();

    // ── channel 1: FantasyEnding RendererUtils whole-entity re-render tools ──────────────────────
    /** Both RendererUtils entry points together. */
    public static int ferTotal;
    /** Calls through {@code render(LivingEntityRenderer, ...)}. */
    public static int ferLiving;
    /** Calls through {@code renderEntity(EntityRenderer, ...)}. */
    public static int ferEntity;
    /** Calls of either one whose entity was the local player. */
    public static int ferPlayer;

    // ── channel 2: FantasyEnding ClientHooks.afterLevelBeforeRenderStackModify ───────────────────
    /** Calls of the hook. */
    public static int hookTotal;
    /** Calls of the hook whose entity was the local player. */
    public static int hookPlayer;

    // ── channel 3: any LivingEntityRenderer.render, whoever calls it ─────────────────────────────
    /** Calls of {@code LivingEntityRenderer.render} (all living entities, i.e. mobs included). */
    public static int lerTotal;
    /** Calls of {@code LivingEntityRenderer.render} whose entity was the local player. */
    public static int lerPlayer;

    // ── 1.0.15: identity of the event that actually ran our replay ────────────────────────────────
    /**
     * {@code name(ClassName)} of the entity whose {@code RenderLivingEvent.Post} ran the replay;
     * {@code null} = no replay happened yet. "Which entity" is the one thing 1.0.14 could not answer:
     * its {@code lerPlayer} stayed 0 while {@code ler/s} was 12..243, i.e. no
     * {@code LivingEntityRenderer.render} call ever saw the local player, yet the halo is visible on
     * the local player. So the replay must be being triggered by <em>something</em> - this field names it.
     */
    public static String evtEntity;

    /**
     * Fully qualified class name of the renderer carried by that event. Fully qualified on purpose:
     * the question is whether it is the vanilla {@code PlayerRenderer} or a class belonging to YSM.
     */
    public static String evtRenderer;

    /** Whether that event's entity was {@code Minecraft.getInstance().player}; {@code null} = none yet. */
    public static Boolean evtIsPlayer;

    /** Replays triggered by the local player (cumulative; the line prints the per-second delta). */
    public static int replayPlayer;
    /** Replays triggered by any other entity (cumulative; the line prints the per-second delta). */
    public static int replayOther;

    /**
     * Channel-1 calls seen so far in the <em>current</em> frame; cleared by {@link #onFrameTick()}.
     * Kept because "how many times per frame" is the shape of a double render, but the {@code [fe]}
     * line has no field for it - print it there and the line stops matching its own contract.
     */
    public static int ferThisFrame;

    /** Renderer class of the last local-player call seen on any channel, tagged with that channel. */
    public static String lastRendererClass = "-";

    /** Entity name of the last local-player call seen on any channel. */
    public static String lastEntity = "-";

    // Slots of the per-second deltas, in the order the [fe] line prints them.
    private static final int C_FER = 0;
    private static final int C_LIVING = 1;
    private static final int C_ENTITY = 2;
    private static final int C_FE_PLAYER = 3;
    private static final int C_HOOK = 4;
    private static final int C_HOOK_PLAYER = 5;
    private static final int C_LER = 6;
    private static final int C_LER_PLAYER = 7;
    private static final int C_REPLAY_PLAYER = 8;
    private static final int C_REPLAY_OTHER = 9;
    private static final int[] PRINTED = new int[10];

    /** Second (epoch) the previous {@code [fe]} line was printed for; -1 = not started yet. */
    private static long lastSecond = -1L;

    private static boolean probeErrorLogged;

    private ReRenderProbe() {
    }

    /**
     * Called once per client frame from the existing render-tick hook in {@code YsmRenderCompatClient}
     * (the same hook that feeds {@code GoetyLayerRenderer.onFrameTick}). Clears the per-frame counter
     * and, while {@code general/logRenderState} is on, prints one {@code [fe]} line per second.
     * <p>
     * Never throws: this runs inside the render loop, and a probe that can kill the game is worse than
     * no probe at all.
     */
    public static void onFrameTick() {
        try {
            ferThisFrame = 0;
            if (!YsmRenderCompatConfig.logRenderState.get()) return;

            long second = System.currentTimeMillis() / 1000L;
            if (lastSecond == -1L) {
                // First frame of this second counts as the baseline; nothing to report yet.
                lastSecond = second;
                return;
            }
            if (second == lastSecond) return;

            int dFer = delta(C_FER, ferTotal);
            int dLiving = delta(C_LIVING, ferLiving);
            int dEntity = delta(C_ENTITY, ferEntity);
            int dFePlayer = delta(C_FE_PLAYER, ferPlayer);
            int dHook = delta(C_HOOK, hookTotal);
            int dHookPlayer = delta(C_HOOK_PLAYER, hookPlayer);
            int dLer = delta(C_LER, lerTotal);
            int dLerPlayer = delta(C_LER_PLAYER, lerPlayer);
            int dReplayPlayer = delta(C_REPLAY_PLAYER, replayPlayer);
            int dReplayOther = delta(C_REPLAY_OTHER, replayOther);

            // The two name fields belong to the same second as the counts: "-" means this second saw no
            // call at all, which is deliberately different from "the last call was a while ago".
            boolean sawAnyCall = dFer > 0 || dHook > 0 || dLer > 0;
            // 1.0.15: same rule for the replay-trigger fields - "-" means no replay ran in this second.
            boolean sawReplay = dReplayPlayer + dReplayOther > 0;
            String evtEntityOut = sawReplay && evtEntity != null ? evtEntity : "-";
            String evtRendererOut = sawReplay && evtRenderer != null ? evtRenderer : "-";
            String evtIsPlayerOut = sawReplay && evtIsPlayer != null ? String.valueOf(evtIsPlayer) : "-";
            LOGGER.info("[fe] reRender/s={} living={} entity={} fePlayer={} hook/s={} hookPlayer={} ler/s={} lerPlayer={} lastRenderer={} lastEntity={} evtEntity={} evtRenderer={} evtIsPlayer={} replayPlayer/s={} replayOther/s={}", dFer, dLiving, dEntity, dFePlayer, dHook, dHookPlayer, dLer, dLerPlayer, sawAnyCall ? lastRendererClass : "-", sawAnyCall ? lastEntity : "-", evtEntityOut, evtRendererOut, evtIsPlayerOut, dReplayPlayer, dReplayOther);

            // The trigger fields describe "the last replay of that second", so they start fresh next second.
            evtEntity = null;
            evtRenderer = null;
            evtIsPlayer = null;

            lastSecond = second;
        } catch (Throwable t) {
            probeError(t);
        }
    }

    /**
     * Delta since the previous {@code [fe]} line for one slot. Clamped at zero so a counter that ever
     * went backwards (it should not) can never print a negative call count.
     */
    private static int delta(int slot, int now) {
        int d = now - PRINTED[slot];
        if (d < 0) d = 0;
        PRINTED[slot] = now;
        return d;
    }

    /**
     * Simple class name of a renderer instance, for the {@code lastRenderer} field - this is the field
     * that says <em>who</em> drew the player ({@code PlayerRenderer}, or whatever renderer YSM installs
     * in its place). Falls back to the qualified name for anonymous / synthetic classes, whose simple
     * name is empty.
     */
    public static String className(Object renderer) {
        try {
            if (renderer == null) return "null";
            String simple = renderer.getClass().getSimpleName();
            return simple == null || simple.isEmpty() ? renderer.getClass().getName() : simple;
        } catch (Throwable t) {
            return "?";
        }
    }

    /**
     * Display name of the entity, for the {@code lastEntity} field. Falls back to the class name when
     * the display name is missing, so the field is never empty.
     */
    public static String entityName(Entity entity) {
        try {
            if (entity == null) return "null";
            String name = entity.getName().getString();
            return name == null || name.isEmpty() ? className(entity) : name;
        } catch (Throwable t) {
            return "?";
        }
    }

    /**
     * 1.0.15 - value for the {@code evtEntity} field: {@code displayName(ClassName)}, so the line says
     * both who the entity was called and what it actually is. Never returns null.
     */
    public static String triggerLabel(Entity entity) {
        try {
            if (entity == null) return "null";
            String name = entity.getName().getString();
            if (name == null || name.isEmpty()) name = "?";
            return name + "(" + entity.getClass().getSimpleName() + ")";
        } catch (Throwable t) {
            probeError(t);
            return "?";
        }
    }

    /**
     * 1.0.15 - value for the {@code evtRenderer} field: the <em>fully qualified</em> class name of the
     * renderer that carried the event. Unlike {@link #className(Object)} this deliberately does not
     * shorten anything: the whole point is to tell a vanilla {@code PlayerRenderer} apart from a
     * renderer class shipped by YSM.
     */
    public static String rendererFullName(Object renderer) {
        try {
            return renderer == null ? "null" : renderer.getClass().getName();
        } catch (Throwable t) {
            probeError(t);
            return "?";
        }
    }

    /**
     * 1.0.15 - counts one replay that is about to run, split by whether the event's entity was the
     * local player. Called from the {@code RenderLivingEvent.Post} handler in {@code YsmRenderCompatClient}
     * immediately before the replay itself.
     */
    public static void countReplay(boolean isLocalPlayer) {
        try {
            if (isLocalPlayer) {
                replayPlayer++;
            } else {
                replayOther++;
            }
        } catch (Throwable t) {
            probeError(t);
        }
    }

    /**
     * Records the first failure of any probe call (once, then silent). The probe bodies themselves
     * swallow everything - this is the only trace a broken probe leaves, and it is deliberately a
     * warning rather than a crash: it must never be possible for the diagnostic to break rendering.
     */
    public static void probeError(Throwable t) {
        if (probeErrorLogged) return;
        probeErrorLogged = true;
        try {
            LOGGER.warn("[fe] probe call failed (further warnings suppressed): {}", t.toString());
        } catch (Throwable ignored) {
            // Nothing left to do - logging must not be able to throw into the render loop either.
        }
    }
}
