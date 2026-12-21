package com.example.gmapsbridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
        const val CHANNEL_ALERT_ID = "gmaps_alert_channel"
        const val CHANNEL_FG_ID = "gmaps_fg_channel"
        const val ALERT_NOTIF_ID = 8899
        const val FG_NOTIF_ID = 8800
        const val THRESHOLD_METERS = 200.0
        const val ACTION_TEST_NOTIFY = "com.example.gmapsbridge.TEST_NOTIFY"

        private val DISTANCE_PATTERN: Pattern = Pattern.compile(
            "(?i)(?:còn\\s*)?(\\d+(?:[.,]\\d+)?)\\s*(mét|met|m|km|ki-lô-mét|kilômét)\\b"
        )
    }

    private var hasNotifiedCurrentTurn: Boolean = false
    private var lastParsedMeters: Double = Double.MAX_VALUE
    private var lastActionSignature: String = ""

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        promoteToForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TEST_NOTIFY) {
            pushCompactNotification("↱ 150m", "Võ Văn Kiệt")
        }
        return START_STICKY
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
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
        val cleanInstruction = cleanActionText(rawText)

        val isNewTurnByDistanceJump = distanceMeters > lastParsedMeters + 50.0
        val isNewTurnBySignature = cleanInstruction.isNotEmpty() &&
                !cleanInstruction.equals(lastActionSignature, ignoreCase = true) &&
                distanceMeters >= THRESHOLD_METERS

        if (isNewTurnByDistanceJump || isNewTurnBySignature) {
            hasNotifiedCurrentTurn = false
        }

        lastParsedMeters = distanceMeters
        if (cleanInstruction.isNotEmpty()) {
            lastActionSignature = cleanInstruction
        }

        if (distanceMeters < THRESHOLD_METERS && !hasNotifiedCurrentTurn) {
            hasNotifiedCurrentTurn = true
            val arrow = detectArrowSymbol(rawText)
            val compactDist = "${distanceMeters.toInt()}m"
            val compactTitle = "$arrow $compactDist"
            val compactBody = cleanInstruction.ifEmpty { "Chuyển hướng" }

            pushCompactNotification(compactTitle, compactBody)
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

    /**
     * Nhận diện hướng rẽ từ câu tiếng Việt/Anh và trả về ký tự mũi tên đơn giản
     * tương thích tốt với font chữ Mi Band 6.
     */
    private fun detectArrowSymbol(input: String): String {
        val lower = input.lowercase()
        return when {
            lower.contains("quay đầu") || lower.contains("u-turn") -> "↶"
            lower.contains("vòng xoay") || lower.contains("bùng binh") || lower.contains("roundabout") -> "↻"
            lower.contains("chếch sang trái") || lower.contains("slight left") || lower.contains("giữ bên trái") -> "↖"
            lower.contains("chếch sang phải") || lower.contains("slight right") || lower.contains("giữ bên phải") -> "↗"
            lower.contains("rẽ trái") || lower.contains("ngoặt trái") || lower.contains("turn left") || lower.contains("bên trái") -> "↰"
            lower.contains("rẽ phải") || lower.contains("ngoặt phải") || lower.contains("turn right") || lower.contains("bên phải") -> "↱"
            lower.contains("đích") || lower.contains("điểm đến") || lower.contains("destination") -> "⚑"
            else -> "↑"
        }
    }

    /**
     * Cắt bỏ toàn bộ cụm "còn xxx mét nữa thì tới..." và các từ nối rườm rà,
     * chỉ giữ lại tên đường / điểm rẽ ngắn gọn để vừa màn hình Mi Band 6.
     */
    private fun cleanActionText(input: String): String {
        var result = DISTANCE_PATTERN.matcher(input).replaceFirst("")
        result = result.replace(
            Regex("(?i)^[\\s\\-:,]*(nữa\\s*(thì)?\\s*(tới|đến)?|tới|đến|hãy|sau đó)[\\s\\-:,]*"),
            ""
        )
        result = result.replace(
            Regex("(?i)^(rẽ trái vào|rẽ phải vào|rẽ trái tại|rẽ phải tại|đi thẳng vào|đi theo hướng)\\s+"),
            ""
        )
        // Lấy phần thông tin chính trước dấu gạch ngang nếu chuỗi bị ghép đôi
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
        lastActionSignature = ""
    }

    private fun promoteToForeground() {
        val fgNotif = NotificationCompat.Builder(this, CHANNEL_FG_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle("Maps Bridge đang chạy")
            .setContentText("Đang chờ chỉ đường từ Google Maps")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(FG_NOTIF_ID, fgNotif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(FG_NOTIF_ID, fgNotif)
        }
    }

    private fun pushCompactNotification(title: String, body: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(ALERT_NOTIF_ID)

        val builder = NotificationCompat.Builder(this, CHANNEL_ALERT_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle(title)
            .setContentText(body)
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
