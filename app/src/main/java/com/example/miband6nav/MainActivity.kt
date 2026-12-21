package com.example.miband6nav

import android.Manifest
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var statusCard: LinearLayout
    private lateinit var tvServiceState: TextView
    private lateinit var tvServiceSub: TextView
    private lateinit var btnToggleService: Button

    private lateinit var tvBandHeader: TextView
    private lateinit var tvBandStreet: TextView

    private lateinit var tvPermNotifAccess: TextView
    private lateinit var tvPermPostNotif: TextView
    private lateinit var tvPermBattery: TextView

    private var hasPromptedThisSession = false

    private val previewReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshDashboard()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()

        val rootScroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0D1117"))
            isFillViewport = true
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(28))
        }

        // --- 1. HEADER TIÊU ĐỀ APP ---
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(16))
        }
        val tvTitle = TextView(this).apply {
            text = "MiBand6Nav"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tvBadge = TextView(this).apply {
            text = "< 200m AUTO"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#58A6FF"))
            background = createRoundedBg("#16263B", 20f, "#2F4F75", 1)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        headerRow.addView(tvTitle)
        headerRow.addView(tvBadge)
        container.addView(headerRow)

        // --- 2. THẺ BẬT / TẮT DỊCH VỤ (START / STOP) ---
        statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            layoutParams = marginBottom(16)
        }

        tvServiceState = TextView(this).apply {
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }

        tvServiceSub = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#C9D1D9"))
            setPadding(0, dp(4), 0, dp(14))
        }

        btnToggleService = Button(this).apply {
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isAllCaps = false
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener {
                val currentlyEnabled = MapsBridgeService.isBridgeEnabled(this@MainActivity)
                val targetState = !currentlyEnabled
                MapsBridgeService.setBridgeEnabled(this@MainActivity, targetState)

                val serviceIntent = Intent(this@MainActivity, MapsBridgeService::class.java).apply {
                    action = if (targetState) {
                        MapsBridgeService.ACTION_START_BRIDGE
                    } else {
                        MapsBridgeService.ACTION_STOP_BRIDGE
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && targetState) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }

                if (targetState && isNotificationServiceEnabled()) {
                    NotificationListenerService.requestRebind(
                        ComponentName(this@MainActivity, MapsBridgeService::class.java)
                    )
                }
                refreshDashboard()
            }
        }

        statusCard.addView(tvServiceState)
        statusCard.addView(tvServiceSub)
        statusCard.addView(btnToggleService)
        container.addView(statusCard)

        // --- 3. MÔ PHỎNG MÀN HÌNH MI BAND 6 (LIVE PREVIEW) ---
        val previewSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = createRoundedBg("#161B22", 18f, "#30363D", 1)
            setPadding(dp(16), dp(16), dp(16), dp(18))
            layoutParams = marginBottom(16)
        }

        val tvPreviewLabel = TextView(this).apply {
            text = "XEM TRƯỚC TRÊN MI BAND 6"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#8B949E"))
            setPadding(0, 0, 0, dp(12))
        }

        // Khung viên thuốc giống màn hình OLED Mi Band 6
        val bandPillFrame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = createRoundedBg("#050505", 44f, "#484F58", 2)
            setPadding(dp(16), dp(22), dp(16), dp(22))
            layoutParams = LinearLayout.LayoutParams(dp(168), dp(210))
        }

        val tvBandAppTag = TextView(this).apply {
            text = "MiBand6Nav"
            textSize = 10f
            setTextColor(Color.parseColor("#58A6FF"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
        }

        tvBandHeader = TextView(this).apply {
            text = "↻3 120m"
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        tvBandStreet = TextView(this).apply {
            text = "Võ Văn Kiệt"
            textSize = 14f
            setTextColor(Color.parseColor("#D0D7DE"))
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(0, dp(8), 0, 0)
        }

        bandPillFrame.addView(tvBandAppTag)
        bandPillFrame.addView(tvBandHeader)
        bandPillFrame.addView(tvBandStreet)

        val btnTestBand = Button(this).apply {
            text = "▶ Test bắn thông báo lên Band"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = createRoundedBg("#1F6FEB", 12f, null, 0)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14)
            }
            setOnClickListener {
                val testIntent = Intent(this@MainActivity, MapsBridgeService::class.java).apply {
                    action = MapsBridgeService.ACTION_TEST_NOTIFY
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(testIntent)
                } else {
                    startService(testIntent)
                }
                refreshDashboard()
                Toast.makeText(this@MainActivity, "Đã gửi mẫu thử sang Mi Band 6", Toast.LENGTH_SHORT).show()
            }
        }

        previewSection.addView(tvPreviewLabel)
        previewSection.addView(bandPillFrame)
        previewSection.addView(btnTestBand)
        container.addView(previewSection)

        // --- 4. THẺ TRẠNG THÁI QUYỀN & CẤU HÌNH HỆ THỐNG ---
        val permCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = createRoundedBg("#161B22", 18f, "#30363D", 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val tvPermHeader = TextView(this).apply {
            text = "CẤU HÌNH QUYỀN & CHẠY NỀN"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#8B949E"))
            setPadding(0, 0, 0, dp(10))
        }

        tvPermNotifAccess = createStatusRow()
        tvPermPostNotif = createStatusRow()
        tvPermBattery = createStatusRow()

        permCard.addView(tvPermHeader)
        permCard.addView(tvPermNotifAccess)
        permCard.addView(tvPermPostNotif)
        permCard.addView(tvPermBattery)

        permCard.addView(createActionBtn("1. Cấp quyền Đọc thông báo Maps") {
            openNotificationListenerSettings()
        })
        permCard.addView(createActionBtn("2. Tắt tối ưu pin (Chạy ngầm)") {
            requestIgnoreBatteryOptimizations()
        })
        permCard.addView(createActionBtn("3. Bật Tự khởi chạy (HyperOS Autostart)") {
            openHyperOsAutostartSettings()
        })
        permCard.addView(createActionBtn("4. Mở Thông tin App (Cài đặt bị hạn chế)") {
            openAppDetailsSettings()
        })

        container.addView(permCard)
        rootScroll.addView(container)
        setContentView(rootScroll)
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(MapsBridgeService.ACTION_PREVIEW_UPDATED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(previewReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(previewReceiver, filter)
        }
    }

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(previewReceiver)
        } catch (_: Exception) {
        }
    }

    override fun onResume() {
        super.onResume()
        refreshDashboard()

        if (isNotificationServiceEnabled() && MapsBridgeService.isBridgeEnabled(this)) {
            NotificationListenerService.requestRebind(
                ComponentName(this, MapsBridgeService::class.java)
            )
        }

        if (!hasPromptedThisSession) {
            hasPromptedThisSession = true
            checkAndRequestAllPermissions()
        }
    }

    private fun refreshDashboard() {
        val enabled = MapsBridgeService.isBridgeEnabled(this)
        val hasListener = isNotificationServiceEnabled()

        if (enabled && hasListener) {
            statusCard.background = createRoundedBg("#122B1E", 18f, "#2EA043", 1)
            tvServiceState.text = "● ĐANG HOẠT ĐỘNG"
            tvServiceSub.text = "Tự động đẩy chỉ đường lên Mi Band 6 khi cách ngã rẽ < 200m."
            btnToggleService.text = "⏹ DỪNG HOẠT ĐỘNG (STOP)"
            btnToggleService.background = createRoundedBg("#DA3633", 12f, null, 0)
        } else if (!enabled) {
            statusCard.background = createRoundedBg("#2B1618", 18f, "#F85149", 1)
            tvServiceState.text = "○ ĐÃ TẠM DỪNG"
            tvServiceSub.text = "App đang ngủ, không gửi thông báo chỉ đường sang đồng hồ."
            btnToggleService.text = "▶ KÍCH HOẠT LẠI (START)"
            btnToggleService.background = createRoundedBg("#238636", 12f, null, 0)
        } else {
            statusCard.background = createRoundedBg("#2D210E", 18f, "#D29922", 1)
            tvServiceState.text = "⚠ CHỜ CẤP QUYỀN"
            tvServiceSub.text = "Vui lòng bật quyền Đọc thông báo ở bên dưới để bắt đầu."
            btnToggleService.text = "CẤP QUYỀN NGAY"
            btnToggleService.background = createRoundedBg("#9E6A03", 12f, null, 0)
        }

        // Cập nhật màn hình xem trước Mi Band 6
        val prefs = getSharedPreferences(MapsBridgeService.PREFS_NAME, Context.MODE_PRIVATE)
        tvBandHeader.text = prefs.getString(MapsBridgeService.KEY_LAST_HEADER, "↻3 120m")
        tvBandStreet.text = prefs.getString(MapsBridgeService.KEY_LAST_STREET, "Võ Văn Kiệt")

        // Cập nhật checklist quyền
        val hasPost = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val ignoringBattery = pm.isIgnoringBatteryOptimizations(packageName)

        tvPermNotifAccess.text = if (hasListener) "✅ Đọc thông báo Google Maps: Đã bật" else "❌ Đọc thông báo Google Maps: Chưa bật"
        tvPermNotifAccess.setTextColor(if (hasListener) Color.parseColor("#3FB950") else Color.parseColor("#F85149"))

        tvPermPostNotif.text = if (hasPost) "✅ Gửi thông báo sang Band: Đã bật" else "❌ Gửi thông báo sang Band: Chưa bật"
        tvPermPostNotif.setTextColor(if (hasPost) Color.parseColor("#3FB950") else Color.parseColor("#F85149"))

        tvPermBattery.text = if (ignoringBattery) "✅ Chạy ngầm không hạn chế pin: Đã bật" else "⚠ Chạy ngầm không hạn chế pin: Chưa bật"
        tvPermBattery.setTextColor(if (ignoringBattery) Color.parseColor("#3FB950") else Color.parseColor("#D29922"))
    }

    private fun checkAndRequestAllPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    101
                )
                return
            }
        }

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            requestIgnoreBatteryOptimizations()
            return
        }

        if (!isNotificationServiceEnabled()) {
            AlertDialog.Builder(this)
                .setTitle("Cần cấp quyền Đọc thông báo")
                .setMessage(
                    "MiBand6Nav cần quyền đọc thông báo để bắt chỉ đường Google Maps.\n\n" +
                    "Nếu công tắc bị mờ (Android 13–15), hãy mở Thông tin App -> chọn 'Cho phép cài đặt bị hạn chế' trước."
                )
                .setPositiveButton("Đi tới cài đặt") { _, _ -> openNotificationListenerSettings() }
                .setNeutralButton("Thông tin App") { _, _ -> openAppDetailsSettings() }
                .setNegativeButton("Để sau", null)
                .show()
        }
    }

    private fun createStatusRow(): TextView = TextView(this).apply {
        textSize = 13.5f
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun createActionBtn(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 13.5f
        setTextColor(Color.parseColor("#E6EDF3"))
        isAllCaps = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        background = createRoundedBg("#21262D", 10f, "#30363D", 1)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(8)
        }
        setOnClickListener { onClick() }
    }

    private fun createRoundedBg(fillHex: String, radiusDp: Float, strokeHex: String?, strokeWidthDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp.toInt()).toFloat()
            setColor(Color.parseColor(fillHex))
            if (strokeHex != null && strokeWidthDp > 0) {
                setStroke(dp(strokeWidthDp), Color.parseColor(strokeHex))
            }
        }
    }

    private fun marginBottom(bottomDp: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(bottomDp)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun isNotificationServiceEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        return flat.contains(packageName)
    }

    private fun openNotificationListenerSettings() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: Exception) {
            openAppDetailsSettings()
        }
    }

    private fun requestIgnoreBatteryOptimizations() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            openAppDetailsSettings()
        }
    }

    private fun openHyperOsAutostartSettings() {
        val intents = listOf(
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            ),
            Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
            Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"
                )
                putExtra("extra_pkgname", packageName)
            }
        )
        for (intent in intents) {
            try {
                startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
        openAppDetailsSettings()
    }

    private fun openAppDetailsSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        }
        startActivity(intent)
    }
}
