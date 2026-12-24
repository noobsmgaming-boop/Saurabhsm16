package com.saurabh.musicplayer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

class MusicPlaybackService : Service() {
    data class Track(val uri: String, val title: String, val artist: String, val libraryIndex: Int)

    companion object {
        const val ACTION_PLAY = "com.saurabh.musicplayer.service.PLAY"
        const val ACTION_RESTORE = "com.saurabh.musicplayer.service.RESTORE"
        const val ACTION_TOGGLE = "com.saurabh.musicplayer.service.TOGGLE"
        const val ACTION_PAUSE = "com.saurabh.musicplayer.service.PAUSE"
        const val ACTION_NEXT = "com.saurabh.musicplayer.service.NEXT"
        const val ACTION_PREVIOUS = "com.saurabh.musicplayer.service.PREVIOUS"
        const val ACTION_SEEK = "com.saurabh.musicplayer.service.SEEK"
        const val ACTION_VOLUME = "com.saurabh.musicplayer.service.VOLUME"
        const val ACTION_MODES = "com.saurabh.musicplayer.service.MODES"
        const val ACTION_QUEUE = "com.saurabh.musicplayer.service.QUEUE"
        const val ACTION_STOP = "com.saurabh.musicplayer.service.STOP"
        const val BROADCAST_STATE = "com.saurabh.musicplayer.PLAYBACK_STATE"
        const val EXTRA_URIS = "queue_uris"
        const val EXTRA_TITLES = "queue_titles"
        const val EXTRA_ARTISTS = "queue_artists"
        const val EXTRA_INDICES = "queue_indices"
        const val EXTRA_START_INDEX = "start_index"
        const val EXTRA_POSITION = "position"
        const val EXTRA_VOLUME = "volume"
        const val EXTRA_LIBRARY_INDEX = "library_index"
        const val EXTRA_TITLE = "track_title"
        const val EXTRA_ARTIST = "track_artist"
        const val EXTRA_PLAYING = "is_playing"
        const val EXTRA_DURATION = "duration"
        const val EXTRA_SHUFFLE = "shuffle"
        const val EXTRA_REPEAT = "repeat_mode"
        const val NOTIFICATION_ID = 77
        @Volatile var instance: MusicPlaybackService? = null
    }

    private val channelId = "saurabh_music_playback"
    private val prefs by lazy { getSharedPreferences("saurabh_music_playback", MODE_PRIVATE) }
    private val queue = mutableListOf<Track>()
    private var queueIndex = -1
    private var repeatMode = 0 // 0 off, 1 one, 2 all
    private var shuffle = false
    private var volume = 0.85f
    private var player: MediaPlayer? = null
    private var mediaSession: MediaSessionCompat? = null
    var equalizer: Equalizer? = null
        private set
    var bassBoost: BassBoost? = null
        private set
    val currentPlayer: MediaPlayer? get() = player
    private var focusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var resumeOnFocusGain = false
    private var noisyRegistered = false
    private var savedPosition = 0
    private var playerPrepared = false
    private var playWhenPrepared = false
    private var lastUiState = false
    private val audioManager by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val progressHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val progressSaver = object : Runnable {
        override fun run() {
            persistState()
            if (player != null) progressHandler.postDelayed(this, 1500)
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                player?.setVolume(volume, volume)
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    startPreparedPlayer()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false
                pausePlayer()
                abandonAudioFocus()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val shouldResume = player?.isPlaying == true
                pausePlayer()
                resumeOnFocusGain = shouldResume
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (player?.isPlaying == true) player?.setVolume(volume * 0.22f, volume * 0.22f)
            }
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pausePlayer(true)
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        createNotificationChannel()
        mediaSession = MediaSessionCompat(this, "SaurabhMusicPlayback").apply {
            setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { requestFocusAndPlay() }
                override fun onPause() { pausePlayer() }
                override fun onSkipToNext() { skipNext() }
                override fun onSkipToPrevious() { skipPrevious() }
                override fun onSeekTo(pos: Long) { seekTo(pos.toInt()) }
                override fun onStop() { stopPlayback() }
            })
            isActive = true
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            restorePausedState()
            return START_STICKY
        }
        if (queue.isEmpty() && intent.action != ACTION_PLAY && intent.action != ACTION_RESTORE && intent.action != ACTION_STOP) {
            startAsForeground()
            restorePausedState(autoPlay = intent.action == ACTION_TOGGLE || prefs.getBoolean("was_playing", false))
            if (queue.isEmpty()) { stopForegroundCompat(true); return START_NOT_STICKY }
        }
        when (intent.action) {
            ACTION_PLAY -> {
                readQueue(intent)
                repeatMode = intent.getIntExtra(EXTRA_REPEAT, repeatMode)
                shuffle = intent.getBooleanExtra(EXTRA_SHUFFLE, shuffle)
                volume = intent.getFloatExtra(EXTRA_VOLUME, volume).coerceIn(0f, 1f)
                queueIndex = intent.getIntExtra(EXTRA_START_INDEX, 0).coerceIn(0, (queue.size - 1).coerceAtLeast(0))
                if (queue.isNotEmpty()) playTrack(queueIndex, true, 0)
            }
            ACTION_RESTORE -> restorePausedState()
            ACTION_QUEUE -> updateQueue(intent)
            ACTION_TOGGLE -> if (player?.isPlaying == true) pausePlayer(true) else requestFocusAndPlay()
            ACTION_PAUSE -> pausePlayer(true)
            ACTION_NEXT -> skipNext()
            ACTION_PREVIOUS -> skipPrevious()
            ACTION_SEEK -> seekTo(intent.getIntExtra(EXTRA_POSITION, 0))
            ACTION_VOLUME -> {
                volume = intent.getFloatExtra(EXTRA_VOLUME, volume).coerceIn(0f, 1f)
                player?.setVolume(volume, volume)
                persistState()
            }
            ACTION_MODES -> {
                shuffle = intent.getBooleanExtra(EXTRA_SHUFFLE, shuffle)
                repeatMode = intent.getIntExtra(EXTRA_REPEAT, repeatMode).coerceIn(0, 2)
                persistState()
            }
            ACTION_STOP -> stopPlayback()
        }
        return START_STICKY
    }

    private fun updateQueue(intent: Intent) {
        val currentUri = queue.getOrNull(queueIndex)?.uri
        readQueue(intent)
        queueIndex = queue.indexOfFirst { it.uri == currentUri }.let { if (it >= 0) it else 0 }
        persistState()
        updateSessionAndNotification(player?.isPlaying == true)
    }

    private fun readQueue(intent: Intent) {
        val uris = intent.getStringArrayListExtra(EXTRA_URIS) ?: arrayListOf()
        val titles = intent.getStringArrayListExtra(EXTRA_TITLES) ?: arrayListOf()
        val artists = intent.getStringArrayListExtra(EXTRA_ARTISTS) ?: arrayListOf()
        val indices = intent.getIntegerArrayListExtra(EXTRA_INDICES) ?: arrayListOf()
        queue.clear()
        for (i in uris.indices) {
            queue.add(Track(uris[i], titles.getOrNull(i) ?: "Unknown track",
                artists.getOrNull(i) ?: "Unknown artist", indices.getOrNull(i) ?: -1))
        }
    }

    private fun restorePausedState(autoPlay: Boolean? = null) {
        if (queue.isEmpty()) {
            val raw = prefs.getString("queue_json", null) ?: run { stopSelf(); return }
            try {
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    queue.add(Track(item.optString("uri"), item.optString("title"),
                        item.optString("artist"), item.optInt("index", -1)))
                }
                queueIndex = prefs.getInt("queue_index", 0).coerceIn(0, (queue.size - 1).coerceAtLeast(0))
                volume = prefs.getFloat("volume", 0.85f)
                repeatMode = prefs.getInt("repeat", 0)
                shuffle = prefs.getBoolean("shuffle", false)
                if (queue.isNotEmpty()) playTrack(queueIndex, autoPlay ?: prefs.getBoolean("was_playing", false), prefs.getInt("position", 0))
            } catch (_: Exception) {
                queue.clear()
            }
        }
    }

    private fun requestFocusAndPlay() {
        if (player == null) {
            if (queue.isNotEmpty()) playTrack(queueIndex.coerceAtLeast(0), true, savedPosition)
            return
        }
        if (!playerPrepared) {
            playWhenPrepared = true
            return
        }
        val granted = requestAudioFocus()
        if (granted) startPreparedPlayer()
    }

    private fun requestAudioFocus(): Boolean {
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(focusListener)
                .setWillPauseWhenDucked(false)
                .build()
            focusRequest = request
            audioManager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
        hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasAudioFocus
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusListener)
        }
        hasAudioFocus = false
    }

    private fun playTrack(index: Int, autoPlay: Boolean, position: Int) {
        if (index !in queue.indices) return
        queueIndex = index
        savedPosition = position.coerceAtLeast(0)
        playerPrepared = false
        playWhenPrepared = autoPlay
        releasePlayer()
        startAsForeground()
        val track = queue[index]
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                setWakeMode(this@MusicPlaybackService, android.os.PowerManager.PARTIAL_WAKE_LOCK)
                setVolume(volume, volume)
                setDataSource(this@MusicPlaybackService, Uri.parse(track.uri))
                setOnPreparedListener { mp ->
                    playerPrepared = true
                    if (savedPosition > 0) {
                        try { mp.seekTo(savedPosition) } catch (_: Exception) {}
                        savedPosition = 0
                    }
                    try { equalizer = Equalizer(0, mp.audioSessionId).apply { enabled = true } } catch (_: Exception) { equalizer = null }
                    try { bassBoost = BassBoost(0, mp.audioSessionId).apply { enabled = true } } catch (_: Exception) { bassBoost = null }
                    val shouldStart = autoPlay || playWhenPrepared
                    playWhenPrepared = false
                    if (shouldStart && requestAudioFocus()) startPreparedPlayer()
                    else {
                        updateSessionAndNotification(false)
                        publishState(false)
                    }
                }
                setOnCompletionListener {
                    if (repeatMode == 1) playTrack(queueIndex, true, 0)
                    else skipNext(fromCompletion = true)
                }
                setOnErrorListener { _, _, _ ->
                    pausePlayer()
                    publishState(false)
                    true
                }
                prepareAsync()
            }
            persistState()
            publishState(false)
        } catch (_: Exception) {
            stopForegroundCompat(true)
            stopSelf()
            publishState(false)
        }
    }

    private fun startPreparedPlayer() {
        val p = player ?: return
        try {
            if (!p.isPlaying) p.start()
            registerNoisyReceiver()
            startAsForeground()
            updateSessionAndNotification(true)
            publishState(true)
            progressHandler.removeCallbacks(progressSaver)
            progressHandler.post(progressSaver)
        } catch (_: Exception) {
            publishState(false)
        }
    }

    private fun pausePlayer(abandonFocus: Boolean = false) {
        playWhenPrepared = false
        try { if (player?.isPlaying == true) player?.pause() } catch (_: Exception) {}
        unregisterNoisyReceiver()
        resumeOnFocusGain = false
        updateSessionAndNotification(false)
        persistState()
        publishState(false)
        progressHandler.removeCallbacks(progressSaver)
        stopForegroundCompat(false)
        if (abandonFocus) abandonAudioFocus()
    }

    private fun skipNext(fromCompletion: Boolean = false) {
        if (queue.isEmpty()) return
        val wasPlaying = player?.isPlaying == true || playWhenPrepared || fromCompletion
        val next = when {
            shuffle && queue.size > 1 -> (queue.indices.filter { it != queueIndex }).random()
            queueIndex < queue.lastIndex -> queueIndex + 1
            repeatMode == 2 -> 0
            else -> -1
        }
        if (next >= 0) playTrack(next, wasPlaying, 0)
        else {
            pausePlayer()
            publishState(false)
        }
    }

    private fun skipPrevious() {
        if (queue.isEmpty()) return
        val p = player
        if (p != null && p.currentPosition > 3500) {
            seekTo(0)
            return
        }
        val previous = if (queueIndex > 0) queueIndex - 1 else if (repeatMode == 2) queue.lastIndex else 0
        playTrack(previous, true, 0)
    }

    private fun seekTo(position: Int) {
        try {
            player?.seekTo(position.coerceAtLeast(0))
            publishState(player?.isPlaying == true)
            persistState()
        } catch (_: Exception) {}
    }

    private fun stopPlayback() {
        pausePlayer(true)
        releasePlayer()
        abandonAudioFocus()
        mediaSession?.isActive = false
        stopForegroundCompat(true)
        stopSelf()
    }

    private fun releasePlayer() {
        progressHandler.removeCallbacks(progressSaver)
        unregisterNoisyReceiver()
        try { equalizer?.release() } catch (_: Exception) {}
        try { bassBoost?.release() } catch (_: Exception) {}
        equalizer = null
        bassBoost = null
        try { player?.release() } catch (_: Exception) {}
        player = null
    }

    private fun registerNoisyReceiver() {
        if (noisyRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(noisyReceiver, filter)
        }
        noisyRegistered = true
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyRegistered) return
        try { unregisterReceiver(noisyReceiver) } catch (_: Exception) {}
        noisyRegistered = false
    }

    private fun startAsForeground() {
        startForeground(NOTIFICATION_ID, buildNotification(player?.isPlaying == true))
    }

    private fun stopForegroundCompat(remove: Boolean) {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(if (remove) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH)
        else {
            @Suppress("DEPRECATION")
            stopForeground(remove)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "Music playback", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Playback controls and current track"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(playing: Boolean): Notification {
        val track = queue.getOrNull(queueIndex)
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val content = PendingIntent.getActivity(this, 10, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun action(action: String, request: Int) = PendingIntent.getService(this, request,
            Intent(this, MusicPlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(track?.title ?: "Saurabh Music")
            .setContentText(track?.artist ?: "Music player")
            .setContentIntent(content)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(playing)
            .addAction(android.R.drawable.ic_media_previous, "Previous", action(ACTION_PREVIOUS, 1))
            .addAction(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Pause" else "Play", action(ACTION_TOGGLE, 2))
            .addAction(android.R.drawable.ic_media_next, "Next", action(ACTION_NEXT, 3))
            .setStyle(MediaStyle().setMediaSession(mediaSession?.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun updateSessionAndNotification(playing: Boolean) {
        val track = queue.getOrNull(queueIndex)
        val position = try { player?.currentPosition?.toLong() ?: savedPosition.toLong() } catch (_: Exception) { 0L }
        val duration = try { player?.duration?.toLong() ?: 0L } catch (_: Exception) { 0L }
        mediaSession?.setMetadata(MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track?.title ?: "Saurabh Music")
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track?.artist ?: "")
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration)
            .build())
        val actions = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SEEK_TO
        mediaSession?.setPlaybackState(PlaybackStateCompat.Builder()
            .setActions(actions)
            .setState(if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                position, if (playing) 1f else 0f)
            .build())
        mediaSession?.isActive = true
        val notification = buildNotification(playing)
        if (playing) startForeground(NOTIFICATION_ID, notification)
        else getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }

    private fun publishState(playing: Boolean) {
        val track = queue.getOrNull(queueIndex)
        val position = try { player?.currentPosition ?: savedPosition } catch (_: Exception) { savedPosition }
        val duration = try { player?.duration ?: 0 } catch (_: Exception) { 0 }
        MusicPlayerWidget.updateAll(this, track?.title ?: "Saurabh Music", track?.artist ?: "Your music library", playing)
        sendBroadcast(Intent(BROADCAST_STATE).setPackage(packageName).apply {
            putExtra(EXTRA_LIBRARY_INDEX, track?.libraryIndex ?: -1)
            putExtra(EXTRA_TITLE, track?.title ?: "")
            putExtra(EXTRA_ARTIST, track?.artist ?: "")
            putExtra(EXTRA_PLAYING, playing)
            putExtra(EXTRA_POSITION, position)
            putExtra(EXTRA_DURATION, duration)
        })
    }

    private fun persistState() {
        val array = JSONArray()
        queue.forEach { t ->
            array.put(JSONObject().put("uri", t.uri).put("title", t.title)
                .put("artist", t.artist).put("index", t.libraryIndex))
        }
        val position = try { player?.currentPosition ?: savedPosition } catch (_: Exception) { savedPosition }
        prefs.edit().putString("queue_json", array.toString())
            .putInt("queue_index", queueIndex).putInt("position", position)
            .putFloat("volume", volume).putInt("repeat", repeatMode)
            .putBoolean("shuffle", shuffle).putBoolean("was_playing", player?.isPlaying == true || playWhenPrepared).apply()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        persistState()
        // Keep playback alive when the app is swiped away from Recents.
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        progressHandler.removeCallbacks(progressSaver)
        unregisterNoisyReceiver()
        abandonAudioFocus()
        releasePlayer()
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        if (instance === this) instance = null
        super.onDestroy()
    }
}
