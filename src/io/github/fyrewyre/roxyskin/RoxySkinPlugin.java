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
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.Collections;
import java.util.Map;
import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;
import me.jxl.kiosk.plugins.OverlaySpec;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * Roxy voice skin, test version. While picked as the Voice Satellite skin it
 * draws the turn as a looping video clip for each state:
 * idle.mp4, listening.mp4, thinking.mp4 and speaking.mp4, streamed from the
 * Clip folder URL (by default Home Assistant's /local/roxy/ folder).
 */
public final class RoxySkinPlugin implements KioskPlugin {
    static final String KEY = "roxy";
    static final String DEFAULT_URL = "http://192.168.0.187:8123/local/roxy/";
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
    private volatile String state = "idle";
    private volatile String answer = "";
    /** The showing view. Touched on the main thread only, read anywhere. */
    private volatile RoxyView view;

    public RoxySkinPlugin() {}

    @Override public synchronized void start(PluginHost host, Map<String, Object> settings) {
        this.host = host;
        int current = ++generation;
        configure(settings);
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
        report("Ready. Pick Roxy under Voice Satellite > Appearance > Skin.", false);
    }

    @Override public void configure(Map<String, Object> settings) {
        Object url = settings.get("clipUrl");
        String next = url instanceof String && !((String) url).trim().isEmpty() ? ((String) url).trim() : DEFAULT_URL;
        if (!next.endsWith("/")) next += "/";
        clipUrl = next;
        captions = !Boolean.FALSE.equals(settings.get("showCaptions"));
        RoxyView current = view;
        if (current != null) current.post(current::reload);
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
            RoxyView current = view;
            if (current != null) current.post(current::caption);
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
        RoxyView current = view;
        if (current != null) current.post(current::reload);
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
            host.showOverlay(KEY, spec, new Skin(false));
        } else {
            host.showOverlay(KEY, OverlaySpec.at(OverlaySpec.BOTTOM).inset(24).onTop(true).touchable(false).closeOnBack(false)
                    .enter(OverlaySpec.FADE).exit(OverlaySpec.FADE).transitionDuration(250), new Skin(true));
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

    /** Which clip plays for a voice state. */
    static String clipFor(String state) {
        if ("listening".equals(state)) return "listening";
        if ("processing".equals(state)) return "thinking";
        if ("responding".equals(state)) return "speaking";
        return "idle";
    }

    private final class Skin implements OverlayFactory {
        private final boolean docked;

        Skin(boolean docked) { this.docked = docked; }

        @Override public View create(Context context, KsTheme theme) {
            RoxyView v = new RoxyView(context, theme, docked);
            view = v;
            return v;
        }

        @Override public void onDestroy(View destroyed) {
            ((RoxyView) destroyed).release();
            if (view == destroyed) view = null;
        }
    }

    /** A video of Roxy, cropped to fill, with her answer as a subtitle along the bottom. */
    private final class RoxyView extends FrameLayout implements TextureView.SurfaceTextureListener {
        private final TextureView video;
        private final TextView subtitle;
        private MediaPlayer player;
        private Surface surface;
        private String playing;
        private int videoWidth;
        private int videoHeight;

        RoxyView(Context context, KsTheme theme, boolean docked) {
            super(context);
            setBackgroundColor(Color.BLACK);
            video = new TextureView(context);
            video.setSurfaceTextureListener(this);
            if (docked) {
                // A small portrait window at the bottom, leaving the dashboard usable.
                addView(video, new FrameLayout.LayoutParams(theme.px(200), theme.px(300)));
                subtitle = null;
            } else {
                addView(video, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                subtitle = new TextView(context);
                subtitle.setTextColor(Color.WHITE);
                subtitle.setTextSize(26);
                subtitle.setGravity(Gravity.CENTER);
                subtitle.setShadowLayer(8, 0, 2, Color.BLACK);
                int pad = theme.px(32);
                subtitle.setPadding(pad, pad, pad, theme.px(64));
                addView(subtitle, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
                caption();
            }
        }

        void caption() {
            if (subtitle == null) return;
            String text = captions ? answer : "";
            subtitle.setText(text);
            subtitle.setVisibility(text.isEmpty() ? GONE : VISIBLE);
        }

        /** Plays the clip for the current state, unless it already is. */
        void reload() {
            String name = clipFor(state);
            if (surface == null || name.equals(playing)) return;
            playing = name;
            String url = clipUrl + name + ".mp4";
            MediaPlayer old = player;
            player = null;
            if (old != null) old.release();
            MediaPlayer next = new MediaPlayer();
            try {
                next.setSurface(surface);
                next.setLooping(true);
                // Clips are silent: Roxy's voice comes from the assistant.
                next.setVolume(0f, 0f);
                next.setOnVideoSizeChangedListener((mp, w, h) -> {
                    videoWidth = w;
                    videoHeight = h;
                    crop();
                });
                next.setOnPreparedListener(MediaPlayer::start);
                next.setOnErrorListener((mp, what, extra) -> {
                    report("Could not play " + url + " (error " + what + ", " + extra + ")", true);
                    return true;
                });
                next.setDataSource(url);
                next.prepareAsync();
                player = next;
            } catch (Exception e) {
                next.release();
                report("Could not open " + url + ": " + e.getMessage(), true);
            }
        }

        /** Scales the video to fill the view, cropping the edges rather than letterboxing. */
        private void crop() {
            int w = video.getWidth(), h = video.getHeight();
            if (w == 0 || h == 0 || videoWidth == 0 || videoHeight == 0) return;
            float scale = Math.max((float) w / videoWidth, (float) h / videoHeight);
            Matrix m = new Matrix();
            m.setScale(videoWidth * scale / w, videoHeight * scale / h, w / 2f, h / 2f);
            video.setTransform(m);
        }

        void release() {
            if (player != null) {
                player.release();
                player = null;
            }
            if (surface != null) {
                surface.release();
                surface = null;
            }
            playing = null;
        }

        @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
            surface = new Surface(texture);
            playing = null;
            reload();
        }

        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) { crop(); }

        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
            release();
            return true;
        }

        @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
    }
}
