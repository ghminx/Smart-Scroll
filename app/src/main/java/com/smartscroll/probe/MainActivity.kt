package com.smartscroll.probe

import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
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
    private val teal = Color.parseColor("#006D62")
    private val mint = Color.parseColor("#7DF2D1")
    private lateinit var state: TextView
    private lateinit var hint: TextView
    private lateinit var toggle: Button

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
                    settings.edit().putBoolean("enabled", false).apply()
                else if (service == null) startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                else service.setEnabled(!service.running)
                render()
            }.apply {
                gravity = Gravity.CENTER
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            }
        }
        panel.card().apply {
            label("자동 넘김 대상", 17, ink, true)
            label("Instagram 릴스", 15, teal, true)
            label("영상이 끝나고 처음부터 다시 재생되면 넘겨요.", 14, muted)
            label("YouTube 쇼츠", 15, teal, true)
            label("재생 시간이 표시되는 쇼츠는 영상이 끝나면 넘겨요.", 14, muted)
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
        val allowed = getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(this, SessionAccess::class.java))
        val running = service?.running ?: settings.getBoolean("enabled", false)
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
            running -> "화면이 잠기면 잠시 멈춰요. 재부팅 후에도 잠금을 풀면 다시 작동해요."
            else -> "한 번 시작하면 앱을 옮길 때마다 다시 켤 필요가 없어요."
        }
        toggle.text = when {
            running -> "자동 넘김 중지"
            service == null -> "접근성 설정 열기"
            else -> "자동 넘김 시작"
        }
        toggle.background = shape(if (running) Color.WHITE else mint, 14)
    }
}
