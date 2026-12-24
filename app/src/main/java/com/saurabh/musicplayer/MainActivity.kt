package com.saurabh.musicplayer

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.*

data class Song(val title: String, val artist: String, val uri: Uri)

class MainActivity : Activity() {
    private val songs = mutableListOf<Song>()
    private var player: MediaPlayer? = null
    private var current = -1

    private lateinit var titleView: TextView
    private lateinit var artistView: TextView
    private lateinit var playButton: TextView
    private lateinit var seek: SeekBar
    private lateinit var albumArtView: ImageView
    private lateinit var list: LinearLayout
    private lateinit var countView: TextView
    private lateinit var searchInput: EditText

    private val bg = Color.rgb(13, 13, 15)
    private val surface = Color.rgb(29, 29, 32)
    private val muted = Color.rgb(160, 160, 166)
    private val accent = Color.rgb(250, 65, 78)
    private val white = Color.WHITE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        buildUi()
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) loadSongs()
        else requestPermissions(arrayOf(permission), 41)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) loadSongs()
        else Toast.makeText(this, "Music permission is needed", Toast.LENGTH_LONG).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    private fun gradient(colors: IntArray, radius: Int): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply { cornerRadius = dp(radius).toFloat() }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
            includeFontPadding = false
        }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(16), dp(22), dp(12))
            setBackgroundColor(bg)
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        brand.addView(label("SAURABH MUSIC", 11f, accent, true).apply { letterSpacing = .2f })
        brand.addView(label("Listen Now", 29f, white, true).apply { setPadding(0, dp(5), 0, 0) })
        val profile = TextView(this).apply {
            text = "S"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(white)
            background = gradient(intArrayOf(Color.rgb(245, 91, 91), Color.rgb(165, 35, 55)), 30)
        }
        top.addView(brand)
        top.addView(profile, LinearLayout.LayoutParams(dp(46), dp(46)))
        root.addView(top)

        searchInput = EditText(this).apply {
            hint = "Search songs or artists"
            setHintTextColor(Color.rgb(135, 135, 142))
            setTextColor(white)
            textSize = 14f
            singleLine = true
            background = rounded(surface, 14)
            setPadding(dp(16), 0, dp(16), 0)
        }
        val searchParams = LinearLayout.LayoutParams(-1, dp(50))
        searchParams.topMargin = dp(22)
        root.addView(searchInput, searchParams)

        val section = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(24), 0, dp(12))
        }
        section.addView(label("Recently Added", 19f, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        countView = label("0 SONGS", 10f, muted, true)
        section.addView(countView)
        root.addView(section)

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            clipToPadding = false
            addView(list)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val playerPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(12))
            background = gradient(intArrayOf(Color.rgb(67, 27, 34), Color.rgb(34, 25, 29), Color.rgb(25, 25, 28)), 22)
        }

        val nowPlaying = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        albumArtView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = gradient(intArrayOf(Color.rgb(255, 104, 105), Color.rgb(139, 34, 55)), 13)
            setImageDrawable(android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(255, 104, 105), Color.rgb(139, 34, 55))
            ).apply { cornerRadius = dp(13).toFloat() })
            clipToOutline = true
        }
        nowPlaying.addView(albumArtView, LinearLayout.LayoutParams(dp(58), dp(58)))
        val songInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        titleView = label("Choose a song", 15f, white, true)
        artistView = label("Your music library", 12f, muted)
        songInfo.addView(titleView)
        songInfo.addView(artistView.apply { setPadding(0, dp(5), 0, 0) })
        nowPlaying.addView(songInfo)
        nowPlaying.addView(TextView(this).apply {
            text = "•••"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(muted)
        }, LinearLayout.LayoutParams(dp(32), dp(44)))
        playerPanel.addView(nowPlaying)

        seek = SeekBar(this).apply {
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(white)
            progressBackgroundTintList = ColorStateList.valueOf(Color.rgb(100, 75, 79))
        }
        val seekParams = LinearLayout.LayoutParams(-1, dp(28))
        seekParams.topMargin = dp(7)
        playerPanel.addView(seek, seekParams)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { if (user) player?.seekTo(p) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) }
        controls.addView(control("⏮", 23f) { playAt(current - 1) })
        playButton = TextView(this).apply {
            text = "▶"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(white)
            background = rounded(accent, 40)
            setOnClickListener { togglePlay() }
        }
        val playParams = LinearLayout.LayoutParams(dp(52), dp(52))
        playParams.setMargins(dp(24), 0, dp(24), 0)
        controls.addView(playButton, playParams)
        controls.addView(control("⏭", 23f) { playAt(current + 1) })
        playerPanel.addView(controls)

        val panelParams = LinearLayout.LayoutParams(-1, -2)
        panelParams.topMargin = dp(14)
        root.addView(playerPanel, panelParams)
        setContentView(root)

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { renderSongs(s?.toString().orEmpty()) }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun control(symbol: String, size: Float, action: () -> Unit) = TextView(this).apply {
        text = symbol
        textSize = size
        gravity = Gravity.CENTER
        setTextColor(white)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setOnClickListener { action() }
    }

    private fun loadSongs() {
        songs.clear()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST)
        contentResolver.query(collection, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.TITLE} ASC")?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                songs.add(Song(c.getString(titleCol) ?: "Unknown", c.getString(artistCol) ?: "Unknown artist", ContentUris.withAppendedId(collection, id)))
            }
        }
        renderSongs(searchInput.text.toString())
    }

    private fun renderSongs(query: String) {
        list.removeAllViews()
        val filtered = songs.withIndex().filter {
            it.value.title.contains(query, true) || it.value.artist.contains(query, true)
        }
        countView.text = "${filtered.size} SONGS"
        if (filtered.isEmpty()) {
            list.addView(label(if (songs.isEmpty()) "No music found. Add audio files to your phone." else "No matching songs found.", 13f, muted).apply {
                setPadding(dp(4), dp(24), dp(4), dp(24))
            })
            return
        }
        filtered.forEachIndexed { position, indexed ->
            val song = indexed.value
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(11), dp(2), dp(11))
                setOnClickListener { playAt(indexed.index) }
            }
            val art = TextView(this).apply {
                text = "♫"
                textSize = 19f
                gravity = Gravity.CENTER
                setTextColor(if (indexed.index == current) accent else Color.rgb(220, 220, 224))
                background = rounded(Color.rgb(39, 39, 43), 11)
            }
            row.addView(art, LinearLayout.LayoutParams(dp(46), dp(46)))
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            info.addView(label(song.title, 14f, if (indexed.index == current) accent else white, true))
            info.addView(label(song.artist, 12f, muted).apply { setPadding(0, dp(5), 0, 0) })
            row.addView(info)
            row.addView(label("•••", 15f, muted).apply { gravity = Gravity.CENTER })
            list.addView(row)
            if (position < filtered.lastIndex) {
                list.addView(View(this).apply { setBackgroundColor(Color.rgb(43, 43, 47)) }, LinearLayout.LayoutParams(-1, dp(1)))
            }
        }
    }

    private fun playAt(index: Int) {
        if (index !in songs.indices) return
        player?.release()
        player = null
        current = index
        titleView.text = songs[index].title
        artistView.text = songs[index].artist
        showAlbumArt(songs[index])
        renderSongs(searchInput.text.toString())
        try {
            player = MediaPlayer().apply {
                setDataSource(this@MainActivity, songs[index].uri)
                setOnPreparedListener { mp ->
                    mp.start()
                    playButton.text = "Ⅱ"
                    seek.max = mp.duration
                    updateProgress()
                }
                setOnCompletionListener {
                    if (current < songs.lastIndex) playAt(current + 1) else playButton.text = "▶"
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Cannot play this file", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAlbumArt(song: Song) {
        try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(this, song.uri)
            val bytes = retriever.embeddedPicture
            retriever.release()
            if (bytes != null) {
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                albumArtView.setImageBitmap(bitmap)
                albumArtView.clearColorFilter()
            } else {
                albumArtView.setImageResource(android.R.drawable.ic_media_play)
                albumArtView.setColorFilter(white)
            }
        } catch (_: Exception) {
            albumArtView.setImageResource(android.R.drawable.ic_media_play)
            albumArtView.setColorFilter(white)
        }
    }

    private fun togglePlay() {
        val p = player
        if (p == null) {
            if (songs.isNotEmpty()) playAt(0)
            return
        }
        if (p.isPlaying) {
            p.pause()
            playButton.text = "▶"
        } else {
            p.start()
            playButton.text = "Ⅱ"
            updateProgress()
        }
    }

    private fun updateProgress() {
        val p = player ?: return
        if (p.isPlaying) {
            seek.progress = p.currentPosition
            seek.postDelayed({ updateProgress() }, 500)
        }
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
