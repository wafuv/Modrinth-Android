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
import com.wafuv.modrinth.data.ApiFailure
import com.wafuv.modrinth.ui.arr
import com.wafuv.modrinth.ui.obj
import com.wafuv.modrinth.ui.string
import dagger.hilt.android.EntryPointAccessors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

class NotificationSync(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val deps = EntryPointAccessors.fromApplication(context, Workers::class.java)

    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        val manager = NotificationManagerCompat.from(applicationContext)
        if (!manager.areNotificationsEnabled()) return Result.success()
        return try {
            val repository = deps.repository()
            val id = repository.get("v2/user", authenticated = true).obj().string("id")
            val items = repository.get("v2/user/$id/notifications", authenticated = true).arr().map { it.obj() }
            val key = "notifications/$id"
            val seen = deps.settings().observe(key).first().split(',').toSet()
            applicationContext.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, applicationContext.getString(R.string.notifications_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
            for (item in items.take(30)) {
                val notificationId = item.string("id")
                if (notificationId in seen || item.string("read") == "true") continue
                val path = item.string("link")
                val intent = Intent(applicationContext, MainActivity::class.java)
                if (path.isNotBlank() && !path.contains("://")) intent.data = Uri.parse("https://modrinth.com/" + path.trimStart('/'))
                val launch = PendingIntent.getActivity(applicationContext, notificationId.hashCode(), intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                manager.notify(notificationId.hashCode(), NotificationCompat.Builder(applicationContext, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(item.string("title"))
                    .setContentText(item.string("text")).setContentIntent(launch).setAutoCancel(true).build())
            }
            deps.settings().set(key, (items.map { it.string("id") } + seen).distinct().take(250).joinToString(","))
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (error: ApiFailure) {
            if (error.code == 401 || error.code == 403) Result.success() else Result.retry()
        } catch (error: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val CHANNEL = "modrinth_notifications"
        fun schedule(context: Context, interval: String, wifi: Boolean) {
            val manager = WorkManager.getInstance(context)
            val minutes = interval.toLongOrNull()
            if (minutes == null) manager.cancelUniqueWork(CHANNEL)
            else manager.enqueueUniquePeriodicWork(CHANNEL, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<NotificationSync>(minutes, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(
                        if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED,
                    ).build()).build())
        }
    }
}
