package com.example.gmapsbridge

import android.Manifest
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private var hasPromptedThisSession = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        tvStatus = TextView(this).apply {
            textSize = 15f
            setPadding(0, 0, 0, 32)
        }

        val btnAutoSetup = Button(this).apply {
            text = "Kiểm tra & Đề nghị cấp quyền tự động"
            setOnClickListener {
                hasPromptedThisSession = false
                checkAndRequestAllPermissions()
            }
        }

        val btnNotifAccess = Button(this).apply {
            text = "1. Quyền Đọc thông báo (Notification Access)"
            setOnClickListener {
                openNotificationListenerSettings()
            }
        }

        val btnHyperOsAutostart = Button(this).apply {
            text = "2. Bật Tự khởi chạy (HyperOS Autostart)"
            setOnClickListener {
                openHyperOsAutostartSettings()
            }
        }

        val btnBattery = Button(this).apply {
            text = "3. Tắt tiết kiệm pin (Không hạn chế)"
            setOnClickListener {
                requestIgnoreBatteryOptimizations()
            }
        }

        val btnAppInfo = Button(this).apply {
            text = "4. Mở Thông tin ứng dụng (Bật Cài đặt bị hạn chế)"
            setOnClickListener {
                openAppDetailsSettings()
            }
        }

        val btnTest = Button(this).apply {
            text = "5. Test gửi thông báo gọn lên Mi Band 6"
            setOnClickListener {
                val testIntent = Intent(this@MainActivity, MapsBridgeService::class.java).apply {
                    action = MapsBridgeService.ACTION_TEST_NOTIFY
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(testIntent)
                } else {
                    startService(testIntent)
                }
                Toast.makeText(this@MainActivity, "Đã bắn thông báo test!", Toast.LENGTH_SHORT).show()
            }
        }

        layout.addView(tvStatus)
        layout.addView(btnAutoSetup)
        layout.addView(btnNotifAccess)
        layout.addView(btnHyperOsAutostart)
        layout.addView(btnBattery)
        layout.addView(btnAppInfo)
        layout.addView(btnTest)
        setContentView(layout)
    }

    override fun onResume() {
        super.onResume()
        updateStatusText()

        // Ép hệ thống bind lại Service ngay khi có quyền
        if (isNotificationServiceEnabled()) {
            NotificationListenerService.requestRebind(
                ComponentName(this, MapsBridgeService::class.java)
            )
        }

        // Tự động đề nghị cấp các quyền còn thiếu ngay khi mở app
        if (!hasPromptedThisSession) {
            hasPromptedThisSession = true
            checkAndRequestAllPermissions()
        }
    }

    private fun checkAndRequestAllPermissions() {
        // Bước 1: Xin quyền POST_NOTIFICATIONS (Android 13+ / HyperOS)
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

        // Bước 2: Đề nghị tắt tối ưu hóa pin (Popup hệ thống trực tiếp)
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            requestIgnoreBatteryOptimizations()
            return
        }

        // Bước 3: Đề nghị bật quyền Đọc thông báo nếu chưa bật
        if (!isNotificationServiceEnabled()) {
            AlertDialog.Builder(this)
                .setTitle("Cần cấp quyền Đọc thông báo")
                .setMessage(
                    "App cần quyền đọc thông báo để bắt chỉ đường Google Maps.\n\n" +
                    "Lưu ý trên HyperOS: Nếu mục 'Maps Text Bridge' bị mờ không gạt được, " +
                    "hãy vào Thông tin ứng dụng -> bật 'Cho phép cài đặt bị hạn chế' trước."
                )
                .setPositiveButton("Đi tới cài đặt") { _, _ ->
                    openNotificationListenerSettings()
                }
                .setNeutralButton("Mở Thông tin App") { _, _ ->
                    openAppDetailsSettings()
                }
                .setNegativeButton("Để sau", null)
                .show()
            return
        }

        // Bước 4: Nhắc bật Autostart trên HyperOS (chỉ nhắc 1 lần bằng SharedPreferences)
        val prefs = getSharedPreferences("bridge_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("asked_hyperos_autostart", false)) {
            prefs.edit().putBoolean("asked_hyperos_autostart", true).apply()
            AlertDialog.Builder(this)
                .setTitle("Cấu hình chạy ngầm HyperOS")
                .setMessage(
                    "Để HyperOS không tự tắt app khi khóa màn hình, bạn hãy bật 'Tự khởi chạy' (Autostart) " +
                    "và đặt Tiết kiệm pin thành 'Không hạn chế'."
                )
                .setPositiveButton("Mở Tự khởi chạy") { _, _ ->
                    openHyperOsAutostartSettings()
                }
                .setNegativeButton("Đã bật", null)
                .show()
        }
    }

    private fun updateStatusText() {
        val hasListener = isNotificationServiceEnabled()
        val hasPost = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val ignoringBattery = pm.isIgnoringBatteryOptimizations(packageName)

        tvStatus.text = buildString {
            append("TRẠNG THÁI QUYỀN (HYPEROS):\n")
            append("• Đọc thông báo Maps: ${if (hasListener) "✅ ĐÃ BẬT" else "❌ CHƯA BẬT"}\n")
            append("• Gửi thông báo sang Band: ${if (hasPost) "✅ ĐÃ BẬT" else "❌ CHƯA BẬT"}\n")
            append("• Bỏ qua tối ưu pin: ${if (ignoringBattery) "✅ ĐÃ BẬT" else "❌ CHƯA BẬT"}")
        }
    }

    private fun isNotificationServiceEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        return flat.contains(packageName)
    }

    private fun openNotificationListenerSettings() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (e: Exception) {
            openAppDetailsSettings()
        }
    }

    private fun requestIgnoreBatteryOptimizations() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (e: Exception) {
            openAppDetailsSettings()
        }
    }

    /**
     * Gọi thẳng trang quản lý Tự khởi chạy (Autostart) đặc thù của Xiaomi HyperOS / MIUI
     */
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
