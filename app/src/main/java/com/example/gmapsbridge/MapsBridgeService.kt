package com.example.gmapsbridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import java.util.regex.Pattern

class MapsBridgeService : NotificationListenerService() {

    companion object {
        const val GMAPS_PACKAGE = "com.google.android.apps.maps"
        const val CHANNEL_ID = "gmaps_text_bridge_channel"
        const val NOTIF_ID = 8899
        const val THRESHOLD_METERS = 200.0

        private val DISTANCE_PATTERN: Pattern = Pattern.compile(
            "(?i)(?:còn\\s*)?(\\d+(?:[.,]\\d+)?)\\s*(mét|met|m|km|ki-lô-mét|kilômét)\\b"
        )
    }

    private var hasNotifiedCurrentTurn: Boolean = false
    private var lastParsedMeters: Double = Double.MAX_VALUE
    private var lastActionSignature: String = ""

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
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
        val actionSignature = extractActionSignature(rawText)

        val isNewTurnByDistanceJump = distanceMeters > lastParsedMeters + 50.0
        val isNewTurnBySignature = actionSignature.isNotEmpty() &&
                actionSignature != lastActionSignature &&
                distanceMeters >= THRESHOLD_METERS

        if (isNewTurnByDistanceJump || isNewTurnBySignature) {
            hasNotifiedCurrentTurn = false
        }

        lastParsedMeters = distanceMeters
        if (actionSignature.isNotEmpty()) {
            lastActionSignature = actionSignature
        }

        if (distanceMeters < THRESHOLD_METERS && !hasNotifiedCurrentTurn) {
            hasNotifiedCurrentTurn = true
            val cleanTitle = "${distanceMeters.toInt()}m nữa"
            pushStandardChatLikeNotification(cleanTitle, rawText)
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

    private fun extractActionSignature(input: String): String {
        val matcher = DISTANCE_PATTERN.matcher(input)
        return matcher.replaceFirst("")
            .lowercase()
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun resetTurnState() {
        hasNotifiedCurrentTurn = false
        lastParsedMeters = Double.MAX_VALUE
        lastActionSignature = ""
    }

    private fun pushStandardChatLikeNotification(title: String, body: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(NOTIF_ID)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setOngoing(false)
            .setAutoCancel(true)

        manager.notify(NOTIF_ID, builder.build())
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Google Maps Text Bridge",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Chuyển đổi chỉ đường Google Maps thành thông báo văn bản"
                setSound(null, null)
                enableVibration(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }
}
