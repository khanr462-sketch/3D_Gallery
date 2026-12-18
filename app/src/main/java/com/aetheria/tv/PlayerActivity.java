package com.aetheria.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.Manifest;
import android.content.ComponentName;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.Rational;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import androidx.media3.ui.PlayerView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Built-in video player (Media3 / ExoPlayer) for formats the WebView cannot play, such as MKV.
 *   swipe left/right  = back / forward 30 s (a longer swipe = 1 min)
 *   swipe up/down in the central 80% of the screen = brightness (left half) / volume (right half)
 *   ⏭ / 🔁 / 🔂 (next to the total time) = auto next, loop this folder, loop this file
 *   tap = show or hide controls
 *   🔒 = lock the screen (touch is ignored until 🔒 is tapped again)
 *   ⛶ / ▭ / ⇔ (next to the total time) = Fill / Fit / Stretch, one tap cycles
 *   ⧉ (top right) = minimize: video becomes a small window over other apps; audio keeps playing in the background
 *   ▶ / ❚❚ (centre) = play or pause
 *   ℹ  = file properties
 * Leaving the app while a video plays also minimizes it; tap the small window to return to full screen.
 */
public class PlayerActivity extends Activity {

    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_AUDIO = "audio";
    public static final String EXTRA_URIS = "uris";
    public static final String EXTRA_INDEX = "index";
    private static final String[] REPEAT_ICONS = {"⏭", "🔁", "🔂"};
    private static final String[] REPEAT_NAMES = {"Auto next: plays the next file", "Loop: repeats this folder", "Loop: repeats this file"};
    private static final int[] REPEAT_MODES = {Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL, Player.REPEAT_MODE_ONE};

    private static final int[] FIT_MODES = {
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            AspectRatioFrameLayout.RESIZE_MODE_FIT,
            AspectRatioFrameLayout.RESIZE_MODE_FILL
    };
    private static final String[] FIT_ICONS = {"⛶", "▭", "⇔"};
    private static final String[] FIT_NAMES = {"Fill screen", "Fit (original shape)", "Stretch"};
    private static final String[] ROT_ICONS = {"🔄", "⟷", "⬍"};
    private static final String[] ROT_NAMES = {"Auto rotate", "Landscape lock", "Portrait lock"};
    private static final int[] ROT_ORIENT = {
            ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR,
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    };

    private Player player;
    private MediaController controller;
    private TextView centerBtn;
    private PlayerView playerView;
    private TextView hint;
    private TextView lockBtn;
    private TextView minBtn;
    private TextView infoBtn;
    private TextView fitBtn;
    private int fitIndex = 0;
    private TextView rotBtn;
    private int rotIdx = 0;
    private TextView repeatBtn;
    private int repeatIdx = 0;
    private String[] playlist;
    private int playIndex = 0;
    private boolean inPip = false;
    private static final String RESUME_PREFS = "aeth-resume";
    private static final long SAVE_EVERY_MS = 5000;
    private boolean lowBatteryWarned = false;
    private long resumeFrom = 0;
    private final Runnable saveTicker = new Runnable() {
        @Override
        public void run() {
            savePosition();
            checkBattery();
            handler.postDelayed(this, SAVE_EVERY_MS);
        }
    };
    private final Runnable hideChipsRunnable = new Runnable() {
        @Override
        public void run() {
            if (!playerView.isControllerFullyVisible()) showChips(false);
        }
    };
    private AudioManager audio;
    private Uri mediaUri;
    private boolean locked = false;
    private boolean isAudio = false;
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
    private boolean moved;
    private int zone; // 1 = brightness, 2 = volume, 0 = none
    private String mode;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemBars();

        playlist = getIntent().getStringArrayExtra(EXTRA_URIS);
        playIndex = getIntent().getIntExtra(EXTRA_INDEX, 0);
        String uriStr = getIntent().getStringExtra(EXTRA_URI);
        if (playlist != null && playlist.length > 0) {
            playIndex = Math.max(0, Math.min(playIndex, playlist.length - 1));
            uriStr = playlist[playIndex];
        }
        if (uriStr == null || uriStr.isEmpty()) {
            finish();
            return;
        }
        mediaUri = Uri.parse(uriStr);
        isAudio = getIntent().getBooleanExtra(EXTRA_AUDIO, false) || looksLikeAudio(mediaUri);
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        maxVol = Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        // Start at 80% volume and brightness, so no touching is needed for a comfortable level
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(maxVol * 0.8f), 0);
        WindowManager.LayoutParams startLp = getWindow().getAttributes();
        startLp.screenBrightness = 0.8f;
        getWindow().setAttributes(startLp);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 701);
        }

        FrameLayout root = new FrameLayout(this);

        playerView = new PlayerView(this);
        playerView.setControllerShowTimeoutMs(4000);
        playerView.setResizeMode(FIT_MODES[fitIndex]);
        root.addView(playerView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // Child controls (play/pause, seek bar) still get their own taps; empty areas come here.
        playerView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                return onGesture(e);
            }
        });
        addFitButtonNextToTotalTime();
        addRotateButtonNextToTotalTime();
        addRepeatButtonNextToTotalTime();
        playerView.setControllerVisibilityListener(new PlayerView.ControllerVisibilityListener() {
            @Override
            public void onVisibilityChanged(int visibility) {
                handler.removeCallbacks(hideChipsRunnable);
                showChips(visibility == View.VISIBLE);
            }
        });
        applyAutoFit(getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT, false);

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

        minBtn = makeChip("⧉", Gravity.TOP | Gravity.END);
        minBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                minimizeOrBackground();
            }
        });
        addBottomTool(minBtn);

        infoBtn = makeChip("ℹ", Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        infoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showProperties();
            }
        });
        addBottomTool(infoBtn);
        // Big centre play / pause, one tap away (shown with the other icons)
        centerBtn = makeChip("▶", Gravity.CENTER);
        centerBtn.setTextSize(40);
        centerBtn.setPadding(44, 22, 44, 22);
        centerBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (player == null) return;
                if (player.isPlaying()) player.pause();
                else player.play();
            }
        });
        root.addView(centerBtn);
        showChips(false);

        setContentView(root);
        if (isAudio) {
            // Audio: same controls as video, without the picture-only options
            fitBtn.setVisibility(View.GONE);
            rotBtn.setVisibility(View.GONE);
            playerView.setBackgroundColor(0xFF0B1324);
        }

        connectToPlaybackService();
    }

    /** PlaybackService owns the player, so audio keeps playing with the screen off or the app closed. */
    private void connectToPlaybackService() {
        SessionToken token = new SessionToken(this, new ComponentName(this, PlaybackService.class));
        var future = new MediaController.Builder(this, token).buildAsync();
        future.addListener(() -> {
            try {
                controller = future.get();
                onPlayerReady(controller);
            } catch (Exception e) {
                Toast.makeText(this, "Playback could not start", Toast.LENGTH_LONG).show();
                finish();
            }
        }, handler::post);
    }

    private void onPlayerReady(Player p) {
        player = p;
        playerView.setPlayer(player);
        applyRepeatMode();
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_ENDED) savePosition();
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                updateCenterButton();
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                Toast.makeText(PlayerActivity.this,
                        "This file cannot be played (" + error.getErrorCodeName() + ")",
                        Toast.LENGTH_LONG).show();
            }
        });
        // Resume where left off. If the service is already playing this file in the background, carry on.
        resumeFrom = getSharedPreferences(RESUME_PREFS, MODE_PRIVATE).getLong(mediaUri.toString(), 0);
        MediaItem current = player.getCurrentMediaItem();
        boolean alreadyPlaying = current != null && mediaUri.toString().equals(current.mediaId);
        if (!alreadyPlaying) {
            List<MediaItem> items = new ArrayList<>();
            if (playlist != null) {
                for (String u : playlist) items.add(buildItem(u));
            } else {
                items.add(buildItem(mediaUri.toString()));
            }
            player.setMediaItems(items, playlist != null ? playIndex : 0, resumeFrom);
            player.prepare();
            player.play();
            if (resumeFrom > 5000) showHint("⏯ Resumed at " + formatTime(resumeFrom));
        }
        handler.postDelayed(saveTicker, SAVE_EVERY_MS);
        if (isAudio) showHint("🎵 " + queryDisplayName());
        updateCenterButton();
    }

    /** Adds the one-icon Fill / Fit / Stretch toggle right after the total time in the controller. */
    private void addFitButtonNextToTotalTime() {
        fitBtn = new TextView(this);
        fitBtn.setText(FIT_ICONS[fitIndex]);
        fitBtn.setTextSize(20);
        fitBtn.setTextColor(0xFFFFFFFF);
        fitBtn.setGravity(Gravity.CENTER);
        fitBtn.setPadding(18, 6, 18, 6);
        fitBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fitIndex = (fitIndex + 1) % FIT_MODES.length;
                playerView.setResizeMode(FIT_MODES[fitIndex]);
                fitBtn.setText(FIT_ICONS[fitIndex]);
                showHint(FIT_NAMES[fitIndex]);
            }
        });
        View duration = playerView.findViewById(androidx.media3.ui.R.id.exo_duration);
        if (duration != null && duration.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) duration.getParent();
            parent.addView(fitBtn, parent.indexOfChild(duration) + 1);
        }
    }

    /** One-icon rotate: Auto, Landscape lock, Portrait lock. */
    private void addRotateButtonNextToTotalTime() {
        rotBtn = new TextView(this);
        rotBtn.setText(ROT_ICONS[rotIdx]);
        rotBtn.setTextSize(20);
        rotBtn.setTextColor(0xFFFFFFFF);
        rotBtn.setGravity(Gravity.CENTER);
        rotBtn.setPadding(18, 6, 18, 6);
        rotBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rotIdx = (rotIdx + 1) % ROT_ORIENT.length;
                setRequestedOrientation(ROT_ORIENT[rotIdx]);
                rotBtn.setText(ROT_ICONS[rotIdx]);
                showHint(ROT_NAMES[rotIdx]);
            }
        });
        View duration = playerView.findViewById(androidx.media3.ui.R.id.exo_duration);
        if (duration != null && duration.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) duration.getParent();
            parent.addView(rotBtn, parent.indexOfChild(duration) + 2);
        }
    }

    /** Puts an icon in the bottom row, under the time bar (with fit, rotate and repeat). */
    private void addBottomTool(TextView v) {
        v.setLayoutParams(new android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        v.setTextSize(20);
        v.setPadding(18, 6, 18, 6);
        View duration = playerView.findViewById(androidx.media3.ui.R.id.exo_duration);
        if (duration != null && duration.getParent() instanceof ViewGroup) {
            ((ViewGroup) duration.getParent()).addView(v);
        }
    }

    /** Auto next (plays on through the folder), loop the folder, or loop this file. Remembered between opens. */
    private void addRepeatButtonNextToTotalTime() {
        repeatIdx = getSharedPreferences(RESUME_PREFS, MODE_PRIVATE).getInt("repeat-mode", 0) % REPEAT_ICONS.length;
        repeatBtn = new TextView(this);
        repeatBtn.setText(REPEAT_ICONS[repeatIdx]);
        repeatBtn.setTextSize(20);
        repeatBtn.setTextColor(0xFFFFFFFF);
        repeatBtn.setGravity(Gravity.CENTER);
        repeatBtn.setPadding(18, 6, 18, 6);
        repeatBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                repeatIdx = (repeatIdx + 1) % REPEAT_ICONS.length;
                getSharedPreferences(RESUME_PREFS, MODE_PRIVATE).edit().putInt("repeat-mode", repeatIdx).apply();
                applyRepeatMode();
                repeatBtn.setText(REPEAT_ICONS[repeatIdx]);
                showHint(REPEAT_NAMES[repeatIdx]);
            }
        });
        View duration = playerView.findViewById(androidx.media3.ui.R.id.exo_duration);
        if (duration != null && duration.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) duration.getParent();
            parent.addView(repeatBtn, parent.indexOfChild(duration) + 3);
        }
    }

    private void applyRepeatMode() {
        if (player != null) player.setRepeatMode(REPEAT_MODES[repeatIdx]);
    }

    private static MediaItem buildItem(String uri) {
        return new MediaItem.Builder().setUri(Uri.parse(uri)).setMediaId(uri).build();
    }

    private boolean looksLikeAudio(Uri uri) {
        try {
            String mime = getContentResolver().getType(uri);
            if (mime != null && mime.startsWith("audio/")) return true;
        } catch (Exception ignored) {
        }
        return uri.toString().contains("/audio/");
    }

    /** The file that is playing now (auto next moves it on). */
    private String currentId() {
        MediaItem cur = player != null ? player.getCurrentMediaItem() : null;
        return cur != null && cur.mediaId != null && !cur.mediaId.isEmpty() ? cur.mediaId : mediaUri.toString();
    }

    /** Portrait: Fit so the whole picture shows. Landscape: Fill. The fit icon can still change it. */
    private void applyAutoFit(boolean portrait, boolean announce) {
        fitIndex = portrait ? 1 : 0;
        if (playerView != null) playerView.setResizeMode(FIT_MODES[fitIndex]);
        if (fitBtn != null) fitBtn.setText(FIT_ICONS[fitIndex]);
        if (announce) showHint(FIT_NAMES[fitIndex]);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyAutoFit(newConfig.orientation == Configuration.ORIENTATION_PORTRAIT, true);
    }

    /** Floating icons follow the playback controls: shown with them, hidden when they hide. */
    private void showChips(boolean on) {
        int v = (on && !inPip) ? View.VISIBLE : View.GONE;
        lockBtn.setVisibility(v);
        if (centerBtn != null) centerBtn.setVisibility(v);
    }

    private void updateCenterButton() {
        if (centerBtn != null) centerBtn.setText(player != null && player.isPlaying() ? "❚❚" : "▶");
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

    /** Remembers the playback position for this file; forgets it once the video has finished. */
    private void savePosition() {
        if (player == null || mediaUri == null) return;
        try {
            long dur = player.getDuration();
            long pos = player.getCurrentPosition();
            SharedPreferences.Editor ed = getSharedPreferences(RESUME_PREFS, MODE_PRIVATE).edit();
            if (dur > 0 && pos >= dur - 5000) ed.remove(currentId());
            else if (pos > 5000) ed.putLong(currentId(), pos);
            ed.apply();
        } catch (Exception ignored) {
        }
    }

    /** Saves the position and tells the viewer when the battery is low and not charging. */
    private void checkBattery() {
        try {
            BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
            int level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            boolean charging = bm.isCharging();
            if (level > 0 && level <= 15 && !charging) {
                if (!lowBatteryWarned) {
                    lowBatteryWarned = true;
                    savePosition();
                    showHint("🔋 Battery low — position saved");
                }
            } else {
                lowBatteryWarned = false;
            }
        } catch (Exception ignored) {
        }
    }

    private static String formatTime(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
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
                zone = gestureZone(downX, downY, w, h);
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
                    if (zone == 1) {
                        WindowManager.LayoutParams lp = getWindow().getAttributes();
                        lp.screenBrightness = clampf(startBright + delta, 0.01f, 1f);
                        getWindow().setAttributes(lp);
                        showHint("☀ Brightness " + Math.round(lp.screenBrightness * 100) + "%");
                    } else if (zone == 2) {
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
                    showChips(true);
                    handler.removeCallbacks(hideChipsRunnable);
                    handler.postDelayed(hideChipsRunnable, 3000);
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

    /** Gestures work in the central 80% of the screen, both orientations. Left half = brightness, right half = volume. */
    private int gestureZone(float x, float y, float w, float h) {
        if (x < w * 0.1f || x > w * 0.9f || y < h * 0.1f || y > h * 0.9f) return 0;
        return x < w / 2f ? 1 : 2;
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

    /** Corner icon: video goes to a small window; audio just goes to the background and keeps playing. */
    private void minimizeOrBackground() {
        if (isAudio) moveTaskToBack(true);
        else enterMiniWindow();
    }

    /** Minimize to a small window over other apps. Tapping that window returns to full screen. */
    private void enterMiniWindow() {
        if (Build.VERSION.SDK_INT < 26) {
            showHint("Mini window needs Android 8 or newer");
            return;
        }
        Rational ratio = new Rational(16, 9);
        if (player != null) {
            VideoSize vs = player.getVideoSize();
            if (vs.width > 0 && vs.height > 0) {
                try {
                    ratio = new Rational(vs.width, vs.height);
                } catch (IllegalArgumentException ignored) {
                    ratio = new Rational(16, 9);
                }
            }
        }
        try {
            enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(ratio).build());
        } catch (IllegalArgumentException e) {
            enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9)).build());
        }
    }

    /** Pressing Home while a video plays also minimizes it. */
    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        savePosition();
        if (!isAudio && player != null && player.isPlaying()) enterMiniWindow();
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode) {
        int vis = isInPictureInPictureMode ? View.GONE : View.VISIBLE;
        inPip = isInPictureInPictureMode;
        showChips(false);
        hint.setVisibility(View.GONE);
        if (isInPictureInPictureMode) {
            playerView.hideController();
        } else {
            locked = false;
            lockBtn.setText("🔓");
        }
    }

    private String queryDisplayName() {
        try (Cursor c = getContentResolver().query(mediaUri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (ni >= 0 && !c.isNull(ni)) return c.getString(ni);
            }
        } catch (Exception ignored) {
        }
        return "Audio";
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

    /** Pause video when the screen is hidden; a mini window keeps playing. Audio keeps playing in the background. */
    @Override
    protected void onStop() {
        super.onStop();
        savePosition();
        if (player != null && !isAudio) player.pause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(hideHint);
        handler.removeCallbacks(saveTicker);
        savePosition();
        if (isAudio && isFinishing() && player != null) player.stop();   // Back closes audio; Home keeps it playing
        if (playerView != null) playerView.setPlayer(null);
        if (controller != null) {
            controller.release();
            controller = null;
        }
        player = null;
        super.onDestroy();
    }
}
