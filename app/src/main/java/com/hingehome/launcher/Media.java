package com.hingehome.launcher;

import android.content.ComponentName;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.provider.Settings;
import android.view.KeyEvent;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.List;

/** What is playing, for the record player. Runs only while there is one on the menu. */
final class Media {
    private static boolean on, watching;
    private static MediaController now;
    static byte[] art;
    private static int artN;
    private static String artOf = "";

    private static ComponentName me() {
        return new ComponentName(Hub.app, MediaAccess.class);
    }

    static boolean allowed() {
        String l = Settings.Secure.getString(Hub.app.getContentResolver(), "enabled_notification_listeners");
        return l != null && l.contains(Hub.app.getPackageName() + "/");
    }

    static void listen(boolean b) {
        AudioManager a = Hub.app.getSystemService(AudioManager.class);
        if (b && !on) a.registerAudioPlaybackCallback(sound, Hub.ui);
        if (!b && on) { a.unregisterAudioPlaybackCallback(sound); stop(); }
        on = b;
        if (b) check();
    }

    private static final AudioManager.AudioPlaybackCallback sound = new AudioManager.AudioPlaybackCallback() {
        @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> c) { if (!watching) send(); }
    };

    private static void stop() {
        if (watching) try { Hub.app.getSystemService(MediaSessionManager.class).removeOnActiveSessionsChangedListener(sessions); } catch (Exception ignored) { }
        watching = false;
        take(null);
    }

    /** Called again when you come back from Android's settings. */
    static void check() {
        if (!on) return;
        MediaSessionManager m = Hub.app.getSystemService(MediaSessionManager.class);
        if (!allowed()) { stop(); send(); return; }
        try {
            if (!watching) { m.addOnActiveSessionsChangedListener(sessions, me(), Hub.ui); watching = true; }
            choose(m.getActiveSessions(me()));
        } catch (SecurityException e) {
            watching = false;
            Hub.log("media", String.valueOf(e));
        }
        send();
    }

    private static final MediaSessionManager.OnActiveSessionsChangedListener sessions = l -> { choose(l); send(); };

    private static void choose(List<MediaController> l) {
        MediaController best = null;
        if (l != null) for (MediaController c : l) {
            if (best == null) best = c;
            if (playing(c)) { best = c; break; }
        }
        take(best);
    }

    private static void take(MediaController c) {
        if (now != null) now.unregisterCallback(changes);
        now = c;
        if (c != null) c.registerCallback(changes, Hub.ui);
    }

    private static final MediaController.Callback changes = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState s) { soon(); }
        @Override public void onMetadataChanged(MediaMetadata m) { soon(); }
        @Override public void onSessionDestroyed() { take(null); check(); }
    };

    private static final Runnable later = Media::send;

    private static void soon() {
        Hub.ui.removeCallbacks(later);
        Hub.ui.postDelayed(later, 120);
    }

    /** What is playing or was playing last, if this app may know. */
    static MediaController now() { return now; }

    private static boolean playing(MediaController c) {
        PlaybackState s = c.getPlaybackState();
        return s != null && (s.getState() == PlaybackState.STATE_PLAYING || s.getState() == PlaybackState.STATE_BUFFERING);
    }

    static void send() {
        JSONObject o = Hub.msg("media", null);
        try {
            o.put("ok", allowed());
            MediaController c = now;
            o.put("play", c != null ? playing(c) : Hub.app.getSystemService(AudioManager.class).isMusicActive());
            MediaMetadata m = c == null ? null : c.getMetadata();
            if (m != null) {
                String t = m.getString(MediaMetadata.METADATA_KEY_TITLE), a = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
                if (t == null) t = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
                if (a == null) a = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
                o.put("t", t == null ? "" : t).put("a", a == null ? "" : a);
                Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                String k = t + "|" + a + "|" + (b == null ? 0 : b.getWidth());
                if (!k.equals(artOf)) {
                    artOf = k;
                    art = null;
                    if (b != null) {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        Bitmap z = Bitmap.createScaledBitmap(b, 300, 300, true);
                        z.compress(Bitmap.CompressFormat.JPEG, 88, out);
                        art = out.toByteArray();
                        artN++;
                    }
                }
                if (art != null) o.put("art", "art/" + artN);
                try { o.put("app", String.valueOf(Hub.app.getPackageManager().getApplicationLabel(Hub.app.getPackageManager().getApplicationInfo(c.getPackageName(), 0)))); } catch (Exception ignored) { }
            }
        } catch (Exception e) {
            Hub.log("media", String.valueOf(e));
        }
        Hub.all(o);
    }

    static void control(String k) {
        MediaController c = now;
        if (c != null) {
            MediaController.TransportControls t = c.getTransportControls();
            if ("next".equals(k)) t.skipToNext(); else if ("prev".equals(k)) t.skipToPrevious(); else if (playing(c)) t.pause(); else t.play();
            return;
        }
        int e = "next".equals(k) ? KeyEvent.KEYCODE_MEDIA_NEXT : "prev".equals(k) ? KeyEvent.KEYCODE_MEDIA_PREVIOUS : KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
        AudioManager m = Hub.app.getSystemService(AudioManager.class);
        m.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, e));
        m.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, e));
    }
}
