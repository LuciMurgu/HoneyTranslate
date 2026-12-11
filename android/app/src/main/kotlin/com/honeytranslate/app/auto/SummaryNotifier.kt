package com.honeytranslate.app.auto

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.honeytranslate.app.MainActivity
import com.honeytranslate.app.R
import com.honeytranslate.core.HistoryEntry
import com.honeytranslate.core.shownDisclaimer

/** Posts Honey Translate's own "summary ready" notification. */
object SummaryNotifier {
    private const val CHANNEL_ID = "summaries"
    /**
     * The notification carries only the random id of a saved history entry, never the
     * summary itself. Another app can't forge an id, so it can't make Honey Translate
     * show a fake "AI summary".
     */
    const val EXTRA_ENTRY_ID = "com.honeytranslate.app.ENTRY_ID"

    fun ensureChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Message summaries",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = "AI summaries of long incoming messages" }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun post(context: Context, conversationKey: String, entry: HistoryEntry) {
        val result = entry.result
        val senderName = entry.senderName
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED && android.os.Build.VERSION.SDK_INT >= 33
        ) return
        ensureChannel(context)

        val who = senderName ?: "New messages"
        val title = "$who · ${result.intensity}/10 · may be feeling ${result.emotionalState.primary.lowercase()}"
        val body = buildString {
            result.safetyNote?.let { append(it).append("\n\n") }
            append(result.summary)
            append("\n\n").append(result.shownDisclaimer)
        }
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_ENTRY_ID, entry.id)
        }
        val id = conversationKey.hashCode()
        val pending = PendingIntent.getActivity(
            context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // On the lock screen, show only that a summary is ready, never its content.
        val publicVersion = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Honey Translate")
            .setContentText("New AI summary. Unlock to read it.")
            .build()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(result.summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSubText("AI summary")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }
}
