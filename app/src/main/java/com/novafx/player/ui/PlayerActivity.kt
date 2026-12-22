package com.novafx.player.ui

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.ColorStateList
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Rational
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.SubtitleView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.novafx.player.R
import com.novafx.player.data.PlayerPrefs
import com.novafx.player.data.VideoScanner
import com.novafx.player.gl.VideoGlRenderer
import com.novafx.player.gl.VideoGlSurfaceView
import com.novafx.player.model.AspectMode
import com.novafx.player.model.ScaleFactor
import com.novafx.player.model.UpscaleMode
import kotlin.math.abs
import kotlin.math.roundToInt

class PlayerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TITLE = "extra_title"
    }

    private lateinit var prefs: PlayerPrefs
    private lateinit var audioManager: AudioManager

    private lateinit var glSurfaceView: VideoGlSurfaceView
    private lateinit var subtitleView: SubtitleView
    private lateinit var hudOverlay: FrameLayout
    private lateinit var tvStatsBadge: TextView
    private lateinit var tvSplitBefore: TextView
    private lateinit var tvSplitAfter: TextView
    private lateinit var tvOsd: TextView
    private lateinit var pbBuffering: ProgressBar
    private lateinit var btnUnlockOnly: ImageButton

    private lateinit var tvVideoName: TextView
    private lateinit var btnUpscaleMenu: TextView
    private lateinit var btnSplitCompare: ImageButton
    private lateinit var btnAudioTrack: ImageButton
    private lateinit var btnSubtitles: ImageButton
    private lateinit var btnPip: ImageButton
    private lateinit var btnPlayerBack: ImageButton

    private lateinit var tvCurrentTime: TextView
    private lateinit var tvTotalTime: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var btnLock: ImageButton
    private lateinit var btnSpeed: TextView
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnScaleQuick: TextView
    private lateinit var btnAspect: ImageButton

    private var renderer: VideoGlRenderer? = null
    private var player: ExoPlayer? = null
    private var activeSurface: Surface? = null
    private var currentUri: Uri? = null
    private var externalSubtitles: MutableList<MediaItem.SubtitleConfiguration> = mutableListOf()

    private val handler = Handler(Looper.getMainLooper())
    private var isLocked = false
    private var hudVisible = true
    private var userSeeking = false

    // Gesture state
    private enum class GestureAxis { NONE, BRIGHTNESS, VOLUME, SEEK, SPLIT }
    private var gestureAxis = GestureAxis.NONE
    private var startVolume = 0
    private var maxVolume = 15
    private var startBrightness = 0.5f
    private var startSeekMs = 0L
    private var targetSeekMs = 0L

    private lateinit var gestureDetector: GestureDetector
    private lateinit var scaleDetector: ScaleGestureDetector

    private val hideHudRunnable = Runnable { setHudVisible(false) }
    private val hideOsdRunnable = Runnable { tvOsd.visibility = View.GONE }
    private val progressTicker = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && !userSeeking) {
                val dur = p.duration.coerceAtLeast(0L)
                val pos = p.currentPosition.coerceAtLeast(0L)
                tvCurrentTime.text = VideoScanner.formatDuration(pos)
                tvTotalTime.text = VideoScanner.formatDuration(dur)
                if (dur > 0L) {
                    seekBar.max = 1000
                    seekBar.progress = ((pos * 1000L) / dur).toInt().coerceIn(0, 1000)
                }
            }
            handler.postDelayed(this, 400L)
        }
    }

    private val subtitlePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) attachExternalSubtitle(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_player)
        enterImmersiveMode()

        prefs = PlayerPrefs(this)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

        bindViews()
        setupRendererAndPlayer()
        setupControls()
        setupGestures()

        val uri = intent?.data
        if (uri == null) {
            Toast.makeText(this, R.string.video_open_error, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        currentUri = uri
        tvVideoName.text = intent.getStringExtra(EXTRA_TITLE) ?: resolveDisplayName(uri)
        loadMediaItem(uri, prefs.getResumePosition(uri.toString()))
        syncUiBadges()
        scheduleHideHud()
    }

    private fun bindViews() {
        glSurfaceView = findViewById(R.id.glSurfaceView)
        subtitleView = findViewById(R.id.subtitleView)
        hudOverlay = findViewById(R.id.hudOverlay)
        tvStatsBadge = findViewById(R.id.tvStatsBadge)
        tvSplitBefore = findViewById(R.id.tvSplitBefore)
        tvSplitAfter = findViewById(R.id.tvSplitAfter)
        tvOsd = findViewById(R.id.tvOsd)
        pbBuffering = findViewById(R.id.pbBuffering)
        btnUnlockOnly = findViewById(R.id.btnUnlockOnly)

        tvVideoName = findViewById(R.id.tvVideoName)
        btnUpscaleMenu = findViewById(R.id.btnUpscaleMenu)
        btnSplitCompare = findViewById(R.id.btnSplitCompare)
        btnAudioTrack = findViewById(R.id.btnAudioTrack)
        btnSubtitles = findViewById(R.id.btnSubtitles)
        btnPip = findViewById(R.id.btnPip)
        btnPlayerBack = findViewById(R.id.btnPlayerBack)

        tvCurrentTime = findViewById(R.id.tvCurrentTime)
        tvTotalTime = findViewById(R.id.tvTotalTime)
        seekBar = findViewById(R.id.seekBar)
        btnLock = findViewById(R.id.btnLock)
        btnSpeed = findViewById(R.id.btnSpeed)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnScaleQuick = findViewById(R.id.btnScaleQuick)
        btnAspect = findViewById(R.id.btnAspect)
    }

    private fun setupRendererAndPlayer() {
        val exo = ExoPlayer.Builder(this).build()
        player = exo
        exo.setPlaybackSpeed(prefs.playbackSpeed)

        val r = VideoGlRenderer(
            onSurfaceReady = { surface ->
                runOnUiThread {
                    activeSurface = surface
                    player?.setVideoSurface(surface)
                }
            },
            onFrameAvailableRequest = {
                glSurfaceView.requestRender()
            },
            onStatsUpdate = { s ->
                runOnUiThread {
                    if (prefs.showStats && !isInPictureInPictureMode) {
                        tvStatsBadge.visibility = View.VISIBLE
                        tvStatsBadge.text = "${s.srcW}×${s.srcH} → ${s.upW}×${s.upH} [${s.mode.shortLabel} • SS ${s.scaleFactor.label}] • ${s.fps} fps"
                    } else {
                        tvStatsBadge.visibility = View.GONE
                    }
                }
            }
        ).apply {
            upscaleMode = prefs.upscaleMode
            scaleFactor = prefs.scaleFactor
            sharpness = prefs.sharpness
            aspectMode = prefs.aspectMode
            splitEnabled = prefs.splitEnabled
        }
        renderer = r
        glSurfaceView.attachRenderer(r)

        exo.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                renderer?.setVideoSize(
                    videoSize.width,
                    videoSize.height,
                    videoSize.pixelWidthHeightRatio
                )
            }

            override fun onPlaybackStateChanged(state: Int) {
                pbBuffering.visibility = if (state == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
                if (state == Player.STATE_ENDED) {
                    btnPlayPause.setImageResource(R.drawable.ic_play)
                    setHudVisible(true)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                btnPlayPause.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
                window.decorView.keepScreenOn = isPlaying
            }

            override fun onCues(cueGroup: CueGroup) {
                subtitleView.setCues(cueGroup.cues)
            }

            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(
                    this@PlayerActivity,
                    "${getString(R.string.video_open_error)}: ${error.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        })
    }

    private fun setupControls() {
        btnPlayerBack.setOnClickListener { finish() }

        btnPlayPause.setOnClickListener {
            val p = player ?: return@setOnClickListener
            if (p.isPlaying) p.pause() else p.play()
            scheduleHideHud()
        }

        btnUpscaleMenu.setOnClickListener {
            showUpscaleDialog()
            handler.removeCallbacks(hideHudRunnable)
        }

        btnScaleQuick.setOnClickListener {
            val list = ScaleFactor.entries
            val next = list[(prefs.scaleFactor.ordinal + 1) % list.size]
            prefs.scaleFactor = next
            renderer?.scaleFactor = next
            glSurfaceView.requestRender()
            syncUiBadges()
            showOsd("Суперсэмплинг: ${next.label}")
            scheduleHideHud()
        }

        btnSplitCompare.setOnClickListener {
            val next = !prefs.splitEnabled
            prefs.splitEnabled = next
            renderer?.splitEnabled = next
            glSurfaceView.requestRender()
            syncUiBadges()
            showOsd(if (next) "A/B сравнение: ВКЛ (двигайте линию)" else "A/B сравнение: ВЫКЛ")
            scheduleHideHud()
        }

        btnAspect.setOnClickListener {
            cycleAspectMode()
            scheduleHideHud()
        }

        btnSpeed.setOnClickListener {
            showSpeedDialog()
            handler.removeCallbacks(hideHudRunnable)
        }

        btnAudioTrack.setOnClickListener {
            showTrackDialog(C.TRACK_TYPE_AUDIO)
            handler.removeCallbacks(hideHudRunnable)
        }

        btnSubtitles.setOnClickListener {
            showSubtitleMenu()
            handler.removeCallbacks(hideHudRunnable)
        }

        btnLock.setOnClickListener {
            isLocked = true
            setHudVisible(false)
            btnUnlockOnly.visibility = View.VISIBLE
            showOsd(getString(R.string.locked_msg))
        }

        btnUnlockOnly.setOnClickListener {
            isLocked = false
            btnUnlockOnly.visibility = View.GONE
            setHudVisible(true)
            showOsd(getString(R.string.unlocked_msg))
        }

        btnPip.setOnClickListener { enterPip() }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val dur = player?.duration?.coerceAtLeast(0L) ?: 0L
                    tvCurrentTime.text = VideoScanner.formatDuration((dur * progress) / 1000L)
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                userSeeking = true
                handler.removeCallbacks(hideHudRunnable)
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                userSeeking = false
                val dur = player?.duration?.coerceAtLeast(0L) ?: 0L
                val pos = (dur * (sb?.progress ?: 0)) / 1000L
                player?.seekTo(pos)
                scheduleHideHud()
            }
        })
    }

    private fun setupGestures() {
        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (isLocked) return false
                val r = renderer ?: return false
                val nextZoom = (r.zoomScale * detector.scaleFactor).coerceIn(1.0f, 3.0f)
                r.zoomScale = nextZoom
                glSurfaceView.requestRender()
                showOsd(String.format("Масштаб %.1f×", nextZoom))
                return true
            }
        })

        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (isLocked) {
                    btnUnlockOnly.visibility = if (btnUnlockOnly.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                } else {
                    setHudVisible(!hudVisible)
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isLocked) return false
                val w = glSurfaceView.width.coerceAtLeast(1)
                val p = player ?: return false
                when {
                    e.x < w * 0.35f -> {
                        val target = (p.currentPosition - 10_000L).coerceAtLeast(0L)
                        p.seekTo(target)
                        showOsd("−10 сек")
                    }
                    e.x > w * 0.65f -> {
                        val dur = p.duration.coerceAtLeast(0L)
                        val target = (p.currentPosition + 10_000L).coerceAtMost(dur)
                        p.seekTo(target)
                        showOsd("+10 сек")
                    }
                    else -> {
                        if (p.isPlaying) p.pause() else p.play()
                    }
                }
                return true
            }
        })

        var downX = 0f
        var downY = 0f
        val touchSlop = 22f

        glSurfaceView.setOnTouchListener { _, ev ->
            scaleDetector.onTouchEvent(ev)
            gestureDetector.onTouchEvent(ev)
            if (isLocked || scaleDetector.isInProgress) return@setOnTouchListener true

            val w = glSurfaceView.width.coerceAtLeast(1).toFloat()
            val h = glSurfaceView.height.coerceAtLeast(1).toFloat()

            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x
                    downY = ev.y
                    gestureAxis = GestureAxis.NONE
                    startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    startBrightness = currentWindowBrightness()
                    startSeekMs = player?.currentPosition ?: 0L
                    targetSeekMs = startSeekMs

                    val r = renderer
                    if (r != null && r.splitEnabled) {
                        val nx = r.lastNdcX.coerceAtLeast(0.05f)
                        val quadLeft = ((1f - nx) * 0.5f) * w
                        val quadW = nx * w
                        val splitScreenX = quadLeft + r.splitPos * quadW
                        if (abs(ev.x - splitScreenX) <= 56f * resources.displayMetrics.density) {
                            gestureAxis = GestureAxis.SPLIT
                        }
                    }
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - downX
                    val dy = downY - ev.y // up = positive

                    if (gestureAxis == GestureAxis.SPLIT) {
                        val nx = (renderer?.lastNdcX ?: 1f).coerceAtLeast(0.05f)
                        val quadLeft = ((1f - nx) * 0.5f) * w
                        val quadW = (nx * w).coerceAtLeast(1f)
                        val pos = ((ev.x - quadLeft) / quadW).coerceIn(0.05f, 0.95f)
                        renderer?.splitPos = pos
                        glSurfaceView.requestRender()
                        showOsd("A/B: ${(pos * 100f).roundToInt()}%")
                        return@setOnTouchListener true
                    }

                    if (gestureAxis == GestureAxis.NONE) {
                        if (abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                            gestureAxis = GestureAxis.SEEK
                        } else if (abs(dy) > touchSlop) {
                            gestureAxis = if (downX < w * 0.5f) GestureAxis.BRIGHTNESS else GestureAxis.VOLUME
                        }
                    }

                    when (gestureAxis) {
                        GestureAxis.BRIGHTNESS -> {
                            val next = (startBrightness + (dy / (h * 0.7f))).coerceIn(0.02f, 1.0f)
                            val lp = window.attributes
                            lp.screenBrightness = next
                            window.attributes = lp
                            showOsd("Яркость: ${(next * 100f).roundToInt()}%")
                        }
                        GestureAxis.VOLUME -> {
                            val delta = ((dy / (h * 0.65f)) * maxVolume).roundToInt()
                            val nextVol = (startVolume + delta).coerceIn(0, maxVolume)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                            val pct = ((nextVol * 100f) / maxVolume).roundToInt()
                            showOsd("Громкость: $pct%")
                        }
                        GestureAxis.SEEK -> {
                            val dur = player?.duration?.coerceAtLeast(0L) ?: 0L
                            if (dur > 0L) {
                                val deltaMs = ((dx / w) * 90_000f).toLong()
                                targetSeekMs = (startSeekMs + deltaMs).coerceIn(0L, dur)
                                val sign = if (deltaMs >= 0) "+" else "−"
                                showOsd("${VideoScanner.formatDuration(targetSeekMs)}
($sign${abs(deltaMs) / 1000L}с)")
                            }
                        }
                        else -> Unit
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (gestureAxis == GestureAxis.SEEK) {
                        player?.seekTo(targetSeekMs)
                    }
                    gestureAxis = GestureAxis.NONE
                }
            }
            true
        }
    }

    private fun showUpscaleDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_upscale, null)
        val rgModes = view.findViewById<RadioGroup>(R.id.rgModes)
        val rgScale = view.findViewById<RadioGroup>(R.id.rgScale)
        val sbSharpness = view.findViewById<SeekBar>(R.id.sbSharpness)
        val tvSharpVal = view.findViewById<TextView>(R.id.tvSharpnessValue)
        val swSplit = view.findViewById<SwitchMaterial>(R.id.swSplit)
        val swStats = view.findViewById<SwitchMaterial>(R.id.swStats)
        val btnClose = view.findViewById<Button>(R.id.btnCloseUpscale)

        val amber = ContextCompat.getColor(this, R.color.accent_amber)
        val cyan = ContextCompat.getColor(this, R.color.accent_cyan)
        val white = ContextCompat.getColor(this, R.color.white)
        val muted = ContextCompat.getColor(this, R.color.text_secondary)

        val dialog = AlertDialog.Builder(this)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        UpscaleMode.entries.forEach { mode ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = "${mode.title}
${mode.description}"
                setTextColor(white)
                buttonTintList = ColorStateList.valueOf(amber)
                textSize = 13f
                setPadding(10, 12, 10, 12)
                isChecked = (mode == prefs.upscaleMode)
                setOnCheckedChangeListener { _, checked ->
                    if (checked) {
                        prefs.upscaleMode = mode
                        renderer?.upscaleMode = mode
                        glSurfaceView.requestRender()
                        syncUiBadges()
                    }
                }
            }
            rgModes.addView(rb)
        }

        ScaleFactor.entries.forEach { sf ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = sf.label
                setTextColor(muted)
                buttonTintList = ColorStateList.valueOf(cyan)
                textSize = 13f
                isChecked = (sf == prefs.scaleFactor)
                layoutParams = RadioGroup.LayoutParams(0, RadioGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnCheckedChangeListener { _, checked ->
                    if (checked) {
                        setTextColor(cyan)
                        prefs.scaleFactor = sf
                        renderer?.scaleFactor = sf
                        glSurfaceView.requestRender()
                        syncUiBadges()
                    } else {
                        setTextColor(muted)
                    }
                }
            }
            rgScale.addView(rb)
        }

        val curSharp = (prefs.sharpness * 100f).roundToInt()
        sbSharpness.progress = curSharp
        tvSharpVal.text = "$curSharp%"
        sbSharpness.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                tvSharpVal.text = "$progress%"
                val s = progress / 100f
                prefs.sharpness = s
                renderer?.sharpness = s
                glSurfaceView.requestRender()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        swSplit.isChecked = prefs.splitEnabled
        swSplit.setOnCheckedChangeListener { _, checked ->
            prefs.splitEnabled = checked
            renderer?.splitEnabled = checked
            glSurfaceView.requestRender()
            syncUiBadges()
        }

        swStats.isChecked = prefs.showStats
        swStats.setOnCheckedChangeListener { _, checked ->
            prefs.showStats = checked
            tvStatsBadge.visibility = if (checked) View.VISIBLE else View.GONE
        }

        btnClose.setOnClickListener {
            dialog.dismiss()
            scheduleHideHud()
        }
        dialog.show()
    }

    private fun showSpeedDialog() {
        val speeds = arrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val labels = speeds.map { "${it}×" }.toTypedArray()
        val currentIdx = speeds.indexOfFirst { abs(it - prefs.playbackSpeed) < 0.05f }.coerceAtLeast(2)

        AlertDialog.Builder(this)
            .setTitle(R.string.playback_speed)
            .setSingleChoiceItems(labels, currentIdx) { d, which ->
                val sp = speeds[which]
                prefs.playbackSpeed = sp
                player?.setPlaybackSpeed(sp)
                btnSpeed.text = "${sp}×"
                d.dismiss()
                scheduleHideHud()
            }
            .show()
    }

    private fun showSubtitleMenu() {
        val options = arrayOf(
            getString(R.string.load_ext_subtitles),
            getString(R.string.subtitles) + " (встроенные дорожки)",
            getString(R.string.disable_subtitles)
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.subtitles)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> subtitlePicker.launch(arrayOf("*/*"))
                    1 -> showTrackDialog(C.TRACK_TYPE_TEXT)
                    2 -> {
                        val p = player ?: return@setItems
                        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .build()
                        subtitleView.setCues(emptyList())
                        showOsd("Субтитры выключены")
                    }
                }
            }
            .show()
    }

    private fun attachExternalSubtitle(uri: Uri) {
        val name = resolveDisplayName(uri).lowercase()
        val mime = when {
            name.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            name.endsWith(".ass") || name.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        val subCfg = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mime)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        externalSubtitles.add(subCfg)
        val curUri = currentUri ?: return
        val p = player ?: return
        val curPos = p.currentPosition
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
        loadMediaItem(curUri, curPos)
        showOsd("Субтитры подключены")
    }

    private fun showTrackDialog(trackType: Int) {
        val p = player ?: return
        val groups = p.currentTracks.groups.filter { it.type == trackType }
        if (groups.isEmpty()) {
            Toast.makeText(this, R.string.no_tracks, Toast.LENGTH_SHORT).show()
            return
        }
        val labels = mutableListOf<String>()
        val targets = mutableListOf<Pair<androidx.media3.common.Tracks.Group, Int>>()
        var checkedIdx = 0

        groups.forEachIndexed { gIdx, group ->
            for (t in 0 until group.length) {
                val fmt = group.getTrackFormat(t)
                val title = fmt.label ?: fmt.language ?: "Дорожка ${gIdx + 1}.${t + 1}"
                val extra = if (trackType == C.TRACK_TYPE_AUDIO && fmt.channelCount > 0) " (${fmt.channelCount}ch)" else ""
                if (group.isTrackSelected(t)) checkedIdx = labels.size
                labels.add("$title$extra")
                targets.add(group to t)
            }
        }

        val titleRes = if (trackType == C.TRACK_TYPE_AUDIO) R.string.audio_tracks else R.string.subtitles
        AlertDialog.Builder(this)
            .setTitle(titleRes)
            .setSingleChoiceItems(labels.toTypedArray(), checkedIdx) { d, which ->
                val (grp, idx) = targets[which]
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(trackType, false)
                    .setOverrideForType(TrackSelectionOverride(grp.mediaTrackGroup, idx))
                    .build()
                d.dismiss()
                scheduleHideHud()
            }
            .show()
    }

    private fun cycleAspectMode() {
        val list = AspectMode.entries
        val next = list[(prefs.aspectMode.ordinal + 1) % list.size]
        prefs.aspectMode = next
        renderer?.aspectMode = next
        renderer?.zoomScale = 1.0f
        glSurfaceView.requestRender()
        showOsd(next.label)
    }

    private fun syncUiBadges() {
        btnUpscaleMenu.text = prefs.upscaleMode.shortLabel
        btnScaleQuick.text = "SS ${prefs.scaleFactor.label}"
        btnSpeed.text = "${prefs.playbackSpeed}×"
        val splitOn = prefs.splitEnabled
        btnSplitCompare.setColorFilter(
            ContextCompat.getColor(this, if (splitOn) R.color.accent_amber else R.color.white)
        )
        tvSplitBefore.visibility = if (splitOn && !isInPictureInPictureMode) View.VISIBLE else View.GONE
        tvSplitAfter.visibility = if (splitOn && !isInPictureInPictureMode) View.VISIBLE else View.GONE
        tvSplitAfter.text = "${getString(R.string.split_label_after)} (${prefs.upscaleMode.shortLabel})"
    }

    private fun loadMediaItem(uri: Uri, startPositionMs: Long) {
        val item = MediaItem.Builder()
            .setUri(uri)
            .setSubtitleConfigurations(externalSubtitles)
            .build()
        player?.apply {
            setMediaItem(item, startPositionMs.coerceAtLeast(0L))
            prepare()
            playWhenReady = true
        }
    }

    private fun setHudVisible(visible: Boolean) {
        hudVisible = visible
        hudOverlay.visibility = if (visible && !isLocked && !isInPictureInPictureMode) View.VISIBLE else View.GONE
        if (visible) scheduleHideHud() else handler.removeCallbacks(hideHudRunnable)
    }

    private fun scheduleHideHud() {
        handler.removeCallbacks(hideHudRunnable)
        handler.postDelayed(hideHudRunnable, 4000L)
    }

    private fun showOsd(text: String) {
        tvOsd.text = text
        tvOsd.visibility = View.VISIBLE
        handler.removeCallbacks(hideOsdRunnable)
        handler.postDelayed(hideOsdRunnable, 1100L)
    }

    private fun currentWindowBrightness(): Float {
        val lp = window.attributes.screenBrightness
        return if (lp >= 0f) lp else 0.5f
    }

    private fun resolveDisplayName(uri: Uri): String {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment ?: "video"
        } catch (_: Exception) {
            uri.lastPathSegment ?: "video"
        }
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val builder = PictureInPictureParams.Builder()
            val vSize = player?.videoSize
            if (vSize != null && vSize.width > 0 && vSize.height > 0) {
                val ratio = (vSize.width.toFloat() / vSize.height.toFloat()).coerceIn(0.42f, 2.38f)
                builder.setAspectRatio(Rational((ratio * 100).roundToInt(), 100))
            }
            enterPictureInPictureMode(builder.build())
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        hudOverlay.visibility = if (isInPictureInPictureMode) View.GONE else if (hudVisible && !isLocked) View.VISIBLE else View.GONE
        tvStatsBadge.visibility = if (!isInPictureInPictureMode && prefs.showStats) View.VISIBLE else View.GONE
        syncUiBadges()
    }

    private fun enterImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val uri = intent.data ?: return
        currentUri?.let { old ->
            prefs.saveResumePosition(old.toString(), player?.currentPosition ?: 0L, player?.duration ?: 0L)
        }
        externalSubtitles.clear()
        currentUri = uri
        tvVideoName.text = intent.getStringExtra(EXTRA_TITLE) ?: resolveDisplayName(uri)
        loadMediaItem(uri, prefs.getResumePosition(uri.toString()))
    }

    override fun onStart() {
        super.onStart()
        handler.post(progressTicker)
    }

    override fun onResume() {
        super.onResume()
        glSurfaceView.onResume()
        activeSurface?.let { player?.setVideoSurface(it) }
        enterImmersiveMode()
    }

    override fun onPause() {
        super.onPause()
        currentUri?.let { uri ->
            prefs.saveResumePosition(uri.toString(), player?.currentPosition ?: 0L, player?.duration ?: 0L)
        }
        if (!isInPictureInPictureMode) {
            player?.pause()
            glSurfaceView.onPause()
        }
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(progressTicker)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        player?.clearVideoSurface()
        player?.release()
        player = null
        val r = renderer
        if (r != null) {
            glSurfaceView.queueEvent { r.releaseOnGlThread() }
        }
    }
}
