package com.wafuv.modrinth.work

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import androidx.work.*
import com.wafuv.modrinth.MainActivity
import com.wafuv.modrinth.R
import com.wafuv.modrinth.ui.arr
import com.wafuv.modrinth.ui.obj
import com.wafuv.modrinth.ui.string
import dagger.hilt.android.EntryPointAccessors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

class PopularWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.widget_popular)
            views.setOnClickPendingIntent(R.id.widget_title,
                PendingIntent.getActivity(context, id, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            manager.updateAppWidget(id, views)
        }
        val wm = WorkManager.getInstance(context)
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        wm.enqueueUniqueWork("popular-widget-now", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<WidgetRefresh>().setConstraints(constraints).build())
        wm.enqueueUniquePeriodicWork("popular-widget", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WidgetRefresh>(3, TimeUnit.HOURS).setConstraints(constraints).build())
    }

    override fun onDisabled(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("popular-widget")
    }
}

class WidgetRefresh(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val context = applicationContext
        val deps = EntryPointAccessors.fromApplication(context, Workers::class.java)
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, PopularWidget::class.java))
        if (ids.isNotEmpty()) {
            val projects = deps.repository().get("v2/search", mapOf("index" to "downloads", "limit" to "3"))
                .obj()["hits"]?.arr().orEmpty().map { it.obj() }
            ids.forEach { id ->
                val views = RemoteViews(context.packageName, R.layout.widget_popular)
                views.setOnClickPendingIntent(R.id.widget_title, launch(id, null))
                listOf(R.id.widget_one, R.id.widget_two, R.id.widget_three).forEachIndexed { index, view ->
                    val project = projects.getOrNull(index)
                    views.setTextViewText(view, project?.string("title").orEmpty())
                    val data = project?.let { Uri.parse("https://modrinth.com/${it.string("project_type")}/${it.string("slug")}") }
                    views.setOnClickPendingIntent(view, launch(id * 10 + index + 1, data))
                }
                manager.updateAppWidget(id, views)
            }
        }
        Result.success()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Result.retry()
    }

    private fun launch(id: Int, uri: Uri?) = PendingIntent.getActivity(applicationContext, id,
        Intent(applicationContext, MainActivity::class.java).setData(uri),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}
