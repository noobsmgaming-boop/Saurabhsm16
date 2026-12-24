package com.saurabh.musicplayer

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews

class MusicPlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { updateOne(context, manager, it, "Saurabh Music", "Tap to start listening", false) }
    }

    companion object {
        fun updateAll(context: Context, title: String, artist: String, playing: Boolean) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, MusicPlayerWidget::class.java)
            manager.getAppWidgetIds(component).forEach { updateOne(context, manager, it, title, artist, playing) }
        }

        private fun updateOne(context: Context, manager: AppWidgetManager, id: Int, title: String, artist: String, playing: Boolean) {
            val views = RemoteViews(context.packageName, R.layout.music_player_widget)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_artist, artist)
            views.setImageViewResource(R.id.widget_play, if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
            views.setOnClickPendingIntent(R.id.widget_previous, servicePending(context, MusicPlaybackService.ACTION_PREVIOUS, 1))
            views.setOnClickPendingIntent(R.id.widget_play, servicePending(context, MusicPlaybackService.ACTION_TOGGLE, 2))
            views.setOnClickPendingIntent(R.id.widget_next, servicePending(context, MusicPlaybackService.ACTION_NEXT, 3))
            val open = PendingIntent.getActivity(context, 4,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_title, open)
            manager.updateAppWidget(id, views)
        }

        private fun servicePending(context: Context, action: String, request: Int): PendingIntent {
            val intent = Intent(context, MusicPlaybackService::class.java).setAction(action)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(context, request, intent, flags)
            else PendingIntent.getService(context, request, intent, flags)
        }
    }
}
