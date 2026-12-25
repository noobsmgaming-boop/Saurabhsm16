package com.saurabh.musicplayer.v2

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.util.Locale
import java.util.concurrent.Executors

private data class Track(val title: String, val artist: String, val uri: Uri)

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val tracks = mutableListOf<Track>()
    private val visibleTracks = mutableListOf<Track>()
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private lateinit var list: ListView
    private lateinit var search: EditText
    private lateinit var status: TextView
    private lateinit var playButton: Button
    private lateinit var adapter: ArrayAdapter<String>

    private val permission: String
        get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(8, 8, 8)
        window.navigationBarColor = Color.rgb(8, 8, 8)
        window.decorView.systemUiVisibility = 0
        buildScreen()
        connectPlayback()
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
            loadLibrary()
        } else {
            requestPermissions(arrayOf(permission), REQUEST_AUDIO)
        }
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(12))
            setBackgroundColor(Color.rgb(8, 8, 8))
        }
        val brand = TextView(this).apply {
            text = "SAURABH  /  MUSIC 2.0"
            textSize = 12f
            letterSpacing = 0.18f
            setTextColor(Color.LTGRAY)
        }
        root.addView(brand)
        val heading = TextView(this).apply {
            text = "Your sound.\nYour library."
            textSize = 34f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setPadding(0, dp(18), 0, dp(18))
        }
        root.addView(heading)
        search = EditText(this).apply {
            hint = "Search songs or artists"
            setSingleLine(true)
            textSize = 15f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setBackgroundColor(Color.rgb(29, 29, 29))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderTracks()
                override fun afterTextChanged(s: android.text.Editable?) = Unit
            })
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(48)))
        status = TextView(this).apply {
            text = "YOUR LIBRARY"
            textSize = 11f
            letterSpacing = 0.12f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(20), 0, dp(10))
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
                val title = row.findViewById<TextView>(android.R.id.text1)
                val subtitle = row.findViewById<TextView>(android.R.id.text2)
                val track = visibleTracks.getOrNull(position)
                title?.setTextColor(Color.WHITE)
                title?.textSize = 15f
                subtitle?.setTextColor(Color.GRAY)
                subtitle?.textSize = 12f
                title?.text = track?.title ?: ""
                subtitle?.text = track?.artist ?: ""
                row.setPadding(dp(4), dp(9), dp(4), dp(9))
                return row
            }
        }
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> playTrack(position) }
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        val nowPlaying = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(8), dp(12))
            setBackgroundColor(Color.rgb(25, 25, 25))
        }
        val nowText = TextView(this).apply {
            text = "NOW PLAYING  •  Choose a song"
            textSize = 12f
            setTextColor(Color.WHITE)
        }
        nowPlaying.addView(nowText, LinearLayout.LayoutParams(0, -2, 1f))
        playButton = Button(this).apply {
            text = "Ⅱ"
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.WHITE)
            contentDescription = "Play or pause"
            setOnClickListener {
                val player = controller
                if (player == null) {
                    Toast.makeText(this@MainActivity, "Player is connecting…", Toast.LENGTH_SHORT).show()
                } else if (player.isPlaying) {
                    player.pause()
                    text = "▶"
                } else {
                    player.play()
                    text = "Ⅱ"
                }
            }
        }
        nowPlaying.addView(playButton)
        root.addView(nowPlaying, LinearLayout.LayoutParams(-1, dp(62)))
        setContentView(root)
    }

    private fun connectPlayback() {
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            if (isFinishing || isDestroyed) return@addListener
            try {
                controller = future.get()
                controller?.addListener(object : androidx.media3.common.Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        playButton.text = if (isPlaying) "Ⅱ" else "▶"
                    }
                })
            } catch (_: Exception) {
                status.text = "PLAYER CONNECTION FAILED — REOPEN THE APP"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun loadLibrary() {
        status.text = "SCANNING YOUR MUSIC…"
        worker.execute {
            val found = mutableListOf<Track>()
            val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST
            )
            try {
                contentResolver.query(
                    collection, projection,
                    "${MediaStore.Audio.Media.IS_MUSIC} != 0", null,
                    "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
                )?.use { cursor ->
                    val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idColumn)
                        val title = cursor.getString(titleColumn)?.takeIf { it.isNotBlank() } ?: "Unknown track"
                        val artist = cursor.getString(artistColumn)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unknown artist"
                        found += Track(title, artist, ContentUris.withAppendedId(collection, id))
                    }
                }
            } catch (_: SecurityException) {
                runOnUiThread { status.text = "MUSIC PERMISSION REQUIRED" }
                return@execute
            } catch (_: Exception) {
                runOnUiThread { status.text = "COULDN’T READ MUSIC LIBRARY" }
                return@execute
            }
            runOnUiThread {
                tracks.clear()
                tracks.addAll(found)
                renderTracks()
                if (tracks.isEmpty()) status.text = "NO SONGS FOUND — ADD AUDIO TO YOUR DEVICE"
            }
        }
    }

    private fun renderTracks() {
        if (!::adapter.isInitialized) return
        val query = search.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
        visibleTracks.clear()
        visibleTracks.addAll(tracks.filter {
            query.isEmpty() || it.title.lowercase(Locale.ROOT).contains(query) ||
                it.artist.lowercase(Locale.ROOT).contains(query)
        })
        adapter.clear()
        adapter.addAll(visibleTracks.map { it.title })
        adapter.notifyDataSetChanged()
        status.text = "${visibleTracks.size} TRACKS"
    }

    private fun playTrack(position: Int) {
        val track = visibleTracks.getOrNull(position) ?: return
        val player = controller ?: run {
            Toast.makeText(this, "Player is still connecting", Toast.LENGTH_SHORT).show()
            return
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .build()
        player.setMediaItem(MediaItem.Builder().setUri(track.uri).setMediaMetadata(metadata).build())
        player.prepare()
        player.play()
        playButton.text = "Ⅱ"
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_AUDIO && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            loadLibrary()
        } else if (requestCode == REQUEST_AUDIO) {
            status.text = "ALLOW MUSIC ACCESS TO SHOW YOUR SONGS"
        }
    }

    override fun onDestroy() {
        controller?.release()
        controller = null
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_AUDIO = 100
    }
}