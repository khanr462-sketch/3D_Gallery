package com.aetheria.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import java.util.Locale;

/**
 * Built-in video player (Media3 / ExoPlayer) for formats the WebView cannot play, such as MKV.
 * Gestures match the in-app player:
 *   swipe left/right  = back / forward 30 s (a longer swipe = 1 min)
 *   swipe up/down, left half  = brightness
 *   swipe up/down, right half = volume
 *   tap = show or hide controls
 *   🔒 = lock the screen (touch is ignored until 🔒 is tapped again)
 *   ℹ  = file properties
 */
public class PlayerActivity extends Activity {

    public static final String EXTRA_URI = "uri";

    private ExoPlayer player;
    private PlayerView playerView;
    private TextView hint;
    private TextView lockBtn;
    private AudioManager audio;
    private Uri mediaUri;
    private boolean locked = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideHint = new Runnable() {
        @Override
        public void run() {
            hint.setVisibility(View.GONE);
        }
    };

    // gesture state
    private float downX, downY, startBright, startVol;
    private int maxVol = 1;
    private boolean moved, leftSide;
    private String mode;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemBars();

        String uriStr = getIntent().getStringExtra(EXTRA_URI);
        if (uriStr == null || uriStr.isEmpty()) {
            finish();
            return;
        }
        mediaUri = Uri.parse(uriStr);
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        maxVol = Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));

        FrameLayout root = new FrameLayout(this);

        playerView = new PlayerView(this);
        playerView.setControllerShowTimeoutMs(4000);
        root.addView(playerView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // Child controls (play/pause, seek bar) still receive their own taps; empty areas come here.
        playerView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                return onGesture(e);
            }
        });

        hint = new TextView(this);
        hint.setTextColor(0xFFFFFFFF);
        hint.setTextSize(18);
        hint.setBackgroundColor(0x99000000);
        hint.setPadding(28, 14, 28, 14);
        hint.setVisibility(View.GONE);
        root.addView(hint, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        lockBtn = makeChip("🔓", Gravity.TOP | Gravity.START);
        lockBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleLock();
            }
        });
        root.addView(lockBtn);

        TextView infoBtn = makeChip("ℹ", Gravity.TOP | Gravity.END);
        infoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showProperties();
            }
        });
        root.addView(infoBtn);

        setContentView(root);

        // Software decoders (FFmpeg) are used automatically when they are added to the build.
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(this)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
                .setEnableDecoderFallback(true);
        player = new ExoPlayer.Builder(this, renderers).build();
        playerView.setPlayer(player);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                Toast.makeText(PlayerActivity.this,
                        "This file cannot be played (" + error.getErrorCodeName() + ")",
                        Toast.LENGTH_LONG).show();
            }
        });
        player.setMediaItem(MediaItem.fromUri(mediaUri));
        player.prepare();
        player.play();
    }

    private TextView makeChip(String text, int gravity) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(20);
        t.setTextColor(0xFFFFFFFF);
        t.setBackgroundColor(0x99000000);
        t.setGravity(Gravity.CENTER);
        t.setPadding(26, 14, 26, 14);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, gravity);
        lp.setMargins(24, 24, 24, 24);
        t.setLayoutParams(lp);
        return t;
    }

    private static float clampf(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private void showHint(String text) {
        hint.setText(text);
        hint.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideHint);
        handler.postDelayed(hideHint, 1000);
    }

    private boolean onGesture(MotionEvent e) {
        View dv = getWindow().getDecorView();
        float w = Math.max(1, dv.getWidth());
        float h = Math.max(1, dv.getHeight());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (locked) return true;
                downX = e.getX();
                downY = e.getY();
                moved = false;
                mode = null;
                leftSide = downX < w / 2f;
                WindowManager.LayoutParams lp = getWindow().getAttributes();
                startBright = lp.screenBrightness >= 0 ? lp.screenBrightness
                        : clampf(readSystemBrightness(), 0.01f, 1f);
                startVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (locked) return true;
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (!moved && (Math.abs(dx) > 20 || Math.abs(dy) > 20)) moved = true;
                if (!moved) return true;
                if (mode == null) mode = Math.abs(dy) > Math.abs(dx) ? "vert" : "horiz";
                if ("vert".equals(mode)) {
                    float delta = (downY - e.getY()) / (h * 0.6f);   // swipe up = more
                    if (leftSide) {
                        WindowManager.LayoutParams lp = getWindow().getAttributes();
                        lp.screenBrightness = clampf(startBright + delta, 0.01f, 1f);
                        getWindow().setAttributes(lp);
                        showHint("☀ Brightness " + Math.round(lp.screenBrightness * 100) + "%");
                    } else {
                        int v = Math.round(clampf(startVol + delta * maxVol, 0, maxVol));
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
                        showHint("🔊 Volume " + Math.round(v * 100f / maxVol) + "%");
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (locked) {
                    showHint("🔒 Locked — tap 🔒 to unlock");
                    return true;
                }
                if (!moved) {
                    toggleControls();
                    return true;
                }
                if ("horiz".equals(mode)) {
                    float dx = e.getX() - downX;
                    float adx = Math.abs(dx);
                    if (adx >= w / 3f) seekBy(dx > 0 ? 60000 : -60000);
                    else if (adx >= 60) seekBy(dx > 0 ? 30000 : -30000);
                }
                return true;
            }
            default:
                return true;
        }
    }

    private float readSystemBrightness() {
        try {
            return Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 255f;
        } catch (Exception ex) {
            return 0.5f;
        }
    }

    private void seekBy(long ms) {
        if (player == null) return;
        long dur = player.getDuration();
        long pos = player.getCurrentPosition() + ms;
        if (dur > 0) pos = Math.min(pos, dur);
        pos = Math.max(0, pos);
        player.seekTo(pos);
        showHint((ms > 0 ? "⏩ +" : "⏪ -") + (Math.abs(ms) >= 60000 ? "1 min" : "30 s"));
    }

    private void toggleControls() {
        if (playerView.isControllerFullyVisible()) playerView.hideController();
        else playerView.showController();
    }

    private void toggleLock() {
        locked = !locked;
        lockBtn.setText(locked ? "🔒" : "🔓");
        if (locked) {
            playerView.hideController();
            showHint("🔒 Screen locked");
        } else {
            showHint("🔓 Unlocked");
        }
    }

    private void showProperties() {
        String name = "—";
        long size = -1;
        try (Cursor c = getContentResolver().query(mediaUri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int si = c.getColumnIndex(OpenableColumns.SIZE);
                if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni);
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si);
            }
        } catch (Exception ignored) {
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Name: ").append(name).append('\n');
        try {
            String mime = getContentResolver().getType(mediaUri);
            if (mime != null) sb.append("Type: ").append(mime).append('\n');
        } catch (Exception ignored) {
        }
        if (size >= 0) {
            sb.append("Size: ").append(String.format(Locale.US, "%.2f MB (%d bytes)", size / 1048576.0, size)).append('\n');
        }
        if (player != null) {
            long dur = player.getDuration();
            if (dur > 0) {
                long s = dur / 1000;
                sb.append("Duration: ").append(String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)).append('\n');
            }
            VideoSize vs = player.getVideoSize();
            if (vs.width > 0 && vs.height > 0) {
                sb.append("Resolution: ").append(vs.width).append(" × ").append(vs.height).append('\n');
            }
        }
        sb.append("Location: ").append(mediaUri.toString());
        new AlertDialog.Builder(this)
                .setTitle("File properties")
                .setMessage(sb.toString())
                .setPositiveButton("OK", null)
                .show();
    }

    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null) player.pause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(hideHint);
        if (playerView != null) playerView.setPlayer(null);
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
