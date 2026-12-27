package com.smartscroll.probe

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock

class MediaProbe(context: Context, private val log: (String) -> Unit, private val status: (String) -> Unit) {
    private val access = ComponentName(context, SessionAccess::class.java)
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private var target: String? = null
    private var controller: MediaController? = null
    private var callback: MediaController.Callback? = null
    private var listening = false
    private var progress = Progress()
    private var previousId: String? = null
    private var lastState: PlaybackState? = null
    var interaction = false

    private val listener = MediaSessionManager.OnActiveSessionsChangedListener { sessions ->
        if (listening) select(sessions.orEmpty())
    }

    fun start(app: String) {
        stop()
        target = app
        if (!notifications.isNotificationListenerAccessGranted(access)) {
            status("권한 없음")
            log("media=permission_missing")
            return
        }
        try {
            manager.addOnActiveSessionsChangedListener(listener, access)
            listening = true
            select(manager.getActiveSessions(access))
        } catch (_: SecurityException) {
            stop()
            status("접근 불가")
            log("media=access_denied")
        }
    }

    private fun select(sessions: List<MediaController>) {
        val matching = sessions.filter { it.packageName == target }
        val selected = matching.singleOrNull()
        if (selected == null) {
            detach()
            status(if (matching.isEmpty()) "미관측" else "여러 세션 감지")
            log(if (matching.isEmpty()) "media=no_session" else "media=ambiguous count=${matching.size}")
            return
        }
        if (controller?.sessionToken == selected.sessionToken) return
        detach()
        controller = selected
        val observer = object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) {
                if (controller === selected) record(selected.playbackState, metadata, "metadata")
            }

            override fun onPlaybackStateChanged(state: PlaybackState?) {
                if (controller === selected) record(state, selected.metadata, "state")
            }

            override fun onSessionDestroyed() {
                if (controller === selected) {
                    detach()
                    status("연결 종료")
                    log("media=destroyed")
                }
            }
        }
        callback = observer
        selected.registerCallback(observer)
        record(selected.playbackState, selected.metadata, "attached")
    }

    private fun record(state: PlaybackState?, metadata: MediaMetadata?, source: String) {
        val now = SystemClock.elapsedRealtime()
        val id = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)?.takeIf { it.isNotBlank() }
        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 }
        val position = state?.position?.takeIf { it >= 0 }
        val ratio = if (duration != null && position != null)
            fraction(position.toDouble(), 0.0, duration.toDouble()) else null
        val changed = if (previousId != null && id != null) previousId != id else null
        val playing = state?.state == PlaybackState.STATE_PLAYING
        status(when {
            state == null || state.state == PlaybackState.STATE_NONE -> "재생 상태 미제공"
            position == null -> "위치 미제공"
            else -> "보고 위치 ${position / 1000}초"
        })
        val duplicate = state != null && id == previousId && !interaction &&
            state.lastPositionUpdateTime == lastState?.lastPositionUpdateTime &&
            state.position == lastState?.position && state.state == lastState?.state
        val signal = if (duplicate) "unchanged"
            else progress.sample(now, ratio, id, playing, interaction)
        previousId = id
        lastState = state
        interaction = false
        log("media=$source hasId=${id != null} idChanged=$changed durationMs=$duration " +
            "positionMs=$position state=${state?.state} speed=${state?.playbackSpeed} " +
            "updatedMs=${state?.lastPositionUpdateTime} ratio=$ratio signal=$signal")
    }

    fun tick() {
        if (listening && !notifications.isNotificationListenerAccessGranted(access)) {
            stop()
            status("권한 해제")
            log("media=permission_revoked")
            return
        }
        val state = lastState ?: return
        val age = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime
        val estimate = if (state.state == PlaybackState.STATE_PLAYING && state.position >= 0 &&
            state.lastPositionUpdateTime > 0 && age >= 0 && state.playbackSpeed.isFinite())
            state.position + (age * state.playbackSpeed).toLong() else null
        log("media=sample estimateMs=$estimate updateAgeMs=$age")
    }

    private fun detach() {
        callback?.let { controller?.unregisterCallback(it) }
        controller = null
        callback = null
        progress = Progress()
        previousId = null
        lastState = null
        interaction = false
    }

    fun stop() {
        if (listening) manager.removeOnActiveSessionsChangedListener(listener)
        listening = false
        target = null
        detach()
    }
}
