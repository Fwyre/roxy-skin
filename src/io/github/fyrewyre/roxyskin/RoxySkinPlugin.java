// SPDX-License-Identifier: Apache-2.0
package io.github.fyrewyre.roxyskin;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.Collections;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;
import me.jxl.kiosk.plugins.OverlaySpec;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * Roxy for Kiosk Satellite.
 *
 * Voice skin: while picked as the Voice Satellite skin it draws each turn as
 * a video clip for the state: idle, listening, thinking or speaking.
 *
 * Screensaver: "Roxy" in Screensaver mode plays her idle clips.
 *
 * Idle clips: with "Number of idle clips" at 1 it loops idle.mp4. Above 1 it
 * plays idle1.mp4, idle2.mp4 ... in random order, never the same one twice
 * running. Clips crossfade into each other.
 */
public final class RoxySkinPlugin implements KioskPlugin {
    static final String KEY = "roxy";
    static final String SCREENSAVER_KEY = "roxy";
    static final String DEFAULT_URL = "http://192.168.0.187/local/roxy/";
    static final int FADE_MS = 350;
    /** Followed only while the skin is picked. voice.skin is followed all along. */
    static final String[] EVENTS = {"voice.overlay", "voice.state", "voice.text"};

    private PluginHost host;
    private int generation;
    private boolean selected;
    private boolean skinHeard;
    private boolean following;
    private String overlay = "hidden";
    /** What is drawn: null, "full" or "docked". */
    private String drawn;

    private volatile String clipUrl = DEFAULT_URL;
    private volatile boolean captions = true;
    private volatile int idleCount = 1;
    private volatile int listeningCount = 1;
    private volatile int thinkingCount = 1;
    private volatile int speakingCount = 1;
    private volatile String state = "idle";
    private volatile String answer = "";
    /** The voice skin's view, if showing. */
    private volatile ClipView skinView;
    /** Screensaver views on screen. */
    private final Set<ClipView> screensaverViews = new CopyOnWriteArraySet<>();

    public RoxySkinPlugin() {}

    @Override public synchronized void start(PluginHost host, Map<String, Object> settings) {
        this.host = host;
        int current = ++generation;
        configure(settings);
        try {
            host.publishScreensaverView(SCREENSAVER_KEY, "Roxy", new ScreensaverFactory());
        } catch (UnsupportedOperationException | LinkageError olderHost) {
            report("This Kiosk Satellite has no plugin screensavers. The voice skin still works.", false);
        }
        try {
            host.subscribe("voice.skin");
        } catch (IllegalArgumentException | UnsupportedOperationException olderHost) {
            report("This Kiosk Satellite has no plugin voice skins. Update it.", true);
            return;
        }
        try {
            host.executeCommand("getVoiceState", Collections.<String, Object>emptyMap(), (ok, data, error) -> {
                synchronized (RoxySkinPlugin.this) {
                    if (current != generation || !ok || !(data instanceof Map)) return;
                    Map<?, ?> s = (Map<?, ?>) data;
                    if (!skinHeard) selected = Boolean.TRUE.equals(s.get("skinSelected"));
                    if ("hidden".equals(overlay) && s.get("overlay") instanceof String) overlay = (String) s.get("overlay");
                    if (s.get("state") instanceof String) setState((String) s.get("state"));
                    follow();
                    update();
                }
            });
        } catch (UnsupportedOperationException olderHost) {
            // The voice.skin event alone still brings the skin up.
        }
        report("Ready. Pick Roxy as the voice skin and in Screensaver mode.", false);
    }

    @Override public void configure(Map<String, Object> settings) {
        Object url = settings.get("clipUrl");
        String next = url instanceof String && !((String) url).trim().isEmpty() ? ((String) url).trim() : DEFAULT_URL;
        if (!next.endsWith("/")) next += "/";
        clipUrl = next;
        captions = !Boolean.FALSE.equals(settings.get("showCaptions"));
        idleCount = count(settings.get("idleCount"));
        listeningCount = count(settings.get("listeningCount"));
        thinkingCount = count(settings.get("thinkingCount"));
        speakingCount = count(settings.get("speakingCount"));
        ClipView skin = skinView;
        if (skin != null) skin.post(skin::restart);
        for (ClipView v : screensaverViews) v.post(v::restart);
    }

    private static int count(Object value) {
        return value instanceof Number ? Math.max(1, Math.min(99, ((Number) value).intValue())) : 1;
    }

    /** How many clips the group has: 1 means name.mp4, more means name1.mp4, name2.mp4... */
    private int countFor(String group) {
        if ("listening".equals(group)) return listeningCount;
        if ("thinking".equals(group)) return thinkingCount;
        if ("speaking".equals(group)) return speakingCount;
        return idleCount;
    }

    @Override public void execute(String command, Map<String, Object> arguments) {}

    @Override public synchronized void onEvent(String event, Map<String, Object> payload) {
        if (host == null) return;
        if ("ks.voice.skin".equals(event)) {
            selected = Boolean.TRUE.equals(payload.get("selected"));
            skinHeard = true;
            follow();
        } else if ("ks.voice.overlay".equals(event)) {
            overlay = String.valueOf(payload.get("overlay"));
        } else if ("ks.voice.state".equals(event)) {
            setState(String.valueOf(payload.get("state")));
            return;
        } else if ("ks.voice.text".equals(event)) {
            Object a = payload.get("answer");
            answer = a instanceof String ? (String) a : "";
            ClipView skin = skinView;
            if (skin != null) skin.post(skin::caption);
            return;
        } else {
            return;
        }
        update();
    }

    @Override public synchronized void stop() {
        if (host != null && drawn != null) host.hideOverlay(KEY);
        host = null;
        generation++;
        selected = skinHeard = following = false;
        overlay = "hidden";
        drawn = null;
        state = "idle";
        answer = "";
    }

    private void setState(String next) {
        state = next == null ? "idle" : next;
        ClipView skin = skinView;
        if (skin != null) skin.post(skin::reload);
    }

    private void follow() {
        if (host == null || selected == following) return;
        following = selected;
        for (String event : EVENTS) {
            try {
                if (following) host.subscribe(event);
                else host.unsubscribe(event);
            } catch (IllegalArgumentException olderHost) {
                // An event this Kiosk Satellite does not have.
            }
        }
    }

    private void update() {
        if (host == null) return;
        String want = selected && ("full".equals(overlay) || "docked".equals(overlay)) ? overlay : null;
        if (want == null ? drawn == null : want.equals(drawn)) return;
        drawn = want;
        if (want == null) {
            host.hideOverlay(KEY);
        } else if ("full".equals(want)) {
            OverlaySpec spec = OverlaySpec.fullScreen().onTop(true).touchable(false).closeOnBack(false)
                    .enter(OverlaySpec.FADE).exit(OverlaySpec.FADE).transitionDuration(300);
            try {
                // The backdrop is solid black from the first frame, so the dashboard can leave the frame.
                spec.opaque(true);
            } catch (LinkageError olderHost) {
                // Older releases draw the dashboard under the skin.
            }
            host.showOverlay(KEY, spec, new SkinFactory(false));
        } else {
            host.showOverlay(KEY, OverlaySpec.at(OverlaySpec.BOTTOM).inset(24).onTop(true).touchable(false).closeOnBack(false)
                    .enter(OverlaySpec.FADE).exit(OverlaySpec.FADE).transitionDuration(250), new SkinFactory(true));
        }
    }

    private void report(String message, boolean error) {
        PluginHost h = host;
        if (h == null) return;
        try {
            h.status(message, error);
        } catch (UnsupportedOperationException olderHost) {
            h.log(message);
        }
    }

    /** Which clip group plays for a voice state. */
    static String clipFor(String state) {
        if ("listening".equals(state)) return "listening";
        if ("processing".equals(state)) return "thinking";
        if ("responding".equals(state)) return "speaking";
        return "idle";
    }

    private final class SkinFactory implements OverlayFactory {
        private final boolean docked;

        SkinFactory(boolean docked) { this.docked = docked; }

        @Override public View create(Context context, KsTheme theme) {
            ClipView v = new ClipView(context, theme, true, docked);
            skinView = v;
            return v;
        }

        @Override public void onDestroy(View destroyed) {
            ((ClipView) destroyed).release();
            if (skinView == destroyed) skinView = null;
        }
    }

    private final class ScreensaverFactory implements OverlayFactory {
        @Override public View create(Context context, KsTheme theme) {
            ClipView v = new ClipView(context, theme, false, false);
            screensaverViews.add(v);
            return v;
        }

        @Override public void onDestroy(View destroyed) {
            ((ClipView) destroyed).release();
            screensaverViews.remove(destroyed);
        }
    }

    /**
     * Two stacked video layers. The next clip loads into the hidden layer and
     * fades in over the showing one once its first frame is drawn, so there is
     * no black flash between clips. Runs on the main thread.
     */
    private final class ClipView extends FrameLayout {
        private final boolean skin;
        private final Layer[] layers = new Layer[2];
        private final TextView subtitle;
        private final Random random = new Random();
        /** The layer showing. */
        private int front = 0;
        /** The clip group playing: idle, listening, thinking or speaking. Null for none. */
        private String group;
        /** The last clip number played in each group, so the same one never plays twice running. */
        private final java.util.HashMap<String, Integer> lastPick = new java.util.HashMap<>();
        private boolean visible = true;

        ClipView(Context context, KsTheme theme, boolean skin, boolean docked) {
            super(context);
            this.skin = skin;
            setBackgroundColor(Color.BLACK);
            ViewGroup holder = this;
            if (docked) {
                // A small portrait window at the bottom, leaving the dashboard usable.
                FrameLayout box = new FrameLayout(context);
                box.setBackgroundColor(Color.BLACK);
                addView(box, new FrameLayout.LayoutParams(theme.px(200), theme.px(300)));
                holder = box;
            }
            for (int i = 0; i < 2; i++) {
                layers[i] = new Layer(context);
                holder.addView(layers[i].view, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            }
            layers[1].view.setAlpha(0f);
            if (skin && !docked) {
                subtitle = new TextView(context);
                subtitle.setTextColor(Color.WHITE);
                subtitle.setTextSize(26);
                subtitle.setGravity(Gravity.CENTER);
                subtitle.setShadowLayer(8, 0, 2, Color.BLACK);
                int pad = theme.px(32);
                subtitle.setPadding(pad, pad, pad, theme.px(64));
                addView(subtitle, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
                caption();
            } else {
                subtitle = null;
            }
            post(this::reload);
        }

        void caption() {
            if (subtitle == null) return;
            String text = captions ? answer : "";
            subtitle.setText(text);
            subtitle.setVisibility(text.isEmpty() ? GONE : VISIBLE);
        }

        /** Starts again from scratch, after a settings change. */
        void restart() {
            group = null;
            reload();
        }

        /** Plays the clip group for the current state, unless it already is. */
        void reload() {
            if (!visible) return;
            String want = skin ? clipFor(state) : "idle";
            if (want.equals(group)) return;
            playGroup(want);
        }

        /** One clip loops, or several play in random order, never the same twice running. */
        private void playGroup(String name) {
            group = name;
            int count = countFor(name);
            if (count <= 1) {
                play(name, true);
                return;
            }
            Integer last = lastPick.get(name);
            int pick;
            do {
                pick = 1 + random.nextInt(count);
            } while (last != null && pick == last);
            lastPick.put(name, pick);
            play(name + pick, false);
        }

        private void play(String name, boolean loop) {
            int backIndex = 1 - front;
            Layer back = layers[backIndex];
            back.pending = null;
            if (back.surface == null) {
                // The layer has no surface yet: play once it does.
                back.pending = () -> play(name, loop);
                return;
            }
            back.releasePlayer();
            String url = clipUrl + name + ".mp4";
            MediaPlayer mp = new MediaPlayer();
            back.player = mp;
            try {
                mp.setSurface(back.surface);
                mp.setLooping(loop);
                // Clips are silent: Roxy's voice comes from the assistant.
                mp.setVolume(0f, 0f);
                mp.setOnVideoSizeChangedListener((p, w, h) -> {
                    back.videoWidth = w;
                    back.videoHeight = h;
                    back.crop();
                });
                mp.setOnPreparedListener(p -> {
                    p.start();
                    // Some devices never report the first frame: fade in anyway after a moment.
                    postDelayed(() -> {
                        if (p == back.player && front != backIndex) reveal(backIndex);
                    }, 600);
                });
                mp.setOnInfoListener((p, what, extra) -> {
                    if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && p == back.player) reveal(backIndex);
                    return false;
                });
                if (!loop) {
                    mp.setOnCompletionListener(p -> {
                        String g = group;
                        if (p == back.player && g != null && name.startsWith(g)) playGroup(g);
                    });
                }
                mp.setOnErrorListener((p, what, extra) -> {
                    report("Could not play " + url + " (error " + what + ", " + extra + ")", true);
                    return true;
                });
                mp.setDataSource(url);
                mp.prepareAsync();
            } catch (Exception e) {
                back.releasePlayer();
                report("Could not open " + url + ": " + e.getMessage(), true);
            }
        }

        /** Fades the layer in over the showing one, then stops the old clip. */
        private void reveal(int index) {
            Layer shown = layers[index];
            Layer old = layers[1 - index];
            MediaPlayer oldPlayer = old.player;
            front = index;
            shown.view.animate().cancel();
            shown.view.bringToFront();
            if (subtitle != null) subtitle.bringToFront();
            shown.view.setAlpha(0f);
            shown.view.animate().alpha(1f).setDuration(FADE_MS).withEndAction(() -> {
                // Only if no newer clip has started loading into the old layer meanwhile.
                if (old.player == oldPlayer) {
                    old.releasePlayer();
                    old.view.setAlpha(0f);
                }
            }).start();
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            boolean now = visibility == VISIBLE;
            if (now == visible) return;
            visible = now;
            if (!visible) {
                // Off screen: stop decoding video until it shows again.
                for (Layer layer : layers) {
                    layer.pending = null;
                    layer.releasePlayer();
                }
                group = null;
            } else {
                reload();
            }
        }

        void release() {
            for (Layer layer : layers) {
                layer.pending = null;
                layer.releasePlayer();
            }
            group = null;
        }

        /** One video layer: a TextureView and the player drawing into it. */
        private final class Layer implements TextureView.SurfaceTextureListener {
            final TextureView view;
            Surface surface;
            MediaPlayer player;
            Runnable pending;
            int videoWidth;
            int videoHeight;

            Layer(Context context) {
                view = new TextureView(context);
                view.setSurfaceTextureListener(this);
            }

            void releasePlayer() {
                if (player == null) return;
                MediaPlayer p = player;
                player = null;
                try {
                    p.release();
                } catch (RuntimeException ignored) {
                    // Already released.
                }
            }

            /** Scales the video to fill the layer, cropping the edges rather than letterboxing. */
            void crop() {
                int w = view.getWidth(), h = view.getHeight();
                if (w == 0 || h == 0 || videoWidth == 0 || videoHeight == 0) return;
                float scale = Math.max((float) w / videoWidth, (float) h / videoHeight);
                Matrix m = new Matrix();
                m.setScale(videoWidth * scale / w, videoHeight * scale / h, w / 2f, h / 2f);
                view.setTransform(m);
            }

            @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
                surface = new Surface(texture);
                Runnable run = pending;
                pending = null;
                if (run != null) run.run();
            }

            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) { crop(); }

            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                releasePlayer();
                if (surface != null) {
                    surface.release();
                    surface = null;
                }
                return true;
            }

            @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
        }
    }
}
