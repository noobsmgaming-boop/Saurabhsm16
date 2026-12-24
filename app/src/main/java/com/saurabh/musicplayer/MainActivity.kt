package com.saurabh.musicplayer

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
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
    private lateinit var list: LinearLayout
    private val bg = Color.rgb(12, 13, 18)
    private val muted = Color.rgb(155, 158, 170)
    private val accent = Color.rgb(250, 65, 105)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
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

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 18, 22, 12); setBackgroundColor(bg) }
        root.addView(TextView(this).apply { text = "♫   SAURABH MUSIC"; setTextColor(Color.WHITE); textSize = 13f; letterSpacing = .18f; typeface = Typeface.DEFAULT_BOLD })
        root.addView(TextView(this).apply { text = "Your music,\nyour mood."; setTextColor(Color.WHITE); textSize = 31f; typeface = Typeface.create("sans-serif", Typeface.BOLD); setPadding(0, 25, 0, 18) })
        root.addView(TextView(this).apply { text = "LIBRARY"; setTextColor(muted); textSize = 11f; letterSpacing = .2f })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(16, 16, 16, 14)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(39, 40, 52), Color.rgb(22, 23, 32))).apply { cornerRadius = 25f }
        }
        panel.addView(TextView(this).apply {
            text = "♫"; textSize = 54f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(116, 58, 115), Color.rgb(42, 76, 125))).apply { cornerRadius = 20f }
        }, LinearLayout.LayoutParams(-1, 125))
        titleView = TextView(this).apply { text = "Choose a song"; setTextColor(Color.WHITE); textSize = 19f; typeface = Typeface.DEFAULT_BOLD; setPadding(0, 14, 0, 2) }
        artistView = TextView(this).apply { text = "Your library"; setTextColor(muted); textSize = 13f }
        panel.addView(titleView); panel.addView(artistView)
        seek = SeekBar(this).apply { progressTintList = android.content.res.ColorStateList.valueOf(accent); thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE) }
        panel.addView(seek)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { if (user) player?.seekTo(p) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER }
        controls.addView(control("⏮") { playAt(current - 1) })
        playButton = control("▶") { togglePlay() }; controls.addView(playButton)
        controls.addView(control("⏭") { playAt(current + 1) })
        panel.addView(controls)
        root.addView(panel, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
    }

    private fun control(label: String, action: () -> Unit) = TextView(this).apply {
        text = label; textSize = if (label == "▶") 28f else 23f; gravity = Gravity.CENTER
        setTextColor(Color.WHITE); setPadding(23, 8, 23, 8); setOnClickListener { action() }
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
        list.removeAllViews()
        if (songs.isEmpty()) list.addView(TextView(this).apply { text = "No songs found. Add audio files to your phone."; setTextColor(muted); setPadding(0, 20, 0, 20) })
        songs.forEachIndexed { i, song ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 13, 0, 13); setOnClickListener { playAt(i) } }
            row.addView(TextView(this).apply { text = song.title; setTextColor(Color.WHITE); textSize = 15f })
            row.addView(TextView(this).apply { text = song.artist; setTextColor(muted); textSize = 12f; setPadding(0, 3, 0, 0) })
            list.addView(row)
            list.addView(View(this).apply { setBackgroundColor(Color.rgb(43, 44, 54)) }, LinearLayout.LayoutParams(-1, 1))
        }
    }

    private fun playAt(index: Int) {
        if (index !in songs.indices) return
        player?.release(); current = index
        titleView.text = songs[index].title; artistView.text = songs[index].artist
        try {
            player = MediaPlayer().apply {
                setDataSource(this@MainActivity, songs[index].uri)
                setOnPreparedListener { mp -> mp.start(); playButton.text = "Ⅱ"; seek.max = mp.duration; updateProgress() }
                setOnCompletionListener { if (current < songs.lastIndex) playAt(current + 1) else playButton.text = "▶" }
                prepareAsync()
            }
        } catch (e: Exception) { Toast.makeText(this, "Cannot play this file", Toast.LENGTH_SHORT).show() }
    }

    private fun togglePlay() {
        val p = player
        if (p == null) { if (songs.isNotEmpty()) playAt(0); return }
        if (p.isPlaying) { p.pause(); playButton.text = "▶" } else { p.start(); playButton.text = "Ⅱ"; updateProgress() }
    }

    private fun updateProgress() {
        val p = player ?: return
        if (p.isPlaying) { seek.progress = p.currentPosition; seek.postDelayed({ updateProgress() }, 500) }
    }

    override fun onDestroy() { player?.release(); player = null; super.onDestroy() }
}
