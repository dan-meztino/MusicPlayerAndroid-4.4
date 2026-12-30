// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                    PLAYBACK SERVICE
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Owns the ExoPlayer inside a MediaSessionService so music keeps playing with the screen off, and
// gets the notification + lock-screen controls for free.
//
// Loop modes (set from the app through repeatMode):
//   OFF       -> pause at the end of every song  (desktop behaviour: "loop off = stop after the song")
//   PLAYLIST  -> REPEAT_MODE_ALL
//   SONG      -> REPEAT_MODE_ONE
// Shuffle is NOT done by ExoPlayer: the app shuffles its own session list so it can restore the order.

package com.example.musicplayer4.player

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)          // pause when headphones are unplugged
            .build()
        player.setPauseAtEndOfMediaItems(true)          // repeat mode starts as OFF
        player.addListener(object : Player.Listener {
            override fun onRepeatModeChanged(repeatMode: Int) {
                player.setPauseAtEndOfMediaItems(repeatMode == Player.REPEAT_MODE_OFF)
            }
        })
        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    /** The user swiped the app away: stop the service unless music is actively playing. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
