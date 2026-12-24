package com.saurabh.musicplayer

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.ContentUris
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.Window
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
    private lateinit var miniTitle: TextView
    private lateinit var miniArtist: TextView
    private lateinit var miniArt: ImageView
    private lateinit var miniPlay: TextView

    private val bg = Color.rgb(248, 248, 250)
    private val white = Color.WHITE
    private val ink = Color.rgb(24, 24, 28)
    private val muted = Color.rgb(132, 132, 140)
    private val accent = Color.rgb(226, 35,  sixty())
    private val line = Color.rgb(237, 237, 241)

    private fun sixty() = 60

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = white
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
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

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun gradient(colors: IntArray, radius: Int) = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply { cornerRadius = dp(radius).toFloat() }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        includeFontPadding = false
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply { clipToPadding = false; isFillViewport = false }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(18))
        }

        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
        val greeting = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        greeting.addView(label("SAURABH MUSIC", 10f, accent, true).apply { letterSpacing = .18f })
        greeting.addView(label("Listen Now", 30f, ink, true).apply { setPadding(0, dp(5), 0, 0) })
        top.addView(greeting)
        top.addView(TextView(this).apply {
            text = "S"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(white)
            background = gradient(intArrayOf(Color.rgb(255, 105, 112), Color.rgb(207, 28, 69)), 30)
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        content.addView(top)

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = gradient(intArrayOf(Color.rgb(255, 105, 112), Color.rgb(206, 28, 68), Color.rgb(116, 25, 68)), 24)
        }
        hero.addView(label("YOUR MUSIC. YOUR MOMENT.", 10f, Color.rgb(255, 229, 232), true).apply { letterSpacing = .12f })
        hero.addView(label("A little more\nbeautiful.", 27f, white, true).apply { setPadding(0, dp(10), 0, dp(8)) })
        hero.addView(label("All your favourite songs, in one place.", 12f, Color.rgb(255, 232, 235)))
        val heroParams = LinearLayout.LayoutParams(-1, -2)
        heroParams.topMargin = dp(22)
        content.addView(hero, heroParams)

        val searchWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(white, 15)
            setPadding(dp(14), 0, dp(14), 0)
            elevation = dp(1).toFloat()
        }
        searchWrap.addView(label("⌕", 25f, muted), LinearLayout.LayoutParams(dp(30), -2))
        searchInput = EditText(this).apply {
            hint = "Search songs, artists"
            setHintTextColor(Color.rgb(160, 160, 168))
            setTextColor(ink)
            textSize = 14f
            singleLine = true
            background = null
            setPadding(dp(4), 0, 0, 0)
        }
        searchWrap.addView(searchInput, LinearLayout.LayoutParams(0, dp(52), 1f))
        val searchParams = LinearLayout.LayoutParams(-1, dp(54))
        searchParams.topMargin = dp(18)
        content.addView(searchWrap, searchParams)

        val section = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(26), 0, dp(13))
        }
        section.addView(label("Recently Added", 21f, ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        countView = label("0 SONGS", 10f, muted, true)
        section.addView(countView)
        content.addView(section)

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(white)
            setPadding(dp(14), dp(8), dp(14), dp(7))
            elevation = dp(12).toFloat()
        }
        val mini = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(7), dp(10), dp(7))
            background = rounded(Color.rgb(247, 237, 239), 14)
            setOnClickListener { if (current >= 0) showNowPlaying() }
        }
        miniArt = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = gradient(intArrayOf(255, 90, 111), 10); clipToOutline = true }
        mini.addView(miniArt, LinearLayout.LayoutParams(dp(42), dp(42)))
        val miniInfo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(8), 0); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        miniTitle = label("Choose a song", 13f, ink, true)
        miniArtist = label("Your music library", 11f, muted)
        miniInfo.addView(miniTitle)
        miniInfo.addView(miniArtist.apply { setPadding(0, dp(4), 0, 0) })
        mini.addView(miniInfo)
        miniPlay = TextView(this).apply {
            text = "▶"
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(accent)
            setOnClickListener { togglePlay() }
        }
        mini.addView(miniPlay, LinearLayout.LayoutParams(dp(42), dp(42)))
        bottom.addView(mini, LinearLayout.LayoutParams(-1, -2))

        val nav = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }
        nav.addView(navItem("♫", "Listen", true), LinearLayout.LayoutParams(0, dp(43), 1f))
        nav.addView(navItem("◉", "Browse", false), LinearLayout.LayoutParams(0, dp(43), 1f))
        nav.addView(navItem("▤", "Library", false), LinearLayout.LayoutParams(0, dp(43), 1f))
        bottom.addView(nav)
        root.addView(bottom)
        setContentView(root)

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { renderSongs(s?.toString().orEmpty()) }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun navItem(symbol: String, name: String, selected: Boolean) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(label(symbol, 19f, if (selected) accent else muted, true))
        addView(label(name, 9f, if (selected) accent else muted, selected).apply { setPadding(0, dp(3), 0, 0) })
    }

    private fun loadSongs() {
        songs.clear()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST)
        contentResolver.query(collection, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.DATE_ADDED} DESC")?.use { c ->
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
        val filtered = songs.withIndex().filter { it.value.title.contains(query, true) || it.value.artist.contains(query, true) }
        countView.text = "${filtered.size} SONGS"
        if (filtered.isEmpty()) {
            list.addView(label(if (songs.isEmpty()) "No music found. Add audio files to your phone." else "No matching songs found.", 13f, muted).apply { setPadding(dp(4), dp(24), dp(4), dp(24)) })
            return
        }
        filtered.forEachIndexed { position, indexed ->
            val song = indexed.value
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(9), dp(2), dp(9))
                setOnClickListener { playAt(indexed.index) }
            }
            val art = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = gradient(intArrayOf(Color.rgb(255, 111, 122), Color.rgb(138, 42, 80)), 12)
                clipToOutline = true
                setImageResource(android.R.drawable.ic_media_play)
                setColorFilter(white)
            }
            row.addView(art, LinearLayout.LayoutParams(dp(52), dp(52)))
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(13), 0, dp(8), 0); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
            info.addView(label(song.title, 14f, if (indexed.index == current) accent else ink, true))
            info.addView(label(song.artist, 12f, muted).apply { setPadding(0, dp(5), 0, 0) })
            row.addView(info)
            row.addView(label(if (indexed.index == current && player?.isPlaying == true) "♫" else "···", 17f, if (indexed.index == current) accent else muted).apply { gravity = Gravity.CENTER; setPadding(dp(8), 0, dp(4), 0) })
            list.addView(row)
            if (position < filtered.lastIndex) list.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, dp(1)))
        }
    }

    private fun playAt(index: Int) {
        if (index !in songs.indices) return
        player?.release()
        player = null
        current = index
        titleView.text = songs[index].title
        artistView.text = songs[index].artist
        miniTitle.text = songs[index].title
        miniArtist.text = songs[index].artist
        showAlbumArt(songs[index], miniArt)
        renderSongs(searchInput.text.toString())
        try {
            player = MediaPlayer().apply {
                setDataSource(this@MainActivity, songs[index].uri)
                setOnPreparedListener { mp ->
                    mp.start()
                    miniPlay.text = "Ⅱ"
                    seek.max = mp.duration
                    updateProgress()
                }
                setOnCompletionListener { if (current < songs.lastIndex) playAt(current + 1) else miniPlay.text = "▶" }
                prepareAsync()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Cannot play this file", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAlbumArt(song: Song, target: ImageView) {
        try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(this, song.uri)
            val bytes = retriever.embeddedPicture
            retriever.release()
            if (bytes != null) target.setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            else { target.setImageResource(android.R.drawable.ic_media_play); target.setColorFilter(white) }
        } catch (_: Exception) {
            target.setImageResource(android.R.drawable.ic_media_play)
            target.setColorFilter(white)
        }
    }

    private fun showNowPlaying() {
        if (current !in songs.indices) return
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(26), dp(28), dp(26), dp(24))
            background = gradient(intArrayOf(Color.rgb(255, 239, 241), Color.rgb(250, 250, 252)), 0)
        }
        page.addView(label("NOW PLAYING", 10f, accent, true).apply { letterSpacing = .18f })
        val cover = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = rounded(Color.rgb(225, 80, 100), 22); clipToOutline = true }
        showAlbumArt(songs[current], cover)
        val coverParams = LinearLayout.LayoutParams(-1, dp(300))
        coverParams.topMargin = dp(26)
        page.addView(cover, coverParams)
        page.addView(label(songs[current].title, 23f, ink, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(26), 0, dp(7)) })
        page.addView(label(songs[current].artist, 14f, muted).apply { gravity = Gravity.CENTER })
        val progress = SeekBar(this).apply { progressTintList = ColorStateList.valueOf(accent); thumbTintList = ColorStateList.valueOf(accent); max = player?.duration ?: 1000; this.progress = player?.currentPosition ?: 0 }
        val progressParams = LinearLayout.LayoutParams(-1, dp(38)); progressParams.topMargin = dp(22)
        page.addView(progress, progressParams)
        progress.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { if (user) player?.seekTo(p) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(8)) }
        controls.addView(control("⏮", 28f) { playAt(current - 1) })
        val bigPlay = TextView(this).apply {
            text = if (player?.isPlaying == true) "Ⅱ" else "▶"
            textSize = 24f; gravity = Gravity.CENTER; setTextColor(white); background = rounded(accent, 40)
            setOnClickListener { togglePlay(); text = if (player?.isPlaying == true) "Ⅱ" else "▶" }
        }
        val bp = LinearLayout.LayoutParams(dp(66), dp(66)); bp.setMargins(dp(32), 0, dp(32), 0)
        controls.addView(bigPlay, bp)
        controls.addView(control("⏭", 28f) { playAt(current + 1) })
        page.addView(controls)
        page.addView(label("DONE", 12f, accent, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, 0); setOnClickListener { dialog.dismiss() } })
        dialog.setContentView(page)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(-1, -1)
        dialog.show()
        dialog.window?.setLayout(-1, -1)
    }

    private fun control(symbol: String, size: Float, action: () -> Unit) = TextView(this).apply {
        text = symbol; textSize = size; gravity = Gravity.CENTER; setTextColor(ink)
        setPadding(dp(12), dp(8), dp(12), dp(8)); setOnClickListener { action() }
    }

    private fun togglePlay() {
        val p = player
        if (p == null) { if (songs.isNotEmpty()) playAt(0); return }
        if (p.isPlaying) { p.pause(); miniPlay.text = "▶" }
        else { p.start(); miniPlay.text = "Ⅱ"; updateProgress() }
    }

    private fun updateProgress() {
        val p = player ?: return
        if (p.isPlaying) { seek.progress = p.currentPosition; seek.postDelayed({ updateProgress() }, 500) }
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
