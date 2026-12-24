package com.saurabh.musicplayer

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Shader
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ContentUris
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.*
import android.util.LruCache
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject
import org.json.JSONArray

data class Song(val title: String, val artist: String, val uri: Uri, val online: Boolean = false, val album: String = "Unknown album", val folder: String = "Music")

class MainActivity : Activity() {
    private val songs = mutableListOf<Song>()
    private val favorites = mutableSetOf<String>()
    private val playlists = linkedMapOf<String, MutableSet<String>>()
    private val upNext = mutableListOf<Int>()
    private var playbackVolume = 0.85f
    private val player: MediaPlayer? get() = MusicPlaybackService.instance?.currentPlayer
    private var mediaSession: MediaSessionCompat? = null
    private val equalizer: Equalizer? get() = MusicPlaybackService.instance?.equalizer
    private var repeatMode = 0
    private var current = -1
    private var activeTab = "HOME"
    private var selectedBrowseValue = ""
    private var selectedBrowseType = ""
    private var lastRecordedUri = ""
    private var shuffle = false
    private var sleepEnd = 0L
    private var playbackReceiverRegistered = false
    private val handler = Handler(Looper.getMainLooper())
    // Read embedded album artwork away from the UI thread and reuse decoded bitmaps.
    private val artworkExecutor = Executors.newSingleThreadExecutor()
    private val libraryExecutor = Executors.newSingleThreadExecutor()
    private val artworkCache = object : LruCache<String, Bitmap>(12 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private lateinit var root: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var countView: TextView
    private lateinit var searchInput: EditText
    private lateinit var miniTitle: TextView
    private lateinit var miniArtist: TextView
    private lateinit var miniArt: ImageView
    private lateinit var miniPlay: TextView
    private lateinit var nowProgress: SeekBar
    private lateinit var nowTime: TextView
    private lateinit var nowDuration: TextView
    private lateinit var nowPlay: TextView
    private lateinit var nowCover: ImageView
    private lateinit var nowTitle: TextView
    private lateinit var nowArtist: TextView

    private val bg = Color.rgb(5, 5, 5)
    private val panel = Color.rgb(18, 18, 18)
    private val panel2 = Color.rgb(30, 30, 30)
    private val white = Color.rgb(250, 250, 250)
    private val muted = Color.rgb(155, 155, 155)
    private val gold = Color.rgb(245, 245, 245)
    private val red = Color.rgb(85, 85, 85)
    private val line = Color.rgb(55, 55, 55)
    private val notificationChannel = "saurabh_music_playback"

    companion object { var instance: MainActivity? = null }

    private val progressTick = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && current >= 0 && ::nowProgress.isInitialized && ::nowTime.isInitialized && ::nowDuration.isInitialized) {
                try {
                    nowProgress.max = p.duration.coerceAtLeast(1)
                    nowProgress.progress = p.currentPosition
                    nowTime.text = clock(p.currentPosition)
                    nowDuration.text = clock(p.duration)
                } catch (_: Exception) {}
            }
            if (sleepEnd > 0L) {
                val left = sleepEnd - System.currentTimeMillis()
                if (left <= 0L) {
                    startServiceCommand(MusicPlaybackService.ACTION_PAUSE)
                    miniPlay.text = "▶"
                    nowPlay.text = "▶"
                    sleepEnd = 0L
                    Toast.makeText(this@MainActivity, "Sleep timer finished", Toast.LENGTH_SHORT).show()
                }
            }
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        favorites.addAll(getSharedPreferences("saurabh_music", MODE_PRIVATE).getStringSet("favorites", emptySet()) ?: emptySet())
        loadPlaylists()
        instance = this
        buildHome()
        setupMediaSession()
        registerPlaybackStateReceiver()
        startServiceCommand(MusicPlaybackService.ACTION_RESTORE)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 42)
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) loadSongs()
        else requestPermissions(arrayOf(permission), 41)
        handler.post(progressTick)
    }

    @Deprecated("Legacy activity result is retained for compatibility with the current project")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 73 || resultCode != RESULT_OK || data == null) return
        val picked = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) picked.add(clip.getItemAt(i).uri)
        }
        data.data?.let { if (it !in picked) picked.add(it) }
        val imported = try { JSONArray(getSharedPreferences("saurabh_music", MODE_PRIVATE).getString("imported_uris", "[]")) } catch (_: Exception) { JSONArray() }
        picked.forEach { uri ->
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            if ((0 until imported.length()).none { imported.optString(it) == uri.toString() }) imported.put(uri.toString())
            val name = try {
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            } catch (_: Exception) { null }
            val title = name?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Imported audio"
            if (songs.none { it.uri == uri }) songs.add(Song(title, "Local file", uri))
        }
        getSharedPreferences("saurabh_music", MODE_PRIVATE).edit().putString("imported_uris", imported.toString()).apply()
        renderSongs(searchInput.text.toString())
        Toast.makeText(this, if (picked.isEmpty()) "No audio selected" else "${picked.size} audio file(s) added", Toast.LENGTH_SHORT).show()
    }

    private fun openAudioPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try { startActivityForResult(intent, 73) }
        catch (_: Exception) { Toast.makeText(this, "File picker is unavailable", Toast.LENGTH_SHORT).show() }
    }

    private fun queuedIndices(): List<Int> {
        val explicit = upNext.filter { it in songs.indices && it != current }
        val automatic = songs.indices.filter { it > current && it !in explicit }
        return (explicit + automatic).distinct().take(8)
    }

    private fun addToUpNext(index: Int) {
        if (index !in songs.indices || index == current) return
        upNext.remove(index)
        upNext.add(index)
        if (current in songs.indices) {
            startServiceCommand(MusicPlaybackService.ACTION_QUEUE, serviceQueueIntent(0, orderedPlaybackSongs(current)))
        }
        Toast.makeText(this, "${songs[index].title} added to Up Next", Toast.LENGTH_SHORT).show()
    }

    private fun orderedPlaybackSongs(startIndex: Int): List<Song> {
        if (startIndex !in songs.indices) return songs.toList()
        val priority = listOf(startIndex) + upNext.filter { it in songs.indices && it != startIndex }
        val order = (priority + songs.indices.filter { it !in priority }).distinct()
        return order.map { songs[it] }
    }

    private fun playNextTrack() {
        val next = if (shuffle && songs.size > 1) {
            songs.indices.filter { it != current }.random()
        } else if (upNext.isNotEmpty()) {
            upNext.removeAt(0)
        } else current + 1
        if (next in songs.indices) playAt(next)
        else { miniPlay.text = "▶"; if (::nowPlay.isInitialized) nowPlay.text = "▶"; updateMediaSession(false) }
    }

    override fun onDestroy() {
        handler.removeCallbacks(progressTick)
        if (playbackReceiverRegistered) { try { unregisterReceiver(playbackStateReceiver) } catch (_: Exception) {}; playbackReceiverRegistered = false }
        if (instance === this) instance = null
        artworkExecutor.shutdownNow()
        libraryExecutor.shutdownNow()
        // Keep the current audio alive while the activity is recreated or backgrounded.
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) loadSongs()
        else Toast.makeText(this, "Allow music access to scan songs", Toast.LENGTH_LONG).show()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, radius: Int, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }
    private fun gradient(colors: IntArray, radius: Int) = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply { cornerRadius = dp(radius).toFloat() }
    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color); includeFontPadding = false
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private fun params(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    private fun clock(ms: Int): String {
        val total = (ms / 1000).coerceAtLeast(0)
        return String.format("%d:%02d", total / 60, total % 60)
    }

    private fun buildHome() {
        window.statusBarColor = Color.rgb(5, 5, 5)
        window.navigationBarColor = Color.rgb(10, 10, 10)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(5, 5, 5))
        }

        val scroll = ScrollView(this).apply {
            clipToPadding = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(22), dp(22), dp(28))
        }

        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = params(0, -2, 1f)
        }
        brand.addView(label("SAURABH MUSIC  •  YOUR LIBRARY", 10f, muted, true).apply { letterSpacing = .18f })
        brand.addView(label("Good evening.", 31f, white, true).apply { setPadding(0, dp(7), 0, 0) })
        top.addView(brand)
        val avatar = TextView(this).apply {
            text = "♪"
            textSize = 23f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(gold)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(68, 68, 68), Color.rgb(20, 20, 20))).apply {
                cornerRadius = dp(19).toFloat()
                setStroke(dp(1), Color.rgb(95, 95, 95))
            }
        }
        top.addView(avatar, params(dp(54), dp(54)))
        content.addView(top)

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(22))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(72, 72, 72), Color.rgb(32, 32, 32), Color.rgb(8, 8, 8))).apply {
                cornerRadius = dp(25).toFloat()
                setStroke(dp(1), Color.rgb(88, 88, 88))
            }
            elevation = dp(5).toFloat()
        }
        val heroTop = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val heroText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = params(0, -2, 1f)
        }
        heroText.addView(label("MADE FOR YOUR MOMENTS", 10f, muted, true).apply { letterSpacing = .2f })
        heroText.addView(label("Feel every\nbeat.", 29f, white, true).apply { setPadding(0, dp(9), 0, dp(8)) })
        heroText.addView(label("Every track. One beautiful library.", 11f, muted))
        heroTop.addView(heroText)
        val heroArt = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(makeFallbackArt("Featured music"))
            background = rounded(Color.rgb(28, 30, 42), 20, Color.rgb(116, 80, 55))
            clipToOutline = true
        }
        heroTop.addView(heroArt, params(dp(132), dp(148)))
        hero.addView(heroTop)
        val heroActions = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        val explore = TextView(this).apply {
            text = "OPEN MUSIC LIBRARY   →"
            textSize = 10f
            letterSpacing = .1f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(25, 18, 16))
            background = rounded(gold, 30)
            setPadding(dp(17), dp(12), dp(17), dp(12))
            setOnClickListener { activeTab = "LIBRARY"; rebuildNav() }
        }
        heroActions.addView(explore)
        heroActions.addView(label("  PURE SOUND", 9f, muted, true))
        hero.addView(heroActions)
        val heroParams = params(-1, -2)
        heroParams.topMargin = dp(24)
        content.addView(hero, heroParams)

        val search = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), 0, dp(14), 0)
            background = rounded(Color.rgb(20, 20, 20), 16, Color.rgb(70, 70, 70))
        }
        search.addView(label("⌕", 25f, gold), params(dp(32), -2))
        searchInput = EditText(this).apply {
            hint = "Search songs, artists, albums"
            setHintTextColor(Color.rgb(120, 125, 140))
            setTextColor(white)
            textSize = 13f
            setSingleLine(true)
            background = null
            setPadding(dp(3), 0, 0, 0)
        }
        search.addView(searchInput, params(0, dp(54), 1f))
        val searchParams = params(-1, dp(56))
        searchParams.topMargin = dp(20)
        content.addView(search, searchParams)

        val quickTitle = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(25), 0, dp(13))
        }
        quickTitle.addView(label("QUICK ACCESS", 17f, white, true), params(0, -2, 1f))
        quickTitle.addView(label("SEE ALL  →", 10f, white, true).apply {
            setOnClickListener { activeTab = "LIBRARY"; rebuildNav() }
        })
        content.addView(quickTitle)

        val shortcuts = GridLayout(this).apply {
            columnCount = 2
            useDefaultMargins = false
        }
        val shortcutData = listOf(
            Triple("♫", "All songs", "LIBRARY"),
            Triple("♥", "Your favorites", "FAVORITES"),
            Triple("◷", "Recently played", "RECENT"),
            Triple("↗", "Most played", "MOST_PLAYED"),
            Triple("✧", "Made for you", "RECOMMEND"),
            Triple("✦", "Online radio", "ONLINE")
        )
        shortcutData.forEach { item ->
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(14), dp(10), dp(14))
                background = rounded(Color.rgb(24, 24, 24), 15, Color.rgb(60, 60, 60))
                val symbol = TextView(this@MainActivity).apply {
                    text = item.first
                    textSize = 22f
                    gravity = Gravity.CENTER
                    setTextColor(gold)
                    background = rounded(Color.rgb(48, 48, 48), 11)
                }
                addView(symbol, params(dp(42), dp(42)))
                addView(label(item.second, 11f, white, true).apply { setPadding(dp(10), 0, 0, 0) })
                setOnClickListener {
                    activeTab = item.third
                    if (item.third == "ONLINE") showOnlineDialog() else if (item.third == "RECOMMEND") showRecommendations() else rebuildNav()
                }
            }
            val gp = GridLayout.LayoutParams().apply {
                width = 0
                height = dp(76)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(3), dp(5), dp(5))
            }
            shortcuts.addView(tile, gp)
        }
        content.addView(shortcuts)

        val section = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(25), 0, dp(12))
        }
        section.addView(label("ALL YOUR TRACKS", 17f, white, true), params(0, -2, 1f))
        countView = label("0 TRACKS", 9f, gold, true)
        section.addView(countView)
        content.addView(section)
        val categories = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf("SONGS", "ARTISTS", "ALBUMS", "FOLDERS").forEach { tab ->
            val chip = TextView(this).apply {
                text = tab
                textSize = 9f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(if (activeTab == tab || (tab == "SONGS" && activeTab == "HOME")) bg else muted)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = rounded(if (activeTab == tab || (tab == "SONGS" && activeTab == "HOME")) white else panel2, 18)
                setOnClickListener {
                    activeTab = tab
                    selectedBrowseValue = ""
                    renderSongs(searchInput.text.toString())
                    rebuildNav()
                }
            }
            val lp = params(-2, -2).apply { rightMargin = dp(6) }
            categories.addView(chip, lp)
        }
        val categoryScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(categories) }
        val categoryParams = params(-1, -2).apply { bottomMargin = dp(10) }
        content.addView(categoryScroll, categoryParams)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)
        scroll.addView(content)
        root.addView(scroll, params(-1, 0, 1f))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(7))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(24, 24, 24), Color.rgb(10, 10, 10)))
        }
        val mini = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(7))
            background = rounded(Color.rgb(32, 32, 32), 18, Color.rgb(90, 90, 90))
            setOnClickListener { if (current >= 0) showNowPlaying() }
        }
        miniArt = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = gradient(intArrayOf(red, gold), 12)
            clipToOutline = true
        }
        mini.addView(miniArt, params(dp(45), dp(45)))
        val mi = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), 0, dp(5), 0)
            layoutParams = params(0, -2, 1f)
        }
        miniTitle = label("Choose your first track", 12f, white, true)
        miniArtist = label("YOUR MUSIC COLLECTION", 9f, muted)
        mi.addView(miniTitle)
        mi.addView(miniArtist.apply { setPadding(0, dp(4), 0, 0) })
        mini.addView(mi)
        miniPlay = TextView(this).apply {
            text = "▶"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(gold)
            setOnClickListener { togglePlay() }
        }
        mini.addView(miniPlay, params(dp(42), dp(42)))
        bottom.addView(mini, params(-1, -2))

        val nav = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        nav.addView(navItem("⌂", "Home", "HOME"), params(0, dp(43), 1f))
        nav.addView(navItem("♡", "Favorites", "FAVORITES"), params(0, dp(43), 1f))
        nav.addView(navItem("▦", "Playlists", "PLAYLISTS"), params(0, dp(43), 1f))
        nav.addView(navItem("▤", "Library", "LIBRARY"), params(0, dp(43), 1f))
        nav.addView(navItem("⌁", "Online", "ONLINE"), params(0, dp(43), 1f))
        bottom.addView(nav)
        root.addView(bottom)
        setContentView(root)

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderSongs(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        renderSongs("")
    }

    private fun navItem(symbol: String, name: String, tab: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        val selected = activeTab == tab
        addView(label(symbol, 19f, if (selected) gold else muted, true))
        addView(label(name, 9f, if (selected) gold else muted, selected).apply { setPadding(0, dp(3), 0, 0) })
        setOnClickListener {
            activeTab = tab
            if (tab == "ONLINE") showOnlineDialog() else if (tab == "PLAYLISTS") showPlaylistManager() else renderSongs(searchInput.text.toString())
            rebuildNav()
        }
    }

    private fun rebuildNav() {
        // Keep tab selection reflected in the bottom bar by rebuilding the lightweight screen.
        val query = searchInput.text.toString()
        buildHome()
        searchInput.setText(query)
        renderSongs(query)
    }

    private fun loadSongs() {
        libraryExecutor.execute {
            val loaded = mutableListOf<Song>()
            val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DATA
            )
            try {
                contentResolver.query(
                    collection, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null,
                    "${MediaStore.Audio.Media.DATE_ADDED} DESC"
                )?.use { c ->
                    val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val folderCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                    while (c.moveToNext()) {
                        val id = c.getLong(idCol)
                        val filePath = c.getString(folderCol).orEmpty()
                        val folder = filePath.substringBeforeLast('/', "Music").substringAfterLast('/').ifBlank { "Music" }
                        loaded.add(Song(
                            c.getString(titleCol) ?: "Unknown track",
                            c.getString(artistCol) ?: "Unknown artist",
                            ContentUris.withAppendedId(collection, id),
                            false,
                            c.getString(albumCol) ?: "Unknown album",
                            folder
                        ))
                    }
                }
            } catch (_: Exception) {
                // Fall back to core columns on older MediaStore providers.
                try {
                    val basic = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST)
                    contentResolver.query(collection, basic, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null,
                        "${MediaStore.Audio.Media.DATE_ADDED} DESC")?.use { c ->
                        val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                        val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                        val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                        while (c.moveToNext()) {
                            val id = c.getLong(idCol)
                            loaded.add(Song(c.getString(titleCol) ?: "Unknown track",
                                c.getString(artistCol) ?: "Unknown artist",
                                ContentUris.withAppendedId(collection, id)))
                        }
                    }
                } catch (_: Exception) {}
            }
            // Re-add audio files explicitly imported through the document picker.
            try {
                val imported = JSONArray(getSharedPreferences("saurabh_music", MODE_PRIVATE).getString("imported_uris", "[]"))
                for (i in 0 until imported.length()) {
                    val uri = Uri.parse(imported.optString(i))
                    if (loaded.none { it.uri == uri }) {
                        val name = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                            if (c.moveToFirst()) c.getString(0) else null
                        }
                        loaded.add(Song(name?.substringBeforeLast('.') ?: "Imported audio", "Local file", uri, false, "Imported", "Device files"))
                    }
                }
            } catch (_: Exception) {}
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                songs.clear()
                songs.addAll(loaded)
                renderSongs(searchInput.text.toString())
            }
        }
    }

    private fun visibleSongs(query: String): List<Pair<Int, Song>> {
        val prefs = getSharedPreferences("saurabh_music", MODE_PRIVATE)
        var source = when (activeTab) {
            "FAVORITES" -> songs.withIndex().filter { favorites.contains(it.value.uri.toString()) }
            "RECENT" -> {
                val history = try { JSONArray(prefs.getString("recent_uris", "[]")) } catch (_: Exception) { JSONArray() }
                (0 until history.length()).mapNotNull { i ->
                    val index = songs.indexOfFirst { it.uri.toString() == history.optString(i) }
                    if (index >= 0) songs.withIndex().firstOrNull { it.index == index } else null
                }
            }
            "MOST_PLAYED" -> songs.withIndex().sortedByDescending { prefs.getInt("plays_${it.value.uri}", 0) }
            "GROUP_SONGS" -> songs.withIndex().filter {
                when (selectedBrowseType) {
                    "ARTISTS" -> it.value.artist == selectedBrowseValue
                    "ALBUMS" -> it.value.album == selectedBrowseValue
                    "FOLDERS" -> it.value.folder == selectedBrowseValue
                    else -> true
                }
            }
            else -> songs.withIndex().toList()
        }
        return source.filter {
            it.value.title.contains(query, true) || it.value.artist.contains(query, true) ||
                it.value.album.contains(query, true) || it.value.folder.contains(query, true)
        }.map { it.index to it.value }
    }

    private fun renderGroups(query: String) {
        list.removeAllViews()
        val keyOf: (Song) -> String = when (activeTab) {
            "ARTISTS" -> { song -> song.artist }
            "ALBUMS" -> { song -> song.album }
            else -> { song -> song.folder }
        }
        val groups = songs.groupBy(keyOf).filterKeys { it.contains(query, true) }.toList().sortedBy { it.first.lowercase() }
        countView.text = "${groups.size} ${activeTab}"
        if (groups.isEmpty()) {
            list.addView(label("No ${activeTab.lowercase()} found.", 12f, muted).apply { setPadding(dp(8), dp(20), 0, dp(20)) })
            return
        }
        groups.forEach { (name, tracks) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = rounded(panel, 15, line)
                setOnClickListener {
                    selectedBrowseType = activeTab
                    selectedBrowseValue = name
                    activeTab = "GROUP_SONGS"
                    renderSongs(searchInput.text.toString())
                }
            }
            val art = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true }
            showAlbumArt(tracks.first(), art)
            row.addView(art, params(dp(52), dp(52)))
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0); layoutParams = params(0, -2, 1f) }
            info.addView(label(name, 13f, white, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            info.addView(label("${tracks.size} tracks", 10f, muted).apply { setPadding(0, dp(5), 0, 0) })
            row.addView(info)
            row.addView(label("›", 24f, muted))
            val lp = params(-1, -2).apply { bottomMargin = dp(8) }
            list.addView(row, lp)
        }
    }

    private fun renderSongs(query: String) {
        if (!::list.isInitialized) return
        list.removeAllViews()
        if (activeTab == "ARTISTS" || activeTab == "ALBUMS" || activeTab == "FOLDERS") { renderGroups(query); return }
        val filtered = visibleSongs(query)
        countView.text = "${filtered.size} TRACKS"
        if (filtered.isEmpty()) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(30), dp(20), dp(30))
                background = rounded(Color.rgb(20, 20, 20), 18, Color.rgb(58, 58, 58))
            }
            empty.addView(label("♫", 34f, gold, true))
            val message = when (activeTab) {
                "FAVORITES" -> "Your favorites will appear here."
                else -> "No music found on this device yet."
            }
            empty.addView(label(message, 12f, muted).apply { setPadding(0, dp(10), 0, 0) })
            list.addView(empty)
            return
        }
        filtered.forEachIndexed { pos, pair ->
            val index = pair.first
            val song = pair.second
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(9), dp(9), dp(9))
                background = rounded(
                    if (index == current) Color.rgb(42, 42, 42) else Color.rgb(20, 20, 20),
                    17,
                    if (index == current) Color.rgb(145, 145, 145) else Color.rgb(52, 52, 52)
                )
                setOnClickListener { playAt(index) }
            }
            val art = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = gradient(intArrayOf(Color.rgb(100, 100, 100), Color.rgb(28, 28, 28)), 13)
                clipToOutline = true
            }
            showAlbumArt(song, art)
            card.addView(art, params(dp(62), dp(62)))
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(2), dp(4), dp(2))
                layoutParams = params(0, -2, 1f)
            }
            info.addView(label(song.title, 13f, if (index == current) gold else white, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            info.addView(label(song.artist, 10f, muted).apply { setPadding(0, dp(5), 0, 0); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            if (index == current) {
                info.addView(label("NOW PLAYING", 8f, gold, true).apply { setPadding(0, dp(5), 0, 0); letterSpacing = .12f })
            }
            card.addView(info)
            card.addView(TextView(this).apply {
                text = if (favorites.contains(song.uri.toString())) "♥" else "♡"
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(if (favorites.contains(song.uri.toString())) red else muted)
                setPadding(dp(7), dp(8), dp(7), dp(8))
                setOnClickListener { toggleFavorite(song); renderSongs(searchInput.text.toString()) }
            })
            card.addView(TextView(this).apply {
                text = "•••"
                textSize = 15f
                gravity = Gravity.CENTER
                setTextColor(muted)
                setPadding(dp(7), dp(8), dp(4), dp(8))
                setOnClickListener { showSongOptions(index) }
            })
            val lp = params(-1, -2)
            lp.bottomMargin = dp(9)
            list.addView(card, lp)
        }
    }

    private fun toggleFavorite(song: Song) {
        val key = song.uri.toString()
        if (!favorites.add(key)) favorites.remove(key)
        getSharedPreferences("saurabh_music", MODE_PRIVATE).edit().putStringSet("favorites", favorites.toSet()).apply()
        Toast.makeText(this, if (favorites.contains(key)) "Added to favorites" else "Removed from favorites", Toast.LENGTH_SHORT).show()
    }

    private fun showSongOptions(index: Int) {
        if (index !in songs.indices) return
        val song = songs[index]
        val options = arrayOf(if (favorites.contains(song.uri.toString())) "Remove from Favorites" else "Add to Favorites", "Play now", "Add to Up Next", "Add to Playlist", "Show lyrics")
        AlertDialog.Builder(this).setTitle(song.title).setItems(options) { _, which ->
            when (which) {
                0 -> { toggleFavorite(song); renderSongs(searchInput.text.toString()) }
                1 -> playAt(index)
                2 -> addToUpNext(index)
                3 -> choosePlaylistForSong(song)
                4 -> showLyrics(song)
            }
        }.show()
    }

    private fun recordPlay(song: Song) {
        val prefs = getSharedPreferences("saurabh_music", MODE_PRIVATE)
        val uri = song.uri.toString()
        val count = prefs.getInt("plays_$uri", 0) + 1
        val recent = try { JSONArray(prefs.getString("recent_uris", "[]")) } catch (_: Exception) { JSONArray() }
        val next = JSONArray().put(uri)
        for (i in 0 until recent.length()) {
            val old = recent.optString(i)
            if (old != uri && next.length() < 100) next.put(old)
        }
        prefs.edit().putInt("plays_$uri", count).putString("recent_uris", next.toString()).apply()
        lastRecordedUri = uri
    }

    private fun showRecommendations() {
        if (songs.isEmpty()) {
            Toast.makeText(this, "Add some songs to get recommendations", Toast.LENGTH_SHORT).show()
            return
        }
        val prefs = getSharedPreferences("saurabh_music", MODE_PRIVATE)
        val recent = try { JSONArray(prefs.getString("recent_uris", "[]")) } catch (_: Exception) { JSONArray() }
        val seed = if (recent.length() > 0) songs.firstOrNull { it.uri.toString() == recent.optString(0) } else null
        val sameArtist = if (seed != null) songs.filter { it.artist == seed.artist && it.uri != seed.uri } else emptyList()
        val mostPlayed = songs.sortedByDescending { prefs.getInt("plays_${it.uri}", 0) }
            .filter { it.uri != seed?.uri && !sameArtist.contains(it) }
        val suggestions = (sameArtist + mostPlayed).distinctBy { it.uri }.take(12)
        if (suggestions.isEmpty()) {
            Toast.makeText(this, "Play a few tracks to build your mix", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = suggestions.map { "${it.title}  •  ${it.artist}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("MADE FOR YOU")
            .setItems(labels) { _, which ->
                val index = songs.indexOfFirst { it.uri == suggestions[which].uri }
                if (index >= 0) playAt(index)
            }.setNegativeButton("Close", null).show()
    }

    private fun loadPlaylists() {
        playlists.clear()
        val raw = getSharedPreferences("saurabh_music", MODE_PRIVATE).getString("playlists_json", null) ?: return
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val name = item.optString("name").trim()
                val tracks = item.optJSONArray("tracks") ?: JSONArray()
                if (name.isNotBlank()) {
                    val uris = mutableSetOf<String>()
                    for (j in 0 until tracks.length()) uris.add(tracks.optString(j))
                    playlists[name] = uris
                }
            }
        } catch (_: Exception) { playlists.clear() }
    }

    private fun persistPlaylists() {
        val array = JSONArray()
        playlists.forEach { (name, tracks) ->
            val values = JSONArray()
            tracks.forEach { values.put(it) }
            array.put(JSONObject().put("name", name).put("tracks", values))
        }
        getSharedPreferences("saurabh_music", MODE_PRIVATE).edit().putString("playlists_json", array.toString()).apply()
    }

    private fun createPlaylistDialog(onCreated: ((String) -> Unit)? = null) {
        val input = EditText(this).apply {
            hint = "Playlist name"
            setTextColor(white)
            setHintTextColor(muted)
            setSingleLine(true)
            background = rounded(panel2, 12)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        AlertDialog.Builder(this).setTitle("Create playlist").setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) Toast.makeText(this, "Enter a playlist name", Toast.LENGTH_SHORT).show()
                else if (playlists.containsKey(name)) Toast.makeText(this, "Playlist already exists", Toast.LENGTH_SHORT).show()
                else {
                    playlists[name] = mutableSetOf()
                    persistPlaylists()
                    onCreated?.invoke(name)
                    Toast.makeText(this, "Playlist created", Toast.LENGTH_SHORT).show()
                }
            }.show()
    }

    private fun choosePlaylistForSong(song: Song) {
        val names = playlists.keys.toList()
        val options = names + "＋ Create new playlist"
        AlertDialog.Builder(this).setTitle("Add to playlist").setItems(options.toTypedArray()) { _, which ->
            if (which == names.size) {
                createPlaylistDialog { name ->
                    playlists[name]?.add(song.uri.toString())
                    persistPlaylists()
                }
            } else {
                playlists[names[which]]?.add(song.uri.toString())
                persistPlaylists()
                Toast.makeText(this, "Added to ${names[which]}", Toast.LENGTH_SHORT).show()
            }
        }.setNegativeButton("Cancel", null).show()
    }

    private fun showPlaylistManager() {
        val names = playlists.keys.toList()
        val options = names + "＋ Create new playlist"
        AlertDialog.Builder(this).setTitle("YOUR PLAYLISTS").setItems(options.toTypedArray()) { _, which ->
            if (which == names.size) createPlaylistDialog { showPlaylistManager() }
            else showPlaylistDetails(names[which])
        }.setPositiveButton("Done", null).show()
    }

    private fun showPlaylistDetails(name: String) {
        val uris = playlists[name] ?: return
        val tracks = songs.filter { uris.contains(it.uri.toString()) }
        val options = arrayOf("Play playlist", "Rename playlist", "Delete playlist")
        AlertDialog.Builder(this).setTitle("$name • ${tracks.size} tracks").setItems(options) { _, which ->
            when (which) {
                0 -> {
                    if (tracks.isEmpty()) Toast.makeText(this, "This playlist is empty", Toast.LENGTH_SHORT).show()
                    else {
                        val first = songs.indexOfFirst { it.uri == tracks.first().uri }
                        current = first
                        miniTitle.text = tracks.first().title
                        miniArtist.text = tracks.first().artist
                        showAlbumArt(tracks.first(), miniArt)
                        startServiceCommand(MusicPlaybackService.ACTION_PLAY, serviceQueueIntent(0, tracks))
                    }
                }
                1 -> {
                    val input = EditText(this).apply { setText(name); setTextColor(white); setSingleLine(true) }
                    AlertDialog.Builder(this).setTitle("Rename playlist").setView(input)
                        .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                            val newName = input.text.toString().trim()
                            if (newName.isNotBlank() && newName != name && !playlists.containsKey(newName)) {
                                playlists[newName] = playlists.remove(name) ?: mutableSetOf()
                                persistPlaylists()
                            }
                        }.show()
                }
                2 -> AlertDialog.Builder(this).setTitle("Delete $name?")
                    .setMessage("Songs in your library will not be deleted.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                        playlists.remove(name)
                        persistPlaylists()
                    }.show()
            }
        }.setNegativeButton("Close", null).show()
    }

    private fun startServiceCommand(action: String, configure: (Intent.() -> Unit)? = null) {
        val intent = Intent(this, MusicPlaybackService::class.java).setAction(action)
        configure?.invoke(intent)
        try {
            if (MusicPlaybackService.instance == null && (action == MusicPlaybackService.ACTION_PLAY)) {
                androidx.core.content.ContextCompat.startForegroundService(this, intent)
            } else {
                startService(intent)
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Playback service could not start", Toast.LENGTH_SHORT).show()
        }
    }

    private fun serviceQueueIntent(startIndex: Int, items: List<Song> = songs): (Intent.() -> Unit) = {
        putStringArrayListExtra(MusicPlaybackService.EXTRA_URIS, ArrayList(items.map { it.uri.toString() }))
        putStringArrayListExtra(MusicPlaybackService.EXTRA_TITLES, ArrayList(items.map { it.title }))
        putStringArrayListExtra(MusicPlaybackService.EXTRA_ARTISTS, ArrayList(items.map { it.artist }))
        putIntegerArrayListExtra(MusicPlaybackService.EXTRA_INDICES, ArrayList(items.map { song -> songs.indexOfFirst { it.uri == song.uri } }))
        putExtra(MusicPlaybackService.EXTRA_START_INDEX, startIndex)
        putExtra(MusicPlaybackService.EXTRA_VOLUME, playbackVolume)
        putExtra(MusicPlaybackService.EXTRA_SHUFFLE, shuffle)
        putExtra(MusicPlaybackService.EXTRA_REPEAT, repeatMode)
    }

    private fun playAt(index: Int) {
        if (index !in songs.indices) return
        current = index
        upNext.remove(index)
        val song = songs[index]
        if (lastRecordedUri != song.uri.toString()) recordPlay(song)
        miniTitle.text = song.title
        miniArtist.text = song.artist
        showAlbumArt(song, miniArt)
        renderSongs(searchInput.text.toString())
        startServiceCommand(MusicPlaybackService.ACTION_PLAY, serviceQueueIntent(0, orderedPlaybackSongs(index)))
        miniPlay.text = "Ⅱ"
        if (::nowTitle.isInitialized) updateNowPlaying()
    }

    private fun showAlbumArt(song: Song, target: ImageView) {
        val key = song.uri.toString()
        target.tag = key
        val cached = artworkCache.get(key)
        if (cached != null) {
            target.setImageBitmap(cached)
            return
        }
        target.setImageBitmap(makeFallbackArt(song.title))
        try {
            artworkExecutor.execute {
                var bitmap: Bitmap? = null
                var retriever: MediaMetadataRetriever? = null
                try {
                    retriever = MediaMetadataRetriever()
                    retriever.setDataSource(this, song.uri)
                    val bytes = retriever.embeddedPicture
                    if (bytes != null) {
                        val options = BitmapFactory.Options().apply {
                            inJustDecodeBounds = true
                        }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                        options.inSampleSize = if (options.outWidth > 512 || options.outHeight > 512) 2 else 1
                        options.inJustDecodeBounds = false
                        bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    }
                } catch (_: Exception) {
                } finally {
                    try { retriever?.release() } catch (_: Exception) {}
                }
                val loaded = bitmap
                if (loaded != null) artworkCache.put(key, loaded)
                handler.post {
                    if (!isFinishing && !isDestroyed && target.tag == key) {
                        target.setImageBitmap(loaded ?: makeFallbackArt(song.title))
                    }
                }
            }
        } catch (_: Exception) {
            // Executor may be shutting down while the Activity is closing.
        }
    }

    private fun togglePlay() {
        if (player == null && current < 0) {
            if (songs.isNotEmpty()) playAt(0) else Toast.makeText(this, "Add music to your library first", Toast.LENGTH_SHORT).show()
            return
        }
        startServiceCommand(MusicPlaybackService.ACTION_TOGGLE)
        val playing = player?.isPlaying == true
        miniPlay.text = if (playing) "Ⅱ" else "▶"
        if (::nowPlay.isInitialized) nowPlay.text = if (playing) "Ⅱ" else "▶"
    }

    private fun showNowPlaying() {
        if (current !in songs.indices) return
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(14))
            background = gradient(intArrayOf(Color.rgb(38, 38, 38), bg, Color.rgb(8, 8, 8)), 0)
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val heading = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = params(0, -2, 1f) }
        heading.addView(label("NOW PLAYING", 10f, muted, true).apply { letterSpacing = .16f })
        heading.addView(label("Your music, your moment", 12f, white, true).apply { setPadding(0, dp(5), 0, 0) })
        header.addView(heading)
        header.addView(TextView(this).apply {
            text = "＋ गाने जोड़ें"; textSize = 11f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(bg); gravity = Gravity.CENTER; setPadding(dp(13), dp(10), dp(13), dp(10))
            background = rounded(gold, 24)
            setOnClickListener { openAudioPicker() }
        })
        page.addView(header)

        nowCover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = gradient(intArrayOf(red, gold), 22)
            clipToOutline = true
        }
        showAlbumArt(songs[current], nowCover)
        val coverParams = params(-1, dp(245)).apply { topMargin = dp(18); bottomMargin = dp(18) }
        page.addView(nowCover, coverParams)

        val meta = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val titleColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = params(0, -2, 1f) }
        nowTitle = label(songs[current].title, 21f, white, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        nowArtist = label(songs[current].artist, 12f, muted).apply { setPadding(0, dp(6), 0, 0); maxLines = 1 }
        titleColumn.addView(nowTitle); titleColumn.addView(nowArtist)
        meta.addView(titleColumn)
        val favoriteButton = TextView(this).apply {
            textSize = 25f; gravity = Gravity.CENTER; setPadding(dp(12), dp(5), dp(4), dp(5))
            setOnClickListener {
                toggleFavorite(songs[current])
                text = if (favorites.contains(songs[current].uri.toString())) "♥" else "♡"
                setTextColor(if (favorites.contains(songs[current].uri.toString())) gold else muted)
            }
        }
        favoriteButton.text = if (favorites.contains(songs[current].uri.toString())) "♥" else "♡"
        favoriteButton.setTextColor(if (favorites.contains(songs[current].uri.toString())) gold else muted)
        meta.addView(favoriteButton)
        page.addView(meta)

        nowProgress = SeekBar(this).apply {
            progressTintList = android.content.res.ColorStateList.valueOf(gold)
            thumbTintList = android.content.res.ColorStateList.valueOf(gold)
            max = (player?.duration ?: 1000).coerceAtLeast(1)
            progress = player?.currentPosition ?: 0
        }
        val seekParams = params(-1, dp(34)).apply { topMargin = dp(12) }
        page.addView(nowProgress, seekParams)
        nowProgress.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { if (user) player?.seekTo(p) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        val times = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        nowTime = label(clock(player?.currentPosition ?: 0), 10f, muted)
        nowDuration = label(clock(player?.duration ?: 0), 10f, muted)
        times.addView(nowTime, params(0, -2, 1f)); times.addView(nowDuration)
        page.addView(times)

        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(4)) }
        controls.addView(control("⤨", 21f, if (shuffle) gold else muted) {
            shuffle = !shuffle
            startServiceCommand(MusicPlaybackService.ACTION_MODES) {
                putExtra(MusicPlaybackService.EXTRA_SHUFFLE, shuffle)
                putExtra(MusicPlaybackService.EXTRA_REPEAT, repeatMode)
            }
            Toast.makeText(this@MainActivity, if (shuffle) "Shuffle on" else "Shuffle off", Toast.LENGTH_SHORT).show()
        })
        controls.addView(control("⏮", 25f, white) { if (current > 0) playAt(current - 1) })
        nowPlay = label(if (player?.isPlaying == true) "Ⅱ" else "▶", 24f, bg, true).apply {
            gravity = Gravity.CENTER; background = rounded(gold, 40); setOnClickListener { togglePlay() }
        }
        val playParams = params(dp(62), dp(62)).apply { setMargins(dp(17), 0, dp(17), 0) }
        controls.addView(nowPlay, playParams)
        controls.addView(control("⏭", 25f, white) { playNextTrack() })
        controls.addView(control("↻", 21f, if (repeatMode > 0) gold else muted) {
            repeatMode = (repeatMode + 1) % 3
            startServiceCommand(MusicPlaybackService.ACTION_MODES) {
                putExtra(MusicPlaybackService.EXTRA_SHUFFLE, shuffle)
                putExtra(MusicPlaybackService.EXTRA_REPEAT, repeatMode)
            }
            Toast.makeText(this@MainActivity, listOf("Repeat off", "Repeat one", "Repeat all")[repeatMode], Toast.LENGTH_SHORT).show()
        })
        page.addView(controls)

        val volumeRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
        volumeRow.addView(label("🔈", 13f, muted))
        val volumeSeek = SeekBar(this).apply {
            max = 100; progress = (playbackVolume * 100).toInt()
            progressTintList = android.content.res.ColorStateList.valueOf(gold)
            thumbTintList = android.content.res.ColorStateList.valueOf(gold)
            layoutParams = params(0, dp(30), 1f)
        }
        volumeRow.addView(volumeSeek)
        volumeRow.addView(label("🔊", 13f, muted))
        volumeSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                if (user) {
                    playbackVolume = p / 100f
                    startServiceCommand(MusicPlaybackService.ACTION_VOLUME) { putExtra(MusicPlaybackService.EXTRA_VOLUME, playbackVolume) }
                }
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        page.addView(volumeRow)

        val tools = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(4)) }
        tools.addView(control("EQ", 11f, gold) { showEqualizer() })
        tools.addView(control("LYRICS", 10f, gold) { showLyrics(songs[current]) })
        tools.addView(control("SLEEP", 10f, gold) { showSleepTimer() })
        page.addView(tools)

        val queueHeader = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(8)) }
        queueHeader.addView(label("UP NEXT", 12f, white, true), params(0, -2, 1f))
        val upcoming = queuedIndices()
        queueHeader.addView(label("${upcoming.size} TRACKS", 9f, muted, true))
        page.addView(queueHeader)
        val queueScroll = ScrollView(this).apply { isFillViewport = false; overScrollMode = View.OVER_SCROLL_NEVER }
        val queueList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (upcoming.isEmpty()) {
            queueList.addView(label("Your queue is empty. Add tracks from the library menu.", 11f, muted).apply { setPadding(0, dp(8), 0, dp(8)) })
        } else upcoming.forEach { index ->
            val song = songs[index]
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(6), dp(8), dp(6))
                background = rounded(panel, 12)
                setOnClickListener { playAt(index); dialog.dismiss() }
            }
            val art = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true }
            showAlbumArt(song, art)
            row.addView(art, params(dp(40), dp(40)))
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0); layoutParams = params(0, -2, 1f) }
            info.addView(label(song.title, 11f, white, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            info.addView(label(song.artist, 9f, muted).apply { setPadding(0, dp(3), 0, 0) })
            row.addView(info)
            row.addView(label("＋", 18f, gold).apply { setPadding(dp(10), dp(5), dp(5), dp(5)); setOnClickListener { addToUpNext(index) } })
            val rowParams = params(-1, -2).apply { bottomMargin = dp(6) }
            queueList.addView(row, rowParams)
        }
        queueScroll.addView(queueList)
        page.addView(queueScroll, params(-1, dp(112)))
        page.addView(label("DONE", 10f, muted, true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(9), 0, 0); setOnClickListener { dialog.dismiss() }
        })
        dialog.setContentView(page)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
        dialog.window?.setLayout(-1, -1)
        updateNowPlaying()
    }

    private fun updateNowPlaying() {
        if (!::nowTitle.isInitialized || current !in songs.indices) return
        nowTitle.text = songs[current].title
        nowArtist.text = songs[current].artist
        showAlbumArt(songs[current], nowCover)
    }

    private fun control(symbol: String, size: Float, color: Int, action: () -> Unit) = TextView(this).apply {
        text = symbol; textSize = size; gravity = Gravity.CENTER; setTextColor(color)
        setPadding(dp(8), dp(10), dp(8), dp(10)); setOnClickListener { action() }
    }


    private fun makeFallbackArt(seed: String): Bitmap {
        // Cache the nine bundled covers so rendering a long library does not decode
        // the same large PNG repeatedly on the UI thread.
        val artIndex = Math.floorMod(seed.hashCode(), 9) + 1
        val cacheKey = "fallback:$artIndex"
        artworkCache.get(cacheKey)?.let { return it }
        val assetName = String.format(java.util.Locale.US, "music_art/mono_%02d.png", artIndex)
        try {
            val options = BitmapFactory.Options().apply {
                inSampleSize = 4
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            assets.open(assetName).use { stream ->
                BitmapFactory.decodeStream(stream, null, options)?.let {
                    artworkCache.put(cacheKey, it)
                    return it
                }
            }
        } catch (_: Exception) {
            // Keep the lightweight generated cover as a safe fallback if an asset is unavailable.
        }
        val size = 512
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val shade = 28 + (kotlin.math.abs(seed.hashCode()) % 28)
        paint.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(),
            intArrayOf(Color.rgb(shade, shade, shade), Color.rgb(5, 5, 5)), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        paint.shader = null
        paint.color = Color.argb(35, 255, 255, 255)
        canvas.drawCircle(256f, 250f, 190f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = Color.rgb(205, 205, 205)
        canvas.drawCircle(256f, 250f, 164f, paint)
        canvas.drawCircle(256f, 250f, 145f, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        paint.textSize = 190f
        canvas.drawText("♫", 256f, 315f, paint)
        paint.color = Color.rgb(190, 190, 190)
        paint.textSize = 24f
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        canvas.drawText("MUSIC  •  ${seed.take(18).uppercase()}", 256f, 450f, paint)
        artworkCache.put(cacheKey, bitmap)
        return bitmap
    }

    // Playback MediaSession and notification are owned by MusicPlaybackService.
    private val playbackStateReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val playing = intent?.getBooleanExtra(MusicPlaybackService.EXTRA_PLAYING, false) ?: false
            val index = intent?.getIntExtra(MusicPlaybackService.EXTRA_LIBRARY_INDEX, -1) ?: -1
            val title = intent?.getStringExtra(MusicPlaybackService.EXTRA_TITLE).orEmpty()
            val artist = intent?.getStringExtra(MusicPlaybackService.EXTRA_ARTIST).orEmpty()
            if (index in songs.indices) {
                current = index
                if (playing && lastRecordedUri != songs[index].uri.toString()) recordPlay(songs[index])
                miniTitle.text = songs[index].title
                miniArtist.text = songs[index].artist
                showAlbumArt(songs[index], miniArt)
            } else if (title.isNotBlank()) {
                current = -1
                miniTitle.text = title
                miniArtist.text = artist
                miniArt.setImageBitmap(makeFallbackArt(title))
            }
            miniPlay.text = if (playing) "Ⅱ" else "▶"
            if (::nowPlay.isInitialized) nowPlay.text = miniPlay.text
            if (::nowTitle.isInitialized && current in songs.indices) updateNowPlaying()
        }
    }

    private fun registerPlaybackStateReceiver() {
        val filter = android.content.IntentFilter(MusicPlaybackService.BROADCAST_STATE)
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(playbackStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else {
                @Suppress("DEPRECATION")
                registerReceiver(playbackStateReceiver, filter)
            }
            playbackReceiverRegistered = true
        } catch (_: Exception) { playbackReceiverRegistered = false }
    }

    private fun setupMediaSession() {
        // The service is started on demand when the user selects a track.
    }

    private fun updateMediaSession(playing: Boolean, titleOverride: String? = null, artistOverride: String? = null) {
        // The service publishes the authoritative playback state and notification.
        miniPlay.text = if (playing) "Ⅱ" else "▶"
        if (::nowPlay.isInitialized) nowPlay.text = miniPlay.text
    }

    private fun showPlaybackNotification(title: String, artist: String, art: Bitmap, playing: Boolean) {
        // Notification is generated by the foreground playback service.
    }

    fun handleNotificationAction(action: String?) {
        when (action) {
            "com.saurabh.musicplayer.PREVIOUS" -> startServiceCommand(MusicPlaybackService.ACTION_PREVIOUS)
            "com.saurabh.musicplayer.NEXT" -> startServiceCommand(MusicPlaybackService.ACTION_NEXT)
            "com.saurabh.musicplayer.PLAY_PAUSE" -> startServiceCommand(MusicPlaybackService.ACTION_TOGGLE)
        }
    }

    private fun showLyrics(song: Song) {
        val saved = getSharedPreferences("saurabh_music", MODE_PRIVATE)
            .getString("lyrics_${song.uri}", "").orEmpty()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
        }
        val status = label(if (saved.isBlank()) "Looking for lyrics online…" else "Saved lyrics", 11f, muted, true)
        page.addView(status)
        val lyricsView = TextView(this).apply {
            text = saved.ifBlank { "Lyrics haven't been loaded yet. Tap “Find lyrics online” to search by artist and song title." }
            textSize = 15f
            setTextColor(white)
            setLineSpacing(dp(5).toFloat(), 1f)
            setPadding(0, dp(14), 0, dp(14))
            gravity = Gravity.TOP
        }
        val scroll = ScrollView(this).apply {
            addView(lyricsView)
            layoutParams = params(-1, dp(300))
        }
        page.addView(scroll)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Lyrics • ${song.title}")
            .setView(page)
            .setPositiveButton("Edit / Save", null)
            .setNeutralButton("Find lyrics online", null)
            .setNegativeButton("Close", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                fetchLyrics(song, lyricsView, status)
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val editor = EditText(this).apply {
                    setText(lyricsView.text)
                    setTextColor(white)
                    setHintTextColor(muted)
                    minLines = 8
                    gravity = Gravity.TOP
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    background = rounded(panel2, 12)
                }
                AlertDialog.Builder(this).setTitle("Edit lyrics").setView(editor)
                    .setPositiveButton("Save") { _, _ ->
                        val text = editor.text.toString()
                        getSharedPreferences("saurabh_music", MODE_PRIVATE).edit()
                            .putString("lyrics_${song.uri}", text).apply()
                        lyricsView.text = text
                        status.text = "Saved lyrics"
                    }.setNegativeButton("Cancel", null).show()
            }
        }
        dialog.show()
        if (saved.isBlank()) fetchLyrics(song, lyricsView, status)
    }

    private fun fetchLyrics(song: Song, target: TextView, status: TextView) {
        status.text = "Searching lyrics…"
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val artist = URLEncoder.encode(song.artist, "UTF-8")
                val title = URLEncoder.encode(song.title, "UTF-8")
                connection = (URL("https://api.lyrics.ovh/v1/$artist/$title").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                val response = if (connection.responseCode in 200..299) {
                    connection.inputStream.bufferedReader().use { it.readText() }
                } else ""
                val lyrics = if (response.isNotBlank()) JSONObject(response).optString("lyrics", "") else ""
                handler.post {
                    if (lyrics.isNotBlank()) {
                        target.text = lyrics
                        status.text = "Lyrics found online"
                        getSharedPreferences("saurabh_music", MODE_PRIVATE).edit()
                            .putString("lyrics_${song.uri}", lyrics).apply()
                    } else {
                        target.text = "Lyrics weren't found for this track. You can use Edit / Save to add them manually."
                        status.text = "No lyrics found"
                    }
                }
            } catch (_: Exception) {
                handler.post {
                    target.text = "Couldn't connect to the lyrics service. Check your internet, then try again or add lyrics with Edit / Save."
                    status.text = "Lyrics unavailable"
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun showSleepTimer() {
        val options = arrayOf("15 minutes", "30 minutes", "45 minutes", "60 minutes", "Turn off timer")
        AlertDialog.Builder(this).setTitle("Sleep timer").setItems(options) { _, which ->
            val minutes = when (which) { 0 -> 15; 1 -> 30; 2 -> 45; 3 -> 60; else -> 0 }
            sleepEnd = if (minutes == 0) 0L else System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(minutes.toLong())
            Toast.makeText(this, if (minutes == 0) "Sleep timer off" else "Music will stop in $minutes minutes", Toast.LENGTH_SHORT).show()
        }.show()
    }

    private fun showEqualizer() {
        val eq = equalizer
        if (eq == null) { Toast.makeText(this, "Start playing a song first to use Equalizer", Toast.LENGTH_SHORT).show(); return }
        val bands = eq.numberOfBands.toInt()
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(8)) }
        val bass = MusicPlaybackService.instance?.bassBoost
        val bassToggle = Switch(this).apply {
            text = "Bass Boost"
            setTextColor(white)
            isChecked = bass?.enabled == true
            setOnCheckedChangeListener { _, enabled -> try { bass?.enabled = enabled } catch (_: Exception) {} }
        }
        layout.addView(bassToggle)
        for (i in 0 until bands) {
            val range = eq.getBandLevelRange()
            val seek = SeekBar(this).apply { max = (range[1] - range[0]).toInt(); progress = (eq.getBandLevel(i.toShort()).toInt() - range[0]).coerceIn(0, max) }
            layout.addView(label("Band ${i + 1}", 11f, gold)); layout.addView(seek)
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { if (user) eq.setBandLevel(i.toShort(), (p + range[0]).toShort()) }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        AlertDialog.Builder(this).setTitle("Equalizer").setView(layout).setPositiveButton("Done", null).show()
    }

    private fun showOnlineDialog() {
        val stationContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(label("Loading stations…", 13f, muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(24), 0, dp(24)) })
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("ONLINE RADIO")
            .setMessage("Free public radio directory • India stations")
            .setView(ScrollView(this).apply { addView(stationContainer) })
            .setNegativeButton("Close", null)
            .setNeutralButton("Add stream URL", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                dialog.dismiss()
                showManualStreamDialog()
            }
        }
        dialog.show()
        loadIndianRadioStations(dialog, stationContainer)
    }

    private fun showManualStreamDialog() {
        val url = EditText(this).apply {
            hint = "https://example.com/audio.mp3"; setSingleLine(true); setTextColor(white); setHintTextColor(muted)
            background = rounded(panel2, 12); setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val title = EditText(this).apply { hint = "Station / stream name"; setSingleLine(true); setTextColor(white); setHintTextColor(muted); background = rounded(panel2, 12); setPadding(dp(12), dp(12), dp(12), dp(12)) }
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0); addView(title); addView(url, params(-1, dp(52)).apply { topMargin = dp(10) }) }
        AlertDialog.Builder(this).setTitle("Add online stream").setMessage("Use a direct audio stream supplied by the station or its rights holder.")
            .setView(form).setPositiveButton("Play stream") { _, _ ->
                val link = url.text.toString().trim()
                if (link.startsWith("https://") || link.startsWith("http://")) {
                    val stream = Song(title.text.toString().ifBlank { "Online Stream" }, "Internet audio", Uri.parse(link), true)
                    playOnline(stream)
                } else Toast.makeText(this, "Enter a valid http or https stream URL", Toast.LENGTH_LONG).show()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun loadIndianRadioStations(dialog: AlertDialog, stationContainer: LinearLayout) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val endpoint = "https://de1.api.radio-browser.info/json/stations/search?country=India&hidebroken=true&order=clickcount&reverse=true&limit=30"
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10000
                    readTimeout = 12000
                    setRequestProperty("User-Agent", "SaurabhMusicPlayer/1.0")
                    setRequestProperty("Accept", "application/json")
                }
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val json = org.json.JSONArray(body)
                val stations = ArrayList<Triple<String, String, String>>()
                for (i in 0 until json.length()) {
                    val item = json.optJSONObject(i) ?: continue
                    val name = item.optString("name").trim()
                    val stream = item.optString("url_resolved").ifBlank { item.optString("url") }.trim()
                    val homepage = item.optString("homepage").trim()
                    if (name.isNotBlank() && (stream.startsWith("https://") || stream.startsWith("http://"))) {
                        stations.add(Triple(name, stream, homepage))
                    }
                }
                handler.post {
                    if (isFinishing || isDestroyed || !dialog.isShowing) return@post
                    stationContainer.removeAllViews()
                    stationContainer.addView(label("INDIA • LIVE RADIO", 10f, muted, true).apply { setPadding(0, 0, 0, dp(10)) })
                    if (stations.isEmpty()) {
                        stationContainer.addView(label("No stations are available right now. Check your internet or add a stream URL manually.", 13f, white).apply { setPadding(0, dp(18), 0, dp(18)) })
                    } else {
                        stations.forEachIndexed { index, station ->
                            val row = LinearLayout(this).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                setPadding(dp(10), dp(12), dp(10), dp(12))
                                background = rounded(if (index % 2 == 0) panel else panel2, 12)
                                val info = LinearLayout(this@MainActivity).apply {
                                    orientation = LinearLayout.VERTICAL
                                    layoutParams = params(0, -2, 1f)
                                }
                                info.addView(label(station.first, 14f, white, true))
                                info.addView(label("INDIA • INTERNET RADIO", 9f, muted).apply { setPadding(0, dp(4), 0, 0) })
                                addView(info)
                                addView(label("▶", 18f, white, true).apply { setPadding(dp(12), 0, dp(4), 0) })
                                setOnClickListener {
                                    dialog.dismiss()
                                    playOnline(Song(station.first, "Online radio • India", Uri.parse(station.second), true))
                                }
                            }
                            val lp = params(-1, -2).apply { bottomMargin = dp(7) }
                            stationContainer.addView(row, lp)
                        }
                    }

                }
            } catch (_: Exception) {
                handler.post {
                    if (isFinishing || isDestroyed || !dialog.isShowing) return@post
                    stationContainer.removeAllViews()
                    stationContainer.addView(label("Couldn't load the radio directory. Check your internet and try again, or add a stream URL manually.", 13f, white).apply { setPadding(0, dp(16), 0, dp(12)) })
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun playOnline(song: Song) {
        current = -1
        miniTitle.text = song.title
        miniArtist.text = "ONLINE STREAM"
        miniArt.setImageBitmap(makeFallbackArt(song.title))
        startServiceCommand(MusicPlaybackService.ACTION_PLAY, serviceQueueIntent(0, listOf(song)))
        miniPlay.text = "Ⅱ"
        Toast.makeText(this, "Connecting to stream…", Toast.LENGTH_SHORT).show()
    }
}

class MusicControlReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        MainActivity.instance?.handleNotificationAction(intent.action)
    }
}
