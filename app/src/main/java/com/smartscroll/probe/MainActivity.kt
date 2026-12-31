package com.smartscroll.probe

import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.widget.ImageView
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.service.notification.NotificationListenerService

class SessionAccess : NotificationListenerService() {
    override fun onListenerConnected() { ProbeService.current?.refreshAccess() }
    override fun onListenerDisconnected() { ProbeService.current?.refreshAccess() }
}

class MainActivity : Activity() {
    private val ink by lazy { getColor(R.color.brand_navy) }
    private val muted = Color.parseColor("#506672")
    private val mint = Color.parseColor("#7DF2D1")
    private lateinit var state: TextView
    private lateinit var hint: TextView
    private lateinit var toggle: Button
    private lateinit var sleep: Button
    private lateinit var battery: Button
    private val samsung = android.os.Build.MANUFACTURER.equals("samsung", ignoreCase = true)
    private val packageUri get() = Uri.fromParts("package", packageName, null)

    private fun exempt() =
        getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true

    private fun openSettings(vararg options: Intent) {
        for (option in options) {
            try {
                startActivity(option)
                return
            } catch (_: android.content.ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
        }
        android.widget.Toast.makeText(this, "휴대폰 설정에서 배터리 항목을 확인해 주세요.", android.widget.Toast.LENGTH_LONG).show()
    }

    private fun explainBattery() {
        android.app.AlertDialog.Builder(this)
            .setTitle("자동 넘김이 멈추지 않도록 설정할까요?")
            .setMessage("다른 앱에서 영상을 볼 때 휴대폰이 Smart Scroll을 잠시 멈출 수 있어요. " +
                "다음 화면에서 배터리 최적화 예외를 허용하면 중단을 줄일 수 있지만 배터리 사용량이 늘 수 있어요. " +
                "허용하지 않아도 앱을 사용할 수 있어요.")
            .setPositiveButton("설정 계속하기") { _, _ ->
                openSettings(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri),
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
            }
            .setNegativeButton("나중에", null)
            .show()
    }

    private fun choose(title: String, options: List<Int>, current: Int, unit: String, save: (Int) -> Unit) {
        val labels = options.map { if (it == 0) "사용 안 함" else "$it$unit" }
        android.app.AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), options.indexOf(current)) { dialog, index ->
                save(options[index])
                dialog.dismiss()
                render()
            }.show()
    }

    private lateinit var delay: Button
    private val settings by lazy { getSharedPreferences("reels", MODE_PRIVATE) }
    private val durations = listOf(0, 30, 60, 90, 120)

    private fun durationLabel(seconds: Int) = if (seconds == 0) "사용 안 함" else "${seconds}초"
    private lateinit var access: Button
    private lateinit var notification: Button

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun LinearLayout.card(color: Int = Color.WHITE) = LinearLayout(context).also {
        it.orientation = LinearLayout.VERTICAL
        it.background = shape(color, 22)
        it.setPadding(dp(18), dp(16), dp(18), dp(16))
        addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
    }

    private fun LinearLayout.label(value: String, size: Int, color: Int, bold: Boolean = false) =
        TextView(context).also {
            it.text = value
            it.textSize = size.toFloat()
            it.setTextColor(color)
            if (bold) it.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            it.setPadding(0, dp(3), 0, dp(3))
            addView(it)
        }

    private fun LinearLayout.control(action: () -> Unit) = Button(context).also {
        it.isAllCaps = false
        it.textSize = 15f
        it.setTextColor(ink)
        it.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        it.setPadding(dp(14), dp(8), dp(14), dp(8))
        it.background = shape(Color.parseColor("#EFF5F5"), 14)
        it.setOnClickListener { _ -> action() }
        addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F2F6F7"))
            addView(panel)
            setOnApplyWindowInsetsListener { _, insets ->
                @Suppress("DEPRECATION")
                val safe = insets.systemWindowInsets
                setPadding(safe.left, safe.top, safe.right, safe.bottom)
                panel.setPadding(dp(18), dp(14), dp(18), dp(22))
                insets
            }
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_scroll)
            background = shape(ink, 13)
        }, dp(42), dp(42))
        header.label("Smart Scroll", 23, ink, true).setPadding(dp(12), 0, 0, 0)
        panel.addView(header)
        panel.card(ink).apply {
            state = label("", 21, mint, true)
            hint = label("", 14, Color.WHITE)
            toggle = control {
                val service = ProbeService.current
                if (service == null && settings.getBoolean("enabled", false))
                    settings.edit().putBoolean("enabled", false).remove("deadline").apply()
                else if (service == null) startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                else service.setEnabled(!service.running)
                render()
            }.apply {
                gravity = Gravity.CENTER
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            }
        }
        panel.card().apply {
            label("배터리 설정  ·  선택", 17, ink, true)
            battery = control {
                if (exempt()) openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
                else explainBattery()
            }
            label("백그라운드에서 자동 넘김이 멈춘다면 배터리 제한을 확인하세요.", 14, muted)
            if (samsung) {
                control {
                    openSettings(Intent("com.samsung.android.sm.ACTION_BATTERY").setPackage("com.samsung.android.lool"),
                        Intent(Intent.ACTION_POWER_USAGE_SUMMARY), Intent(Settings.ACTION_SETTINGS))
                }.text = "삼성 배터리 설정 열기    ›"
                label("‘제한 없음’이면 자동 절전 예외 목록에 표시되지 않을 수 있어요. 최적화를 유지하려면 배터리 → 백그라운드 앱 사용 제한 → 자동 절전 예외 앱에서 Smart Scroll을 추가하세요.", 14, muted)
            }
        }
        panel.card().apply {
            label("시청 중 제어", 17, ink, true)
            sleep = control {
                choose("자동 넘김 중지 예약", listOf(0, 1, 15, 30, 45, 60, 90), -1, "분 후") {
                    ProbeService.current?.setSleep(it)
                }
            }
        }
        panel.card().apply {
            label("빠른 설정 버튼  ·  선택", 17, ink, true)
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                control {
                    val statusBar = getSystemService(android.app.StatusBarManager::class.java)
                    if (statusBar == null) {
                        android.widget.Toast.makeText(this@MainActivity, "빠른 설정 편집에서 직접 추가해 주세요.", android.widget.Toast.LENGTH_SHORT).show()
                        return@control
                    }
                    statusBar.requestAddTileService(
                        ComponentName(this@MainActivity, ScrollTile::class.java), "Smart Scroll",
                        android.graphics.drawable.Icon.createWithResource(this@MainActivity, R.drawable.ic_scroll),
                        mainExecutor
                    ) { result ->
                        val message = when (result) {
                            android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "빠른 설정에 추가했어요."
                            android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "이미 추가되어 있어요."
                            else -> "빠른 설정 편집에서 Smart Scroll을 추가할 수 있어요."
                        }
                        android.widget.Toast.makeText(this@MainActivity, message, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }.text = "빠른 설정에 버튼 추가    ＋"
            } else label("빠른 설정 편집에서 Smart Scroll을 추가하세요.", 14, muted)
            label("빠른 설정창을 내려 자동 넘김을 켜고 끌 수 있어요. 버튼을 옮기거나 빼려면 빠른 설정창에서 편집을 누르세요.", 13, muted)
        }
        panel.card().apply {
            label("재생 막대가 없는 릴스", 17, ink, true)
            delay = control {
                val selected = durations.indexOf(settings.getInt("idleSeconds", 90))
                android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("조작이 없을 때 자동 넘김")
                    .setSingleChoiceItems(durations.map(::durationLabel).toTypedArray(), selected) { dialog, index ->
                        settings.edit().putInt("idleSeconds", durations[index]).apply()
                        ProbeService.current?.updateDelay(durations[index])
                        dialog.dismiss()
                        render()
                    }.show()
            }
            label("사진과 슬라이드도 조작이 없으면 넘어가요. 일시정지 중에도 적용될 수 있어요.", 13, muted)
        }
        panel.card().apply {
            label("휴대폰 권한", 17, ink, true)
            access = control { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            label("재생 막대를 읽고 다음 영상으로 넘길 때 필요해요.", 14, muted)
            notification = control { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            label("재생 상태 진단용이에요. 알림 내용은 읽지 않으며 꺼도 자동 넘김은 작동해요.", 14, muted)
        }
        setContentView(scroll)
        if (!settings.getBoolean("batteryIntroShown", false)) {
            settings.edit().putBoolean("batteryIntroShown", true).apply()
            if (!exempt()) explainBattery()
        }
    }

    override fun onResume() {
        super.onResume()
        ProbeService.onChange = ::render
        render()
    }

    override fun onPause() {
        ProbeService.onChange = null
        super.onPause()
    }

    private fun render() {
        val service = ProbeService.current
        battery.text = if (exempt()) "배터리 최적화  ·  예외 적용됨    ›" else "배터리 최적화 예외 요청    ›"
        val allowed = getSystemService(NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(ComponentName(this, SessionAccess::class.java)) == true
        val running = service?.running ?: settings.getBoolean("enabled", false)
        val deadline = settings.getLong("deadline", 0)
        sleep.isEnabled = service != null && running
        sleep.text = when {
            !sleep.isEnabled -> "취침 타이머  ·  자동 넘김 시작 후 설정"
            deadline == 0L -> "취침 타이머  ·  사용 안 함    ›"
            else -> "취침 타이머  ·  " + android.text.format.DateFormat.format("HH:mm", deadline) + "에 중지    ›"
        }
        delay.text = getString(R.string.idle_delay, durationLabel(settings.getInt("idleSeconds", 90)))
        access.text = if (service == null) "접근성  ·  필수  ·  꺼짐    ›" else "접근성  ·  필수  ·  켜짐    ›"
        notification.text = if (allowed) "알림 접근  ·  선택  ·  켜짐    ›" else "알림 접근  ·  선택  ·  꺼짐    ›"
        state.text = when {
            service == null && running -> "접근성 연결 대기 중"
            service == null -> "먼저 접근성을 켜 주세요"
            running -> "자동 넘김 켜짐"
            else -> "자동 넘김 꺼짐"
        }
        hint.text = when {
            service == null && running -> "접근성을 켜면 자동 넘김이 다시 시작돼요."
            service == null -> "설치된 앱에서 Smart Scroll을 켜면 다음 영상으로 넘길 수 있어요."
            running -> "쇼츠와 릴스가 반복되면 다음 영상으로 넘겨요. 화면을 잠그면 잠시 멈춰요."
            else -> "쇼츠와 릴스의 자동 넘김을 한 번에 켤 수 있어요."
        }
        toggle.text = when {
            running -> "자동 넘김 중지"
            service == null -> "접근성 설정 열기"
            else -> "자동 넘김 시작"
        }
        toggle.background = shape(if (running) Color.WHITE else mint, 14)
    }
}
