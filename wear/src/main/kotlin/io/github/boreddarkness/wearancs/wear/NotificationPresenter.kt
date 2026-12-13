package io.github.boreddarkness.wearancs.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.github.boreddarkness.wearancs.protocol.ActionId
import io.github.boreddarkness.wearancs.protocol.CategoryId
import io.github.boreddarkness.wearancs.protocol.EventId
import io.github.boreddarkness.wearancs.protocol.NotificationAttributeId
import io.github.boreddarkness.wearancs.protocol.NotificationSourceEvent

/** Shows iPhone notifications as local watch notifications. */
class NotificationPresenter(private val context: Context) {

    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "iPhone notifications", NotificationManager.IMPORTANCE_HIGH),
        )
    }

    fun show(event: NotificationSourceEvent, attributes: Map<NotificationAttributeId, String>) {
        val appId = attributes[NotificationAttributeId.APP_IDENTIFIER].orEmpty()
        val title = attributes[NotificationAttributeId.TITLE].orEmpty().ifBlank { appLabel(appId) }
        val message = attributes[NotificationAttributeId.MESSAGE].orEmpty()

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setSubText(appLabel(appId))
            .setCategory(androidCategory(event.category))
            .setPriority(if (event.isImportant) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setSilent(event.isSilent || event.eventId != EventId.ADDED)

        if (event.hasPositiveAction) {
            val label = attributes[NotificationAttributeId.POSITIVE_ACTION_LABEL].orEmpty().ifBlank { "Accept" }
            builder.addAction(0, label, actionIntent(event.notificationUid, ActionId.POSITIVE))
        }
        if (event.hasNegativeAction) {
            val label = attributes[NotificationAttributeId.NEGATIVE_ACTION_LABEL].orEmpty().ifBlank { "Dismiss" }
            builder.addAction(0, label, actionIntent(event.notificationUid, ActionId.NEGATIVE))
        }

        manager.notify(TAG, event.notificationUid.toInt(), builder.build())
    }

    fun cancel(uid: Long) {
        manager.cancel(TAG, uid.toInt())
    }

    fun cancelAll() {
        manager.activeNotifications
            .filter { it.tag == TAG }
            .forEach { manager.cancel(TAG, it.id) }
    }

    private fun actionIntent(uid: Long, action: ActionId): PendingIntent {
        val intent = Intent(context, AncsService::class.java)
            .setAction(AncsService.ACTION_PERFORM)
            .putExtra(AncsService.EXTRA_UID, uid)
            .putExtra(AncsService.EXTRA_ACTION, action.code)
        val requestCode = (uid * 2 + action.code).toInt()
        return PendingIntent.getService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** "com.apple.MobileSMS" → "MobileSMS". Good enough until app names are fetched via GetAppAttributes. */
    private fun appLabel(appId: String): String = appId.substringAfterLast('.').ifBlank { "iPhone" }

    private fun androidCategory(category: CategoryId): String? = when (category) {
        CategoryId.INCOMING_CALL -> NotificationCompat.CATEGORY_CALL
        CategoryId.MISSED_CALL, CategoryId.VOICEMAIL -> NotificationCompat.CATEGORY_MISSED_CALL
        CategoryId.SOCIAL -> NotificationCompat.CATEGORY_MESSAGE
        CategoryId.SCHEDULE -> NotificationCompat.CATEGORY_EVENT
        CategoryId.EMAIL -> NotificationCompat.CATEGORY_EMAIL
        CategoryId.NEWS -> NotificationCompat.CATEGORY_RECOMMENDATION
        CategoryId.HEALTH_AND_FITNESS -> NotificationCompat.CATEGORY_WORKOUT
        CategoryId.LOCATION -> NotificationCompat.CATEGORY_NAVIGATION
        else -> null
    }

    private companion object {
        const val CHANNEL_ID = "iphone"
        const val TAG = "ancs"
    }
}
