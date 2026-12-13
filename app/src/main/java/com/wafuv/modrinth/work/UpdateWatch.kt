package com.wafuv.modrinth.work

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import com.wafuv.modrinth.MainActivity
import com.wafuv.modrinth.R
import com.wafuv.modrinth.ui.arr
import com.wafuv.modrinth.ui.obj
import com.wafuv.modrinth.ui.string
import dagger.hilt.android.EntryPointAccessors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*

class UpdateWatch(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val deps = EntryPointAccessors.fromApplication(context, Workers::class.java)

    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        val manager = NotificationManagerCompat.from(applicationContext)
        if (!manager.areNotificationsEnabled()) return Result.success()
        applicationContext.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, applicationContext.getString(R.string.updates_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        return try {
            for (tracked in deps.local().watches().first()) {
                val query = watchQuery(tracked.game, tracked.loader)
                val versions = deps.repository().get("v2/project/${tracked.project}/version", query)
                val newest = versions.arr().maxByOrNull { it.obj().string("date_published") }?.obj() ?: continue
                val id = newest.string("id")
                if (id == tracked.latest) continue
                if (tracked.latest.isNotBlank()) {
                    val open = Intent(applicationContext, MainActivity::class.java)
                        .setData(Uri.parse("https://modrinth.com/${tracked.type}/${tracked.project}/version/$id"))
                    val intent = PendingIntent.getActivity(applicationContext, tracked.key.hashCode(), open,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    manager.notify(tracked.key.hashCode(), NotificationCompat.Builder(applicationContext, CHANNEL)
                        .setContentTitle(tracked.title).setContentText(newest.string("name")).setAutoCancel(true)
                        .setSmallIcon(android.R.drawable.ic_dialog_info).setContentIntent(intent).build())
                }
                deps.local().setLatest(tracked.key, tracked.latest, id)
            }
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val CHANNEL = "modrinth_watches"
        fun schedule(context: Context, wifi: Boolean) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(CHANNEL, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<UpdateWatch>(3, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(
                        if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED,
                    ).build()).build())
        }
    }
}

fun watchQuery(game: String, loader: String) = mapOf(
    "game_versions" to buildJsonArray { add(game) }.toString(),
    "loaders" to buildJsonArray { add(loader) }.toString(),
)
