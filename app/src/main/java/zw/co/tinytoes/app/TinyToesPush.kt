package zw.co.tinytoes.app

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object TinyToesPush {
    private const val CHANNEL_ID = "tinytoes_school_alerts"
    private const val PERMISSION_REQUEST = 4201

    fun activate(context: Context) {
        createChannel(context)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            var current: Context? = context
            var activity: Activity? = null
            while (current != null) {
                if (current is Activity) {
                    activity = current
                    break
                }
                current = if (current is ContextWrapper) current.baseContext else null
            }
            activity?.let {
                ActivityCompat.requestPermissions(
                    it,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    PERMISSION_REQUEST
                )
            }
        }
        registerCurrentToken(context)
    }

    fun registerCurrentToken(context: Context) {
        val appContext = context.applicationContext
        com.google.firebase.messaging.FirebaseMessaging.getInstance().token
            .addOnSuccessListener { token ->
                if (token.isNullOrBlank()) return@addOnSuccessListener
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    runCatching { TinyToesApi(appContext).registerAndroidPushToken(token) }
                }
            }
    }

    /** Unregisters the current device token before the user signs out. Call on an IO dispatcher. */
    fun unregisterCurrentToken(context: Context, api: TinyToesApi) {
        val messaging = com.google.firebase.messaging.FirebaseMessaging.getInstance()
        val token = runCatching { Tasks.await(messaging.token, 8, TimeUnit.SECONDS) }.getOrNull()
        if (!token.isNullOrBlank()) {
            runCatching { api.unregisterAndroidPushToken(token) }
        }
        runCatching { Tasks.await(messaging.deleteToken(), 8, TimeUnit.SECONDS) }
    }

    fun clearLocalAlerts(context: Context) {
        context.getSharedPreferences("tinytoes_activity_alerts", Context.MODE_PRIVATE)
            .edit().remove("items").apply()
    }

    internal fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Tiny Toes school alerts",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Important school, account and activity updates"
                }
            )
        }
    }

    internal fun show(context: Context, message: RemoteMessage) {
        createChannel(context)
        val title = message.data["title"]?.takeIf { it.isNotBlank() } ?: "Tiny Toes"
        val body = message.data["body"]?.takeIf { it.isNotBlank() } ?: "You have a new school update."
        val route = when {
            title.contains("weekly branch performance", ignoreCase = true) -> "weekly_branch_performance"
            title.contains("attendance update", ignoreCase = true) -> "parent_attendance"
            title.contains("learner care update", ignoreCase = true) -> "parent_child"
            else -> message.data["route"].orEmpty()
        }
        val eventId = message.data["eventId"].orEmpty()
        TinyToesSync.syncNow(context)
        val alertPrefs = context.getSharedPreferences("tinytoes_activity_alerts", Context.MODE_PRIVATE)
        val savedAlerts = runCatching { JSONArray(alertPrefs.getString("items", "[]")) }.getOrDefault(JSONArray())
        if (eventId.isBlank() || (0 until savedAlerts.length()).none { savedAlerts.optJSONObject(it)?.optString("eventId") == eventId }) {
            savedAlerts.put(JSONObject()
                .put("eventId", eventId)
                .put("title", title)
                .put("body", body)
                .put("route", route)
                .put("receivedAt", java.time.Instant.now().toString()))
            while (savedAlerts.length() > 100) savedAlerts.remove(0)
            alertPrefs.edit().putString("items", savedAlerts.toString()).apply()
        }
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("notification_route", route)
            .putExtra("notification_event_id", eventId)
        val requestCode = eventId.hashCode()
        val pendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        if (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) {
            NotificationManagerCompat.from(context).notify(
                if (requestCode == 0) System.currentTimeMillis().toInt() else requestCode,
                notification
            )
        }
    }
}

class TinyToesFirebaseMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { TinyToesApi(applicationContext).registerAndroidPushToken(token) }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        TinyToesPush.show(applicationContext, message)
    }
}
