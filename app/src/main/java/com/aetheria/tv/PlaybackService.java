package com.aetheria.tv;

import android.app.PendingIntent;
import android.content.Intent;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

/**
 * Plays audio and non-MP4 video in the background: keeps playing with the screen off, the app closed,
 * or while the user browses the gallery. The media notification (play / pause) and the lock-screen
 * controls come from the MediaSession; tapping the notification opens the player again.
 */
public class PlaybackService extends MediaSessionService {

    private MediaSession mediaSession;

    @Override
    public void onCreate() {
        super.onCreate();
        final ExoPlayer player = new ExoPlayer.Builder(this,
                new DefaultRenderersFactory(this)
                        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
                        .setEnableDecoderFallback(true))
                .setAudioAttributes(AudioAttributes.DEFAULT, true)   // audio focus: other apps can pause us
                .setHandleAudioBecomingNoisy(true)                   // headphones unplugged: pause
                .build();
        mediaSession = new MediaSession.Builder(this, player)
                .setSessionActivity(openPlayerIntent(player))
                .build();
        player.addListener(new Player.Listener() {
            @Override
            public void onMediaItemTransition(MediaItem mediaItem, int reason) {
                if (mediaSession != null) mediaSession.setSessionActivity(openPlayerIntent(player));
            }
        });
    }

    /** Tapping the notification reopens the player on the file that is playing now. */
    private PendingIntent openPlayerIntent(Player p) {
        MediaItem cur = p.getCurrentMediaItem();
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra(PlayerActivity.EXTRA_URI, cur != null ? cur.mediaId : "");
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    @Override
    public void onDestroy() {
        if (mediaSession != null) {
            mediaSession.getPlayer().release();
            mediaSession.release();
            mediaSession = null;
        }
        super.onDestroy();
    }
}
