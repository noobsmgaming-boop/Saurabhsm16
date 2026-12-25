package com.saurabh.musicplayer.v2

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.ContentUris
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.FrameLayout
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors

private data class Track(val title: String, val artist: String, val album: String, val folder: String, val uri: Uri)

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val tracks = mutableListOf<Track>()
    private val visibleTracks = mutableListOf<Track>()
    private val favorites = linkedSetOf<String>()
    private val playlists = linkedMapOf<String, MutableList<String>>()
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private lateinit var root: LinearLayout
    private lateinit var list: ListView
    private lateinit var search: EditText
    private lateinit var status: TextView
    private lateinit var miniTitle: TextView
    private lateinit var miniArtist: TextView
    private lateinit var miniPlay: Button
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var cosmicView: CosmicBlackHoleView
    private var expandedCosmicView: CosmicBlackHoleView? = null
    private var audioVisualizer: Visualizer? = null
    private var bassLevel = 0f
    private var section = "Home"
    private var repeatMode = Player.REPEAT_MODE_OFF
    private val progressTask = object : Runnable {
        override fun run() {
            updateMiniPlayer()
            handler.postDelayed(this, 1000)
        }
    }

    private val permission: String
        get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(8, 8, 8)
        window.navigationBarColor = Color.rgb(8, 8, 8)
        loadSavedData()
        buildScreen()
        connectPlayback()
        handler.post(progressTask)
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) loadLibrary()
        else requestPermissions(arrayOf(permission), REQUEST_AUDIO)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
    }

    private fun buildScreen() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(10))
            setBackgroundColor(Color.TRANSPARENT)
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val brand = TextView(this).apply {
            text = "SAURABH  /  MUSIC 2.0"
            textSize = 11f
            letterSpacing = .18f
            setTextColor(Color.LTGRAY)
        }
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        val add = textButton("+", 22f) { showCreatePlaylist() }
        header.addView(add)
        root.addView(header)

        cosmicView = CosmicBlackHoleView(this)

        val heading = TextView(this).apply {
            text = "Your sound.\nYour library."
            textSize = 33f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.create("sans-serif-medium", 0)
            setPadding(0, dp(18), 0, dp(16))
        }
        root.addView(heading)
        search = EditText(this).apply {
            hint = "⌕   Search songs, artists, albums"
            setSingleLine(true)
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setPadding(dp(14), 0, dp(14), 0)
            setBackgroundColor(Color.rgb(29, 29, 29))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderTracks()
                override fun afterTextChanged(s: android.text.Editable?) = Unit
            })
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(48)))

        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(8)) }
        listOf("Home", "Songs", "Albums", "Artists", "Folders", "Playlists", "Favorites").forEach { name ->
            val b = textButton(name, 12f) { section = name; renderTracks() }
            b.setPadding(dp(9), dp(8), dp(9), dp(8))
            tabs.addView(b)
        }
        val tabScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs) }
        root.addView(tabScroll, LinearLayout.LayoutParams(-1, dp(48)))

        status = TextView(this).apply {
            text = "YOUR MUSIC"
            textSize = 10f
            letterSpacing = .16f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(8), 0, dp(8))
        }
        root.addView(status)
        list = ListView(this).apply {
            divider = android.graphics.drawable.ColorDrawable(Color.rgb(38, 38, 38))
            dividerHeight = dp(1)
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        }
        adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_2, android.R.id.text1, mutableListOf()) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = super.getView(position, convertView, parent)
                val track = visibleTracks.getOrNull(position)
                row.findViewById<TextView>(android.R.id.text1)?.apply { setTextColor(Color.WHITE); textSize = 14f; text = track?.title ?: "" }
                row.findViewById<TextView>(android.R.id.text2)?.apply { setTextColor(Color.GRAY); textSize = 11f; text = track?.artist ?: "" }
                row.setPadding(dp(4), dp(8), dp(4), dp(8))
                return row
            }
        }
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> playTrack(position) }
        list.setOnItemLongClickListener { _, _, position, _ -> showTrackActions(visibleTracks[position]); true }
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))

        val mini = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(9), dp(8), dp(9))
            setBackgroundColor(Color.rgb(28, 28, 28))
            setOnClickListener { showFullPlayer() }
        }
        val art = TextView(this).apply {
            text = "♫"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.WHITE)
        }
        mini.addView(art, LinearLayout.LayoutParams(dp(42), dp(42)))
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
        miniTitle = TextView(this).apply { text = "Nothing playing"; setTextColor(Color.WHITE); textSize = 13f; maxLines = 1 }
        miniArtist = TextView(this).apply { text = "Choose a song"; setTextColor(Color.GRAY); textSize = 10f; maxLines = 1 }
        info.addView(miniTitle); info.addView(miniArtist)
        mini.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        miniPlay = textButton("▶", 19f) { togglePlayback() }
        mini.addView(miniPlay)
        root.addView(mini, LinearLayout.LayoutParams(-1, dp(62)))

        val bottom = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(7), 0, 0) }
        listOf("⌂\nHome", "▤\nLibrary", "♡\nFavorites", "☷\nPlaylists").forEach { label ->
            val b = TextView(this).apply {
                text = label; gravity = Gravity.CENTER; textSize = 10f; setTextColor(Color.LTGRAY)
                setOnClickListener {
                    section = when (label.substringAfter('\n')) { "Favorites" -> "Favorites"; "Playlists" -> "Playlists"; "Library" -> "Songs"; else -> "Home" }
                    renderTracks()
                }
            }
            bottom.addView(b, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        root.addView(bottom)
        val screen = FrameLayout(this)
        screen.addView(cosmicView, FrameLayout.LayoutParams(-1, -1))
        screen.addView(View(this).apply { setBackgroundColor(0x66000000) }, FrameLayout.LayoutParams(-1, -1))
        screen.addView(root, FrameLayout.LayoutParams(-1, -1))
        setContentView(screen)
    }

    private fun connectPlayback() {
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            if (isFinishing || isDestroyed) return@addListener
            try {
                controller = future.get()
                controller?.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        updateMiniPlayer()
                        if (isPlaying) attachAudioVisualizer() else {
                            cosmicView.setBassLevel(0f, false)
                            expandedCosmicView?.setBassLevel(0f, false)
                        }
                    }
                    override fun onAudioSessionIdChanged(audioSessionId: Int) { attachAudioVisualizer() }
                    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = updateMiniPlayer()
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = updateMiniPlayer()
                })
                updateMiniPlayer()
            } catch (_: Exception) { status.text = "PLAYER CONNECTION FAILED — REOPEN APP" }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun loadLibrary() {
        status.text = "SCANNING YOUR MUSIC…"
        worker.execute {
            val found = mutableListOf<Track>()
            val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DATA)
            try {
                contentResolver.query(collection, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val path = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                        found += Track(cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Unknown track",
                            cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unknown artist",
                            cursor.getString(albumCol)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unknown album",
                            path.substringBeforeLast("/", "Music").substringAfterLast("/"),
                            ContentUris.withAppendedId(collection, id))
                    }
                }
            } catch (_: Exception) {
                runOnUiThread { status.text = "COULDN’T READ MUSIC LIBRARY" }
                return@execute
            }
            runOnUiThread { tracks.clear(); tracks.addAll(found); renderTracks() }
        }
    }

    private fun renderTracks() {
        if (!::adapter.isInitialized) return
        val query = search.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val base = when (section) {
            "Favorites" -> tracks.filter { favorites.contains(key(it)) }
            "Albums" -> tracks.distinctBy { it.album }
            "Artists" -> tracks.distinctBy { it.artist }
            "Folders" -> tracks.distinctBy { it.folder }
            "Playlists" -> emptyList()
            else -> tracks
        }
        visibleTracks.clear()
        visibleTracks.addAll(base.filter { t ->
            val text = if (section == "Albums") t.album else if (section == "Artists") t.artist else if (section == "Folders") t.folder else "${t.title} ${t.artist} ${t.album}"
            query.isEmpty() || text.lowercase(Locale.ROOT).contains(query)
        })
        adapter.clear()
        adapter.addAll(visibleTracks.map { if (section == "Albums") it.album else if (section == "Artists") it.artist else if (section == "Folders") it.folder else it.title })
        adapter.notifyDataSetChanged()
        status.text = when (section) {
            "Playlists" -> "${playlists.size} PLAYLISTS  •  TAP + TO CREATE"
            else -> "${visibleTracks.size} ${section.uppercase(Locale.ROOT)}"
        }
        if (section == "Playlists") showPlaylistRows()
    }

    private fun showPlaylistRows() {
        visibleTracks.clear()
        adapter.clear()
        adapter.addAll(playlists.keys.toList())
        adapter.notifyDataSetChanged()
        list.setOnItemClickListener { _, _, position, _ -> openPlaylist(playlists.keys.elementAtOrNull(position) ?: return@setOnItemClickListener) }
    }

    private fun playTrack(position: Int) {
        val track = visibleTracks.getOrNull(position) ?: return
        val player = controller ?: return Toast.makeText(this, "Player is connecting…", Toast.LENGTH_SHORT).show()
        val queue = if (section == "Playlists") visibleTracks else visibleTracks
        val items = queue.map { t -> MediaItem.Builder().setUri(t.uri).setMediaMetadata(MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist).setAlbumTitle(t.album).build()).build() }
        val start = queue.indexOf(track).coerceAtLeast(0)
        player.setMediaItems(items, start, 0L)
        player.prepare()
        player.play()
        attachAudioVisualizer()
        updateMiniPlayer()
    }

    private fun showFullPlayer() {
        val player = controller ?: return
        val current = player.currentMediaItem?.mediaMetadata
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(24), dp(24), dp(24), dp(24)); setBackgroundColor(BLACK) }
        val close = textButton("⌄", 28f) { }
        close.gravity = Gravity.END
        panel.addView(close, LinearLayout.LayoutParams(-1, dp(40)))
        val cosmicPlayerArt = CosmicBlackHoleView(this)
        expandedCosmicView = cosmicPlayerArt
        cosmicPlayerArt.setBassLevel(bassLevel, player.isPlaying)
        panel.addView(cosmicPlayerArt, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(0, dp(12), 0, dp(26)) })
        val title = TextView(this).apply { text = current?.title ?: "Nothing playing"; textSize = 23f; setTextColor(Color.WHITE); gravity = Gravity.CENTER }
        val artist = TextView(this).apply { text = current?.artist ?: "Choose a song"; textSize = 14f; setTextColor(Color.LTGRAY); gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(18)) }
        panel.addView(title); panel.addView(artist)
        val seek = SeekBar(this).apply { max = player.duration.takeIf { it > 0 }?.toInt() ?: 1000; progress = player.currentPosition.toInt().coerceAtLeast(0) }
        panel.addView(seek)
        val times = TextView(this).apply { text = "${time(player.currentPosition)}                              ${time(player.duration)}"; setTextColor(Color.GRAY); textSize = 11f }
        panel.addView(times)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { if (user) times.text = "${time(p.toLong())}                              ${time(player.duration)}" }
            override fun onStartTrackingTouch(s: SeekBar?) = Unit
            override fun onStopTrackingTouch(s: SeekBar?) { player.seekTo(seek.progress.toLong()) }
        })
        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(12)) }
        controls.addView(textButton("⤨", 22f) { player.shuffleModeEnabled = !player.shuffleModeEnabled })
        controls.addView(textButton("|◀", 23f) { player.seekToPreviousMediaItem() })
        controls.addView(textButton(if (player.isPlaying) "Ⅱ" else "▶", 29f) { if (player.isPlaying) player.pause() else player.play(); showFullPlayerRefresh() })
        controls.addView(textButton("▶|", 23f) { player.seekToNextMediaItem() })
        controls.addView(textButton("↻", 22f) { repeatMode = (repeatMode + 1) % 3; player.repeatMode = repeatMode; Toast.makeText(this, listOf("Repeat off", "Repeat one", "Repeat all")[repeatMode], Toast.LENGTH_SHORT).show() })
        panel.addView(controls)
        val extra = LinearLayout(this).apply { gravity = Gravity.CENTER }
        extra.addView(textButton(if (favorites.contains(player.currentMediaItem?.mediaId ?: "")) "♥ Favorite" else "♡ Favorite", 14f) { toggleCurrentFavorite() })
        extra.addView(textButton("☷ Queue", 14f) { showQueue() })
        extra.addView(textButton("♫ Lyrics", 14f) { showLyrics(title.text.toString(), artist.text.toString()) })
        panel.addView(extra)
        val dialog = AlertDialog.Builder(this).setView(panel).create()
        close.setOnClickListener { dialog.dismiss() }
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.setOnDismissListener { expandedCosmicView = null }
        dialog.show()
        dialog.window?.setLayout(-1, (resources.displayMetrics.heightPixels * .92).toInt())
    }

    private fun showFullPlayerRefresh() { updateMiniPlayer() }

    private fun showTrackActions(track: Track) {
        val actions = arrayOf(if (favorites.contains(key(track))) "Remove from Favorites" else "Add to Favorites", "Add to Playlist", "Play Next", "Song Details")
        AlertDialog.Builder(this).setTitle(track.title).setItems(actions) { _, which ->
            when (which) {
                0 -> { if (!favorites.add(key(track))) favorites.remove(key(track)); saveData(); renderTracks() }
                1 -> choosePlaylist(track)
                2 -> controller?.addMediaItem(MediaItem.fromUri(track.uri))
                3 -> AlertDialog.Builder(this).setMessage("Artist: ${track.artist}\nAlbum: ${track.album}\nFolder: ${track.folder}").setPositiveButton("OK", null).show()
            }
        }.show()
    }

    private fun showCreatePlaylist() {
        val input = EditText(this).apply { hint = "Playlist name"; setTextColor(Color.WHITE) }
        AlertDialog.Builder(this).setTitle("Create playlist").setView(input)
            .setNegativeButton("Cancel", null).setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty() && !playlists.containsKey(name)) { playlists[name] = mutableListOf(); saveData(); section = "Playlists"; renderTracks() }
            }.show()
    }

    private fun choosePlaylist(track: Track) {
        if (playlists.isEmpty()) return showCreatePlaylist()
        val names = playlists.keys.toTypedArray()
        AlertDialog.Builder(this).setTitle("Add to playlist").setItems(names) { _, which ->
            playlists[names[which]]?.add(key(track)); saveData(); Toast.makeText(this, "Added to ${names[which]}", Toast.LENGTH_SHORT).show()
        }.setNeutralButton("New playlist") { _, _ -> showCreatePlaylist() }.show()
    }

    private fun openPlaylist(name: String) {
        val ids = playlists[name].orEmpty()
        visibleTracks.clear()
        visibleTracks.addAll(tracks.filter { ids.contains(key(it)) })
        adapter.clear(); adapter.addAll(visibleTracks.map { it.title }); adapter.notifyDataSetChanged()
        status.text = name.uppercase(Locale.ROOT) + "  •  ${visibleTracks.size} SONGS"
        list.setOnItemClickListener { _, _, position, _ -> playTrack(position) }
    }

    private fun showQueue() {
        val p = controller ?: return
        val names = (0 until p.mediaItemCount).map { p.getMediaItemAt(it).mediaMetadata.title?.toString() ?: "Unknown" }
        AlertDialog.Builder(this).setTitle("Playing queue").setItems(names.toTypedArray()) { _, which -> p.seekTo(which, 0L); p.play() }.setPositiveButton("Done", null).show()
    }

    private fun showLyrics(title: String, artist: String) {
        AlertDialog.Builder(this).setTitle("Lyrics").setMessage("Lyrics for $title — $artist\n\nNo embedded or licensed lyrics were found for this track.").setPositiveButton("OK", null).show()
    }

    private fun toggleCurrentFavorite() {
        val item = controller?.currentMediaItem ?: return
        val id = item.mediaId.ifBlank { item.localConfiguration?.uri?.toString().orEmpty() }
        if (!favorites.add(id)) favorites.remove(id)
        saveData()
        Toast.makeText(this, if (favorites.contains(id)) "Added to Favorites" else "Removed from Favorites", Toast.LENGTH_SHORT).show()
    }

    private fun togglePlayback() {
        controller?.let { if (it.isPlaying) it.pause() else { it.play(); attachAudioVisualizer() } }
        updateMiniPlayer()
    }

    private fun attachAudioVisualizer() {
        if (Build.VERSION.SDK_INT >= 23 && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (!isFinishing) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_VISUALIZER)
            return
        }
        val player = controller ?: return
        val sessionId = PlaybackService.currentAudioSessionId
        if (sessionId == 0) return
        try {
            audioVisualizer?.release()
            val visualizer = Visualizer(sessionId)
            visualizer.captureSize = Visualizer.getCaptureSizeRange()[1]
            visualizer.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(v: Visualizer, waveform: ByteArray, samplingRate: Int) = Unit
                override fun onFftDataCapture(v: Visualizer, fft: ByteArray, samplingRate: Int) {
                    var energy = 0.0
                    val bins = minOf(10, fft.size / 2)
                    for (i in 2 until bins) {
                        val real = fft[i * 2].toInt()
                        val imag = fft[i * 2 + 1].toInt()
                        energy += kotlin.math.sqrt((real * real + imag * imag).toDouble())
                    }
                    bassLevel = (energy / (bins.coerceAtLeast(1) * 105.0)).toFloat().coerceIn(0f, 1f)
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            cosmicView.setBassLevel(bassLevel, player.isPlaying)
                            expandedCosmicView?.setBassLevel(bassLevel, player.isPlaying)
                        }
                    }
                }
            }, Visualizer.getMaxCaptureRate() / 2, false, true)
            visualizer.enabled = true
            audioVisualizer = visualizer
        } catch (_: Exception) {
            cosmicView.setBassLevel(0f, player.isPlaying)
            expandedCosmicView?.setBassLevel(0f, player.isPlaying)
        }
    }

    private fun updateMiniPlayer() {
        val p = controller ?: return
        miniTitle.text = p.mediaMetadata.title?.toString() ?: "Nothing playing"
        miniArtist.text = p.mediaMetadata.artist?.toString() ?: "Choose a song"
        miniPlay.text = if (p.isPlaying) "Ⅱ" else "▶"
    }

    private fun time(ms: Long): String {
        if (ms < 0) return "0:00"
        val seconds = ms / 1000
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    }

    private fun key(track: Track) = track.uri.toString()
    private fun loadSavedData() {
        val prefs = getSharedPreferences("saurabh_music_data", MODE_PRIVATE)
        favorites.addAll(prefs.getStringSet("favorites", emptySet()) ?: emptySet())
        val raw = prefs.getString("playlists", "{}") ?: "{}"
        try {
            val json = JSONObject(raw)
            json.keys().forEach { name ->
                val arr = json.getJSONArray(name)
                playlists[name] = MutableList(arr.length()) { i -> arr.getString(i) }
            }
        } catch (_: Exception) { }
    }

    private fun saveData() {
        val json = JSONObject()
        playlists.forEach { (name, songs) -> json.put(name, JSONArray(songs)) }
        getSharedPreferences("saurabh_music_data", MODE_PRIVATE).edit()
            .putStringSet("favorites", favorites.toSet()).putString("playlists", json.toString()).apply()
    }

    private fun textButton(label: String, size: Float, action: () -> Unit) = Button(this).apply {
        text = label; textSize = size; setTextColor(Color.WHITE)
        setBackgroundColor(Color.TRANSPARENT); isAllCaps = false
        setPadding(dp(8), dp(4), dp(8), dp(4)); setOnClickListener { action() }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_AUDIO && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) loadLibrary()
        else if (requestCode == REQUEST_AUDIO) status.text = "ALLOW MUSIC ACCESS TO SHOW YOUR SONGS"
        if (requestCode == REQUEST_VISUALIZER && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) attachAudioVisualizer()
    }

    override fun onDestroy() {
        handler.removeCallbacks(progressTask)
        audioVisualizer?.release()
        audioVisualizer = null
        controller?.release()
        controller = null
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_AUDIO = 100
        private const val REQUEST_NOTIFICATIONS = 101
        private const val REQUEST_VISUALIZER = 102
        private const val BLACK = 0xFF080808.toInt()
    }
}
