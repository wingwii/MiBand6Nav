package com.example.miband6nav

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
        const val ACTION_TEST_NOTIFY = "com.example.miband6nav.TEST_NOTIFY"

        private val DISTANCE_PATTERN: Pattern = Pattern.compile(
            "(?i)(?:còn\\s*)?(\\d+(?:[.,]\\d+)?)\\s*(mét|met|m|km|ki-lô-mét|kilômét)\\b"
        )

        // Bắt số lối ra: "lối ra thứ 2", "lối ra thứ ba", "lối ra số 1", "2nd exit", "3rd exit"
        private val ROUNDABOUT_EXIT_PATTERN: Pattern = Pattern.compile(
            "(?i)(?:lối ra(?:\\s*(?:thứ|số))?\\s*(nhất|đầu tiên|hai|nhì|ba|tư|bốn|năm|sáu|bảy|tám|\\d+)|(\\d+)(?:st|nd|rd|th)\\s*exit)"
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
            pushCompactNotification("↻3 120m", "Võ Văn Kiệt")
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
            val directionToken = buildDirectionToken(rawText)
            val compactDist = "${distanceMeters.toInt()}m"
            val compactTitle = "$directionToken $compactDist"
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
     * Tạo ký hiệu hướng rẽ; riêng bùng binh/vòng xoay sẽ kèm số lối ra (ví dụ: "↻3" hoặc "↻2")
     */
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

    /**
     * Trích xuất số thứ tự lối ra tại vòng xoay và chuẩn hóa về chữ số (1, 2, 3...)
     */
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

    /**
     * Cắt bỏ cụm khoảng cách, cụm mô tả vòng xoay & lối ra để chỉ giữ lại tên đường đích
     */
    private fun cleanActionText(input: String): String {
        var result = DISTANCE_PATTERN.matcher(input).replaceFirst("")
        result = result.replace(
            Regex("(?i)^[\\s\\-:,]*(nữa\\s*(thì)?\\s*(tới|đến)?|tới|đến|hãy|sau đó)[\\s\\-:,]*"),
            ""
        )
        // Cắt bỏ cụm "vòng xoay / bùng binh, đi theo lối ra thứ X vào ..."
        result = result.replace(
            Regex("(?i)(?:vào\\s+)?(?:vòng xoay|bùng binh|roundabout)[\\s,.-]*"),
            ""
        )
        result = result.replace(
            Regex("(?i)(?:đi theo|chọn|theo)?\\s*(?:lối ra(?:\\s*(?:thứ|số))?\\s*(?:nhất|đầu tiên|hai|nhì|ba|tư|bốn|năm|sáu|bảy|tám|\\d+)|\\d+(?:st|nd|rd|th)\\s*exit)\\s*(?:vào|để vào|sang|về hướng)?\\s*"),
            ""
        )
        result = result.replace(
            Regex("(?i)^(rẽ trái vào|rẽ phải vào|rẽ trái tại|rẽ phải tại|đi thẳng vào|đi theo hướng)\\s+"),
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
        lastActionSignature = ""
    }

    private fun promoteToForeground() {
        val fgNotif = NotificationCompat.Builder(this, CHANNEL_FG_ID)
            .setSmallIcon(R.drawable.ic_stat_nav)
            .setContentTitle("MiBand6Nav đang chạy")
            .setContentText("Đang chờ chỉ đường Google Maps")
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
            .setSmallIcon(R.drawable.ic_stat_nav)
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
