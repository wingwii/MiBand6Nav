package com.example.miband6nav

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import java.util.regex.Pattern

class MapsBridgeService : NotificationListenerService() {

    companion object {
        const val GMAPS_PACKAGE = "com.google.android.apps.maps"
        const val CHANNEL_ALERT_ID = "miband6nav_alert_channel"
        const val CHANNEL_FG_ID = "miband6nav_fg_channel"
        const val ALERT_NOTIF_ID = 8899
        const val FG_NOTIF_ID = 8800
        const val THRESHOLD_METERS = 200.0

        const val PREFS_NAME = "miband6nav_prefs"
        const val KEY_BRIDGE_ENABLED = "is_bridge_enabled"
        const val KEY_LAST_HEADER = "last_preview_header"
        const val KEY_LAST_STREET = "last_preview_street"

        const val ACTION_START_BRIDGE = "com.example.miband6nav.START_BRIDGE"
        const val ACTION_STOP_BRIDGE = "com.example.miband6nav.STOP_BRIDGE"
        const val ACTION_TEST_NOTIFY = "com.example.miband6nav.TEST_NOTIFY"
        const val ACTION_PREVIEW_UPDATED = "com.example.miband6nav.PREVIEW_UPDATED"

        private val DISTANCE_PATTERN: Pattern = Pattern.compile(
            "(?i)(?:còn\\s*)?(\\d+(?:[.,]\\d+)?)\\s*(mét|met|m|km|ki-lô-mét|kilômét)\\b"
        )

        private val ROUNDABOUT_EXIT_PATTERN: Pattern = Pattern.compile(
            "(?i)(?:lối ra(?:\\s*(?:thứ|số))?\\s*(nhất|đầu tiên|hai|nhì|ba|tư|bốn|năm|sáu|bảy|tám|\\d+)|(\\d+)(?:st|nd|rd|th)\\s*exit)"
        )

        fun isBridgeEnabled(context: Context): Boolean {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_BRIDGE_ENABLED, true)
        }

        fun setBridgeEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_BRIDGE_ENABLED, enabled)
                .apply()
        }
    }

    private var hasNotifiedCurrentTurn: Boolean = false
    private var lastParsedMeters: Double = Double.MAX_VALUE
    private var lastTurnSignature: String = ""

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (isBridgeEnabled(this)) {
            promoteToForeground()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_BRIDGE -> {
                setBridgeEnabled(this, true)
                resetTurnState()
                promoteToForeground()
            }
            ACTION_STOP_BRIDGE -> {
                setBridgeEnabled(this, false)
                resetTurnState()
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.cancel(ALERT_NOTIF_ID)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
            }
            ACTION_TEST_NOTIFY -> {
                if (!isBridgeEnabled(this)) {
                    setBridgeEnabled(this, true)
                    promoteToForeground()
                }
                val sampleHeaders = listOf("↰ 150m", "↱ 100m", "↻3 120m", "↑ 180m")
                val sampleStreets = listOf("Võ Văn Kiệt", "Nguyễn Văn Linh", "Võ Nguyên Giáp", "Lê Lợi")
                val idx = (System.currentTimeMillis() % sampleHeaders.size).toInt()
                pushNavNotification(sampleHeaders[idx], sampleStreets[idx])
            }
        }
        return START_STICKY
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (!isBridgeEnabled(this)) return
        if (sbn?.packageName != GMAPS_PACKAGE) return
        val extras = sbn.notification?.extras ?: return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: ""
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim() ?: ""

        val fullContent = listOf(title, text, bigText)
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" - ")

        if (fullContent.isEmpty()) return

        processNavigationText(fullContent)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn?.packageName == GMAPS_PACKAGE) {
            resetTurnState()
        }
    }

    private fun processNavigationText(rawText: String) {
        val distanceMeters = parseDistanceInMeters(rawText) ?: return
        val directionToken = buildDirectionToken(rawText)
        val streetName = extractStreetName(rawText)
        val turnSignature = "$directionToken|$streetName"

        val isNewTurnByDistanceJump = distanceMeters > lastParsedMeters + 50.0
        val isNewTurnBySignature = turnSignature != lastTurnSignature &&
                distanceMeters >= THRESHOLD_METERS

        if (isNewTurnByDistanceJump || isNewTurnBySignature) {
            hasNotifiedCurrentTurn = false
        }

        lastParsedMeters = distanceMeters
        lastTurnSignature = turnSignature

        if (distanceMeters < THRESHOLD_METERS && !hasNotifiedCurrentTurn) {
            hasNotifiedCurrentTurn = true
            val header = "$directionToken ${distanceMeters.toInt()}m"
            val body = streetName.ifEmpty { "Chuyển hướng" }
            pushNavNotification(header, body)
        }
    }

    private fun parseDistanceInMeters(input: String): Double? {
        val matcher = DISTANCE_PATTERN.matcher(input)
        if (!matcher.find()) return null

        val numberStr = matcher.group(1)?.replace(',', '.') ?: return null
        val unitStr = matcher.group(2)?.lowercase() ?: return null
        val value = numberStr.toDoubleOrNull() ?: return null

        return when {
            unitStr.startsWith("km") || unitStr.startsWith("ki") -> value * 1000.0
            else -> value
        }
    }

    private fun buildDirectionToken(input: String): String {
        val lower = input.lowercase()
        val isRoundabout = lower.contains("vòng xoay") ||
                lower.contains("bùng binh") ||
                lower.contains("roundabout") ||
                lower.contains("lối ra")

        if (isRoundabout) {
            val exitNum = parseRoundaboutExitNumber(lower)
            return if (exitNum != null) "↻$exitNum" else "↻"
        }

        return when {
            lower.contains("quay đầu") || lower.contains("u-turn") -> "↶"
            lower.contains("chếch sang trái") || lower.contains("slight left") || lower.contains("giữ bên trái") -> "↖"
            lower.contains("chếch sang phải") || lower.contains("slight right") || lower.contains("giữ bên phải") -> "↗"
            lower.contains("rẽ trái") || lower.contains("ngoặt trái") || lower.contains("turn left") || lower.contains("bên trái") -> "↰"
            lower.contains("rẽ phải") || lower.contains("ngoặt phải") || lower.contains("turn right") || lower.contains("bên phải") -> "↱"
            lower.contains("đích") || lower.contains("điểm đến") || lower.contains("destination") -> "⚑"
            else -> "↑"
        }
    }

    private fun parseRoundaboutExitNumber(lowerInput: String): String? {
        val matcher = ROUNDABOUT_EXIT_PATTERN.matcher(lowerInput)
        if (!matcher.find()) return null

        val rawToken = (matcher.group(1) ?: matcher.group(2))?.trim()?.lowercase() ?: return null
        return when (rawToken) {
            "nhất", "đầu tiên", "1" -> "1"
            "hai", "nhì", "2" -> "2"
            "ba", "3" -> "3"
            "tư", "bốn", "4" -> "4"
            "năm", "5" -> "5"
            "sáu", "6" -> "6"
            "bảy", "7" -> "7"
            "tám", "8" -> "8"
            else -> rawToken.toIntOrNull()?.toString()
        }
    }

    private fun extractStreetName(input: String): String {
        var result = DISTANCE_PATTERN.matcher(input).replaceFirst("")
        result = result.replace(
            Regex("(?i)^[\\s\\-:,]*(nữa\\s*(thì)?\\s*(tới|đến)?|tới|đến|hãy|sau đó)[\\s\\-:,]*"),
            ""
        )
        result = result.replace(
            Regex("(?i)(?:vào\\s+)?(?:vòng xoay|bùng binh|roundabout)[\\s,.-]*"),
            ""
        )
        result = result.replace(
            Regex("(?i)(?:đi theo|chọn|theo)?\\s*(?:lối ra(?:\\s*(?:thứ|số))?\\s*(?:nhất|đầu tiên|hai|nhì|ba|tư|bốn|năm|sáu|bảy|tám|\\d+)|\\d+(?:st|nd|rd|th)\\s*exit)\\s*(?:vào|để vào|sang|về hướng)?\\s*"),
            ""
        )
        result = result.replace(
            Regex("(?i)^(rẽ trái|rẽ phải|ngoặt trái|ngoặt phải|chếch sang trái|chếch sang phải|giữ bên trái|giữ bên phải|quay đầu|đi thẳng|đi theo hướng)\\s*(?:vào|tại|ở|sang|lên|xuống)?\\s*"),
            ""
        )
        if (result.contains(" - ")) {
            val parts = result.split(" - ").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isNotEmpty()) {
                result = parts.first()
            }
        }
        return result.replace(Regex("\\s+"), " ").trim().replaceFirstChar { it.uppercase() }
    }

    private fun resetTurnState() {
        hasNotifiedCurrentTurn = false
        lastParsedMeters = Double.MAX_VALUE
        lastTurnSignature = ""
    }

    private fun promoteToForeground() {
        val stopIntent = Intent(this, MapsBridgeService::class.java).apply {
            action = ACTION_STOP_BRIDGE
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val fgNotif = NotificationCompat.Builder(this, CHANNEL_FG_ID)
            .setSmallIcon(R.drawable.ic_stat_nav)
            .setContentTitle("MiBand6Nav đang bật")
            .setContentText("Sẵn sàng đẩy chỉ đường dưới 200m")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Dừng (Stop)", stopPendingIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(FG_NOTIF_ID, fgNotif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(FG_NOTIF_ID, fgNotif)
        }
    }

    private fun pushNavNotification(header: String, streetBody: String) {
        // Lưu lại để cập nhật giao diện Live Preview trong MainActivity
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_HEADER, header)
            .putString(KEY_LAST_STREET, streetBody)
            .apply()
        sendBroadcast(Intent(ACTION_PREVIEW_UPDATED).setPackage(packageName))

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(ALERT_NOTIF_ID)

        val builder = NotificationCompat.Builder(this, CHANNEL_ALERT_ID)
            .setSmallIcon(R.drawable.ic_stat_nav)
            .setContentTitle(header)
            .setContentText(streetBody)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setOngoing(false)
            .setAutoCancel(true)

        manager.notify(ALERT_NOTIF_ID, builder.build())
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)

            val alertChannel = NotificationChannel(
                CHANNEL_ALERT_ID,
                "Chỉ đường rút gọn (Đẩy sang Band)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setSound(null, null)
                enableVibration(false)
            }

            val fgChannel = NotificationChannel(
                CHANNEL_FG_ID,
                "Trạng thái chạy nền",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                setSound(null, null)
                enableVibration(false)
            }

            manager.createNotificationChannel(alertChannel)
            manager.createNotificationChannel(fgChannel)
        }
    }
}
