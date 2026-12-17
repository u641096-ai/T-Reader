package com.example.textreader

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class AudioController(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val views: Views,
    private val onPickAudioRequested: () -> Unit,
    private val onRequestNotificationPermission: () -> Unit
) {

    data class Views(
        val viewerBottomBar: LinearLayout,
        val btnAudioLink: TextView,
        val btnAbRepeat: TextView,
        val btnPlayPause: TextView,
        val btnRewind: TextView,
        val btnForward: TextView,
        val tvAbStatus: TextView,
        val tvAudioTime: TextView,
        val seekBar: SeekBar
    )

    private val uiHandler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var isPlayerPrepared = false
    private var abRepeatState = 0   // 0=해제, 1=A 지정, 2=A-B 반복
    private var abStartMs = -1
    private var abEndMs = -1
    private var lastTimeUiUpdate = 0L
    private var audioFocusRequest: AudioFocusRequest? = null
    private var playerBookUri = ""
    private var activeBookUri = ""
    private var pausedByTransientLoss = false
    private var askedNotificationPermission = false

    private var rewindSeconds = 10
    private var forwardSeconds = 10

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        val mp = mediaPlayer
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                try { mp?.setVolume(0.3f, 0.3f) } catch (_: Exception) { }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                try {
                    if (mp != null && isPlayerPrepared && mp.isPlaying) {
                        mp.pause()
                        pausedByTransientLoss = true
                        views.btnPlayPause.text = "▶"
                    }
                } catch (_: Exception) { }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                try {
                    mp?.setVolume(1f, 1f)
                    if (pausedByTransientLoss && mp != null && isPlayerPrepared) {
                        mp.start()
                        views.btnPlayPause.text = "❚❚"
                        startProgressUpdater()
                    }
                } catch (_: Exception) { }
                pausedByTransientLoss = false
            }
        }
    }

    private val progressRunnable = object : Runnable {
        override fun run() {
            val mp = mediaPlayer ?: return
            if (!isPlayerPrepared) return
            try {
                if (!mp.isPlaying) return
                val position = mp.currentPosition
                val now = System.currentTimeMillis()
                if (abRepeatState == 2 && abEndMs > abStartMs && position >= abEndMs) {
                    mp.seekTo(abStartMs)
                    views.seekBar.progress = abStartMs
                    updateTimeLabel()
                    lastTimeUiUpdate = now
                } else {
                    views.seekBar.progress = position
                    if (now - lastTimeUiUpdate >= 400L) {
                        updateTimeLabel()
                        lastTimeUiUpdate = now
                    }
                }
            } catch (_: Exception) {
                return
            }
            uiHandler.postDelayed(this, if (abRepeatState == 2) 100L else 500L)
        }
    }

    fun init() {
        views.btnAudioLink.setOnClickListener {
            if (activeBookUri.isEmpty()) {
                Toast.makeText(context, "먼저 파일을 열어주세요.", Toast.LENGTH_SHORT).show()
            } else {
                onPickAudioRequested()
            }
        }

        views.btnAudioLink.setOnLongClickListener {
            if (activeBookUri.isNotEmpty() &&
                !prefs.getString("audio_$activeBookUri", "").isNullOrEmpty()
            ) {
                release(save = false)
                prefs.edit()
                    .remove("audio_$activeBookUri")
                    .remove("audiopos_$activeBookUri")
                    .apply()
                Toast.makeText(context, "오디오 연결을 해제했습니다.", Toast.LENGTH_SHORT).show()
            }
            true
        }

        views.btnAbRepeat.setOnClickListener { toggleAbRepeat() }
        views.btnPlayPause.setOnClickListener { togglePlayPause() }
        views.btnRewind.setOnClickListener { seekBySeconds(-rewindSeconds) }
        views.btnForward.setOnClickListener { seekBySeconds(forwardSeconds) }

        views.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && isPlayerPrepared) {
                    try { mediaPlayer?.seekTo(progress) } catch (_: Exception) { }
                    updateTimeLabel()
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        setAudioControlsEnabled(false)
    }

    fun updateSeekSeconds(rewindSec: Int, forwardSec: Int) {
        rewindSeconds = rewindSec
        forwardSeconds = forwardSec
    }

    fun applySizes(boxHeightPx: Int, btnTextSizeSp: Float) {
        views.viewerBottomBar.minimumHeight = boxHeightPx
        for (b in listOf(
            views.btnAudioLink,
            views.btnAbRepeat,
            views.btnPlayPause,
            views.btnRewind,
            views.btnForward
        )) {
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
        }
        views.tvAudioTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, maxOf(8f, btnTextSizeSp * 0.75f))
        views.tvAbStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, maxOf(8f, btnTextSizeSp * 0.65f))
    }

    fun onBookOpened(bookUri: String) {
        activeBookUri = bookUri
        val keepPlayer = mediaPlayer != null && playerBookUri == bookUri
        if (keepPlayer) {
            syncUi()
        } else {
            release(save = true)
            val linkedAudio = prefs.getString("audio_$bookUri", "") ?: ""
            if (linkedAudio.isNotEmpty()) preparePlayer(linkedAudio)
        }
    }

    fun onActiveBookCleared() {
        activeBookUri = ""
    }

    fun onBooksRemoved(removedUris: Set<String>) {
        if (playerBookUri in removedUris) release(save = false)
        if (activeBookUri in removedUris) activeBookUri = ""
    }

    fun onAudioPicked(audioUri: Uri) {
        if (activeBookUri.isEmpty()) return
        release(save = false)
        prefs.edit()
            .putString("audio_$activeBookUri", audioUri.toString())
            .remove("audiopos_$activeBookUri")
            .apply()
        preparePlayer(audioUri.toString())
        Toast.makeText(context, "오디오를 연결했습니다.", Toast.LENGTH_SHORT).show()
    }

    fun handleShortcutIndex(index: Int) {
        when (index) {
            0 -> togglePlayPause()
            1 -> seekBySeconds(-rewindSeconds)
            2 -> seekBySeconds(forwardSeconds)
            3 -> toggleAbRepeat()
        }
    }

    fun syncUi() {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared) return
        try {
            setAudioControlsEnabled(true)
            views.seekBar.max = maxOf(mp.duration, 0)
            views.seekBar.progress = mp.currentPosition
            views.btnPlayPause.text = if (mp.isPlaying) "❚❚" else "▶"
            updateTimeLabel()
            updateAbStatus()
            if (mp.isPlaying) startProgressUpdater()
        } catch (_: IllegalStateException) { }
    }

    fun savePosition() {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared || playerBookUri.isEmpty()) return
        try {
            prefs.edit().putInt("audiopos_$playerBookUri", mp.currentPosition).apply()
        } catch (_: Exception) { }
    }

    fun release(save: Boolean = true) {
        uiHandler.removeCallbacks(progressRunnable)
        if (save) savePosition()
        clearAbRepeat()
        pausedByTransientLoss = false
        abandonAudioFocus()
        stopKeepAlive()
        val mp = mediaPlayer
        playerBookUri = ""
        mediaPlayer = null
        isPlayerPrepared = false
        try { mp?.stop() } catch (_: Exception) { }
        try { mp?.release() } catch (_: Exception) { }
        views.btnPlayPause.text = "▶"
        setAudioControlsEnabled(false)
        views.seekBar.progress = 0
        views.tvAudioTime.text = "오디오 없음"
    }

    fun destroy() {
        AudioKeepAliveService.onStopRequested = null
        release(save = true)
        uiHandler.removeCallbacksAndMessages(null)
    }

    private fun setAudioControlsEnabled(enabled: Boolean) {
        for (b in listOf(views.btnAbRepeat, views.btnPlayPause, views.btnRewind, views.btnForward)) {
            b.isEnabled = enabled
            b.alpha = if (enabled) 1f else 0.35f
        }
        views.seekBar.isEnabled = enabled
    }

    private fun preparePlayer(uriStr: String) {
        release(save = true)
        val boundBook = activeBookUri
        playerBookUri = boundBook
        views.tvAudioTime.text = "준비 중..."
        try {
            val appCtx = context.applicationContext
            val newPlayer = MediaPlayer()
            newPlayer.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            if (context.checkSelfPermission(android.Manifest.permission.WAKE_LOCK) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                newPlayer.setWakeMode(appCtx, PowerManager.PARTIAL_WAKE_LOCK)
            }
            newPlayer.setDataSource(appCtx, Uri.parse(uriStr))
            newPlayer.setOnPreparedListener { mp ->
                if (mp !== mediaPlayer) return@setOnPreparedListener
                isPlayerPrepared = true
                setAudioControlsEnabled(true)
                views.btnPlayPause.text = "▶"
                views.seekBar.max = maxOf(mp.duration, 0)
                val savedPos = prefs.getInt("audiopos_$boundBook", 0)
                if (savedPos > 0 && savedPos < mp.duration) {
                    try { mp.seekTo(savedPos) } catch (_: Exception) { }
                    views.seekBar.progress = savedPos
                }
                updateTimeLabel()
            }
            newPlayer.setOnCompletionListener { completed ->
                if (completed !== mediaPlayer) return@setOnCompletionListener
                if (abRepeatState == 2 && abEndMs > abStartMs) {
                    try {
                        completed.seekTo(abStartMs)
                        completed.start()
                        views.btnPlayPause.text = "❚❚"
                        startProgressUpdater()
                    } catch (_: IllegalStateException) {
                        views.btnPlayPause.text = "▶"
                        abandonAudioFocus()
                    }
                } else {
                    try { completed.seekTo(0) } catch (_: Exception) { }
                    views.seekBar.progress = 0
                    views.btnPlayPause.text = "▶"
                    abandonAudioFocus()
                    stopKeepAlive()
                    updateTimeLabel()
                }
            }
            newPlayer.setOnErrorListener { mp, _, _ ->
                if (mp === mediaPlayer) {
                    release(save = false)
                    views.tvAudioTime.text = "오디오 오류"
                }
                true
            }
            mediaPlayer = newPlayer
            newPlayer.prepareAsync()
        } catch (_: Exception) {
            release(save = false)
            views.tvAudioTime.text = "재생 불가"
            Toast.makeText(context, "오디오를 열 수 없습니다. ❖로 다시 연결해 보세요.", Toast.LENGTH_LONG).show()
        }
    }

    private fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared) return
        try {
            if (mp.isPlaying) {
                mp.pause()
                views.btnPlayPause.text = "▶"
                pausedByTransientLoss = false
                abandonAudioFocus()
                stopKeepAlive()
            } else {
                requestAudioFocus()
                mp.start()
                views.btnPlayPause.text = "❚❚"
                startProgressUpdater()
                startKeepAlive()
            }
        } catch (_: IllegalStateException) { }
    }

    private fun pausePlayback() {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared) return
        try {
            if (mp.isPlaying) mp.pause()
        } catch (_: IllegalStateException) { }
        views.btnPlayPause.text = "▶"
        pausedByTransientLoss = false
        abandonAudioFocus()
        stopKeepAlive()
    }

    private fun startKeepAlive() {
        if (Build.VERSION.SDK_INT >= 33 && !askedNotificationPermission &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            askedNotificationPermission = true
            onRequestNotificationPermission()
        }
        AudioKeepAliveService.onStopRequested = { pausePlayback() }
        try { AudioKeepAliveService.start(context) } catch (_: Exception) { }
    }

    private fun stopKeepAlive() {
        try { AudioKeepAliveService.stop(context) } catch (_: Exception) { }
    }

    private fun requestAudioFocus() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(audioFocusListener)
                .build()
                .also { audioFocusRequest = it }
            am.requestAudioFocus(req)
        } catch (_: Exception) { }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val req = audioFocusRequest ?: return
        try {
            (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(req)
        } catch (_: Exception) { }
    }

    private fun seekBySeconds(deltaSec: Int) {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared) return
        try {
            val dur = mp.duration
            if (dur <= 0) return
            val target = (mp.currentPosition + deltaSec * 1000).coerceIn(0, dur)
            mp.seekTo(target)
            views.seekBar.progress = target
            updateTimeLabel()
        } catch (_: IllegalStateException) { }
    }

    private fun startProgressUpdater() {
        uiHandler.removeCallbacks(progressRunnable)
        uiHandler.post(progressRunnable)
    }

    private fun toggleAbRepeat() {
        val mp = mediaPlayer
        if (!isPlayerPrepared || mp == null) {
            Toast.makeText(context, "오디오가 준비된 뒤 사용할 수 있습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            when (abRepeatState) {
                0 -> {
                    abStartMs = mp.currentPosition.coerceIn(0, maxOf(mp.duration, 0))
                    abEndMs = -1
                    abRepeatState = 1
                    updateAbStatus()
                    Toast.makeText(context, "A 시작점 설정", Toast.LENGTH_SHORT).show()
                }
                1 -> {
                    val candidateEnd = mp.currentPosition.coerceIn(0, maxOf(mp.duration, 0))
                    if (candidateEnd <= abStartMs) {
                        Toast.makeText(context, "B 지점은 A 지점보다 뒤에 설정하세요.", Toast.LENGTH_SHORT).show()
                        return
                    }
                    abEndMs = candidateEnd
                    abRepeatState = 2
                    updateAbStatus()
                    mp.seekTo(abStartMs)
                    views.seekBar.progress = abStartMs
                    updateTimeLabel()
                    if (mp.isPlaying) startProgressUpdater()
                    Toast.makeText(context, "A-B 구간 반복 시작", Toast.LENGTH_SHORT).show()
                }
                else -> {
                    clearAbRepeat()
                    Toast.makeText(context, "A-B 반복 해제", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (_: IllegalStateException) {
            Toast.makeText(context, "구간 반복을 설정할 수 없습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateAbStatus() {
        if (abRepeatState == 0) {
            views.tvAbStatus.text = ""
            views.tvAbStatus.visibility = View.GONE
            return
        }
        val aText = "A ${formatAudioPosition(abStartMs)}"
        val bText = if (abRepeatState == 2) "B ${formatAudioPosition(abEndMs)}" else "B --:--"
        views.tvAbStatus.text = "$aText  $bText"
        views.tvAbStatus.visibility = View.VISIBLE
    }

    private fun formatAudioPosition(positionMs: Int): String {
        val totalSeconds = maxOf(positionMs, 0) / 1000
        return String.format(Locale.US, "%02d:%02d", totalSeconds / 60, totalSeconds % 60)
    }

    private fun clearAbRepeat() {
        abRepeatState = 0
        abStartMs = -1
        abEndMs = -1
        updateAbStatus()
    }

    private fun updateTimeLabel() {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared) return
        try {
            val cur = mp.currentPosition / 1000
            val dur = maxOf(mp.duration, 0) / 1000
            views.tvAudioTime.text =
                String.format(Locale.US, "%02d:%02d / %02d:%02d", cur / 60, cur % 60, dur / 60, dur % 60)
        } catch (_: IllegalStateException) { }
    }
}
