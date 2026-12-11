package com.yuanbao.reader.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver

/**
 * 听书前台服务：让朗读在锁屏 / 切到其它 App 后继续，并提供通知栏与耳机线控。
 *
 * 平台 TTS 本身在进程内，服务不重复创建 TextToSpeech，只负责
 * ① 前台保活 ② MediaSession 线控 ③ 通知栏播放状态。
 * 控制器通过进程内单例交给服务，服务不持有 Activity 上下文。
 */
class TtsForegroundService : Service() {

    companion object {
        private const val CHANNEL = "yandu_tts"
        private const val NOTIFICATION_ID = 20261211
        private const val ACTION_STOP = "com.yuanbao.reader.tts.STOP"
        private const val ACTION_TOGGLE = "com.yuanbao.reader.tts.TOGGLE"
        private const val ACTION_NEXT = "com.yuanbao.reader.tts.NEXT"
        private const val ACTION_PREV = "com.yuanbao.reader.tts.PREV"

        @Volatile private var ttsController: TtsController? = null

        fun start(ctx: Context, tts: TtsController) {
            ttsController = tts
            val i = Intent(ctx, TtsForegroundService::class.java)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun stop(ctx: Context) {
            ttsController = null
            ctx.stopService(Intent(ctx, TtsForegroundService::class.java))
        }
    }

    private lateinit var session: MediaSessionCompat
    private val nm by lazy { getSystemService(NotificationManager::class.java) }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        session = MediaSessionCompat(this, "YanDuTts").apply {
            setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { ttsController?.resume(); refresh() }
                override fun onPause() { ttsController?.pause(); refresh() }
                override fun onSkipToNext() { ttsController?.next(); refresh() }
                override fun onSkipToPrevious() { ttsController?.prev(); refresh() }
                override fun onStop() { ttsController?.stop(); stopSelf(); refresh() }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        MediaButtonReceiver.handleIntent(session, intent)
        when (intent?.action) {
            ACTION_STOP -> { ttsController?.stop(); stopSelf(); return START_NOT_STICKY }
            ACTION_TOGGLE -> ttsController?.toggle()
            ACTION_NEXT -> ttsController?.next()
            ACTION_PREV -> ttsController?.prev()
        }
        refresh()
        startForeground(NOTIFICATION_ID, buildNotification())
        return START_STICKY
    }

    private fun refresh() {
        val st = ttsController?.snapshot() ?: TtsState()
        val state = if (st.playing) PlaybackStateCompat.STATE_PLAYING
        else PlaybackStateCompat.STATE_PAUSED
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_STOP
                )
                .setState(state, (st.sentenceIndex.coerceAtLeast(0) * 1000L), st.rate)
                .build()
        )
        if (st.currentSentence.isNotBlank()) {
            session.setMetadata(
                android.support.v4.media.MediaMetadataCompat.Builder()
                    .putString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_TITLE,
                        st.currentSentence.take(60))
                    .putString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST,
                        "砚读 · 听书")
                    .build()
            )
        }
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val st = ttsController?.snapshot() ?: TtsState()
        val title = if (st.currentSentence.isNotBlank()) st.currentSentence.take(42)
        else "砚读 · 听书"
        val sub = if (st.sentenceCount > 0)
            "第 ${st.sentenceIndex + 1}/${st.sentenceCount} 句 · ${if (st.playing) "播放中" else "已暂停"}"
        else if (st.playing) "播放中" else "已暂停"

        fun pi(action: String, req: Int) = PendingIntent.getService(
            this, req,
            Intent(this, TtsForegroundService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(sub)
            .setOngoing(st.playing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0,
                    packageManager.getLaunchIntentForPackage(packageName),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .addAction(android.R.drawable.ic_media_previous, "上句", pi(ACTION_PREV, 1))
            .addAction(
                if (st.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (st.playing) "暂停" else "播放", pi(ACTION_TOGGLE, 2)
            )
            .addAction(android.R.drawable.ic_media_next, "下句", pi(ACTION_NEXT, 3))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", pi(ACTION_STOP, 4))
            .setStyle(
                MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
                    .setShowCancelButton(true)
                    .setCancelButtonIntent(
                        MediaButtonReceiver.buildMediaButtonPendingIntent(
                            this, PlaybackStateCompat.ACTION_STOP
                        )
                    )
            )
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val c = NotificationChannel(CHANNEL, "听书播放", NotificationManager.IMPORTANCE_LOW)
            c.description = "锁屏与后台朗读控制"
            c.setSound(null, null)
            nm.createNotificationChannel(c)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        try { session.isActive = false; session.release() } catch (e: Exception) { }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
        else @Suppress("DEPRECATION") stopForeground(true)
        super.onDestroy()
    }
}
