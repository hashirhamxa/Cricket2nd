package livecricket.livecrickettv.cricketstreaming.fcm

import android.app.LauncherActivity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.bumptech.glide.Glide
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import livecricket.livecrickettv.cricketstreaming.R
import livecricket.livecrickettv.cricketstreaming.activities.SplashActivity
import livecricket.livecrickettv.cricketstreaming.database.AppDatabase
import livecricket.livecrickettv.cricketstreaming.database.PendingEventSyncEntity
import livecricket.livecrickettv.cricketstreaming.linksSync.LiveSyncManager
import livecricket.livecrickettv.cricketstreaming.utilities.CricketApp

class MyFirebaseMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        val action = remoteMessage.data["action"] ?: remoteMessage.data["click_action"]

        val isNewApp = action.equals("NEW_APP", ignoreCase = true) ||
                action.equals("new_app", ignoreCase = true) ||
                action.equals("APP_PROMO", ignoreCase = true) ||
                action.equals("new_app_promo", ignoreCase = true) ||
                remoteMessage.data.containsKey("app_url") ||
                remoteMessage.data.containsKey("url") ||
                remoteMessage.data.containsKey("link") ||
                remoteMessage.data.containsKey("new_app_url") ||
                remoteMessage.data.containsKey("new_app_outside_url")

        if (isNewApp) {
            Log.d(TAG, "onMessageReceived: New App promotion notification action=$action data=${remoteMessage.data}")
            val title = remoteMessage.data["title"] ?: remoteMessage.notification?.title ?: "New App Available"
            val description = remoteMessage.data["body"] ?: remoteMessage.data["description"] ?: remoteMessage.notification?.body ?: "Download our new app now!"
            val appUrl = extractAppUrl(remoteMessage.data)
            sendNewAppNotification(title, description, appUrl)
            return
        }

        if (action == "SYNC_EVENT_LINKS" || action == "REFRESH_CONFIG" || action == "SYNC_TOURNAMENT") {
            Log.d(TAG, "onMessageReceived: Data push action=$action")

            // Case 4: Splash Screen is active (already fetching on launch)
            if (LiveSyncManager.isSplashActive) {
                Log.d(TAG, "Splash screen is active -> Dropping duplicate FCM sync call")
                return
            }

            // Case 2 & Case 3: Player Screen is active OR App is in background
            if (LiveSyncManager.isPlayerActive || !LiveSyncManager.isAppForeground) {
                Log.d(TAG, "Player is active (${LiveSyncManager.isPlayerActive}) or app in background (${!LiveSyncManager.isAppForeground}) -> Storing sticky note")
                LiveSyncManager.markConfigStale(applicationContext)
                return
            }

            // Case 1: Active in foreground (e.g. LiveChannelsActivity, MainActivity)
            // Execute immediate sync (0ms jitter)
            val repo = (applicationContext as? CricketApp)?.repository
            if (repo != null) {
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        Log.d(TAG, "Active foreground screen detected -> Executing fetchAndSaveConfig immediately")
                        repo.fetchAndSaveConfig(force = true)
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to execute fetchAndSaveConfig from FCM", e)
                    }
                }
            }
            return
        }

        // Handle regular notification payload if present
        remoteMessage.notification?.let {
            Log.d(TAG, "Message Notification Body: ${it.body}")
            sendNotification(it.title, it.body)
        }
    }

    override fun onNewToken(token: String) {
        Log.d(TAG, "Refreshed token: $token")
    }

    private fun sendNotification(title: String?, messageBody: String?) {
        val intent = Intent(this, LauncherActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT
        )

        val channelId = getString(R.string.default_notification_channel_id)
        val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val notificationBuilder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(messageBody)
            .setAutoCancel(true)
            .setSound(defaultSoundUri)
            .setContentIntent(pendingIntent)

        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "General Notifications",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            notificationManager.createNotificationChannel(channel)
        }

        notificationManager.notify(0, notificationBuilder.build())
    }

    private fun extractAppUrl(dataMap: Map<String, String>): String {
        val rawUrl = dataMap["app_url"]
            ?: dataMap["url"]
            ?: dataMap["link"]
            ?: dataMap["new_app_url"]
            ?: dataMap["new_app_outside_url"]
            ?: dataMap["newAppUrl"]
            ?: dataMap["store_url"]

        if (rawUrl.isNullOrBlank()) {
            return "https://play.google.com/store/apps/details?id=$packageName"
        }

        val trimmed = rawUrl.trim()
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("market://") -> trimmed
            trimmed.startsWith("play.google.com") -> "https://$trimmed"
            trimmed.contains(".") -> "https://$trimmed"
            else -> "https://play.google.com/store/apps/details?id=$trimmed"
        }
    }

    private fun sendNewAppNotification(title: String?, messageBody: String?, appUrl: String) {
        Log.d(TAG, "sendNewAppNotification: title=$title, body=$messageBody, appUrl=$appUrl")
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(appUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pendingIntent = PendingIntent.getActivity(
            this, System.currentTimeMillis().toInt(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val channelId = getString(R.string.default_notification_channel_id)
        val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val notificationBuilder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(messageBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(messageBody))
            .setAutoCancel(true)
            .setSound(defaultSoundUri)
            .setContentIntent(pendingIntent)

        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "General Notifications",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            notificationManager.createNotificationChannel(channel)
        }

        notificationManager.notify(System.currentTimeMillis().toInt(), notificationBuilder.build())
    }

    companion object {
        private const val TAG = "MyFirebaseMsgService"
    }
}
