package com.vitalsoft.showzam.feature.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.widget.RemoteViews
import coil.imageLoader
import coil.request.ImageRequest
import com.vitalsoft.showzam.MainActivity
import com.vitalsoft.showzam.R
import com.vitalsoft.showzam.container
import com.vitalsoft.showzam.data.metadata.image
import com.vitalsoft.showzam.data.quietly
import kotlinx.coroutines.launch

private fun open(context: Context, action: String, code: Int): PendingIntent = PendingIntent.getActivity(
    context, code,
    Intent(context, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

abstract class ListenWidgetBase(private val layout: Int) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, layout)
        views.setOnClickPendingIntent(R.id.widget_root, open(context, MainActivity.ACTION_LISTEN, 10))
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}

class QuickIdentifyWidget : ListenWidgetBase(R.layout.widget_quick)
class CompactWidget : ListenWidgetBase(R.layout.widget_compact)

class RecentWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        context.container.scope.launch {
            try {
                Widgets.drawRecent(context, manager, ids)
            } finally {
                pending.finish()
            }
        }
    }
}

object Widgets {
    suspend fun refresh(context: Context) = quietly {
        val manager = AppWidgetManager.getInstance(context)
        drawRecent(context, manager, manager.getAppWidgetIds(ComponentName(context, RecentWidget::class.java)))
    }

    /** Local data only; the poster comes from the image cache when possible. */
    suspend fun drawRecent(context: Context, manager: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val latest = context.container.db.history().latest()
        val views = RemoteViews(context.packageName, R.layout.widget_recent)
        views.setTextViewText(R.id.widget_title, latest?.title ?: context.getString(R.string.widget_empty))
        views.setImageViewResource(R.id.widget_poster, R.drawable.ic_bubble)
        image(latest?.posterPath, 154)?.let { url ->
            val request = ImageRequest.Builder(context).data(url).allowHardware(false).size(154, 231).build()
            val bitmap = (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap
            if (bitmap != null) views.setImageViewBitmap(R.id.widget_poster, bitmap)
        }
        val action = if (latest == null) MainActivity.ACTION_LISTEN else MainActivity.ACTION_LATEST
        views.setOnClickPendingIntent(R.id.widget_root, open(context, action, 11))
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}
