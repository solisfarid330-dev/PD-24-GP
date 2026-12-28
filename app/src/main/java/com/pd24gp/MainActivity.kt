package com.pd24gp

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.RectF
import android.util.Base64
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.SeekBar
import android.text.InputType
import java.util.Locale
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import android.widget.Toast
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.exp
import java.util.concurrent.Executors
import com.github.axet.lamejni.Lame

class MainActivity : Activity() {

    companion object {
        private const val REQUEST_AUDIO_FILE = 2401
        private const val REQUEST_MIC_PERMISSION = 2402
        private const val REQUEST_EXPORT_PROJECT = 2403
        private const val REQUEST_IMPORT_PROJECT = 2404
        private const val REQUEST_EXPORT_PERFORMANCE = 2405
        private const val SAMPLE_RATE = 48000
        private const val MIC_CAPTURE_SECONDS = 2
        private const val PROJECT_MAGIC = 0x50443234
        private const val PROJECT_VERSION = 6
        private const val MAX_PROJECT_SAMPLE_FRAMES = SAMPLE_RATE * 40
        init { System.loadLibrary("pd24_audio") }

        @JvmStatic external fun nativeStart(): Boolean
        @JvmStatic external fun nativeStop()
        @JvmStatic external fun nativeTriggerPad(pad: Int)
        @JvmStatic external fun nativeTriggerPadWithPitch(pad: Int, pitchSemitones: Float)
        @JvmStatic external fun nativeTriggerSlice(pad: Int, sliceIndex: Int, sliceCount: Int)
        @JvmStatic external fun nativeSetPadTone(pad: Int, pitchSemitones: Float, volume: Float)
        @JvmStatic external fun nativeSetPadFilter(pad: Int, cutoffHz: Float, resonanceQ: Float)
        @JvmStatic external fun nativeSetPadTrim(pad: Int, startFraction: Float, lengthFraction: Float)
        @JvmStatic external fun nativeLoadSample(pad: Int, samples: FloatArray, sampleRate: Int): Boolean
        @JvmStatic external fun nativeGetSample(pad: Int): FloatArray
        @JvmStatic external fun nativeGetSampleRateForPad(pad: Int): Int
        @JvmStatic external fun nativeClearSample(pad: Int): Boolean
        @JvmStatic external fun nativeIsRunning(): Boolean
        @JvmStatic external fun nativeSampleRate(): Int
        @JvmStatic external fun nativeFramesPerBurst(): Int
        @JvmStatic external fun nativeGetOutputLevel(): Float
        @JvmStatic external fun nativeSetStep(pattern: Int, track: Int, step: Int, enabled: Boolean)
        @JvmStatic external fun nativeSetPattern(pattern: Int)
        @JvmStatic external fun nativeSetTempo(bpm: Int)
        @JvmStatic external fun nativeSetRetriggerMode(enabled: Boolean)
        @JvmStatic external fun nativeSetEffect(effectId: Int)
        @JvmStatic external fun nativeSetEffectEvent(pattern: Int, step: Int, effectId: Int, writeEnabled: Boolean)
        @JvmStatic external fun nativeCopyEffectEvents(source: Int, destination: Int)
        @JvmStatic external fun nativeGetStoredEffectEvent(pattern: Int, step: Int): Int
        @JvmStatic external fun nativeSetStoredEffectEvent(pattern: Int, step: Int, effectId: Int)
        @JvmStatic external fun nativePatternHasEffectEvents(pattern: Int): Boolean
        @JvmStatic external fun nativeSetStepParameterLock(pattern: Int, pad: Int, step: Int, mask: Int, pitch: Float, volume: Float, cutoff: Float, resonance: Float, trimStart: Float, trimLength: Float)
        @JvmStatic external fun nativePatternHasParameterLocks(pattern: Int): Boolean
        @JvmStatic external fun nativeGetPatternPitchLocks(pattern: Int): FloatArray
        @JvmStatic external fun nativeCopyParameterLocks(source: Int, destination: Int)
        @JvmStatic external fun nativeSetSequencerPlaying(playing: Boolean)
        @JvmStatic external fun nativeGetCurrentStep(): Int
        @JvmStatic external fun nativeGetActivePattern(): Int
        @JvmStatic external fun nativeGetPatternSteps(pattern: Int): BooleanArray
        @JvmStatic external fun nativeSetLiveRecording(enabled: Boolean, quantizeSteps: Int)
        @JvmStatic external fun nativeRecordLivePad(pad: Int, pitchSemitones: Float)
        @JvmStatic external fun nativeSetSwing(percent: Int)
        @JvmStatic external fun nativeSetPatternChain(patterns: IntArray)
        @JvmStatic external fun nativeBeginRecording(): Boolean
        @JvmStatic external fun nativeStopRecording()
        @JvmStatic external fun nativeReadRecordedFrames(output: FloatArray): Int
        @JvmStatic external fun nativeRecordingOverflow(): Boolean
    }

    private lateinit var audioStatus: TextView
    private lateinit var raceDisplay: PerformanceDisplayView
    private var selectedCarEra = 0
    private lateinit var startAudioButton: Button
    private lateinit var stopAudioButton: Button
    private lateinit var padStatus: TextView
    private lateinit var sampleStatus: TextView
    private lateinit var importButton: Button
    private lateinit var micButton: Button
    private val loadedPads = BooleanArray(16)
    private val padPitchSemitones = FloatArray(16)
    private val melodicScaledMode = BooleanArray(16)
    private val melodicRoot = IntArray(16)
    private val melodicScale = IntArray(16)
    private val melodicOctave = IntArray(16) { 4 }
    private val melodicPadNoteIndex = IntArray(8) { 24 }
    private var melodicKeyboardMode = false
    private var selectedNoteIndex = 0
    private var selectedEditStep = 0
    private lateinit var melodicSetupButton: Button
    private val padVolume = FloatArray(16) { 100f }
    private val padFilterCutoff = FloatArray(16) { 20000f }
    private val padFilterResonance = FloatArray(16) { 0.707f }
    private val padTrimStart = FloatArray(16) { 0f }
    private val padTrimLength = FloatArray(16) { 1f }
    private var filterMode = false
    private var trimMode = false
    private lateinit var toneModeButton: Button
    private lateinit var filterModeButton: Button
    private lateinit var trimModeButton: Button
    private lateinit var pitchSlider: SeekBar
    private lateinit var volumeSlider: SeekBar
    private lateinit var pitchValue: TextView
    private lateinit var volumeValue: TextView
    private lateinit var toneTitle: TextView
    private val padButtons = arrayOfNulls<Button>(16)
    private var selectedPad = 0
    private var armedControl: String? = null
    private lateinit var soundControlButton: Button
    private lateinit var recordControlButton: Button
    private lateinit var sliceControlButton: Button
    private lateinit var fxControlButton: Button
    private var selectedEffect = 0
    private var sliceMode = false
    private var lastTriggeredSlice = -1
    private lateinit var patternControlButton: Button
    private lateinit var writeControlButton: Button
    private lateinit var playControlButton: Button
    private lateinit var copyControlButton: Button
    private lateinit var tapTempoButton: Button
    private val tapTimes = ArrayList<Long>()
    private lateinit var patternReadout: TextView
    private lateinit var tempoReadout: TextView
    private lateinit var stepReadout: TextView
    private var tempoBpm = 120
    private val uiHandler = Handler(Looper.getMainLooper())
    private var currentPattern = 0
    private var sequencerEditMode = false
    private var sequencerPlaying = false
    private var quantizeSteps = 1
    private var swingPercent = 0
    private var patternChain = IntArray(0)
    private val patternSteps = Array(16) { Array(16) { BooleanArray(16) } }
    private data class StepParameterLock(var mask: Int = 0, var pitch: Float = 0f, var volume: Float = 1f, var cutoff: Float = 20000f, var resonance: Float = 0.707f, var trimStart: Float = 0f, var trimLength: Float = 1f)
    private val stepParameterLocks = Array(16) { Array(16) { Array(16) { StepParameterLock() } } }
    private val decoderExecutor = Executors.newSingleThreadExecutor()
    private val projectExecutor = Executors.newSingleThreadExecutor()
    private val recordingExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var recordingStopRequested = false
    @Volatile private var recordingPreparing = false
    @Volatile private var recordingActive = false
    @Volatile private var activityDestroyed = false
    private var performanceTempFile: File? = null
    private lateinit var performanceRecordButton: Button
    private lateinit var sampleManagerButton: Button
    private val projectDirectory by lazy { File(filesDir, "projects") }
    private val autosaveFile by lazy { File(projectDirectory, "autosave.pd24") }
    private var currentProjectName = "Untitled"
    private var projectPersistenceReady = false
    @Volatile private var audioDesired = true
    private var nextAudioRecoveryAtMs = 0L
    private var pendingExportSnapshot: ProjectSnapshot? = null
    private val projectAutosaveRunnable = Runnable { enqueueAutosave() }

    private data class ProjectSnapshot(
        val name: String, val tempo: Int, val selectedPad: Int, val currentPattern: Int,
        val retrigger: Boolean, val quantizeSteps: Int, val swingPercent: Int, val patternChain: IntArray,
        val pitch: FloatArray, val volume: FloatArray,
        val cutoff: FloatArray, val resonance: FloatArray, val trimStart: FloatArray,
        val trimLength: FloatArray, val steps: Array<Array<BooleanArray>>,
        val effects: Array<IntArray>, val locks: Array<Array<Array<StepParameterLock>>>, val samples: Array<FloatArray>, val sampleRates: IntArray,
        val scaledMode: BooleanArray, val roots: IntArray, val scales: IntArray, val octaves: IntArray,
        val melodicPadNotes: IntArray
    )

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun updatePerformanceDisplay() {
        if (!::raceDisplay.isInitialized) return
        raceDisplay.update(
            selectedCarEra,
            tempoBpm,
            currentPattern + 1,
            selectedPad + 1,
            nativeGetOutputLevel().coerceIn(0f, 1f)
        )
    }

    /**
     * Compact GP instrument display. The car is deliberately stationary; only the
     * RPM-style output meter responds to the actual post-limiter audio signal.
     */
    private inner class PerformanceDisplayView(
        context: android.content.Context,
        private val onCarTap: () -> Unit
    ) : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private var era = 0
        private var bpm = 120
        private var pattern = 1
        private var gear = 1
        private var level = 0f
        private var smoothedLevel = 0f
        private var lastFrame = 0L
        private var spriteSheet: Bitmap? = null
        private var carSprites: Array<Bitmap>? = null
        private var previousLevel = 0f
        private val bg = Color.rgb(4, 8, 10)
        private val palettes = arrayOf(
            intArrayOf(Color.rgb(35, 178, 166), Color.rgb(226, 174, 83), Color.rgb(226, 238, 235), Color.rgb(20, 39, 42)),
            intArrayOf(Color.rgb(220, 65, 54), Color.rgb(240, 190, 91), Color.rgb(245, 242, 226), Color.rgb(42, 29, 27)),
            intArrayOf(Color.rgb(218, 54, 45), Color.rgb(239, 190, 70), Color.rgb(239, 236, 218), Color.rgb(39, 32, 28)),
            intArrayOf(Color.rgb(70, 133, 92), Color.rgb(207, 173, 104), Color.rgb(230, 220, 190), Color.rgb(30, 40, 32))
        )

        init {
            isClickable = true
            contentDescription = "Tap the car on the left to change Formula One car."
            try {
                val encoded = context.assets.open("gp24_cars.b64").bufferedReader().use { it.readText() }
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                spriteSheet = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                val sheet = spriteSheet ?: throw IllegalStateException("Car sprite sheet could not be decoded")
                require(sheet.width >= 640 && sheet.height >= 57) { "Car sprite sheet has unexpected dimensions" }
                // Split the packed artwork into four independent bitmaps. Rendering now
                // selects one complete car image, rather than drawing any legacy vector car.
                // Corrected against the actual artwork: packed sheet positions are
                // [Classic, Turbo, V10, Modern]. Keep UI order chronological.
                val spriteSheetOrder = intArrayOf(3, 2, 1, 0)
                carSprites = Array(4) { index ->
                    val nativeSprite = Bitmap.createBitmap(sheet, spriteSheetOrder[index] * 160, 0, 160, 57)
                    // Preserve the approved silhouettes while giving Android a larger,
                    // filtered source bitmap for clean display on high-density screens.
                    Bitmap.createScaledBitmap(nativeSprite, 640, 228, true).also {
                        if (it !== nativeSprite) nativeSprite.recycle()
                    }
                }
            } catch (_: Exception) {
                spriteSheet = null
                carSprites = null
            }
        }

        override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
            if (event.x >= width * 0.505f) return false
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> return true
                android.view.MotionEvent.ACTION_UP -> {
                    onCarTap()
                    performClick()
                    return true
                }
                android.view.MotionEvent.ACTION_CANCEL -> return true
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        fun update(carEra: Int, tempo: Int, selectedPattern: Int, selectedGear: Int, audioLevel: Float) {
            era = carEra.coerceIn(0, 3)
            bpm = tempo.coerceIn(40, 240)
            pattern = selectedPattern.coerceIn(1, 16)
            gear = selectedGear.coerceIn(1, 16)
            level = audioLevel.coerceIn(0f, 1f)
            invalidate()
        }

        private fun color(index: Int) = palettes[era][index]
        private fun text(canvas: Canvas, value: String, x: Float, y: Float, size: Float,
                         color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) {
            p.reset()
            p.isAntiAlias = true
            p.color = color
            p.textSize = size
            p.typeface = if (bold) Typeface.create("sans-serif-condensed", Typeface.BOLD)
                else Typeface.create("monospace", Typeface.NORMAL)
            p.textAlign = align
            canvas.drawText(value, x, y, p)
        }
        private fun fittedText(canvas: Canvas, value: String, x: Float, y: Float,
                               maxWidth: Float, size: Float, color: Int,
                               bold: Boolean = false, align: Paint.Align = Paint.Align.CENTER) {
            p.reset()
            p.isAntiAlias = true
            p.color = color
            p.typeface = if (bold) Typeface.create("sans-serif-condensed", Typeface.BOLD)
                else Typeface.create("monospace", Typeface.NORMAL)
            p.textAlign = align
            p.textSize = size
            val measured = p.measureText(value)
            if (measured > maxWidth && measured > 0f) {
                p.textSize = size * (maxWidth / measured).coerceIn(0.72f, 1f)
            }
            canvas.drawText(value, x, y, p)
        }

        private fun line(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float,
                         color: Int, width: Float = 1f) {
            p.reset(); p.isAntiAlias = true; p.color = color; p.strokeWidth = width
            p.style = Paint.Style.STROKE
            canvas.drawLine(x1, y1, x2, y2, p)
        }
        private fun polygon(canvas: Canvas, points: FloatArray, fill: Int, stroke: Int? = null, width: Float = 1f) {
            val path = android.graphics.Path()
            path.moveTo(points[0], points[1])
            var i = 2
            while (i < points.size) { path.lineTo(points[i], points[i + 1]); i += 2 }
            path.close()
            p.reset(); p.isAntiAlias = true; p.color = fill; p.style = Paint.Style.FILL
            canvas.drawPath(path, p)
            if (stroke != null) {
                p.color = stroke; p.style = Paint.Style.STROKE; p.strokeWidth = width
                canvas.drawPath(path, p)
            }
        }
        private fun circle(canvas: Canvas, x: Float, y: Float, r: Float, fill: Int, stroke: Int? = null) {
            p.reset(); p.isAntiAlias = true; p.color = fill; p.style = Paint.Style.FILL
            canvas.drawCircle(x, y, r, p)
            if (stroke != null) { p.color = stroke; p.style = Paint.Style.STROKE; p.strokeWidth = 1f; canvas.drawCircle(x, y, r, p) }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val density = resources.displayMetrics.density
            val w = width / density
            val h = height / density
            if (w <= 0f || h <= 0f) return
            canvas.save()
            canvas.scale(density, density)
            val now = SystemClock.elapsedRealtime()
            val dt = if (lastFrame == 0L) 0.05f else ((now - lastFrame) / 1000f).coerceIn(0f, 0.12f)
            lastFrame = now
            val smoothing = 1f - kotlin.math.exp(-dt * 13f)
            smoothedLevel += (level - smoothedLevel) * smoothing

            canvas.drawColor(bg)
            val split = w * 0.505f
            line(canvas, split, 5f, split, h - 5f, Color.rgb(100, 117, 118), 1f)
            val accent = color(0)
            val warm = color(1)
            val ink = color(2)
            val panel = color(3)

            // Single-line instrument header: era and engine identity share one row,
            // leaving a clean, dedicated band for the race scene below the rule.
            val eraTitle = arrayOf("HYBRID / 2022–26", "V10 / 2000–05", "TURBO / 1980–89", "GRAND PRIX / 1958–63")[era]
            val eraCode = arrayOf("ERS • MGU-K", "HIGH REV", "BOOST", "MECHANICAL")[era]
            text(canvas, eraTitle, 8f, 12f, 7f, ink, true)
            text(canvas, eraCode, split - 8f, 12f, 5.2f, accent, true, Paint.Align.RIGHT)
            line(canvas, 7f, 16f, split - 7f, 16f, warm, 1.15f)
            // The scene starts below the header rule; no text is drawn over artwork.
            val raceLeft = 7f
            val raceRight = split - 7f
            val raceTop = h * 0.33f
            val raceBottom = h * 0.88f
            canvas.save()
            canvas.clipRect(raceLeft, raceTop, raceRight, raceBottom)
            drawRaceBackdrop(canvas, raceLeft, raceTop, raceRight - raceLeft, raceBottom - raceTop, accent, warm)
            drawSpriteCar(canvas, raceLeft, raceTop, raceRight - raceLeft, raceBottom - raceTop, warm)
            canvas.restore()
            // Keep the selected-car caption inside its own left-bay safe area.
            // The checkered rule below the display reduced available vertical room;
            // fit long era captions instead of allowing their ends to be clipped.
            canvas.save()
            canvas.clipRect(raceLeft, h - 13f, raceRight, h)
            fittedText(canvas,
                arrayOf("MODERN  /  2022–26", "EARLY 2000s  /  V10", "1980s  /  TURBO", "CLASSIC  /  1958–63")[era],
                (raceLeft + raceRight) * 0.5f, h - 5f, raceRight - raceLeft - 4f, 6f, ink, false)
            canvas.restore()

            // Fixed telemetry geometry; era variation is confined to the sound gauge.
            // Keep the telemetry layout fixed across eras. Only the sound-activity
            // instrument changes its period-specific face; the circuit map never moves
            // or resizes when the selected car changes.
            val rx = split + 7f
            val rw = w - rx - 7f
            text(canvas, arrayOf("ERS OUTPUT / SOUND ACTIVITY", "RPM / SOUND ACTIVITY", "BOOST / SOUND ACTIVITY", "RPM / SOUND ACTIVITY")[era], rx, 12f, 6f, ink, true)
            line(canvas, rx, 16f, w - 7f, 16f, warm, 1.15f)
            val gaugeCx = rx + rw * .24f
            // Keep the dial's outer tick labels comfortably below its header rule.
            // Retain a substantial face size instead of shrinking it to clear the rule.
            val gaugeCy = h * .55f
            val gaugeRadius = minOf(rw * .19f, h * .17f)
            drawEraGauge(canvas, era, gaugeCx, gaugeCy, gaugeRadius, smoothedLevel, accent, warm, ink)
            val mapX = rx + rw * .73f
            drawTrackMap(canvas, mapX, gaugeCy, rw * .49f, h * .35f, accent)
            // Three equal telemetry readouts share one baseline and one type scale.
            // SPEED is the sampler tempo expressed in the GP display's MPH metaphor;
            // SOUND identifies the currently selected sampler pad; POSITION is pattern / 16.
            val columnWidth = rw / 3f
            val labelY = h * .735f
            val valueY = h * .835f
            val centers = floatArrayOf(
                rx + columnWidth * .5f,
                rx + columnWidth * 1.5f,
                rx + columnWidth * 2.5f
            )
            val labels = arrayOf("SPEED", "GEAR:", "POSITION")
            val values = arrayOf(
                "$bpm MPH",
                gear.toString(),
                pattern.toString().padStart(2, '0') + "/16"
            )
            for (i in 0..2) {
                text(canvas, labels[i], centers[i], labelY, 5.4f, ink, true, Paint.Align.CENTER)
                text(canvas, values[i], centers[i], valueY, 8f,
                    if (i == 1) accent else warm, true, Paint.Align.CENTER)
            }
            canvas.restore()
            if (isAttachedToWindow) postInvalidateOnAnimation()
        }

        private fun drawTrackMap(canvas: Canvas, cx: Float, cy: Float, ww: Float, hh: Float, accent: Int) {
            val left = cx - ww * .5f
            val top = cy - hh * .5f
            val right = cx + ww * .5f
            val bottom = cy + hh * .5f
            p.reset(); p.isAntiAlias = true; p.color = Color.rgb(12, 17, 18); p.style = Paint.Style.FILL
            canvas.drawRoundRect(RectF(left, top, right, bottom), 5f, 5f, p)
            p.color = Color.argb(100, 170, 185, 180); p.style = Paint.Style.STROKE; p.strokeWidth = .7f
            canvas.drawRoundRect(RectF(left, top, right, bottom), 5f, 5f, p)
            // A deliberately designed GP-style circuit: main straight, hairpin,
            // fast upper sweep, tight infield and a final chicane.
            val track = android.graphics.Path().apply {
                moveTo(left + ww*.12f, top + hh*.72f)
                lineTo(left + ww*.12f, top + hh*.43f)
                cubicTo(left + ww*.12f, top + hh*.20f, left + ww*.27f, top + hh*.12f, left + ww*.43f, top + hh*.20f)
                cubicTo(left + ww*.56f, top + hh*.27f, left + ww*.61f, top + hh*.11f, left + ww*.76f, top + hh*.15f)
                cubicTo(left + ww*.92f, top + hh*.19f, left + ww*.93f, top + hh*.39f, left + ww*.79f, top + hh*.43f)
                cubicTo(left + ww*.68f, top + hh*.46f, left + ww*.68f, top + hh*.59f, left + ww*.83f, top + hh*.63f)
                cubicTo(left + ww*.96f, top + hh*.68f, left + ww*.89f, top + hh*.86f, left + ww*.73f, top + hh*.83f)
                lineTo(left + ww*.56f, top + hh*.76f)
                cubicTo(left + ww*.43f, top + hh*.71f, left + ww*.40f, top + hh*.91f, left + ww*.25f, top + hh*.88f)
                cubicTo(left + ww*.12f, top + hh*.86f, left + ww*.08f, top + hh*.79f, left + ww*.12f, top + hh*.72f)
                close()
            }
            p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
            p.color = Color.argb(75, 225, 230, 220); p.strokeWidth = maxOf(8f, hh*.17f)
            canvas.drawPath(track, p)
            p.color = Color.rgb(92, 103, 103); p.strokeWidth = maxOf(5f, hh*.115f)
            canvas.drawPath(track, p)
            p.color = accent; p.strokeWidth = 1.1f
            canvas.drawPath(track, p)
            // Start/finish stripe on the main straight.
            val sx = left + ww*.12f
            val sy = top + hh*.57f
            line(canvas, sx - 3f, sy, sx + 3f, sy, Color.WHITE, 2f)
            val measure = android.graphics.PathMeasure(track, true)
            val pos = FloatArray(2); val tan = FloatArray(2)
            val progress = ((SystemClock.elapsedRealtime() % 14000L) / 14000f)
            measure.getPosTan(measure.length * progress, pos, tan)
            circle(canvas, pos[0], pos[1], maxOf(2.8f, hh*.045f), color(1), Color.WHITE)
            text(canvas, "GP CIRCUIT", cx, bottom - 3f, 4.7f, color(2), true, Paint.Align.CENTER)
        }

        private fun drawEraGauge(canvas: Canvas, era: Int, cx: Float, cy: Float, radius: Float,
                                 amount: Float, accent: Int, warm: Int, ink: Int) {
            if (radius < 10f) return
            val v = amount.coerceIn(0f, 1f)
            when (era) {
                0 -> {
                    // 2022–26 hybrid: segmented ERS energy/output instrument.
                    val segments = 24
                    val start = 135f
                    val sweep = 270f
                    for (i in 0 until segments) {
                        val a = Math.toRadians((start + sweep * i / segments).toDouble())
                        val inner = radius * .83f
                        val outer = radius * 1.08f
                        val active = i < (v * segments).toInt()
                        val segmentColor = if (!active) Color.argb(48, 175, 195, 190)
                            else if (i >= 19) warm else accent
                        p.reset(); p.isAntiAlias = true; p.color = segmentColor
                        p.strokeWidth = maxOf(1.5f, radius * .075f); p.strokeCap = Paint.Cap.SQUARE
                        canvas.drawLine(cx + kotlin.math.cos(a).toFloat()*inner, cy + kotlin.math.sin(a).toFloat()*inner,
                            cx + kotlin.math.cos(a).toFloat()*outer, cy + kotlin.math.sin(a).toFloat()*outer, p)
                    }
                    text(canvas, "ERS", cx, cy - radius*.04f, maxOf(6f, radius*.24f), ink, true, Paint.Align.CENTER)
                    text(canvas, "ACTIVITY", cx, cy + radius*.28f, 4.8f, warm, true, Paint.Align.CENTER)
                }
                1 -> {
                    // Early-2000s V10: high-rev analogue tachometer, 0–12,000 rpm.
                    val start = 135f; val sweep = 270f
                    p.reset(); p.isAntiAlias = true; p.color = Color.argb(65, 185,195,190)
                    p.style = Paint.Style.STROKE; p.strokeWidth = maxOf(2f, radius*.11f)
                    canvas.drawArc(cx-radius,cy-radius,cx+radius,cy+radius,start,sweep,false,p)
                    p.color = accent; p.strokeWidth = maxOf(2f,radius*.105f); p.strokeCap = Paint.Cap.BUTT
                    canvas.drawArc(cx-radius,cy-radius,cx+radius,cy+radius,start,sweep*v,false,p)
                    for(i in 0..12) {
                        val a=Math.toRadians((start+sweep*i/12f).toDouble())
                        val r1=radius*.91f; val r2=radius*(if(i%2==0) 1.19f else 1.10f)
                        line(canvas,cx+kotlin.math.cos(a).toFloat()*r1,cy+kotlin.math.sin(a).toFloat()*r1,
                            cx+kotlin.math.cos(a).toFloat()*r2,cy+kotlin.math.sin(a).toFloat()*r2,
                            if(i>=10) warm else ink,if(i%2==0) 1.15f else .65f)
                        if(i%2==0) text(canvas,(i).toString(),cx+kotlin.math.cos(a).toFloat()*radius*1.34f,
                            cy+kotlin.math.sin(a).toFloat()*radius*1.34f+2f,5f,ink,true,Paint.Align.CENTER)
                    }
                    text(canvas,"RPM",cx,cy+radius*.10f,maxOf(7f,radius*.28f),ink,true,Paint.Align.CENTER)
                    text(canvas,"ACTIVITY",cx,cy+radius*.38f,4.8f,warm,true,Paint.Align.CENTER)
                }
                2 -> {
                    // 1980s turbo: dedicated positive-pressure boost gauge, 0–3.5 bar.
                    val start=135f; val sweep=270f
                    p.reset(); p.isAntiAlias=true; p.color=Color.rgb(48,42,35); p.style=Paint.Style.FILL
                    canvas.drawCircle(cx,cy,radius*.94f,p)
                    p.color=warm; p.style=Paint.Style.STROKE; p.strokeWidth=1.1f
                    canvas.drawCircle(cx,cy,radius*.94f,p)
                    for(i in 0..7) {
                        val a=Math.toRadians((start+sweep*i/7f).toDouble())
                        val r1=radius*.65f; val r2=radius*.84f
                        line(canvas,cx+kotlin.math.cos(a).toFloat()*r1,cy+kotlin.math.sin(a).toFloat()*r1,
                            cx+kotlin.math.cos(a).toFloat()*r2,cy+kotlin.math.sin(a).toFloat()*r2,
                            if(i>=6) Color.rgb(225,75,48) else warm,if(i%2==0) 1.1f else .7f)
                        text(canvas,String.format(Locale.US,"%.1f",i*.5f),
                            cx+kotlin.math.cos(a).toFloat()*radius*1.10f,
                            cy+kotlin.math.sin(a).toFloat()*radius*1.10f+2f,4.8f,ink,true,Paint.Align.CENTER)
                    }
                    val needle=Math.toRadians(start+sweep*v.toDouble())
                    line(canvas,cx,cy,cx+kotlin.math.cos(needle).toFloat()*radius*.72f,
                        cy+kotlin.math.sin(needle).toFloat()*radius*.72f,Color.rgb(230,75,48),1.7f)
                    circle(canvas,cx,cy,maxOf(2f,radius*.07f),warm,ink)
                    text(canvas,"BOOST",cx,cy+radius*.38f,maxOf(7f,radius*.27f),ink,true,Paint.Align.CENTER)
                    text(canvas,"ACTIVITY",cx,cy+radius*.60f,4.8f,warm,true,Paint.Align.CENTER)
                }
                else -> {
                    // 1958–63: ivory mechanical tachometer with hairline pointer.
                    val start=140f; val sweep=260f
                    p.reset(); p.isAntiAlias=true; p.color=Color.rgb(205,190,150); p.style=Paint.Style.FILL
                    canvas.drawCircle(cx,cy,radius*.96f,p)
                    p.color=Color.rgb(78,65,45); p.style=Paint.Style.STROKE; p.strokeWidth=1f
                    canvas.drawCircle(cx,cy,radius*.96f,p)
                    for(i in 0..10) {
                        val a=Math.toRadians((start+sweep*i/10f).toDouble())
                        val major=i%2==0
                        val r1=radius*(if(major) .70f else .78f)
                        val r2=radius*.88f
                        line(canvas,cx+kotlin.math.cos(a).toFloat()*r1,cy+kotlin.math.sin(a).toFloat()*r1,
                            cx+kotlin.math.cos(a).toFloat()*r2,cy+kotlin.math.sin(a).toFloat()*r2,
                            Color.rgb(62,52,38),if(major) 1f else .55f)
                        if(major) text(canvas,(i*1000).toString(),cx+kotlin.math.cos(a).toFloat()*radius*1.12f,
                            cy+kotlin.math.sin(a).toFloat()*radius*1.12f+2f,4.5f,Color.rgb(62,52,38),true,Paint.Align.CENTER)
                    }
                    val needle=Math.toRadians(start+sweep*v.toDouble())
                    line(canvas,cx,cy,cx+kotlin.math.cos(needle).toFloat()*radius*.73f,
                        cy+kotlin.math.sin(needle).toFloat()*radius*.73f,Color.rgb(150,45,35),1.25f)
                    circle(canvas,cx,cy,maxOf(2f,radius*.055f),Color.rgb(70,58,40))
                    text(canvas,"RPM",cx,cy+radius*.36f,maxOf(7f,radius*.25f),Color.rgb(62,52,38),true,Paint.Align.CENTER)
                    text(canvas,"ACTIVITY",cx,cy+radius*.57f,4.8f,Color.rgb(95,65,42),true,Paint.Align.CENTER)
                }
            }
        }

        private fun drawRaceBackdrop(canvas: Canvas, left: Float, top: Float, width: Float, height: Float,
                                      accent: Int, warm: Int) {
            // Side-on horizontal circuit; both cars occupy the same racing plane.
            val trackTop = top + height * .43f
            val trackBottom = top + height * .91f
            polygon(canvas, floatArrayOf(left,top,left+width,top,left+width,trackTop,left,trackTop), Color.rgb(31,39,40))
            polygon(canvas, floatArrayOf(left,top+height*.25f,left+width,top+height*.25f,left+width,trackTop,left,trackTop), Color.rgb(22,34,29))
            line(canvas,left+width*.03f,top+height*.22f,left+width*.97f,top+height*.22f,Color.rgb(190,190,174),1.2f)
            for(i in 0..12){ val x=left+width*(.04f+i*.076f); line(canvas,x,top+height*.23f,x,trackTop-2f,Color.argb(100,195,198,185),.65f) }
            for(row in 0..2) line(canvas,left+width*.03f,top+height*(.29f+row*.035f),left+width*.97f,top+height*(.29f+row*.035f),if(row==1)accent else Color.argb(85,220,210,190),.7f)
            polygon(canvas,floatArrayOf(left,trackTop,left+width,trackTop,left+width,trackBottom,left,trackBottom),Color.rgb(48,52,53))
            line(canvas,left,trackTop,left+width,trackTop,Color.WHITE,1f)
            line(canvas,left,trackBottom,left+width,trackBottom,Color.WHITE,1f)
            for(i in 0..17){ val x=left+width*i/18f; line(canvas,x,trackTop-2f,x+width*.025f,trackTop-2f,if(i%2==0)warm else Color.WHITE,2f); line(canvas,x,trackBottom+2f,x+width*.025f,trackBottom+2f,if(i%2==0)warm else Color.WHITE,2f) }
            line(canvas,left+width*.04f,top+height*.67f,left+width*.96f,top+height*.67f,Color.argb(80,225,225,210),.7f)
            for(i in 0..8){ val x=left+width*(.06f+i*.11f); line(canvas,x,trackTop+height*.17f,x+width*.035f,trackTop+height*.17f,Color.argb(130,225,225,210),.8f) }
            polygon(canvas,floatArrayOf(left+width*.05f,top+height*.34f,left+width*.31f,top+height*.34f,left+width*.31f,top+height*.40f,left+width*.05f,top+height*.40f),Color.rgb(15,20,21),accent,.8f)
            text(canvas,"GP 24",left+width*.18f,top+height*.385f,4.5f,Color.WHITE,true,Paint.Align.CENTER)
        }

        private fun drawSpriteCar(canvas: Canvas, left: Float, top: Float, width: Float, height: Float,
                                  wheelAccent: Int) {
            val sprites = carSprites
            val t = SystemClock.elapsedRealtime() / 1000f
            if (sprites == null || sprites.size != 4) {
                text(canvas, "CAR SPRITES NOT LOADED", left + width*.5f, top + height*.6f, 8f, wheelAccent, true, Paint.Align.CENTER)
                return
            }
            // Restore Build #202's original relative car placement and movement.
            val car = sprites[era]
            val carW = minOf(width * .68f, height * 2.65f)
            val carH = carW * car.height / car.width
            val laneY = top + height * .69f
            val drivePhase = (sin(t * .82f) * .5f + .5f)
            val throttle = (0.28f + drivePhase * .72f)
            val braking = (sin(t * .82f + 2.1f) * .5f + .5f)
            val cornering = sin(t * .43f)
            val x = left + width * (.055f + .19f * drivePhase)
            val suspension = sin(t * 5.4f) * (0.45f + smoothedLevel * 1.15f)
            val pitch = (throttle - braking) * 1.5f
            val y = laneY - carH * .55f - suspension - smoothedLevel * 1.2f

            for (i in 0..4) {
                val travel = ((t * (24f + throttle * 42f) + i * width * .23f) % (width * 1.15f))
                val sx = left + travel - width * .10f
                val sy = laneY - carH * (.18f + i * .115f)
                line(canvas, sx, sy, sx - width * (.045f + throttle * .035f), sy,
                    Color.argb((35 + throttle * 55f).toInt(), Color.red(wheelAccent), Color.green(wheelAccent), Color.blue(wheelAccent)), .7f)
            }

            // Keep the rival's original vertical offset relative to the lead car.
            val rivalW = carW * .94f
            val rivalH = rivalW * car.height / car.width
            val offset = sin(t * .72f + 1.2f) * width * .055f
            val preferredMinX = left + width*.30f
            val preferredMaxX = left + width*.92f - rivalW
            val rivalMinX = minOf(preferredMinX, left + width - rivalW)
            val rivalMaxX = maxOf(rivalMinX, preferredMaxX)
            val rivalX = (x + carW*.58f + offset).coerceIn(rivalMinX, rivalMaxX)
            val rivalY = laneY - rivalH*.98f + sin(t * 4.6f + 1f) * .45f

            // Draw both cars without artificial drop shadows.
            p.reset(); p.isAntiAlias=true; p.isFilterBitmap=true; p.alpha=245
            canvas.drawBitmap(car,null,RectF(rivalX,rivalY,rivalX+rivalW,rivalY+rivalH),p)

            // Preserve the original animation pivot and chassis motion.
            canvas.save()
            canvas.rotate(pitch + cornering * 1.35f,x+carW*.5f,y+carH*.72f)
            p.reset(); p.isAntiAlias=true; p.isFilterBitmap=true; p.alpha=255
            canvas.drawBitmap(car,null,RectF(x,y,x+carW,y+carH),p)
            canvas.restore()
            previousLevel = smoothedLevel
        }

        }

            // Instrument-face palette: charcoal panels, warm silkscreen, restrained amber and teal.
    private val deckBackground = Color.rgb(13, 17, 19)
    private val panelBackground = Color.rgb(24, 31, 34)
    private val buttonBackground = Color.rgb(34, 43, 46)
    private val instrumentEdge = Color.WHITE
    private val instrumentInk = Color.WHITE
    private val instrumentMuted = Color.rgb(190, 196, 198)
    private val instrumentAmber = Color.rgb(222, 169, 83)
    private val instrumentTeal = Color.rgb(91, 151, 143)

    private fun instrumentSurface(fill: Int, stroke: Int = instrumentEdge): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fill)
            setStroke(dp(1), stroke)
            cornerRadius = dp(4).toFloat()
        }

    private fun setInstrumentButton(button: Button, active: Boolean = false, activeColor: Int = instrumentAmber) {
        button.background = instrumentSurface(if (active) activeColor else buttonBackground,
            if (active) activeColor else instrumentEdge)
        button.setTextColor(if (active) deckBackground else instrumentInk)
        button.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        button.letterSpacing = 0.055f
    }

    private fun styleInstrumentTree(view: View) {
        if (view is Button) setInstrumentButton(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) styleInstrumentTree(view.getChildAt(i))
        }
    }

    // Compact checkered-flag mark used where redundant status/section labels were removed.
    private fun checkeredFlagRule(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(2), 0, dp(2), 0)
            addView(View(this@MainActivity).apply { setBackgroundColor(Color.WHITE) },
                LinearLayout.LayoutParams(0, dp(1), 1f))
            val flag = GridLayout(this@MainActivity).apply {
                columnCount = 8
                rowCount = 2
                setPadding(dp(7), dp(2), dp(7), dp(2))
            }
            for (row in 0 until 2) for (column in 0 until 8) {
                flag.addView(View(this@MainActivity).apply {
                    setBackgroundColor(if ((row + column) % 2 == 0) Color.WHITE else Color.rgb(23, 23, 23))
                }, GridLayout.LayoutParams().apply {
                    width = dp(5); height = dp(5)
                    setMargins(0, 0, 0, 0)
                })
            }
            addView(flag, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(18)))
            addView(View(this@MainActivity).apply { setBackgroundColor(Color.WHITE) },
                LinearLayout.LayoutParams(0, dp(1), 1f))
        }
    }

    // Centered silkscreen legends between continuous white instrument rules.
    private fun cockpitRule(label: String, code: String = ""): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(2), 0, dp(2), 0)
            addView(View(this@MainActivity).apply { setBackgroundColor(Color.WHITE) },
                LinearLayout.LayoutParams(0, dp(1), 1f))
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 9f
                typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
                setTextColor(Color.WHITE)
                letterSpacing = 0.13f
                gravity = Gravity.CENTER
                setPadding(dp(9), 0, dp(9), 0)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(20)))
            addView(View(this@MainActivity).apply { setBackgroundColor(Color.WHITE) },
                LinearLayout.LayoutParams(0, dp(1), 1f))
        }
    }

    private fun cockpitReadout(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 9f
        typeface = Typeface.MONOSPACE
        setTextColor(instrumentInk)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), 0, dp(6), 0)
        background = instrumentSurface(Color.rgb(15, 21, 23), Color.rgb(54, 68, 70))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        selectedCarEra = getSharedPreferences("pd24_settings", MODE_PRIVATE).getInt("car_era", 0).coerceIn(0, 3)
        nativeSetLiveRecording(false, quantizeSteps)
        nativeSetSwing(swingPercent)
        nativeSetPatternChain(patternChain)
        window.statusBarColor = deckBackground
        window.navigationBarColor = deckBackground
        window.decorView.setBackgroundColor(deckBackground)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(7), dp(9), dp(7))
            setBackgroundColor(deckBackground)
        }
        val topActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topActions.addView(TextView(this).apply {
            val brand = android.text.SpannableString("PD-24 GP")
            brand.setSpan(android.text.style.ForegroundColorSpan(Color.rgb(233, 223, 200)), 0, 5, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            brand.setSpan(android.text.style.ForegroundColorSpan(Color.rgb(232, 117, 39)), 6, 8, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text = brand
            textSize = 21f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            letterSpacing = -0.015f
            includeFontPadding = true
            setPadding(0, 0, dp(8), 0)
            contentDescription = "PD-24 GP portable sampling system"
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        topActions.addView(TextView(this).apply {
            text = "PROJECTS"; textSize = 9f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            setTextColor(instrumentInk)
            letterSpacing = 0.045f
            includeFontPadding = true
            maxLines = 1; isSingleLine = true
            gravity = Gravity.CENTER
            background = instrumentSurface(buttonBackground, instrumentEdge)
            isClickable = true; isFocusable = true
            setOnClickListener { showProjectMenu() }
        }, LinearLayout.LayoutParams(dp(88), dp(40)))
        topActions.addView(TextView(this).apply {
            text = "SETTINGS"; textSize = 9f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            setTextColor(instrumentInk)
            letterSpacing = 0.045f
            includeFontPadding = true
            maxLines = 1; isSingleLine = true
            gravity = Gravity.CENTER
            background = instrumentSurface(buttonBackground, instrumentEdge)
            isClickable = true; isFocusable = true
            setOnClickListener { showPlaybackSettings() }
        }, LinearLayout.LayoutParams(dp(88), dp(40)))
        root.addView(topActions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        root.addView(cockpitRule("PERFORMANCE DISPLAY"),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(20)))
        raceDisplay = PerformanceDisplayView(this) {
            selectedCarEra = (selectedCarEra + 1) % 4
            getSharedPreferences("pd24_settings", MODE_PRIVATE).edit().putInt("car_era", selectedCarEra).apply()
            updatePerformanceDisplay()
        }
        root.addView(raceDisplay, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            bottomMargin = dp(3)
        })
        root.addView(checkeredFlagRule(),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22)))

        val functionControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = instrumentSurface(panelBackground)
        }
        soundControlButton = Button(this).apply {
            text = "SOUND"; textSize = 11f; isAllCaps = false
            minHeight = 0; minimumHeight = 0; setPadding(dp(4), dp(2), dp(4), dp(2))
            setOnClickListener {
                sliceMode = false
                if (armedControl == "RECORD") {
                    armedControl = null
                    refreshControlState()
                    refreshPadVisuals()
                    confirmClearSelectedPad()
                } else {
                    armedControl = if (armedControl == "SOUND") null else "SOUND"
                    refreshControlState()
                    refreshPadVisuals()
                }
            }
        }
        recordControlButton = Button(this).apply {
            text = "REC"; textSize = 11f; isAllCaps = false
            minHeight = 0; minimumHeight = 0; setPadding(dp(4), dp(2), dp(4), dp(2))
            setOnClickListener {
                sliceMode = false
                armedControl = if (armedControl == "RECORD") null else "RECORD"
                refreshControlState(); refreshPadVisuals()
            }
        }
        sliceControlButton = Button(this).apply {
            text = "SLICE"; textSize = 11f; isAllCaps = false
            minHeight = 0; minimumHeight = 0; setPadding(dp(4), dp(2), dp(4), dp(2))
            setOnClickListener {
                if (sliceMode) {
                    sliceMode = false
                    lastTriggeredSlice = -1
                    sampleStatus.text = "SLICE MODE OFF"
                } else if (selectedPad < 8) {
                    Toast.makeText(this@MainActivity, "Select a drum pad (09–16) first", Toast.LENGTH_SHORT).show()
                } else if (!loadedPads[selectedPad]) {
                    Toast.makeText(this@MainActivity, "Load a sample into this drum pad first", Toast.LENGTH_SHORT).show()
                } else {
                    sliceMode = true
                    lastTriggeredSlice = -1
                    armedControl = null
                    sequencerEditMode = false
                    padStatus.text = "SLICE MODE: SOUND ${selectedPad + 1}"
                    sampleStatus.text = "16 SLICES READY • TAP A PAD TO PLAY"
                }
                refreshControlState(); refreshPadVisuals()
            }
        }
        functionControls.addView(soundControlButton, LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(2) })
        functionControls.addView(recordControlButton, LinearLayout.LayoutParams(0, dp(38), 1f).apply { leftMargin = dp(2); rightMargin = dp(2) })
        functionControls.addView(sliceControlButton, LinearLayout.LayoutParams(0, dp(38), 1f).apply { leftMargin = dp(2) })
        fxControlButton = Button(this).apply {
            text = "FX"; textSize = 11f; isAllCaps = false
            minHeight = 0; minimumHeight = 0; setPadding(dp(4), dp(2), dp(4), dp(2))
            setOnClickListener {
                sliceMode = false
                armedControl = if (armedControl == "FX") null else "FX"
                refreshControlState()
                refreshPadVisuals()
                sampleStatus.text = if (armedControl == "FX") "FX SELECT: TAP A NUMBERED PAD" else "FX SELECTION CANCELLED"
            }
        }
        functionControls.addView(fxControlButton, LinearLayout.LayoutParams(0, dp(38), 1f).apply { leftMargin = dp(2) })
        // These controls are placed in the dedicated side bank beside the 4×4 matrix.

        root.addView(cockpitRule("PATTERN / TRANSPORT", "02"),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(21)))
        val sequencerControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(2), dp(3), dp(2))
            background = instrumentSurface(panelBackground)
        }
        fun sequencerButton(label: String, action: () -> Unit): Button = Button(this).apply {
            text = label; textSize = 10f; isAllCaps = false; minHeight = 0; minimumHeight = 0; minWidth = 0
            setPadding(dp(2), dp(2), dp(2), dp(2)); setOnClickListener { action() }
        }
        patternControlButton = sequencerButton("PATTERN") {
            sliceMode = false
            armedControl = if (armedControl == "PATTERN") null else "PATTERN"
            refreshControlState(); refreshPadVisuals()
        }
        writeControlButton = sequencerButton("WRITE") {
            sequencerEditMode = !sequencerEditMode; armedControl = null; sliceMode = false
            nativeSetLiveRecording(sequencerEditMode && sequencerPlaying, quantizeSteps)
            refreshControlState(); refreshPadVisuals()
            padStatus.text = when {
                sequencerEditMode && sequencerPlaying -> "LIVE RECORD • PATTERN ${currentPattern + 1}"
                sequencerEditMode -> "EDIT PATTERN ${currentPattern + 1} • SOUND ${selectedPad + 1}"
                else -> "SELECTED SOUND: PAD ${selectedPad + 1}"
            }
        }
        copyControlButton = sequencerButton("COPY") {
            sliceMode = false
            armedControl = if (armedControl == "COPY_PATTERN") null else "COPY_PATTERN"
            refreshControlState(); refreshPadVisuals()
        }
        playControlButton = sequencerButton("PLAY") {
            sequencerPlaying = !sequencerPlaying
            nativeSetTempo(tempoBpm); nativeSetSequencerPlaying(sequencerPlaying)
            nativeSetLiveRecording(sequencerEditMode && sequencerPlaying, quantizeSteps)
            if (sequencerPlaying && patternChain.isNotEmpty()) {
                currentPattern = patternChain[0]
                patternReadout.text = "PATTERN ${String.format("%02d", currentPattern + 1)} / 16"
            }
            refreshControlState()
            sampleStatus.text = if (sequencerPlaying) "PATTERN ${currentPattern + 1} PLAYING • ${tempoBpm} BPM" else "SEQUENCER STOPPED"
        }
        sequencerControls.addView(patternControlButton, LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(2) })
        sequencerControls.addView(writeControlButton, LinearLayout.LayoutParams(0, dp(36), 1f).apply { leftMargin = dp(2); rightMargin = dp(2) })
        sequencerControls.addView(copyControlButton, LinearLayout.LayoutParams(0, dp(36), 1f).apply { leftMargin = dp(2); rightMargin = dp(2) })
        sequencerControls.addView(playControlButton, LinearLayout.LayoutParams(0, dp(36), 1f).apply { leftMargin = dp(2) })
        // Pattern and transport controls join the side bank rather than consuming another row.

        val sequencerInfo = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
            background = instrumentSurface(Color.rgb(17, 23, 25), instrumentEdge)
        }
        patternReadout = TextView(this).apply {
            text = "PATTERN 01 / 16"; textSize = 10f; typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE); gravity = Gravity.CENTER_VERTICAL
        }
        stepReadout = TextView(this).apply {
            text = "STEP -- / 16"; textSize = 10f; typeface = Typeface.MONOSPACE
            setTextColor(Color.LTGRAY); gravity = Gravity.CENTER
            setOnClickListener { if (sequencerEditMode && !sequencerPlaying && selectedPad < 8 && melodicScaledMode[selectedPad]) showMelodicStepPicker() }
        }
        tempoReadout = TextView(this).apply {
            text = "120 BPM"; textSize = 10f; typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE); gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { showTempoEntry() }
        }
        tapTempoButton = sequencerButton("TAP") { registerTempoTap() }
        sequencerInfo.addView(patternReadout, LinearLayout.LayoutParams(0, dp(32), 1.15f))
        sequencerInfo.addView(stepReadout, LinearLayout.LayoutParams(0, dp(32), 1f))
        sequencerInfo.addView(tempoReadout, LinearLayout.LayoutParams(0, dp(32), 1f))
        sequencerInfo.addView(tapTempoButton, LinearLayout.LayoutParams(dp(42), dp(30)))
        sequencerInfo.addView(sequencerButton("SEQ") { showSequencerSetup() }, LinearLayout.LayoutParams(dp(48), dp(30)))
        root.addView(sequencerInfo, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(27)).apply {
            topMargin = dp(2); bottomMargin = dp(2)
        })
        root.addView(cockpitRule("SOUND MATRIX  /  8 MELODIC + 8 DRUM", "03"),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(21)))
        val padGrid = GridLayout(this).apply {
            columnCount = 4
            rowCount = 4
            useDefaultMargins = false
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = instrumentSurface(Color.rgb(17, 23, 25), instrumentEdge)
        }
        for (index in 0 until 16) {
            val pad = Button(this).apply {
                textSize = 15f; setTextColor(Color.WHITE)
                setBackgroundColor(Color.rgb(48, 48, 48)); isAllCaps = false
                minHeight = 0; minimumHeight = 0
                includeFontPadding = false
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 0)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; height = dp(64)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    rowSpec = GridLayout.spec(GridLayout.UNDEFINED)
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                }
                text = if (index < 8) (index + 1).toString().padStart(2, '0') + "  " + assignedMelodicLabel(index) else (index + 1).toString().padStart(2, '0') + "\nDRM"
                typeface = Typeface.create("monospace", Typeface.BOLD)
                letterSpacing = 0.015f
                setLineSpacing(0f, 0.94f)
                setOnClickListener {
                    when (armedControl) {
                        "FX" -> {
                            selectedEffect = index + 1
                            // In WRITE mode, store the effect at the current sequencer step.
                            // When stopped, use step 1 so the event has a predictable location.
                            val effectStep = if (sequencerPlaying) nativeGetCurrentStep().coerceIn(0, 15) else 0
                            nativeSetEffectEvent(currentPattern, effectStep, selectedEffect, sequencerEditMode)
                            if (sequencerEditMode) scheduleProjectAutosave()
                            armedControl = null
                            padStatus.text = "FX SELECTED: " + selectedEffect.toString().padStart(2, '0')
                            sampleStatus.text = if (sequencerEditMode) {
                                if (selectedEffect == 16) "NO EFFECT • PATTERN FX CLEARED"
                                else "FX ${selectedEffect.toString().padStart(2, '0')} STORED • STEP ${effectStep + 1}"
                            } else {
                                when (selectedEffect) {
                                    16 -> "NO EFFECT • DRY SIGNAL"
                                    13 -> "6/8 QUANTISE • SEQUENCER RHYTHM"
                                    14 -> "RETRIGGER PATTERN • DOUBLE PULSE"
                                    15 -> "REVERSE • NEXT PAD HITS"
                                    1, 2, 3, 4 -> "LOOP EFFECT • NEXT PAD HITS"
                                    5, 6 -> "UNISON • NEXT PAD HITS"
                                    7, 8 -> "OCTAVE SHIFT • NEXT PAD HITS"
                                    9, 10 -> "STUTTER • NEXT PAD HITS"
                                    11, 12 -> "SCRATCH • NEXT PAD HITS"
                                    else -> "EFFECT SELECTED"
                                }
                            }
                        }
                        "PATTERN" -> {
                            currentPattern = index; nativeSetPattern(currentPattern); armedControl = null
                            scheduleProjectAutosave()
                            patternReadout.text = "PATTERN ${String.format("%02d", currentPattern + 1)} / 16"
                            padStatus.text = "PATTERN SELECTED: ${currentPattern + 1}"
                            sampleStatus.text = "PATTERN ${currentPattern + 1} • 16 STEPS"
                        }
                        "COPY_PATTERN" -> {
                            armedControl = null
                            copyPatternTo(index)
                        }
                        "SOUND" -> {
                            selectedPad = index
                            sliceMode = false
                            lastTriggeredSlice = -1
                            armedControl = null
                            padStatus.text = "SOUND SELECTED: PAD ${index + 1}"
                            sampleStatus.text = if (loadedPads[index]) "READY TO PLAY" else "EMPTY PAD"
                        }
                        "RECORD" -> {
                            selectedPad = index
                            sliceMode = false
                            lastTriggeredSlice = -1
                            armedControl = null
                            padStatus.text = "RECORD TARGET: PAD ${index + 1}"
                            refreshControlState()
                            beginMicrophoneSampling()
                        }
                        else -> {
                            if (sliceMode) {
                                if (loadedPads[selectedPad]) {
                                    nativeTriggerSlice(selectedPad, index, 16)
                                    lastTriggeredSlice = index
                                    padStatus.text = "SOUND ${selectedPad + 1} • SLICE ${index + 1} / 16"
                                    sampleStatus.text = "PLAYING SLICE ${index + 1}"
                                } else {
                                    sliceMode = false
                                    sampleStatus.text = "DRUM SAMPLE IS EMPTY"
                                }
                            } else if (selectedPad < 8 && melodicScaledMode[selectedPad] && melodicKeyboardMode && armedControl == null && !sliceMode) {
                                val pitch = scaledPitchForNote(selectedPad, index)
                                selectedNoteIndex = index
                                if (sequencerEditMode && sequencerPlaying) {
                                    if (loadedPads[selectedPad]) {
                                        nativeTriggerPadWithPitch(selectedPad, pitch)
                                        nativeRecordLivePad(selectedPad, pitch)
                                        scheduleProjectAutosave()
                                        padStatus.text = "LIVE NOTE • " + noteLabel(selectedPad, index)
                                        sampleStatus.text = "OVERDUB • NOTE RECORDED ON QUANTISE GRID"
                                    }
                                } else if (sequencerEditMode) {
                                    if (loadedPads[selectedPad]) {
                                        val step = selectedEditStep.coerceIn(0, 15)
                                        patternSteps[currentPattern][selectedPad][step] = true
                                        nativeSetStep(currentPattern, selectedPad, step, true)
                                        val old = stepParameterLocks[currentPattern][selectedPad][step]
                                        val saved = old.copy(mask = old.mask or 1, pitch = pitch)
                                        stepParameterLocks[currentPattern][selectedPad][step] = saved
                                        nativeTriggerPadWithPitch(selectedPad, pitch)
                                        nativeSetStepParameterLock(currentPattern, selectedPad, step, saved.mask, saved.pitch, saved.volume,
                                            saved.cutoff, saved.resonance, saved.trimStart, saved.trimLength)
                                        sampleStatus.text = "STEP " + (step + 1) + " • " + noteLabel(selectedPad, index) + " ASSIGNED"
                                        scheduleProjectAutosave()
                                    } else sampleStatus.text = "LOAD A MELODIC SAMPLE FIRST"
                                } else if (loadedPads[selectedPad]) {
                                    nativeTriggerPadWithPitch(selectedPad, pitch)
                                    padStatus.text = "PLAYING " + noteLabel(selectedPad, index)
                                    sampleStatus.text = "SCALED NOTE"
                                } else sampleStatus.text = "LOAD A MELODIC SAMPLE FIRST"
                            } else if (sequencerEditMode && sequencerPlaying) {
                                selectedPad = index
                                if (loadedPads[index]) {
                                    nativeTriggerPad(index)
                                    nativeRecordLivePad(index, padPitchSemitones[index])
                                    scheduleProjectAutosave()
                                    padStatus.text = "LIVE REC • PAD ${index + 1} • PATTERN ${currentPattern + 1}"
                                    sampleStatus.text = "OVERDUB • NOTE ADDED AT ${if (quantizeSteps == 1) "1/16" else if (quantizeSteps == 2) "1/8" else "1/4"} GRID"
                                } else {
                                    padStatus.text = "EMPTY PAD • ${index + 1}"
                                    sampleStatus.text = "EMPTY PADS ARE NOT RECORDED"
                                }
                            } else if (sequencerEditMode) {
                                val enabled = !patternSteps[currentPattern][selectedPad][index]
                                patternSteps[currentPattern][selectedPad][index] = enabled
                                nativeSetStep(currentPattern, selectedPad, index, enabled)
                                if (!enabled) {
                                    stepParameterLocks[currentPattern][selectedPad][index] = StepParameterLock()
                                    nativeSetStepParameterLock(currentPattern, selectedPad, index, 0, 0f, 1f, 20000f, 0.707f, 0f, 1f)
                                }
                                scheduleProjectAutosave()
                                padStatus.text = "PATTERN ${currentPattern + 1} • SOUND ${selectedPad + 1} • STEP ${index + 1}"
                                sampleStatus.text = if (enabled) "STEP ${index + 1} ENABLED" else "STEP ${index + 1} CLEARED"
                            } else {
                                selectedPad = index
                                padStatus.text = if (index < 8) "PLAYING PAD: ${index + 1} • ${assignedMelodicLabel(index)}" else "PLAYING PAD: ${index + 1}"
                                if (loadedPads[index]) {
                                    if (index < 8) nativeTriggerPadWithPitch(index, assignedMelodicPitch(index)) else nativeTriggerPad(index)
                                    sampleStatus.text = if (index < 8) "PLAYING " + assignedMelodicLabel(index) else "PLAYING PAD ${index + 1}"
                                } else sampleStatus.text = "EMPTY PAD"
                            }
                        }
                    }
                    refreshPadVisuals()
                    refreshToneControls()
                    refreshControlState()
                }
                setOnLongClickListener {
                    if (sequencerEditMode && !sequencerPlaying) {
                        showStepParameterLockEditor(index)
                        true
                    } else if (index < 8 && !sliceMode && armedControl == null) {
                        showMelodicPadNotePicker(index)
                        true
                    } else false
                }
            }
            padButtons[index] = pad
            padGrid.addView(pad)
        }
        val controlBank = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = instrumentSurface(panelBackground, Color.WHITE)
        }
        functionControls.removeAllViews()
        sequencerControls.removeAllViews()
        val bankButtons = listOf(
            soundControlButton, recordControlButton, fxControlButton, sliceControlButton,
            patternControlButton, writeControlButton, copyControlButton, playControlButton
        )
        bankButtons.forEachIndexed { index, control ->
            control.textSize = 9f
            controlBank.addView(control, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply {
                if (index > 0) topMargin = dp(2)
            })
        }
        val performanceDeck = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        performanceDeck.addView(padGrid, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = dp(4)
        })
        performanceDeck.addView(controlBank, LinearLayout.LayoutParams(dp(76), dp(280)))
        root.addView(performanceDeck, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(3) })

        root.addView(cockpitRule("VOICE / TONE PARAMETERS", "04"),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(21)))
        val tonePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(3), dp(7), dp(3))
            background = instrumentSurface(panelBackground)
        }
        val modeHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        toneModeButton = Button(this).apply {
            text = "TONE"; textSize = 9f; isAllCaps = false; minHeight = 0; minimumHeight = 0; minWidth = 0
            setPadding(dp(5), 0, dp(5), 0)
            setOnClickListener { filterMode = false; trimMode = false; refreshToneControls() }
        }
        filterModeButton = Button(this).apply {
            text = "FILTER"; textSize = 9f; isAllCaps = false; minHeight = 0; minimumHeight = 0; minWidth = 0
            setPadding(dp(5), 0, dp(5), 0)
            setOnClickListener { filterMode = true; trimMode = false; refreshToneControls() }
        }
        trimModeButton = Button(this).apply {
            text = "TRIM"; textSize = 9f; isAllCaps = false; minHeight = 0; minimumHeight = 0; minWidth = 0
            setPadding(dp(4), 0, dp(4), 0)
            setOnClickListener { filterMode = false; trimMode = true; refreshToneControls() }
        }
        toneTitle = TextView(this).apply {
            text = "TONE  /  SOUND 01"
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
        }
        modeHeader.addView(toneModeButton, LinearLayout.LayoutParams(dp(58), dp(28)).apply { rightMargin = dp(3) })
        modeHeader.addView(filterModeButton, LinearLayout.LayoutParams(dp(58), dp(28)).apply { rightMargin = dp(2) })
        modeHeader.addView(trimModeButton, LinearLayout.LayoutParams(dp(52), dp(28)).apply { rightMargin = dp(5) })
        modeHeader.addView(toneTitle, LinearLayout.LayoutParams(0, dp(20), 1f))
        tonePanel.addView(modeHeader, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(28)))
        melodicSetupButton = Button(this).apply {
            text = "CHROMATIC  /  NOTE SETUP"
            textSize = 9f; isAllCaps = false; minHeight = 0; minimumHeight = 0
            setPadding(dp(4), 0, dp(4), 0)
            setOnClickListener {
                if (selectedPad < 8 && melodicScaledMode[selectedPad]) {
                    melodicKeyboardMode = !melodicKeyboardMode
                    refreshPadVisuals(); refreshToneControls()
                } else if (selectedPad < 8) showMelodicSetupDialog()
            }
            setOnLongClickListener {
                if (selectedPad < 8) { showMelodicSetupDialog(); true } else false
            }
        }
        tonePanel.addView(melodicSetupButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(28)).apply { topMargin = dp(2); bottomMargin = dp(2) })
        tonePanel.addView(View(this).apply { setBackgroundColor(instrumentEdge) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { bottomMargin = dp(2) })

        fun toneRow(label: String, slider: SeekBar, value: TextView): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = label
                    textSize = 10f
                    typeface = Typeface.MONOSPACE
                    setTextColor(Color.LTGRAY)
                }, LinearLayout.LayoutParams(dp(66), dp(30)))
                addView(slider, LinearLayout.LayoutParams(0, dp(30), 1f))
                addView(value, LinearLayout.LayoutParams(dp(58), dp(30)))
            }
        }
        pitchSlider = SeekBar(this).apply { max = 2400; progress = 1200 }
        pitchValue = TextView(this).apply {
            text = "+0.0 st"
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        volumeSlider = SeekBar(this).apply { max = 1000; progress = 1000 }
        volumeValue = TextView(this).apply {
            text = "100%"
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        pitchSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                if (filterMode) {
                    val anchors = floatArrayOf(100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f, 20000f)
                        .map { Math.round(Math.log(it / 20.0) / Math.log(1000.0) * 1000.0).toInt() }.toIntArray()
                    val p = softSnapProgress(progress, anchors, 12)
                    if (seekBar?.progress != p) seekBar?.progress = p
                    val cutoff = (20.0 * Math.pow(1000.0, p / 1000.0)).toFloat().coerceIn(20f, 20000f)
                    padFilterCutoff[selectedPad] = cutoff
                    pitchValue.text = formatCutoff(cutoff)
                    nativeSetPadFilter(selectedPad, cutoff, padFilterResonance[selectedPad])
                } else if (trimMode) {
                    padTrimStart[selectedPad] = (progress / 1000f).coerceIn(0f, 0.99f)
                    pitchValue.text = String.format(Locale.US, "%.1f%%", padTrimStart[selectedPad] * 100f)
                    nativeSetPadTrim(selectedPad, padTrimStart[selectedPad], padTrimLength[selectedPad])
                } else {
                    val p = softSnapProgress(progress, IntArray(25) { it * 100 }, 12)
                    if (seekBar?.progress != p) seekBar?.progress = p
                    padPitchSemitones[selectedPad] = -12f + p / 100f
                    pitchValue.text = String.format(Locale.US, "%+.2f st", padPitchSemitones[selectedPad])
                    nativeSetPadTone(selectedPad, padPitchSemitones[selectedPad], padVolume[selectedPad] / 100f)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) { scheduleProjectAutosave() }
        })
        volumeSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                if (filterMode) {
                    val anchors = (0..19).map { it * 50 }.plus(21).distinct().toIntArray()
                    val p = softSnapProgress(progress, anchors, 6)
                    if (seekBar?.progress != p) seekBar?.progress = p
                    val resonance = if (p == 21) 0.707f else 0.5f + p / 100f
                    padFilterResonance[selectedPad] = resonance
                    volumeValue.text = if (p == 21) "Q 0.707" else String.format(Locale.US, "Q %.2f", resonance)
                    nativeSetPadFilter(selectedPad, padFilterCutoff[selectedPad], resonance)
                } else if (trimMode) {
                    val p = progress.coerceIn(10, 1000)
                    if (seekBar?.progress != p) seekBar?.progress = p
                    padTrimLength[selectedPad] = p / 1000f
                    volumeValue.text = String.format(Locale.US, "%.1f%%", padTrimLength[selectedPad] * 100f)
                    nativeSetPadTrim(selectedPad, padTrimStart[selectedPad], padTrimLength[selectedPad])
                } else {
                    val p = softSnapProgress(progress, IntArray(21) { it * 50 }, 12)
                    if (seekBar?.progress != p) seekBar?.progress = p
                    val volume = p / 10f
                    padVolume[selectedPad] = volume
                    volumeValue.text = if (volume % 1f == 0f) "${volume.toInt()}%" else String.format(Locale.US, "%.1f%%", volume)
                    nativeSetPadTone(selectedPad, padPitchSemitones[selectedPad], volume / 100f)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) { scheduleProjectAutosave() }
        })
        tonePanel.addView(toneRow("A  PITCH", pitchSlider, pitchValue))
        tonePanel.addView(toneRow("B  VOLUME", volumeSlider, volumeValue))
        root.addView(tonePanel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(3)
        })

        padStatus = TextView(this).apply {
            text = "SELECTED PAD: 01"
            textSize = 9f
            setTextColor(instrumentAmber)
            typeface = Typeface.MONOSPACE
            maxLines = 1
            setPadding(dp(5), 0, dp(5), 0)
            background = instrumentSurface(Color.rgb(17, 23, 25), instrumentEdge)
        }
        root.addView(padStatus, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(17)))
        sampleStatus = TextView(this).apply {
            text = "STARTER BANK: 8 MELODIC  /  8 DRUM"
            textSize = 9f
            setTextColor(instrumentMuted)
            typeface = Typeface.MONOSPACE
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(5), 0, dp(5), 0)
            background = instrumentSurface(Color.rgb(17, 23, 25), instrumentEdge)
        }
        root.addView(sampleStatus, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(17)))

        micButton = recordControlButton

        val sampleActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun compactButton(label: String, action: () -> Unit): Button = Button(this).apply {
            text = label
            textSize = 10f
            isAllCaps = false
            minHeight = 0
            minimumHeight = 0
            minWidth = 0
            setPadding(dp(2), dp(2), dp(2), dp(2))
            setOnClickListener { action() }
        }
        importButton = compactButton("IMPORT AUDIO", ::chooseAudioFile)
        sampleManagerButton = compactButton("SAMPLES") { showSampleManager() }
        performanceRecordButton = compactButton("PERF REC") { togglePerformanceRecording() }
        sampleActions.addView(importButton, LinearLayout.LayoutParams(0, dp(30), 1f).apply { rightMargin = dp(2) })
        sampleActions.addView(sampleManagerButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { leftMargin = dp(2); rightMargin = dp(2) })
        sampleActions.addView(performanceRecordButton, LinearLayout.LayoutParams(0, dp(30), 1f).apply { leftMargin = dp(2) })
        root.addView(sampleActions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)).apply { topMargin = dp(2) })

        audioStatus = TextView(this).apply {
            text = "AUDIO: CHECKING…"
            textSize = 9f
            setTextColor(instrumentTeal)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), 0, dp(5), 0)
            background = instrumentSurface(Color.rgb(17, 23, 25), instrumentEdge)
        }
        root.addView(checkeredFlagRule(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(15)))
        val audioControls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        startAudioButton = compactButton("START AUDIO") {
            audioDesired = true
            nextAudioRecoveryAtMs = 0L
            val ok = nativeStart()
            if (!ok) nextAudioRecoveryAtMs = SystemClock.elapsedRealtime() + 1000L
            refreshAudioStatus(!ok)
        }
        stopAudioButton = compactButton("STOP AUDIO") {
            audioDesired = false
            nativeStop()
            refreshAudioStatus()
        }
        audioControls.addView(startAudioButton, LinearLayout.LayoutParams(0, dp(34), 1f).apply { rightMargin = dp(3) })
        audioControls.addView(stopAudioButton, LinearLayout.LayoutParams(0, dp(34), 1f).apply { leftMargin = dp(3) })
        // Audio start/stop controls are intentionally omitted from the performance face.
        setContentView(root)
        styleInstrumentTree(root)

        val restored = try {
            if (autosaveFile.exists()) {
                applyProjectSnapshot(readProjectFile(autosaveFile))
                true
            } else false
        } catch (error: Exception) {
            Toast.makeText(this, "Project recovery failed: ${error.message ?: "invalid project"}", Toast.LENGTH_LONG).show()
            false
        }
        if (!restored) loadStarterBank()
        nativeSetRetriggerMode(getSharedPreferences("pd24_settings", MODE_PRIVATE).getBoolean("retrigger_mode", false))
        nativeSetTempo(tempoBpm)
        refreshToneControls()
        refreshPadVisuals()
        refreshControlState()
        val started = nativeStart()
        refreshAudioStatus(!started)
        updateSampleCount()
        updatePerformanceDisplay()
        projectPersistenceReady = true
        if (!restored) scheduleProjectAutosave(500)
        uiHandler.post(stepIndicatorUpdater)
    }


    private fun scheduleProjectAutosave(delayMs: Long = 1200L) {
        if (!projectPersistenceReady) return
        uiHandler.removeCallbacks(projectAutosaveRunnable)
        uiHandler.postDelayed(projectAutosaveRunnable, delayMs)
    }

    private fun syncPatternPitchLocksFromNative(pattern: Int) {
        if (pattern !in 0..15) return
        val values = nativeGetPatternPitchLocks(pattern)
        if (values.size != 16 * 16 * 2) return
        for (track in 0 until 16) for (step in 0 until 16) {
            val index = (track * 16 + step) * 2
            val mask = values[index].toInt()
            if ((mask and 1) != 0) {
                val old = stepParameterLocks[pattern][track][step]
                val pitch = values[index + 1]
                if ((old.mask and 1) == 0 || kotlin.math.abs(old.pitch - pitch) > 0.0001f) {
                    stepParameterLocks[pattern][track][step] = old.copy(mask = old.mask or 1, pitch = pitch)
                }
            }
        }
    }

    private fun captureProjectSnapshot(name: String = currentProjectName): ProjectSnapshot {
        if (sequencerPlaying) currentPattern = nativeGetActivePattern().coerceIn(0, 15)
        val samples = Array(16) { pad -> nativeGetSample(pad) }
        val sampleRates = IntArray(16) { pad -> nativeGetSampleRateForPad(pad).coerceAtLeast(8000) }
        val totalFrames = samples.indices.sumOf { pad -> samples[pad].size.toLong() * SAMPLE_RATE / sampleRates[pad] }
        require(totalFrames <= MAX_PROJECT_SAMPLE_FRAMES.toLong()) {
            "Project samples exceed the 40-second shared memory limit"
        }
        val effects = Array(16) { pattern -> IntArray(16) { step -> nativeGetStoredEffectEvent(pattern, step) } }
        for (pattern in 0 until 16) { syncPatternStepsFromNative(pattern); syncPatternPitchLocksFromNative(pattern) }
        val steps = Array(16) { pattern -> Array(16) { track -> patternSteps[pattern][track].clone() } }
        val locks = Array(16) { p -> Array(16) { t -> Array(16) { st -> stepParameterLocks[p][t][st].copy() } } }
        return ProjectSnapshot(
            name, tempoBpm, selectedPad, currentPattern,
            getSharedPreferences("pd24_settings", MODE_PRIVATE).getBoolean("retrigger_mode", false),
            quantizeSteps, swingPercent, patternChain.clone(),
            padPitchSemitones.clone(), padVolume.clone(), padFilterCutoff.clone(),
            padFilterResonance.clone(), padTrimStart.clone(), padTrimLength.clone(),
            steps, effects, locks, samples, sampleRates, melodicScaledMode.clone(), melodicRoot.clone(), melodicScale.clone(), melodicOctave.clone(), melodicPadNoteIndex.clone()
        )
    }

    private fun writeProjectData(out: DataOutputStream, snapshot: ProjectSnapshot) {
        out.writeInt(PROJECT_MAGIC); out.writeInt(PROJECT_VERSION); out.writeUTF(snapshot.name)
        out.writeInt(snapshot.tempo); out.writeInt(snapshot.selectedPad); out.writeInt(snapshot.currentPattern)
        out.writeBoolean(snapshot.retrigger)
        out.writeInt(snapshot.quantizeSteps); out.writeInt(snapshot.swingPercent)
        out.writeInt(snapshot.patternChain.size)
        snapshot.patternChain.forEach { out.writeInt(it) }
        for (pad in 0 until 16) {
            out.writeFloat(snapshot.pitch[pad]); out.writeFloat(snapshot.volume[pad])
            out.writeFloat(snapshot.cutoff[pad]); out.writeFloat(snapshot.resonance[pad])
            out.writeFloat(snapshot.trimStart[pad]); out.writeFloat(snapshot.trimLength[pad])
        }
        for (p in 0 until 16) for (track in 0 until 16) for (step in 0 until 16) out.writeBoolean(snapshot.steps[p][track][step])
        for (p in 0 until 16) for (step in 0 until 16) out.writeInt(snapshot.effects[p][step])
        for (p in 0 until 16) for (track in 0 until 16) for (step in 0 until 16) {
            val lock = snapshot.locks[p][track][step]
            out.writeInt(lock.mask); out.writeFloat(lock.pitch); out.writeFloat(lock.volume)
            out.writeFloat(lock.cutoff); out.writeFloat(lock.resonance); out.writeFloat(lock.trimStart); out.writeFloat(lock.trimLength)
        }
        for (pad in 0 until 16) {
            val data = snapshot.samples[pad]
            out.writeInt(snapshot.sampleRates[pad]); out.writeInt(data.size)
            for (sample in data) out.writeFloat(sample)
        }
        for (pad in 0 until 8) {
            out.writeBoolean(snapshot.scaledMode[pad])
            out.writeInt(snapshot.roots[pad]); out.writeInt(snapshot.scales[pad]); out.writeInt(snapshot.octaves[pad])
        }
        for (pad in 0 until 8) out.writeInt(snapshot.melodicPadNotes[pad])
    }

    private fun writeProjectFile(file: File, snapshot: ProjectSnapshot) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        DataOutputStream(BufferedOutputStream(FileOutputStream(temp))).use { out -> writeProjectData(out, snapshot) }
        val backup = File(file.parentFile, file.name + ".bak")
        if (backup.exists()) backup.delete()
        if (file.exists() && !file.renameTo(backup)) {
            temp.delete()
            throw IllegalStateException("Could not protect the previous project file")
        }
        if (!temp.renameTo(file)) {
            if (backup.exists()) backup.renameTo(file)
            temp.delete()
            throw IllegalStateException("Could not finish saving the project")
        }
        backup.delete()
    }

    private fun readProjectData(input: DataInputStream): ProjectSnapshot {
        require(input.readInt() == PROJECT_MAGIC) { "Not a PD-24 GP project" }
        val version = input.readInt()
        require(version in 1..PROJECT_VERSION) { "Unsupported project version" }
        val name = input.readUTF()
        val tempo = input.readInt().also { require(it in 40..240) }
        val selected = input.readInt().also { require(it in 0..15) }
        val pattern = input.readInt().also { require(it in 0..15) }
        val retrigger = input.readBoolean()
        val quantize = if (version >= 2) input.readInt().also { require(it == 1 || it == 2 || it == 4) } else 1
        val swing = if (version >= 2) input.readInt().also { require(it in 0..45) } else 0
        val chainLength = if (version >= 2) input.readInt().also { require(it in 0..128) } else 0
        val chain = IntArray(chainLength) { input.readInt().also { value -> require(value in 0..15) } }
        val pitch = FloatArray(16); val volume = FloatArray(16); val cutoff = FloatArray(16)
        val resonance = FloatArray(16); val trimStart = FloatArray(16); val trimLength = FloatArray(16)
        for (pad in 0 until 16) {
            pitch[pad] = input.readFloat().also { require(it in -12f..12f) }
            volume[pad] = (if (version >= 4) input.readFloat() else input.readInt().toFloat()).also { require(it in 0f..100f) }
            cutoff[pad] = input.readFloat().also { require(it in 20f..20000f) }
            resonance[pad] = input.readFloat().also { require(it in 0.5f..10f) }
            trimStart[pad] = input.readFloat().also { require(it in 0f..0.99f) }
            trimLength[pad] = input.readFloat().also { require(it in 0.01f..1f) }
        }
        val steps = Array(16) { Array(16) { BooleanArray(16) } }
        for (p in 0 until 16) for (t in 0 until 16) for (st in 0 until 16) steps[p][t][st] = input.readBoolean()
        val effects = Array(16) { IntArray(16) }
        for (p in 0 until 16) for (st in 0 until 16) effects[p][st] = input.readInt().also { require(it in 0..15) }
        val locks = Array(16) { Array(16) { Array(16) { StepParameterLock() } } }
        if (version >= 3) for (p in 0 until 16) for (track in 0 until 16) for (step in 0 until 16) {
            val mask = input.readInt().also { require(it in 0..63) }
            val pitchValue = input.readFloat().also { require(it.isFinite() && it in -72f..72f) }
            val volumeValue = input.readFloat().also { require(it.isFinite() && it in 0f..1f) }
            val cutoffValue = input.readFloat().also { require(it.isFinite() && it in 20f..20000f) }
            val resonanceValue = input.readFloat().also { require(it.isFinite() && it in 0.5f..10f) }
            val trimStartValue = input.readFloat().also { require(it.isFinite() && it in 0f..0.99f) }
            val trimLengthValue = input.readFloat().also { require(it.isFinite() && it in 0.01f..1f) }
            locks[p][track][step] = StepParameterLock(mask, pitchValue, volumeValue, cutoffValue, resonanceValue, trimStartValue, trimLengthValue)
        }
        val samples = Array(16) { FloatArray(0) }
        val rates = IntArray(16) { SAMPLE_RATE }
        var totalFrames = 0L
        for (pad in 0 until 16) {
            rates[pad] = input.readInt().also { require(it in 8000..192000) }
            val count = input.readInt().also { require(it >= 0 && it <= MAX_PROJECT_SAMPLE_FRAMES) }
            totalFrames += count.toLong() * SAMPLE_RATE / rates[pad]
            require(totalFrames <= MAX_PROJECT_SAMPLE_FRAMES.toLong()) { "Project exceeds the 40-second sample limit" }
            samples[pad] = FloatArray(count) {
                input.readFloat().also { value -> require(value.isFinite() && value in -1.01f..1.01f) }
            }
        }
        val scaledMode = BooleanArray(16)
        val roots = IntArray(16)
        val scales = IntArray(16)
        val octaves = IntArray(16) { 4 }
        val melodicPadNotes = IntArray(8) { 24 }
        if (version >= 5) for (pad in 0 until 8) {
            scaledMode[pad] = input.readBoolean()
            roots[pad] = input.readInt().also { require(it in 0..11) }
            scales[pad] = input.readInt().also { require(it in 0..5) }
            octaves[pad] = input.readInt().also { require(it in 2..6) }
        }
        if (version >= 6) for (pad in 0 until 8) melodicPadNotes[pad] = input.readInt().also { require(it in 0..48) }
        return ProjectSnapshot(name, tempo, selected, pattern, retrigger, quantize, swing, chain, pitch, volume, cutoff,
            resonance, trimStart, trimLength, steps, effects, locks, samples, rates, scaledMode, roots, scales, octaves, melodicPadNotes)
    }

    private fun readProjectFile(file: File): ProjectSnapshot {
        DataInputStream(BufferedInputStream(FileInputStream(file))).use { input -> return readProjectData(input) }
    }

    private fun readProjectUri(uri: Uri): ProjectSnapshot {
        val stream = contentResolver.openInputStream(uri) ?: throw IllegalStateException("Could not open selected project")
        DataInputStream(BufferedInputStream(stream)).use { input -> return readProjectData(input) }
    }

    private fun exportProjectUri(uri: Uri, snapshot: ProjectSnapshot) {
        val stream = contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("Could not create project file")
        DataOutputStream(BufferedOutputStream(stream)).use { output -> writeProjectData(output, snapshot) }
    }

    private fun applyProjectSnapshot(snapshot: ProjectSnapshot) {
        nativeStop()
        tempoBpm = snapshot.tempo; selectedPad = snapshot.selectedPad; currentPattern = snapshot.currentPattern
        currentProjectName = snapshot.name; sequencerPlaying = false; sequencerEditMode = false; armedControl = null
        quantizeSteps = snapshot.quantizeSteps; swingPercent = snapshot.swingPercent
        patternChain = snapshot.patternChain.clone()
        snapshot.scaledMode.copyInto(melodicScaledMode)
        snapshot.roots.copyInto(melodicRoot)
        snapshot.scales.copyInto(melodicScale)
        snapshot.octaves.copyInto(melodicOctave)
        snapshot.melodicPadNotes.copyInto(melodicPadNoteIndex)
        nativeSetSwing(swingPercent); nativeSetPatternChain(patternChain); nativeSetLiveRecording(false, quantizeSteps)
        for (pad in 0 until 16) {
            padPitchSemitones[pad] = snapshot.pitch[pad]; padVolume[pad] = snapshot.volume[pad]
            padFilterCutoff[pad] = snapshot.cutoff[pad]; padFilterResonance[pad] = snapshot.resonance[pad]
            padTrimStart[pad] = snapshot.trimStart[pad]; padTrimLength[pad] = snapshot.trimLength[pad]
            loadedPads[pad] = if (snapshot.samples[pad].isNotEmpty()) {
                nativeLoadSample(pad, snapshot.samples[pad], snapshot.sampleRates[pad])
            } else { nativeClearSample(pad); false }
            nativeSetPadTone(pad, padPitchSemitones[pad], padVolume[pad] / 100f)
            nativeSetPadFilter(pad, padFilterCutoff[pad], padFilterResonance[pad])
            nativeSetPadTrim(pad, padTrimStart[pad], padTrimLength[pad])
        }
        for (p in 0 until 16) for (track in 0 until 16) for (step in 0 until 16) {
            patternSteps[p][track][step] = snapshot.steps[p][track][step]
            nativeSetStep(p, track, step, snapshot.steps[p][track][step])
        }
        for (p in 0 until 16) for (step in 0 until 16) nativeSetStoredEffectEvent(p, step, snapshot.effects[p][step])
        for (p in 0 until 16) for (track in 0 until 16) for (step in 0 until 16) {
            val lock = snapshot.locks[p][track][step].copy()
            stepParameterLocks[p][track][step] = lock
            nativeSetStepParameterLock(p, track, step, lock.mask, lock.pitch, lock.volume, lock.cutoff, lock.resonance, lock.trimStart, lock.trimLength)
        }
        nativeSetPattern(currentPattern); nativeSetTempo(tempoBpm); nativeSetSequencerPlaying(false)
        nativeSetSwing(swingPercent); nativeSetPatternChain(patternChain)
        nativeSetRetriggerMode(snapshot.retrigger)
        getSharedPreferences("pd24_settings", MODE_PRIVATE).edit().putBoolean("retrigger_mode", snapshot.retrigger).apply()
        patternReadout.text = "PATTERN ${String.format("%02d", currentPattern + 1)} / 16"
        tempoReadout.text = "$tempoBpm BPM"
        refreshToneControls(); refreshPadVisuals(); refreshControlState(); updateSampleCount()
    }

    private fun enqueueAutosave() {
        if (!projectPersistenceReady) return
        val snapshot = try { captureProjectSnapshot() } catch (error: Exception) {
            runOnUiThread { sampleStatus.text = "AUTOSAVE FAILED • ${error.message ?: "PROJECT TOO LARGE"}" }
            return
        }
        projectExecutor.execute {
            try { writeProjectFile(autosaveFile, snapshot) }
            catch (error: Exception) {
                runOnUiThread { sampleStatus.text = "AUTOSAVE FAILED • ${error.message ?: "STORAGE ERROR"}" }
            }
        }
    }

    private fun showProjectMenu() {
        if (recordingActive || recordingPreparing) {
            Toast.makeText(this, "Stop performance recording first", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this).setTitle("PROJECTS • $currentProjectName")
            .setItems(arrayOf("SAVE PROJECT AS…", "LOAD PROJECT", "EXPORT PROJECT…", "IMPORT PROJECT…")) { _, choice ->
                when (choice) {
                    0 -> promptSaveProject()
                    1 -> showLoadProject()
                    2 -> beginExportProject()
                    3 -> beginImportProject()
                }
            }.setNegativeButton("CLOSE", null).show()
    }

    private fun promptSaveProject() {
        val field = EditText(this).apply {
            setText(currentProjectName); hint = "Project name"; inputType = InputType.TYPE_CLASS_TEXT; selectAll()
        }
        AlertDialog.Builder(this).setTitle("SAVE PROJECT")
            .setMessage("Save samples, patterns, effects and sound settings on this device.")
            .setView(field).setNegativeButton("CANCEL", null)
            .setPositiveButton("SAVE") { _, _ ->
                val name = field.text.toString().trim().replace(Regex("[^A-Za-z0-9 _-]"), "_").take(40)
                if (name.isBlank()) {
                    Toast.makeText(this, "Enter a project name", Toast.LENGTH_SHORT).show()
                } else {
                    val snapshot = try { captureProjectSnapshot(name) } catch (error: Exception) {
                        Toast.makeText(this, error.message ?: "Could not save project", Toast.LENGTH_LONG).show()
                        return@setPositiveButton
                    }
                    currentProjectName = name
                    val safeName = name.replace(Regex("[ ]+"), "_")
                    val target = File(projectDirectory, "$safeName.pd24")
                    projectExecutor.execute {
                        try {
                            writeProjectFile(target, snapshot); writeProjectFile(autosaveFile, snapshot)
                            runOnUiThread { Toast.makeText(this, "Saved project: $name", Toast.LENGTH_SHORT).show() }
                        } catch (error: Exception) {
                            runOnUiThread { Toast.makeText(this, error.message ?: "Project save failed", Toast.LENGTH_LONG).show() }
                        }
                    }
                }
            }.show()
    }

    private fun beginExportProject() {
        val snapshot = try { captureProjectSnapshot() } catch (error: Exception) {
            Toast.makeText(this, error.message ?: "Could not prepare project", Toast.LENGTH_LONG).show()
            return
        }
        pendingExportSnapshot = snapshot
        val safeName = currentProjectName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "PD24_Project" }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/vnd.pd24gp.project"
            putExtra(Intent.EXTRA_TITLE, "$safeName.pd24")
        }
        startActivityForResult(intent, REQUEST_EXPORT_PROJECT)
    }

    private fun beginImportProject() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/vnd.pd24gp.project", "application/octet-stream"))
        }
        startActivityForResult(intent, REQUEST_IMPORT_PROJECT)
    }

    private fun importProjectFromUri(uri: Uri) {
        Toast.makeText(this, "Reading project…", Toast.LENGTH_SHORT).show()
        projectExecutor.execute {
            try {
                val snapshot = readProjectUri(uri)
                runOnUiThread {
                    AlertDialog.Builder(this)
                        .setTitle("IMPORT PROJECT?")
                        .setMessage("Import “${snapshot.name}” and replace the current working session? Your current session is autosaved first.")
                        .setNegativeButton("CANCEL", null)
                        .setPositiveButton("IMPORT") { _, _ ->
                            enqueueAutosave()
                            try {
                                applyProjectSnapshot(snapshot)
                                val started = nativeStart()
                                refreshAudioStatus(!started)
                                projectPersistenceReady = true
                                scheduleProjectAutosave(0)
                                sampleStatus.text = "PROJECT IMPORTED • ${snapshot.name}"
                                Toast.makeText(this, "Imported project: ${snapshot.name}", Toast.LENGTH_SHORT).show()
                            } catch (error: Exception) {
                                Toast.makeText(this, error.message ?: "Could not apply project", Toast.LENGTH_LONG).show()
                            }
                        }.show()
                }
            } catch (error: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Import failed: ${error.message ?: "Invalid project file"}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showLoadProject() {
        val files = projectDirectory.listFiles()?.filter {
            it.isFile && it.extension == "pd24" && it.name != autosaveFile.name
        }?.sortedBy { it.name.lowercase(Locale.US) } ?: emptyList()
        if (files.isEmpty()) {
            Toast.makeText(this, "No saved projects yet. Use SAVE PROJECT AS first.", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this).setTitle("LOAD PROJECT")
            .setItems(files.map { it.nameWithoutExtension }.toTypedArray()) { _, which ->
                val file = files[which]
                Toast.makeText(this, "Loading ${file.nameWithoutExtension}…", Toast.LENGTH_SHORT).show()
                projectExecutor.execute {
                    try {
                        val snapshot = readProjectFile(file)
                        runOnUiThread {
                            try {
                                applyProjectSnapshot(snapshot)
                                val started = nativeStart()
                                refreshAudioStatus(!started)
                                projectPersistenceReady = true
                                scheduleProjectAutosave(0)
                                sampleStatus.text = "PROJECT LOADED • ${snapshot.name}"
                            } catch (error: Exception) {
                                Toast.makeText(this, error.message ?: "Could not restore project", Toast.LENGTH_LONG).show()
                            }
                        }
                    } catch (error: Exception) {
                        runOnUiThread { Toast.makeText(this, error.message ?: "Project file is damaged", Toast.LENGTH_LONG).show() }
                    }
                }
            }.setNegativeButton("CANCEL", null).show()
    }

    private fun showPlaybackSettings() {
        if (recordingActive || recordingPreparing) {
            Toast.makeText(this, "Stop performance recording first", Toast.LENGTH_SHORT).show()
            return
        }
        val preferences = getSharedPreferences("pd24_settings", MODE_PRIVATE)
        val retrigger = preferences.getBoolean("retrigger_mode", false)
        val playbackLabel = if (retrigger) "PLAYBACK MODE  •  RETRIGGER" else "PLAYBACK MODE  •  OVERLAP"
        AlertDialog.Builder(this)
            .setTitle("SETTINGS")
            .setItems(arrayOf(playbackLabel, "USER MANUAL", "RESET TO DEFAULTS")) { _, which ->
                when (which) {
                    0 -> showPlaybackModePicker()
                    1 -> showUserManual()
                    2 -> confirmResetToDefaults()
                }
            }
            .setNegativeButton("CLOSE", null)
            .show()
    }

    private fun showPlaybackModePicker() {
        val preferences = getSharedPreferences("pd24_settings", MODE_PRIVATE)
        val retrigger = preferences.getBoolean("retrigger_mode", false)
        AlertDialog.Builder(this)
            .setTitle("PLAYBACK MODE")
            .setSingleChoiceItems(arrayOf("OVERLAP  •  Stack repeated hits", "RETRIGGER  •  Cut off and restart"), if (retrigger) 1 else 0) { dialog, which ->
                val enabled = which == 1
                preferences.edit().putBoolean("retrigger_mode", enabled).apply()
                nativeSetRetriggerMode(enabled)
                sampleStatus.text = if (enabled) "PLAYBACK: RETRIGGER" else "PLAYBACK: OVERLAP"
                scheduleProjectAutosave()
                dialog.dismiss()
            }
            .setNegativeButton("CLOSE", null)
            .show()
    }

    private fun showUserManual() {
        val dialog = android.app.Dialog(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(10))
            setBackgroundColor(deckBackground)
        }
        page.addView(TextView(this).apply {
            text = "PD-24 GP"
            textSize = 25f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
            setTextColor(instrumentAmber)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)))
        page.addView(TextView(this).apply {
            text = "PORTABLE SAMPLING SYSTEM  /  OPERATOR'S MANUAL"
            textSize = 9f
            typeface = Typeface.MONOSPACE
            setTextColor(instrumentInk)
            gravity = Gravity.CENTER
            letterSpacing = 0.06f
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(24)))
        page.addView(checkeredFlagRule(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(20)))

        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(3), dp(4), dp(3), dp(12))
        }
        fun section(heading: String, body: String) {
            content.addView(TextView(this).apply {
                text = heading
                textSize = 12f
                typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
                setTextColor(instrumentAmber)
                letterSpacing = 0.09f
                setPadding(dp(2), dp(12), dp(2), dp(4))
            })
            content.addView(View(this).apply { setBackgroundColor(instrumentEdge) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            content.addView(TextView(this).apply {
                text = body
                textSize = 12f
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                setTextColor(instrumentInk)
                setLineSpacing(dp(3).toFloat(), 1f)
                setPadding(dp(3), dp(7), dp(3), dp(5))
            })
        }
        section("01  /  QUICK START",
            "PD-24 GP is a 16-pad sampler and pattern sequencer. Pads 01–08 are melodic; pads 09–16 are drum/percussion pads. Tap a pad to play its loaded sound. Select a pad before importing or recording audio so the sound goes to the intended location.\n\nThe app starts its audio engine automatically. Use START AUDIO if you stopped it manually. STOP AUDIO silences and stops the engine; it does not erase samples or projects.")
        section("02  /  LOAD AND MANAGE SAMPLES",
            "Select the destination pad, then tap IMPORT AUDIO and choose an audio file from Android's file picker. The imported audio is decoded and loaded into that pad. Loading a sample into an occupied pad replaces its current sound.\n\nTap SAMPLES to open the sample manager. It shows all 16 pads, their type, duration, and total sample-memory use. Select a pad there to inspect or manage it. The sample memory limit is 40 seconds in total across the bank.\n\nTo capture sound from the microphone, arm REC and tap the destination pad. Grant microphone permission when Android asks. A capture lasts two seconds; preview it, retry it, or choose USE SAMPLE. Replacing an occupied pad requires confirmation. Use SOUND to leave record selection and return to normal pad selection.")
        section("03  /  PAD FUNCTIONS",
            "SOUND: select a pad for editing without triggering it.\nREC: choose a pad to receive a two-second microphone sample.\nSLICE: select a loaded drum pad (09–16), then tap any of the 16 matrix pads to play one slice of that drum sample.\nFX: tap a numbered pad to select an effect. In WRITE mode, the selected effect is stored at the current step; when stopped, it is assigned to step 1. Effect 16 is the dry/no-effect selection.\n\nThe TONE, FILTER, and TRIM controls edit the selected sound. TONE adjusts pitch and volume. FILTER adjusts cutoff and resonance. TRIM adjusts the sample's start and playback length. Changes are saved with the current project.")
        section("04  /  MELODIC PADS AND NOTES",
            "Pads 01–08 are melodic. Tap one to play its assigned note. Long-press a melodic pad to assign its note. In chromatic mode, the picker offers chromatic notes.\n\nTap NOTE SETUP (or long-press it) to open melodic setup for the selected melodic pad. Enable SCALED NOTE MODE, then choose a root note, scale, and octave. In scaled mode, the top control switches between PAD NOTES and 16-KEY. PAD NOTES lets each of the eight melodic pads keep its own note assignment. 16-KEY exposes the full 16-note scale keyboard for playing or programming notes.\n\nMelodic settings and per-pad note assignments are stored in the project.")
        section("05  /  BUILD A PATTERN",
            "Choose PATTERN, then tap one of the 16 matrix pads to select pattern 01–16. Tap WRITE to enter pattern-edit mode. Select a sound and tap positions on the 16-step sequencer grid to turn that sound's steps on or off. Tap WRITE again to leave edit mode.\n\nTap PLAY to start or stop the sequencer. The pattern and step readouts show the current position. Tap the BPM readout to enter a tempo from 40–240 BPM, or tap TAP repeatedly to estimate tempo from your timing.\n\nCOPY lets you copy the current pattern to another pattern number. If the destination already contains data, confirm before it is overwritten.")
        section("06  /  SEQUENCER SETUP AND STEP CONTROLS",
            "Tap SEQ to open PATTERN CHAIN, RECORD QUANTISE, and SWING. A pattern chain accepts pattern numbers 1–16 separated by commas; it repeats until playback is stopped. Leave the chain empty to disable it. Record quantise can snap live recording to 1/16, 1/8, or 1/4-note intervals. Swing adjusts the rhythmic feel.\n\nWhile editing a pattern, select an enabled step to edit its parameter locks. Depending on the active TONE, FILTER, or TRIM page, store the selected sound's pitch/volume, cutoff/resonance, or start/length values for that step. Clear All Locks removes all parameter locks from that step.")
        section("07  /  PROJECTS, EXPORTS, AND PERFORMANCE",
            "Tap PROJECTS for SAVE PROJECT AS, LOAD PROJECT, EXPORT PROJECT, and IMPORT PROJECT. Saving stores samples, patterns, effects, sound controls, and melodic settings on this device. Export creates a .pd24 project backup that can be moved or shared; import loads a .pd24 project and replaces the current working session after confirmation. The app also autosaves the working session.\n\nTap PERF REC to record the app's stereo output. Tap STOP & SAVE when finished, then choose a destination for the MP3. The exported performance is stereo at 192 kbps.")
        section("08  /  PLAYBACK MODE AND RESET",
            "Open SETTINGS to choose playback mode. OVERLAP allows repeated hits to stack. RETRIGGER cuts off the previous hit and restarts the sound.\n\nRESET TO DEFAULTS restores the starter samples, default sound settings, 120 BPM, Overlap playback, and an empty sequencer. Named saved projects and exported backups are not deleted, but the current working session is replaced. Read the confirmation carefully before resetting.")
        section("09  /  TROUBLESHOOTING",
            "No sound: check that the selected pad contains a sample, then check AUDIO status. If the engine was stopped, tap START AUDIO. Confirm the device's media volume is up.\n\nMicrophone sampling unavailable: allow microphone permission for PD-24 GP in Android settings, then return to the app and try REC again.\n\nImport fails or a sample will not load: try a shorter audio file or free sample memory in SAMPLES. The combined sample bank limit is 40 seconds.\n\nA pattern does not play: confirm that steps are enabled in WRITE mode, the correct pattern is selected, and PLAY is active.\n\nBefore experimenting with RESET TO DEFAULTS, save or export any work you want to keep.")
        scroll.addView(content)
        page.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        page.addView(checkeredFlagRule(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(18)))
        val close = Button(this).apply {
            text = "CLOSE MANUAL"
            isAllCaps = false
            setTextColor(instrumentInk)
            background = instrumentSurface(buttonBackground, instrumentEdge)
            setOnClickListener { dialog.dismiss() }
        }
        page.addView(close, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))
        dialog.setContentView(page)
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    private fun confirmResetToDefaults() {
        AlertDialog.Builder(this)
            .setTitle("RESET CURRENT PROJECT?")
            .setMessage("This restores the original 16 starter samples, default sound settings, 120 BPM, Overlap playback, and an empty sequencer (all patterns and stored effect events cleared). Your named saved projects and exported backups will not be deleted. The current working session will be replaced.")
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("RESET") { _, _ -> resetCurrentProjectToDefaults() }
            .show()
    }

    private fun resetCurrentProjectToDefaults() {
        uiHandler.removeCallbacks(projectAutosaveRunnable)
        nativeStop()
        tempoBpm = 120
        selectedPad = 0
        currentPattern = 0
        currentProjectName = "Untitled"
        sequencerPlaying = false
        sequencerEditMode = false
        sliceMode = false
        filterMode = false
        trimMode = false
        armedControl = null
        selectedEffect = 0
        lastTriggeredSlice = -1
        tapTimes.clear()
        tapTempoButton.text = "TAP"

        for (pad in 0 until 16) {
            padPitchSemitones[pad] = 0f
            padVolume[pad] = 100f
            padFilterCutoff[pad] = 20000f
            padFilterResonance[pad] = 0.707f
            padTrimStart[pad] = 0f
            padTrimLength[pad] = 1f
            nativeSetPadTone(pad, 0f, 1f)
            nativeSetPadFilter(pad, 20000f, 0.707f)
            nativeSetPadTrim(pad, 0f, 1f)
        }
        quantizeSteps = 1
        swingPercent = 0
        patternChain = IntArray(0)
        nativeSetLiveRecording(false, quantizeSteps)
        nativeSetSwing(swingPercent)
        nativeSetPatternChain(patternChain)
        for (pattern in 0 until 16) {
            for (track in 0 until 16) {
                for (step in 0 until 16) {
                    patternSteps[pattern][track][step] = false
                    nativeSetStep(pattern, track, step, false)
                }
            }
            for (step in 0 until 16) nativeSetStoredEffectEvent(pattern, step, 0)
            for (track in 0 until 16) for (step in 0 until 16) {
                stepParameterLocks[pattern][track][step] = StepParameterLock()
                nativeSetStepParameterLock(pattern, track, step, 0, 0f, 1f, 20000f, 0.707f, 0f, 1f)
            }
        }

        preferencesResetToDefaults()
        loadStarterBank()
        nativeSetPattern(0)
        nativeSetTempo(tempoBpm)
        nativeSetSwing(swingPercent)
        nativeSetPatternChain(patternChain)
        nativeSetRetriggerMode(false)
        nativeSetEffect(16)
        nativeSetSequencerPlaying(false)

        patternReadout.text = "PATTERN 01 / 16"
        tempoReadout.text = "120 BPM"
        stepReadout.text = if (sequencerEditMode && selectedPad < 8 && melodicScaledMode[selectedPad]) "EDIT " + String.format(Locale.US, "%02d", selectedEditStep + 1) + " / 16" else "STEP -- / 16"
        padStatus.text = "SELECTED PAD: 01"
        sampleStatus.text = "DEFAULTS RESTORED • STARTER BANK LOADED"
        refreshToneControls()
        refreshPadVisuals()
        refreshControlState()
        val started = nativeStart()
        refreshAudioStatus(!started)
        projectPersistenceReady = true
        scheduleProjectAutosave(0)
    }

    private fun preferencesResetToDefaults() {
        getSharedPreferences("pd24_settings", MODE_PRIVATE).edit()
            .putBoolean("retrigger_mode", false)
            .apply()
    }

    private val stepIndicatorUpdater = object : Runnable {
        override fun run() {
            if (audioDesired && !activityDestroyed && !nativeIsRunning()) {
                val now = SystemClock.elapsedRealtime()
                if (now >= nextAudioRecoveryAtMs) {
                    nextAudioRecoveryAtMs = now + 1000L
                    val restarted = nativeStart()
                    refreshAudioStatus(!restarted)
                    if (restarted) {
                        nextAudioRecoveryAtMs = 0L
                        sampleStatus.text = "AUDIO ENGINE RECOVERED"
                    }
                }
            }
            if (sequencerPlaying) {
                val activePattern = nativeGetActivePattern().coerceIn(0, 15)
                if (activePattern != currentPattern) {
                    currentPattern = activePattern
                    patternReadout.text = "PATTERN ${String.format("%02d", currentPattern + 1)} / 16"
                }
                if (sequencerEditMode) { syncPatternStepsFromNative(currentPattern); syncPatternPitchLocksFromNative(currentPattern) }
                val step = nativeGetCurrentStep()
                stepReadout.text = if (sequencerEditMode && selectedPad < 8 && melodicScaledMode[selectedPad]) "PLAY " + String.format(Locale.US, "%02d", step + 1) + " / 16" else "STEP " + String.format(Locale.US, "%02d", step + 1) + " / 16"
                refreshPadVisuals()
            } else {
                if (sequencerEditMode) syncPatternStepsFromNative(currentPattern)
                stepReadout.text = "STEP -- / 16"
            }
            updatePerformanceDisplay()
            uiHandler.postDelayed(this, 50)
        }
    }

    private fun syncPatternStepsFromNative(pattern: Int) {
        if (pattern !in 0..15) return
        val values = nativeGetPatternSteps(pattern)
        if (values.size != 256) return
        for (track in 0 until 16) for (step in 0 until 16)
            patternSteps[pattern][track][step] = values[track * 16 + step]
    }

    private fun showStepParameterLockEditor(step: Int) {
        if (step !in 0..15 || !patternSteps[currentPattern][selectedPad][step]) {
            Toast.makeText(this, "Enable this step first", Toast.LENGTH_SHORT).show()
            return
        }
        val lock = stepParameterLocks[currentPattern][selectedPad][step]
        val modeName: String
        val labels: Array<String>
        val bits: IntArray
        when {
            filterMode -> { modeName = "FILTER"; labels = arrayOf("CUTOFF", "RESONANCE"); bits = intArrayOf(4, 8) }
            trimMode -> { modeName = "TRIM"; labels = arrayOf("START", "LENGTH"); bits = intArrayOf(16, 32) }
            else -> { modeName = "TONE"; labels = arrayOf("PITCH", "VOLUME"); bits = intArrayOf(1, 2) }
        }
        val pairMask = bits[0] or bits[1]
        val hasPairLocks = (lock.mask and pairMask) != 0
        val checks = Array(2) { i -> CheckBox(this).apply {
            text = labels[i]
            isChecked = if (hasPairLocks) (lock.mask and bits[i]) != 0 else true
            textSize = 13f
        } }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(4))
            addView(TextView(this@MainActivity).apply {
                text = "Adjust the selected sound's $modeName controls first. Store captures the checked values for this step and preserves locks from the other modes."
                textSize = 12f
                setTextColor(Color.LTGRAY)
                setPadding(0, 0, 0, dp(8))
            })
            checks.forEach { addView(it) }
        }
        AlertDialog.Builder(this).setTitle("STEP ${step + 1} • $modeName LOCK")
            .setView(content)
            .setNeutralButton("CLEAR ALL LOCKS") { _, _ ->
                stepParameterLocks[currentPattern][selectedPad][step] = StepParameterLock()
                nativeSetStepParameterLock(currentPattern, selectedPad, step, 0, 0f, 1f, 20000f, 0.707f, 0f, 1f)
                sampleStatus.text = "PARAMETER LOCKS CLEARED • STEP ${step + 1}"
                refreshPadVisuals()
                scheduleProjectAutosave()
            }
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("STORE") { _, _ ->
                var mask = lock.mask and pairMask.inv()
                checks.forEachIndexed { i, check -> if (check.isChecked) mask = mask or bits[i] }
                val saved = lock.copy(mask = mask)
                if (filterMode) {
                    if (checks[0].isChecked) saved.cutoff = padFilterCutoff[selectedPad]
                    if (checks[1].isChecked) saved.resonance = padFilterResonance[selectedPad]
                } else if (trimMode) {
                    if (checks[0].isChecked) saved.trimStart = padTrimStart[selectedPad]
                    if (checks[1].isChecked) saved.trimLength = padTrimLength[selectedPad]
                } else {
                    if (checks[0].isChecked) saved.pitch = padPitchSemitones[selectedPad]
                    if (checks[1].isChecked) saved.volume = padVolume[selectedPad] / 100f
                }
                stepParameterLocks[currentPattern][selectedPad][step] = saved
                nativeSetStepParameterLock(currentPattern, selectedPad, step, saved.mask, saved.pitch, saved.volume,
                    saved.cutoff, saved.resonance, saved.trimStart, saved.trimLength)
                sampleStatus.text = if (saved.mask == 0) "NO PARAMETERS LOCKED • STEP ${step + 1}" else "$modeName LOCK STORED • STEP ${step + 1}"
                refreshPadVisuals()
                scheduleProjectAutosave()
            }.show()
    }

    private fun showSequencerSetup() {
        AlertDialog.Builder(this).setTitle("SEQUENCER SETUP")
            .setItems(arrayOf("PATTERN CHAIN…", "RECORD QUANTISE…", "SWING…")) { _, choice ->
                when (choice) { 0 -> editPatternChain(); 1 -> chooseRecordQuantise(); 2 -> chooseSwing() }
            }.setNegativeButton("CLOSE", null).show()
    }

    private fun editPatternChain() {
        val field = EditText(this).apply {
            hint = "Example: 1, 2, 3, 2"
            setText(patternChain.joinToString(", ") { (it + 1).toString() })
            inputType = InputType.TYPE_CLASS_TEXT
        }
        AlertDialog.Builder(this).setTitle("PATTERN CHAIN")
            .setMessage("Enter patterns in playback order (1–16), separated by commas. Leave empty to disable chaining. The chain repeats until STOP.")
            .setView(field).setNegativeButton("CANCEL", null)
            .setPositiveButton("APPLY") { _, _ ->
                val raw = field.text.toString().trim()
                val tokens = if (raw.isBlank()) emptyList() else raw.split(Regex("[,\\s]+"))
                val values = tokens.mapNotNull { it.toIntOrNull() }
                if (raw.isNotBlank() && (values.isEmpty() || values.size > 128 || values.size != tokens.size || values.any { it !in 1..16 })) {
                    Toast.makeText(this, "Use 1–16 pattern numbers, up to 128 entries", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                patternChain = values.map { it - 1 }.toIntArray()
                nativeSetPatternChain(patternChain)
                sampleStatus.text = if (patternChain.isEmpty()) "PATTERN CHAIN DISABLED" else "CHAIN: ${values.joinToString(" → ")}"
                scheduleProjectAutosave()
            }.show()
    }

    private fun chooseRecordQuantise() {
        val options = arrayOf("1/16 NOTE  •  Every step", "1/8 NOTE  •  Every 2 steps", "1/4 NOTE  •  Every 4 steps")
        val selected = when (quantizeSteps) { 2 -> 1; 4 -> 2; else -> 0 }
        AlertDialog.Builder(this).setTitle("RECORD QUANTISE")
            .setSingleChoiceItems(options, selected) { dialog, which ->
                quantizeSteps = intArrayOf(1, 2, 4)[which]
                nativeSetLiveRecording(sequencerEditMode && sequencerPlaying, quantizeSteps)
                sampleStatus.text = "RECORD QUANTISE • ${options[which].substringBefore("  •")}"
                scheduleProjectAutosave()
                dialog.dismiss()
            }.setNegativeButton("CLOSE", null).show()
    }

    private fun chooseSwing() {
        val valueLabel = TextView(this).apply {
            text = "SWING • ${swingPercent}%"
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(4))
        }
        val slider = SeekBar(this).apply { max = 450; progress = swingPercent * 10 }
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val p = softSnapProgress(progress, IntArray(10) { it * 50 }, 12)
                    if (seekBar?.progress != p) seekBar?.progress = p
                    valueLabel.text = "SWING • ${String.format(Locale.US, "%.1f", p / 10f)}%"
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(4))
            addView(valueLabel)
            addView(slider)
        }
        AlertDialog.Builder(this).setTitle("SWING")
            .setMessage("Adjust the timing offset between alternating steps. 0% is straight; maximum is 45%.")
            .setView(content)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("APPLY") { _, _ ->
                swingPercent = Math.round(slider.progress / 10f).coerceIn(0, 45)
                nativeSetSwing(swingPercent)
                sampleStatus.text = "SWING • ${swingPercent}%"
                scheduleProjectAutosave()
            }.show()
    }

    private fun showTempoEntry() {
        val field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(tempoBpm.toString())
            selectAll()
            hint = "40–240"
        }
        AlertDialog.Builder(this)
            .setTitle("TEMPO • BPM")
            .setMessage("Enter a tempo from 40 to 240 BPM.")
            .setView(field)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SET") { _, _ ->
                val entered = field.text.toString().toIntOrNull()
                if (entered == null || entered !in 40..240) {
                    Toast.makeText(this, "Enter a value from 40 to 240 BPM", Toast.LENGTH_SHORT).show()
                } else {
                    tempoBpm = entered
                    updateTempoDisplay()
                }
            }.show()
    }

    private fun registerTempoTap() {
        val now = SystemClock.elapsedRealtime()
        if (tapTimes.isNotEmpty() && now - tapTimes.last() > 2000L) tapTimes.clear()
        tapTimes.add(now)
        while (tapTimes.size > 5) tapTimes.removeAt(0)
        if (tapTimes.size >= 2) {
            val intervals = tapTimes.zipWithNext { a, b -> b - a }.filter { it in 250L..1500L }
            if (intervals.isNotEmpty()) {
                tempoBpm = (60000.0 / intervals.average()).toInt().coerceIn(40, 240)
                updateTempoDisplay()
            }
        }
        tapTempoButton.text = if (tapTimes.size == 1) "TAP…" else "TAP"
    }

    private fun updateTempoDisplay() {
        tempoReadout.text = "$tempoBpm BPM"
        nativeSetTempo(tempoBpm)
        if (sequencerPlaying) sampleStatus.text = "PATTERN ${currentPattern + 1} PLAYING • ${tempoBpm} BPM"
        scheduleProjectAutosave()
    }

    private fun copyPatternTo(destination: Int) {
        syncPatternStepsFromNative(currentPattern)
        syncPatternStepsFromNative(destination)
        if (destination == currentPattern) {
            sampleStatus.text = "ALREADY ON PATTERN ${destination + 1}"
            return
        }
        val hasContent = patternSteps[destination].any { track -> track.any { it } } ||
                nativePatternHasEffectEvents(destination) || nativePatternHasParameterLocks(destination)
        val performCopy = {
            for (track in 0 until 16) {
                for (step in 0 until 16) {
                    val enabled = patternSteps[currentPattern][track][step]
                    patternSteps[destination][track][step] = enabled
                    nativeSetStep(destination, track, step, enabled)
                }
            }
            nativeCopyEffectEvents(currentPattern, destination)
            nativeCopyParameterLocks(currentPattern, destination)
            for (track in 0 until 16) for (step in 0 until 16)
                stepParameterLocks[destination][track][step] = stepParameterLocks[currentPattern][track][step].copy()
            scheduleProjectAutosave()
            sampleStatus.text = "PATTERN ${currentPattern + 1} COPIED TO ${destination + 1}"
            refreshPadVisuals()
        }
        if (hasContent) {
            AlertDialog.Builder(this)
                .setTitle("Overwrite pattern ${destination + 1}?")
                .setMessage("This replaces all note steps, stored effects, and parameter locks in pattern ${destination + 1} with a copy of pattern ${currentPattern + 1}.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("COPY") { _, _ -> performCopy() }
                .show()
        } else performCopy()
    }

    private fun chooseAudioFile() {
        if (recordingActive || recordingPreparing) {
            Toast.makeText(this, "Stop performance recording first", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
        }
        startActivityForResult(intent, REQUEST_AUDIO_FILE)
    }

    @Deprecated("Use Activity Result APIs in a later UI cleanup")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) {
            if (requestCode == REQUEST_EXPORT_PROJECT) pendingExportSnapshot = null
            if (requestCode == REQUEST_EXPORT_PERFORMANCE) {
                performanceTempFile?.delete()
                performanceTempFile = null
                performanceRecordButton.text = "PERF REC"
                sampleStatus.text = "PERFORMANCE EXPORT CANCELLED"
            }
            return
        }
        val uri = data?.data ?: return
        if (requestCode == REQUEST_EXPORT_PERFORMANCE) {
            val source = performanceTempFile ?: return
            performanceRecordButton.isEnabled = false
            recordingExecutor.execute {
                try {
                    val destination = contentResolver.openOutputStream(uri) ?: throw IllegalStateException("Could not open destination")
                    destination.use { output -> FileInputStream(source).use { input -> input.copyTo(output) } }
                    source.delete()
                    performanceTempFile = null
                    runOnUiThread {
                        performanceRecordButton.text = "PERF REC"
                        performanceRecordButton.isEnabled = true
                        sampleStatus.text = "MP3 EXPORTED • 192 KBPS STEREO"
                    }
                } catch (error: Exception) {
                    runOnUiThread {
                        performanceRecordButton.isEnabled = true
                        sampleStatus.text = "MP3 EXPORT FAILED • " + (error.message ?: "STORAGE ERROR")
                    }
                }
            }
            return
        }
        if (requestCode == REQUEST_EXPORT_PROJECT) {
            val snapshot = pendingExportSnapshot
            pendingExportSnapshot = null
            if (snapshot == null) return
            Toast.makeText(this, "Exporting project…", Toast.LENGTH_SHORT).show()
            projectExecutor.execute {
                try {
                    exportProjectUri(uri, snapshot)
                    runOnUiThread { Toast.makeText(this, "Project exported: ${snapshot.name}", Toast.LENGTH_LONG).show() }
                } catch (error: Exception) {
                    runOnUiThread { Toast.makeText(this, "Export failed: ${error.message ?: "Storage error"}", Toast.LENGTH_LONG).show() }
                }
            }
            return
        }
        if (requestCode == REQUEST_IMPORT_PROJECT) {
            importProjectFromUri(uri)
            return
        }
        if (requestCode != REQUEST_AUDIO_FILE) return
        importButton.isEnabled = false
        sampleStatus.text = "DECODING AUDIO…"
        decoderExecutor.execute {
            try {
                val decoded = decodeAudio(uri)
                runOnUiThread {
                    try {
                        val capacityError = sampleCapacityError(selectedPad, decoded.samples.size, decoded.sampleRate)
                        if (capacityError != null) {
                            sampleStatus.text = capacityError
                            Toast.makeText(this, capacityError, Toast.LENGTH_LONG).show()
                            importButton.isEnabled = true
                            return@runOnUiThread
                        }
                        nativeStop()
                        val loaded = nativeLoadSample(selectedPad, decoded.samples, decoded.sampleRate)
                        val restarted = nativeStart()
                        if (loaded && restarted) {
                            loadedPads[selectedPad] = true
                            sampleStatus.text = "LOADED: ${decoded.samples.size} FRAMES  •  ${decoded.sampleRate} HZ"
                            padStatus.text = "SAMPLE ASSIGNED TO PAD ${selectedPad + 1}"
                            scheduleProjectAutosave()
                        } else {
                            sampleStatus.text = "SAMPLE LOAD FAILED"
                            Toast.makeText(this, "Could not load sample", Toast.LENGTH_LONG).show()
                        }
                        refreshAudioStatus(!restarted)
                        updateSampleCount()
                    } finally {
                        importButton.isEnabled = true
                    }
                }
            } catch (error: Exception) {
                runOnUiThread {
                    importButton.isEnabled = true
                    sampleStatus.text = "IMPORT FAILED"
                    Toast.makeText(this, error.message ?: "Unsupported audio file", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private data class DecodedAudio(val samples: FloatArray, val sampleRate: Int)

    private fun decodeAudio(uri: Uri): DecodedAudio {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(this, uri, null)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(i)
                val mime = candidate.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) { track = i; format = candidate; break }
            }
            require(track >= 0 && format != null) { "No supported audio track found" }
            extractor.selectTrack(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            val chunks = ArrayList<FloatArray>()
            var totalFrames = 0
            var inputDone = false
            var outputDone = false
            var outputRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var outputChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var outputEncoding = AudioFormat.ENCODING_PCM_16BIT
            val info = MediaCodec.BufferInfo()

            while (!outputDone) {
                if (!inputDone) {
                    val inputIndex = decoder.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val input = decoder.getInputBuffer(inputIndex)!!
                        input.clear()
                        val size = extractor.readSampleData(input, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outputIndex = decoder.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = decoder.outputFormat
                        outputRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        outputChannels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            outputEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outputIndex >= 0) {
                        val output = decoder.getOutputBuffer(outputIndex)
                        if (output != null && info.size > 0) {
                            output.position(info.offset)
                            output.limit(info.offset + info.size)
                            val pcm = output.slice().order(ByteOrder.LITTLE_ENDIAN)
                            val bytesPerSample = when (outputEncoding) {
                                AudioFormat.ENCODING_PCM_8BIT -> 1
                                AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
                                AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                                else -> 2
                            }
                            val sampleCount = pcm.remaining() / bytesPerSample
                            val frameCount = sampleCount / outputChannels
                            val mono = FloatArray(frameCount)
                            for (frame in 0 until frameCount) {
                                var sum = 0f
                                for (channel in 0 until outputChannels) {
                                    val value = when (outputEncoding) {
                                        AudioFormat.ENCODING_PCM_8BIT -> ((pcm.get().toInt() and 0xff) - 128) / 128f
                                        AudioFormat.ENCODING_PCM_FLOAT -> pcm.float
                                        AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                                            val b0 = pcm.get().toInt() and 0xff
                                            val b1 = pcm.get().toInt() and 0xff
                                            val b2 = pcm.get().toInt()
                                            ((b0 or (b1 shl 8) or (b2 shl 16)) shl 8).toFloat() / 2147483648f
                                        }
                                        AudioFormat.ENCODING_PCM_32BIT -> pcm.int.toFloat() / 2147483648f
                                        else -> pcm.short.toFloat() / 32768f
                                    }
                                    sum += value
                                }
                                mono[frame] = (sum / outputChannels).coerceIn(-1f, 1f)
                            }
                            chunks.add(mono)
                            totalFrames += mono.size
                        }
                        outputDone = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        decoder.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
            require(totalFrames > 0) { "The selected file contains no decodable audio" }
            val result = FloatArray(totalFrames)
            var offset = 0
            for (chunk in chunks) { chunk.copyInto(result, offset); offset += chunk.size }
            return DecodedAudio(result, outputRate)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            codec?.release()
            extractor.release()
        }
    }

    private val noteNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    private val scaleNames = arrayOf("MAJOR", "NAT MIN", "HARM MIN", "MAJ PENT", "MIN PENT", "BLUES")
    private val scaleIntervals = arrayOf(
        intArrayOf(0, 2, 4, 5, 7, 9, 11), intArrayOf(0, 2, 3, 5, 7, 8, 10),
        intArrayOf(0, 2, 3, 5, 7, 8, 11), intArrayOf(0, 2, 4, 7, 9),
        intArrayOf(0, 3, 5, 7, 10), intArrayOf(0, 3, 5, 6, 7, 10),
        intArrayOf(0, 2, 3, 5, 7, 9, 10)
    )
    private fun scaledPitchForNote(pad: Int, noteIndex: Int): Float {
        val scale = scaleIntervals[melodicScale[pad].coerceIn(0, scaleIntervals.lastIndex)]
        return (melodicRoot[pad] + (melodicOctave[pad] - 4) * 12 + scale[noteIndex % scale.size] + (noteIndex / scale.size) * 12 + padPitchSemitones[pad]).coerceIn(-72f, 72f)
    }
    private fun noteLabel(pad: Int, noteIndex: Int): String {
        val scale = scaleIntervals[melodicScale[pad].coerceIn(0, scaleIntervals.lastIndex)]
        val semitones = melodicRoot[pad] + (melodicOctave[pad] - 4) * 12 + scale[noteIndex % scale.size] + (noteIndex / scale.size) * 12
        val midi = 60 + semitones
        return noteNames[((midi % 12) + 12) % 12] + (midi / 12 - 1).toString()
    }
    private fun assignedMelodicPitch(pad: Int): Float = if (melodicScaledMode[pad]) {
        scaledPitchForNote(pad, melodicPadNoteIndex[pad].coerceIn(0, 15))
    } else (melodicPadNoteIndex[pad].coerceIn(0, 48) - 24).toFloat() + padPitchSemitones[pad]

    private fun assignedMelodicLabel(pad: Int): String = if (melodicScaledMode[pad]) {
        noteLabel(pad, melodicPadNoteIndex[pad].coerceIn(0, 15))
    } else {
        val midi = 60 + melodicPadNoteIndex[pad].coerceIn(0, 48) - 24
        noteNames[((midi % 12) + 12) % 12] + (midi / 12 - 1).toString()
    }

    private fun showMelodicPadNotePicker(pad: Int) {
        if (pad !in 0..7) return
        selectedPad = pad
        val scaled = melodicScaledMode[pad]
        val labels = if (scaled) Array(16) { noteLabel(pad, it) } else Array(49) { offset ->
            val midi = 60 + offset - 24
            noteNames[((midi % 12) + 12) % 12] + (midi / 12 - 1).toString()
        }
        val picker = android.widget.NumberPicker(this).apply {
            minValue = 0; maxValue = labels.lastIndex; displayedValues = labels
            value = melodicPadNoteIndex[pad].coerceIn(0, labels.lastIndex)
            wrapSelectorWheel = false
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(4)) }
        content.addView(TextView(this).apply {
            text = if (scaled) "NOTE IN SCALE" else "CHROMATIC NOTE"
            setTextColor(Color.LTGRAY); textSize = 11f
        })
        content.addView(picker)
        AlertDialog.Builder(this).setTitle("PAD " + (pad + 1) + " • ASSIGN NOTE").setView(content)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SET NOTE") { _, _ ->
                melodicPadNoteIndex[pad] = picker.value
                selectedPad = pad
                refreshPadVisuals(); refreshToneControls(); scheduleProjectAutosave()
                sampleStatus.text = "PAD " + (pad + 1) + " ASSIGNED • " + assignedMelodicLabel(pad)
            }.show()
    }

    private fun showMelodicSetupDialog() {
        val pad = selectedPad.coerceIn(0, 7)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(6), dp(18), dp(4)) }
        val enabled = CheckBox(this).apply { text = "SCALED NOTE MODE"; isChecked = melodicScaledMode[pad] }
        fun picker(maximum: Int, current: Int, labels: Array<String>) = android.widget.NumberPicker(this).apply { minValue = 0; maxValue = maximum; displayedValues = labels; value = current; wrapSelectorWheel = false }
        val rootPicker = picker(11, melodicRoot[pad], noteNames)
        val scalePicker = picker(5, melodicScale[pad].coerceIn(0, 5), scaleNames)
        val octavePicker = picker(4, melodicOctave[pad] - 2, arrayOf("2", "3", "4", "5", "6"))
        content.addView(enabled)
        content.addView(TextView(this).apply { text = "ROOT NOTE"; setTextColor(Color.LTGRAY) }); content.addView(rootPicker)
        content.addView(TextView(this).apply { text = "SCALE"; setTextColor(Color.LTGRAY) }); content.addView(scalePicker)
        content.addView(TextView(this).apply { text = "OCTAVE"; setTextColor(Color.LTGRAY) }); content.addView(octavePicker)
        AlertDialog.Builder(this).setTitle("MELODIC NOTE SETUP").setView(content).setNegativeButton("CANCEL", null)
            .setPositiveButton("APPLY") { _, _ ->
                val previousNotes = if (melodicScaledMode[pad] && enabled.isChecked) FloatArray(16) { scaledPitchForNote(pad, it) } else null
                val modeChanged = melodicScaledMode[pad] != enabled.isChecked
                melodicScaledMode[pad] = enabled.isChecked; melodicRoot[pad] = rootPicker.value
                melodicScale[pad] = scalePicker.value; melodicOctave[pad] = octavePicker.value + 2
                if (modeChanged) melodicPadNoteIndex[pad] = if (enabled.isChecked) 0 else 24
                if (previousNotes != null) for (pattern in 0 until 16) for (step in 0 until 16) {
                    val lock = stepParameterLocks[pattern][pad][step]
                    if ((lock.mask and 1) != 0) {
                        val noteIndex = previousNotes.indices.minByOrNull { kotlin.math.abs(previousNotes[it] - lock.pitch) } ?: 0
                        val updated = lock.copy(pitch = scaledPitchForNote(pad, noteIndex))
                        stepParameterLocks[pattern][pad][step] = updated
                        nativeSetStepParameterLock(pattern, pad, step, updated.mask, updated.pitch, updated.volume, updated.cutoff, updated.resonance, updated.trimStart, updated.trimLength)
                    }
                }
                selectedNoteIndex = 0; refreshToneControls(); refreshPadVisuals(); scheduleProjectAutosave()
            }.show()
    }
    private fun showMelodicStepPicker() {
        val choices = Array(16) { "STEP " + (it + 1) }
        AlertDialog.Builder(this).setTitle("CHOOSE STEP").setSingleChoiceItems(choices, selectedEditStep) { dialog, which ->
            selectedEditStep = which; stepReadout.text = "EDIT " + String.format(Locale.US, "%02d", which + 1) + " / 16"
            refreshPadVisuals(); dialog.dismiss()
        }.setNegativeButton("CANCEL", null).show()
    }

    private fun refreshPadVisuals() {
        for (index in 0 until 16) {
            padButtons[index]?.apply {
                if (sliceMode) {
                    text = "SL " + (index + 1).toString().padStart(2, '0')
                    background = instrumentSurface(if (index == lastTriggeredSlice) instrumentAmber else buttonBackground)
                } else if (selectedPad < 8 && melodicScaledMode[selectedPad] && melodicKeyboardMode && armedControl == null) {
                    text = noteLabel(selectedPad, index)
                    val lock = stepParameterLocks[currentPattern][selectedPad][selectedEditStep]
                    val isSelectedNote = (lock.mask and 1) != 0 && kotlin.math.abs(lock.pitch - scaledPitchForNote(selectedPad, index)) < 0.01f
                    background = instrumentSurface(when {
                        sequencerEditMode && isSelectedNote -> instrumentAmber
                        selectedNoteIndex == index -> instrumentTeal
                        else -> buttonBackground
                    })
                } else if (sequencerEditMode && !sequencerPlaying) {
                    val hasLock = stepParameterLocks[currentPattern][selectedPad][index].mask != 0
                    text = (index + 1).toString().padStart(2, '0') + if (hasLock) "  *" else ""
                    val isActiveStep = patternSteps[currentPattern][selectedPad][index]
                    val isPlayhead = sequencerPlaying && nativeGetCurrentStep() == index
                    val stepColor = when {
                        isPlayhead && isActiveStep -> instrumentAmber
                        isPlayhead -> instrumentTeal
                        isActiveStep -> Color.rgb(91, 105, 91)
                        else -> buttonBackground
                    }
                    background = instrumentSurface(stepColor)
                } else {
                    text = (index + 1).toString().padStart(2, '0') + "\n" + if (index < 8) "MEL" else "DRM"
                    val padColor = when {
                        index == selectedPad -> instrumentAmber
                        index < 8 -> Color.rgb(30, 48, 49)
                        else -> Color.rgb(35, 43, 49)
                    }
                    background = instrumentSurface(padColor)
                }
            }
        }
    }

    private fun refreshToneControls() {
        val modeName = when { filterMode -> "FILTER"; trimMode -> "TRIM"; else -> "TONE" }
        toneTitle.text = "$modeName  /  SOUND ${String.format(Locale.US, "%02d", selectedPad + 1)}"
        if (::melodicSetupButton.isInitialized) {
            melodicSetupButton.isEnabled = selectedPad < 8
            melodicSetupButton.alpha = if (selectedPad < 8) 1f else 0.35f
            melodicSetupButton.text = if (selectedPad < 8 && melodicScaledMode[selectedPad])
                "SCALED / " + (if (melodicKeyboardMode) "16-KEY" else "PAD NOTES") + " • " + noteNames[melodicRoot[selectedPad]] + " " + scaleNames[melodicScale[selectedPad]]
            else "CHROMATIC / NOTE SETUP"
        }
        setInstrumentButton(toneModeButton, !filterMode && !trimMode)
        setInstrumentButton(filterModeButton, filterMode, instrumentTeal)
        setInstrumentButton(trimModeButton, trimMode, instrumentAmber)
        if (filterMode) {
            pitchSlider.max = 1000
            volumeSlider.max = 950
            pitchSlider.progress = Math.round(Math.log(padFilterCutoff[selectedPad].coerceIn(20f, 20000f) / 20.0) / Math.log(1000.0) * 1000.0).toInt().coerceIn(0, 1000)
            volumeSlider.progress = Math.round((padFilterResonance[selectedPad] - 0.5f) * 100f).toInt().coerceIn(0, 950)
            pitchValue.text = formatCutoff(padFilterCutoff[selectedPad])
            volumeValue.text = if (padFilterResonance[selectedPad] == 0.707f) "Q 0.707" else String.format(Locale.US, "Q %.2f", padFilterResonance[selectedPad])
            nativeSetPadFilter(selectedPad, padFilterCutoff[selectedPad], padFilterResonance[selectedPad])
            (pitchSlider.parent as LinearLayout).let { (it.getChildAt(0) as TextView).text = "A  CUTOFF" }
            (volumeSlider.parent as LinearLayout).let { (it.getChildAt(0) as TextView).text = "B  RESON." }
        } else if (trimMode) {
            pitchSlider.max = 990
            volumeSlider.max = 1000
            pitchSlider.progress = (padTrimStart[selectedPad] * 1000f).toInt().coerceIn(0, 990)
            volumeSlider.progress = (padTrimLength[selectedPad] * 1000f).toInt().coerceIn(10, 1000)
            pitchValue.text = String.format(Locale.US, "%.1f%%", padTrimStart[selectedPad] * 100f)
            volumeValue.text = String.format(Locale.US, "%.1f%%", padTrimLength[selectedPad] * 100f)
            nativeSetPadTrim(selectedPad, padTrimStart[selectedPad], padTrimLength[selectedPad])
            (pitchSlider.parent as LinearLayout).let { (it.getChildAt(0) as TextView).text = "A  START" }
            (volumeSlider.parent as LinearLayout).let { (it.getChildAt(0) as TextView).text = "B  LENGTH" }
        } else {
            pitchSlider.max = 2400
            volumeSlider.max = 1000
            pitchSlider.progress = Math.round((padPitchSemitones[selectedPad] + 12f) * 100f).toInt().coerceIn(0, 2400)
            volumeSlider.progress = Math.round(padVolume[selectedPad].coerceIn(0f, 100f) * 10f)
            pitchValue.text = String.format(Locale.US, "%+.1f st", padPitchSemitones[selectedPad])
            volumeValue.text = if (padVolume[selectedPad] % 1f == 0f) "${padVolume[selectedPad].toInt()}%" else String.format(Locale.US, "%.1f%%", padVolume[selectedPad])
            nativeSetPadTone(selectedPad, padPitchSemitones[selectedPad], padVolume[selectedPad] / 100f)
            (pitchSlider.parent as LinearLayout).let { (it.getChildAt(0) as TextView).text = "A  PITCH" }
            // Keep the Tone pitch slider at 0.01-semitone resolution across -12..+12.
            // The touch listener and soft-snap anchors use this 0..2400 scale.
            (volumeSlider.parent as LinearLayout).let { (it.getChildAt(0) as TextView).text = "B  VOLUME" }
        }
    }

    private fun formatCutoff(cutoff: Float): String = if (cutoff >= 1000f)
        String.format(Locale.US, "%.1f kHz", cutoff / 1000f)
    else String.format(Locale.US, "%.0f Hz", cutoff)

    private fun softSnapProgress(progress: Int, anchors: IntArray, radius: Int): Int {
        val nearest = anchors.minByOrNull { kotlin.math.abs(it - progress) } ?: return progress
        return if (kotlin.math.abs(nearest - progress) <= radius) nearest else progress
    }

    private fun refreshControlState() {
        setInstrumentButton(soundControlButton, armedControl == "SOUND", instrumentTeal)
        setInstrumentButton(recordControlButton, armedControl == "RECORD", instrumentAmber)
        setInstrumentButton(fxControlButton, armedControl == "FX", instrumentAmber)
        sliceControlButton.text = if (sliceMode) "EXIT SLICE" else "SLICE"
        setInstrumentButton(sliceControlButton, sliceMode, instrumentTeal)
        sliceControlButton.isEnabled = sliceMode || selectedPad >= 8
        sliceControlButton.alpha = if (sliceControlButton.isEnabled) 1f else 0.45f
        setInstrumentButton(patternControlButton, armedControl == "PATTERN", instrumentTeal)
        setInstrumentButton(copyControlButton, armedControl == "COPY_PATTERN", instrumentTeal)
        setInstrumentButton(writeControlButton, sequencerEditMode, instrumentAmber)
        playControlButton.text = if (sequencerPlaying) "STOP" else "PLAY"
        setInstrumentButton(playControlButton, sequencerPlaying, instrumentAmber)
        if (armedControl == "FX") sampleStatus.text = "FX SELECT: TAP A NUMBERED PAD"
        if (armedControl == "SOUND") sampleStatus.text = "SOUND SELECT: TAP A PAD"
        if (armedControl == "RECORD") sampleStatus.text = "RECORD: TAP A PAD TO SAMPLE"
        if (armedControl == "PATTERN") sampleStatus.text = "PATTERN SELECT: TAP A PAD (01–16)"
        if (armedControl == "COPY_PATTERN") sampleStatus.text = "COPY PATTERN ${currentPattern + 1}: TAP DESTINATION PAD"
        if (sequencerEditMode && sequencerPlaying) sampleStatus.text = "LIVE RECORD ARMED • OVERDUB • ${if (quantizeSteps == 1) "1/16" else if (quantizeSteps == 2) "1/8" else "1/4"}"
        if (sliceMode) sampleStatus.text = "SLICE MODE • SOUND ${selectedPad + 1} • 16 SLICES"
    }

    private fun sampleMemoryFrames(excludingPad: Int = -1): Long {
        var total = 0L
        for (pad in 0 until 16) {
            if (pad == excludingPad) continue
            val samples = nativeGetSample(pad)
            if (samples.isNotEmpty()) {
                val rate = nativeGetSampleRateForPad(pad).coerceAtLeast(8000)
                total += samples.size.toLong() * SAMPLE_RATE / rate
            }
        }
        return total
    }

    private fun sampleCapacityError(pad: Int, incomingFrames: Int, incomingRate: Int): String? {
        val used = sampleMemoryFrames(excludingPad = pad)
        val incomingEquivalent = incomingFrames.toLong() * SAMPLE_RATE / incomingRate.coerceAtLeast(8000)
        val total = used + incomingEquivalent
        return if (total > MAX_PROJECT_SAMPLE_FRAMES) {
            val remaining = (MAX_PROJECT_SAMPLE_FRAMES - used).coerceAtLeast(0).toDouble() / SAMPLE_RATE
            "40-SECOND LIMIT • ${String.format(Locale.US, "%.1f", remaining)}s REMAINING"
        } else null
    }

    private fun formatSampleDuration(frames: Int, rate: Int): String {
        if (frames <= 0) return "EMPTY"
        return String.format(Locale.US, "%.2f s", frames.toDouble() / rate.coerceAtLeast(1))
    }

    private fun showSampleManager() {
        if (recordingActive || recordingPreparing) {
            Toast.makeText(this, "Stop performance recording first", Toast.LENGTH_SHORT).show()
            return
        }

        // Fixed 4x4 grid: all pads are visible at once. Clear/replace/record
        // remain explicit buttons, not actions hidden behind another menu.
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(4))
        }
        val memoryLabel = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.WHITE)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        content.addView(memoryLabel, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(26)
        ))
        fun refreshMemoryLabel() {
            val seconds = sampleMemoryFrames().toDouble() / SAMPLE_RATE
            memoryLabel.text = String.format(Locale.US, "MEMORY  %.2f / 40.00 SECONDS", seconds)
        }
        refreshMemoryLabel()

        val selectedLabel = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
        }
        content.addView(selectedLabel, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(28)
        ))

        val grid = GridLayout(this).apply {
            columnCount = 4
            rowCount = 4
            useDefaultMargins = false
        }
        val padRows = arrayOfNulls<Button>(16)
        fun refreshRows() {
            for (pad in 0 until 16) {
                val data = nativeGetSample(pad)
                val duration = if (data.isEmpty()) "EMPTY"
                    else formatSampleDuration(data.size, nativeGetSampleRateForPad(pad))
                padRows[pad]?.apply {
                    text = String.format(Locale.US, "%02d %s\\n%s",
                        pad + 1, if (pad < 8) "M" else "D", duration)
                    setBackgroundColor(if (pad == selectedPad) Color.rgb(75, 105, 85) else Color.rgb(48, 48, 48))
                }
            }
            val data = nativeGetSample(selectedPad)
            val kind = if (selectedPad < 8) "MELODIC" else "DRUM"
            val duration = if (data.isEmpty()) "EMPTY"
                else formatSampleDuration(data.size, nativeGetSampleRateForPad(selectedPad))
            selectedLabel.text = "SELECTED PAD ${selectedPad + 1} • $kind • $duration"
        }
        for (pad in 0 until 16) {
            val row = Button(this).apply {
                isAllCaps = false
                textSize = 10f
                minHeight = 0
                minimumHeight = 0
                setPadding(dp(1), dp(1), dp(1), dp(1))
                setOnClickListener {
                    selectedPad = pad
                    refreshRows()
                    refreshToneControls()
                    refreshPadVisuals()
                }
            }
            padRows[pad] = row
            grid.addView(row, GridLayout.LayoutParams().apply {
                width = 0
                height = dp(54)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                rowSpec = GridLayout.spec(GridLayout.UNDEFINED)
                setMargins(dp(2), dp(2), dp(2), dp(2))
            })
        }
        content.addView(grid, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(232)
        ))

        lateinit var dialog: AlertDialog
        val clearButton = Button(this).apply {
            text = "CLEAR SAMPLE"
            isAllCaps = false
            textSize = 12f
            setOnClickListener {
                if (!loadedPads[selectedPad]) {
                    Toast.makeText(this@MainActivity, "Selected pad is already empty", Toast.LENGTH_SHORT).show()
                } else {
                    dialog.dismiss()
                    confirmClearSelectedPad()
                }
            }
        }
        content.addView(clearButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(42)
        ))
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val replaceButton = Button(this).apply {
            text = "REPLACE AUDIO"
            isAllCaps = false
            textSize = 10f
            setOnClickListener { dialog.dismiss(); chooseAudioFile() }
        }
        val micSampleButton = Button(this).apply {
            text = "RECORD MIC"
            isAllCaps = false
            textSize = 10f
            setOnClickListener { dialog.dismiss(); beginMicrophoneSampling() }
        }
        actionRow.addView(replaceButton, LinearLayout.LayoutParams(0, dp(42), 1f))
        actionRow.addView(micSampleButton, LinearLayout.LayoutParams(0, dp(42), 1f))
        content.addView(actionRow)
        refreshRows()

        dialog = AlertDialog.Builder(this)
            .setTitle("SAMPLE MANAGER")
            .setView(content)
            .setNegativeButton("CLOSE", null)
            .create()
        dialog.show()
    }

    private fun updateSampleCount() {
        val count = loadedPads.count { it }
        val usedSeconds = sampleMemoryFrames().toDouble() / SAMPLE_RATE
        sampleStatus.text = String.format(Locale.US, "%d / 16 PADS  •  %.1f / 40s MEMORY", count, usedSeconds)
        refreshPadVisuals()
    }

    // Original offline PCM buffers form the starter sample bank.
    private fun loadStarterBank() {
        nativeStop()

        // Original, deterministic synthesized instrument bank. Eight melodic
        // one-shots and eight distinct drum/percussion sounds; no external
        // samples, network access, or random variation between resets.
        val melodicHz = doubleArrayOf(55.0, 82.41, 110.0, 164.81, 220.0, 293.66, 440.0, 587.33)
        for (pad in 0 until 8) {
            val duration = if (pad == 4 || pad == 7) 1.25 else 0.95
            val data = FloatArray((SAMPLE_RATE * duration).toInt())
            val frequency = melodicHz[pad]
            for (i in data.indices) {
                val t = i.toDouble() / SAMPLE_RATE
                val phase = 2.0 * PI * frequency * t
                val envelope = when (pad) {
                    0 -> exp(-t * 3.8)
                    1 -> exp(-t * 2.4)
                    2 -> exp(-t * 4.8)
                    3 -> exp(-t * 3.2)
                    4 -> if (t < 0.08) (t / 0.08) else exp(-(t - 0.08) * 1.8)
                    5 -> exp(-t * 3.0)
                    6 -> exp(-t * 5.5)
                    else -> exp(-t * 2.0)
                }
                val wave = when (pad) {
                    0 -> sin(phase) * 0.78 + sin(phase * 0.5) * 0.22
                    1 -> sin(phase) * 0.72 + sin(phase * 2.0) * 0.20 + sin(phase * 3.0) * 0.08
                    2 -> sin(phase + sin(phase * 2.71) * 2.2) * 0.82
                    3 -> sin(phase) * 0.62 + sin(phase * 2.01) * 0.25 + sin(phase * 4.08) * 0.13
                    4 -> sin(phase) * 0.48 + sin(phase * 2.0) * 0.28 + sin(phase * 3.0) * 0.16 + sin(phase * 4.0) * 0.08
                    5 -> Math.tanh((sin(phase) + sin(phase * 2.0) * 0.45 + sin(phase * 3.0) * 0.22) * 1.4)
                    6 -> sin(phase) * 0.72 + sin(phase * 2.76) * 0.22 + sin(phase * 5.4) * 0.06
                    else -> sin(phase + sin(phase * 1.997) * 1.15) * 0.76 + sin(phase * 2.0) * 0.24
                }
                val attack = if (pad == 4) 1.0 else (t / 0.004).coerceIn(0.0, 1.0)
                val tail = if (t > duration - 0.035) {
                    val x = ((duration - t) / 0.035).coerceIn(0.0, 1.0)
                    x * x * (3.0 - 2.0 * x)
                } else 1.0
                data[i] = (wave * envelope * attack * tail * 0.72).coerceIn(-0.95, 0.95).toFloat()
            }
            loadedPads[pad] = nativeLoadSample(pad, data, SAMPLE_RATE)
        }

        for (pad in 8 until 16) {
            val drumIndex = pad - 8
            val duration = if (drumIndex == 4 || drumIndex == 7) 0.62 else 0.48
            val data = FloatArray((SAMPLE_RATE * duration).toInt())
            var noiseState = 0x13579BDF xor (pad * 0x10203)
            var previousNoise = 0.0
            fun nextNoise(): Double {
                noiseState = noiseState xor (noiseState shl 13)
                noiseState = noiseState xor (noiseState ushr 17)
                noiseState = noiseState xor (noiseState shl 5)
                return ((noiseState ushr 8).toDouble() / 16777215.0) * 2.0 - 1.0
            }
            for (i in data.indices) {
                val t = i.toDouble() / SAMPLE_RATE
                val n = nextNoise()
                val highNoise = n - previousNoise * 0.92
                previousNoise = n
                val value = when (drumIndex) {
                    0 -> {
                        val phase = 2.0 * PI * (42.0 * t + 5.0 * (1.0 - exp(-24.0 * t)))
                        sin(phase) * exp(-t * 7.5) + highNoise * exp(-t * 95.0) * 0.10
                    }
                    1 -> {
                        val body = sin(2.0 * PI * 185.0 * t) * exp(-t * 17.0)
                        body * 0.34 + highNoise * exp(-t * 13.0) * 0.72
                    }
                    2 -> {
                        val burst = exp(-t * 34.0) + exp(-Math.abs(t - 0.014) * 260.0) * 0.75 +
                                exp(-Math.abs(t - 0.029) * 300.0) * 0.52
                        highNoise * burst * 0.72
                    }
                    3 -> highNoise * exp(-t * 72.0) * 0.82
                    4 -> highNoise * exp(-t * 8.5) * 0.72
                    5 -> {
                        val phase = 2.0 * PI * (78.0 * t + 4.2 * (1.0 - exp(-18.0 * t)))
                        sin(phase) * exp(-t * 8.0) * 0.82
                    }
                    6 -> (sin(2.0 * PI * 920.0 * t) * exp(-t * 42.0) * 0.55 +
                            highNoise * exp(-t * 85.0) * 0.38)
                    else -> {
                        val pulse = 0.35 + 0.65 * (0.5 + 0.5 * sin(2.0 * PI * 13.0 * t))
                        highNoise * exp(-t * 5.5) * pulse * 0.78
                    }
                }
                val tail = if (t > duration - 0.025) {
                    val x = ((duration - t) / 0.025).coerceIn(0.0, 1.0)
                    x * x * (3.0 - 2.0 * x)
                } else 1.0
                data[i] = (value * tail * 0.78).coerceIn(-0.95, 0.95).toFloat()
            }
            loadedPads[pad] = nativeLoadSample(pad, data, SAMPLE_RATE)
        }
    }

    private fun beginMicrophoneSampling() {
        if (recordingActive || recordingPreparing) {
            Toast.makeText(this, "Stop performance recording first", Toast.LENGTH_SHORT).show()
            return
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            val preferences = getSharedPreferences("pd24_permissions", MODE_PRIVATE)
            val previouslyRequested = preferences.getBoolean("microphone_requested", false)
            if (shouldShowRequestPermissionRationale(android.Manifest.permission.RECORD_AUDIO)) {
                AlertDialog.Builder(this)
                    .setTitle("Microphone access")
                    .setMessage("PD-24 GP uses the microphone only when you choose to sample an external sound.")
                    .setNegativeButton("NOT NOW", null)
                    .setPositiveButton("CONTINUE") { _, _ ->
                        preferences.edit().putBoolean("microphone_requested", true).apply()
                        requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQUEST_MIC_PERMISSION)
                    }.show()
            } else if (previouslyRequested) {
                AlertDialog.Builder(this)
                    .setTitle("Enable microphone access")
                    .setMessage("Android is no longer showing the permission prompt. Enable Microphone access for PD-24 GP in App settings, then return here.")
                    .setNegativeButton("CANCEL", null)
                    .setPositiveButton("OPEN SETTINGS") { _, _ ->
                        val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + packageName))
                        startActivity(intent)
                    }.show()
            } else {
                preferences.edit().putBoolean("microphone_requested", true).apply()
                requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQUEST_MIC_PERMISSION)
            }
            return
        }
        micButton.isEnabled = false
        sampleStatus.text = "RECORDING ${MIC_CAPTURE_SECONDS}s FROM MICROPHONE…"
        decoderExecutor.execute {
            try {
                val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                require(minimum > 0) { "Microphone is unavailable" }
                val recorder = AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, SAMPLE_RATE * MIC_CAPTURE_SECONDS * 2))
                val pcm = ShortArray(SAMPLE_RATE * MIC_CAPTURE_SECONDS)
                try {
                    require(recorder.state == AudioRecord.STATE_INITIALIZED) { "Could not initialize microphone" }
                    recorder.startRecording()
                    var offset = 0
                    var consecutiveEmptyReads = 0
                    val captureDeadline = SystemClock.elapsedRealtime() + MIC_CAPTURE_SECONDS * 5000L
                    while (offset < pcm.size) {
                        if (activityDestroyed || Thread.currentThread().isInterrupted) {
                            throw InterruptedException("Microphone capture cancelled")
                        }
                        if (SystemClock.elapsedRealtime() > captureDeadline) {
                            throw IllegalStateException("Microphone capture timed out")
                        }
                        val count = recorder.read(pcm, offset, pcm.size - offset)
                        if (count < 0) throw IllegalStateException("Microphone recording failed: $count")
                        if (count == 0) {
                            consecutiveEmptyReads++
                            if (consecutiveEmptyReads > 100) throw IllegalStateException("Microphone input stalled")
                            Thread.sleep(5)
                            continue
                        }
                        consecutiveEmptyReads = 0
                        offset += count
                    }
                } finally {
                    try { recorder.stop() } catch (_: Exception) {}
                    recorder.release()
                }
                val samples = FloatArray(pcm.size) { pcm[it] / 32768f }
                runOnUiThread { if (!activityDestroyed) { micButton.isEnabled = true; showCapturedSample(samples) } }
            } catch (error: Exception) {
                runOnUiThread {
                    if (!activityDestroyed) {
                        micButton.isEnabled = true
                        sampleStatus.text = "MICROPHONE SAMPLE FAILED"
                        Toast.makeText(this, error.message ?: "Microphone capture failed", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun showCapturedSample(samples: FloatArray) {
        val dialog = AlertDialog.Builder(this)
            .setTitle("MIC SAMPLE • PAD ${selectedPad + 1}")
            .setMessage("A 2-second recording is ready. Preview, retry, or use it to replace the selected pad.")
            .setPositiveButton("USE SAMPLE", null)
            .setNegativeButton("RETRY") { _, _ -> beginMicrophoneSampling() }
            .setNeutralButton("PREVIEW", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val saveSample: () -> Unit = save@{
                    val capacityError = sampleCapacityError(selectedPad, samples.size, SAMPLE_RATE)
                    if (capacityError != null) {
                        sampleStatus.text = capacityError
                        Toast.makeText(this, capacityError, Toast.LENGTH_LONG).show()
                        return@save
                    }
                    nativeStop()
                    val loaded = nativeLoadSample(selectedPad, samples, SAMPLE_RATE)
                    val restarted = nativeStart()
                    loadedPads[selectedPad] = loaded
                    if (loaded) scheduleProjectAutosave()
                    sampleStatus.text = if (loaded) "MIC SAMPLE SAVED TO PAD ${selectedPad + 1}" else "SAMPLE LOAD FAILED"
                    refreshAudioStatus(!restarted)
                    updateSampleCount()
                }
                if (loadedPads[selectedPad]) {
                    AlertDialog.Builder(this).setMessage("Replace the existing sample on pad ${selectedPad + 1}?")
                        .setNegativeButton("CANCEL", null).setPositiveButton("REPLACE") { _, _ -> saveSample() }.show()
                } else saveSample()
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                sampleStatus.text = "PREVIEWING MIC SAMPLE…"
                decoderExecutor.execute {
                    var track: AudioTrack? = null
                    try {
                        val pcm = ShortArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
                        val minimum = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                        require(minimum > 0) { "Audio output is unavailable (buffer query failed: $minimum)" }
                        // Stream the preview in chunks. A large MODE_STATIC allocation can fail
                        // on some Android audio implementations even when normal output works.
                        track = AudioTrack.Builder()
                            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
                            .setAudioFormat(AudioFormat.Builder().setSampleRate(SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                            .setBufferSizeInBytes(maxOf(minimum, 8192))
                            .setTransferMode(AudioTrack.MODE_STREAM).build()
                        require(track.state == AudioTrack.STATE_INITIALIZED) {
                            "Could not initialize sample preview (AudioTrack state: ${track.state})"
                        }
                        track.play()
                        var offset = 0
                        var zeroWrites = 0
                        while (offset < pcm.size) {
                            val written = track.write(pcm, offset, pcm.size - offset, AudioTrack.WRITE_BLOCKING)
                            if (written < 0) throw IllegalStateException("Preview audio write failed: $written")
                            if (written == 0) {
                                zeroWrites++
                                if (zeroWrites > 50) throw IllegalStateException("Preview audio output stalled")
                                Thread.sleep(10)
                            } else {
                                offset += written
                                zeroWrites = 0
                            }
                        }
                        val deadline = System.currentTimeMillis() + 4000
                        while (track.playbackHeadPosition < pcm.size && System.currentTimeMillis() < deadline) {
                            Thread.sleep(20)
                        }
                        runOnUiThread { sampleStatus.text = "MIC SAMPLE PREVIEW COMPLETE" }
                    } catch (error: Exception) {
                        runOnUiThread {
                            sampleStatus.text = "SAMPLE PREVIEW FAILED"
                            Toast.makeText(this, error.message ?: "Could not preview sample", Toast.LENGTH_LONG).show()
                        }
                    } finally {
                        try { if (track?.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop() } catch (_: Exception) {}
                        track?.release()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun confirmClearSelectedPad() {
        if (!loadedPads[selectedPad]) {
            sampleStatus.text = "PAD " + (selectedPad + 1) + " IS ALREADY EMPTY"
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Clear pad " + (selectedPad + 1) + "?")
            .setMessage("This removes the sample assigned to this pad. It does not affect other pads.")
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("CLEAR") { _, _ ->
                nativeStop()
                val cleared = nativeClearSample(selectedPad)
                val restarted = nativeStart()
                if (cleared) {
                    loadedPads[selectedPad] = false
                    scheduleProjectAutosave()
                }
                sampleStatus.text = if (cleared) "PAD " + (selectedPad + 1) + " CLEARED" else "COULD NOT CLEAR PAD"
                refreshAudioStatus(!restarted)
                updateSampleCount()
            }.show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MIC_PERMISSION && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) beginMicrophoneSampling()
        else if (requestCode == REQUEST_MIC_PERMISSION) Toast.makeText(this, "Microphone permission is needed to sample audio", Toast.LENGTH_LONG).show()
    }

    private fun togglePerformanceRecording() {
        if (recordingActive) {
            recordingStopRequested = true
            nativeStopRecording()
            performanceRecordButton.isEnabled = false
            performanceRecordButton.text = "FINALIZING…"
            sampleStatus.text = "FINALIZING PERFORMANCE MP3…"
            return
        }
        if (recordingPreparing || recordingActive) return
        recordingPreparing = true
        performanceRecordButton.isEnabled = false
        performanceRecordButton.text = "PREPARING…"
        sampleStatus.text = "PREPARING 192 KBPS MP3…"
        val temp = File(cacheDir, "pd24-performance-" + System.currentTimeMillis() + ".mp3")
        performanceTempFile = temp
        recordingStopRequested = false
        recordingExecutor.execute {
            var lame: Lame? = null
            var output: BufferedOutputStream? = null
            var failure: String? = null
            try {
                val rate = nativeSampleRate().takeIf { it > 0 } ?: throw IllegalStateException("Audio stream is not running")
                val encoder = Lame().also { it.open(2, rate, 192, 4) }
                lame = encoder
                val stream = BufferedOutputStream(FileOutputStream(temp))
                output = stream
                if (!nativeBeginRecording()) throw IllegalStateException("Could not start internal audio capture")
                recordingPreparing = false
                recordingActive = true
                runOnUiThread {
                    if (!activityDestroyed) {
                        performanceRecordButton.isEnabled = true
                        performanceRecordButton.text = "STOP & SAVE"
                        sampleStatus.text = "RECORDING PERFORMANCE • 192 KBPS STEREO"
                    }
                }
                val floats = FloatArray(8192)
                val pcm = ShortArray(8192)
                while (true) {
                    val frames = nativeReadRecordedFrames(floats)
                    if (frames > 0) {
                        val count = frames * 2
                        for (i in 0 until count) pcm[i] = (floats[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                        val encoded = encoder.encode(pcm, 0, count)
                        if (encoded.isNotEmpty()) stream.write(encoded)
                    } else if (frames < 0) {
                        Thread.sleep(1)
                    } else if (recordingStopRequested || !nativeIsRunning()) {
                        break
                    } else {
                        if (nativeRecordingOverflow()) throw IllegalStateException("Recording buffer overflowed; try a shorter take")
                        Thread.sleep(8)
                    }
                }
                nativeStopRecording()
                while (true) {
                    val frames = nativeReadRecordedFrames(floats)
                    if (frames < 0) { Thread.sleep(1); continue }
                    if (frames == 0) break
                    val count = frames * 2
                    for (i in 0 until count) pcm[i] = (floats[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                    val encoded = encoder.encode(pcm, 0, count)
                    if (encoded.isNotEmpty()) stream.write(encoded)
                }
                val tail = encoder.close()
                lame = null
                if (tail.isNotEmpty()) stream.write(tail)
                stream.flush()
                if (temp.length() <= 0L) throw IllegalStateException("No audio was captured")
            } catch (error: Exception) {
                failure = error.message ?: "Recording failed"
                nativeStopRecording()
            } finally {
                try { lame?.close() } catch (_: Exception) {}
                try { output?.close() } catch (_: Exception) {}
                recordingActive = false
                recordingPreparing = false
            }
            runOnUiThread {
                if (!activityDestroyed) {
                    performanceRecordButton.isEnabled = true
                    if (failure == null && temp.exists() && temp.length() > 0L) {
                        performanceRecordButton.text = "CHOOSE MP3 LOCATION"
                        sampleStatus.text = "RECORDING READY • " + (temp.length() / 1024) + " KB"
                        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "audio/mpeg"
                            putExtra(Intent.EXTRA_TITLE, "PD-24_GP_Performance.mp3")
                        }
                        startActivityForResult(intent, REQUEST_EXPORT_PERFORMANCE)
                    } else {
                        temp.delete()
                        performanceTempFile = null
                        performanceRecordButton.text = "PERF REC"
                        sampleStatus.text = "RECORDING FAILED • " + (failure ?: "NO AUDIO")
                    }
                } else {
                    temp.delete()
                }
            }
        }
    }
        private fun refreshAudioStatus(startFailed: Boolean = false) {
        val running = nativeIsRunning()
        audioStatus.text = when {
            running -> "AUDIO: RUNNING  •  ${nativeSampleRate()} HZ  •  BURST ${nativeFramesPerBurst()}"
            startFailed -> "AUDIO: START FAILED"
            else -> "AUDIO: STOPPED"
        }
        startAudioButton.isEnabled = !running
        stopAudioButton.isEnabled = running
    }

    override fun onResume() {
        super.onResume()
        if (audioDesired && !activityDestroyed && !nativeIsRunning()) {
            val restarted = nativeStart()
            if (!restarted) nextAudioRecoveryAtMs = SystemClock.elapsedRealtime() + 1000L
            else nextAudioRecoveryAtMs = 0L
            refreshAudioStatus(!restarted)
        }
    }

    override fun onPause() {
        if (projectPersistenceReady) scheduleProjectAutosave(0)
        super.onPause()
    }

    override fun onDestroy() {
        audioDesired = false
        uiHandler.removeCallbacks(stepIndicatorUpdater)
        uiHandler.removeCallbacks(projectAutosaveRunnable)
        activityDestroyed = true
        recordingStopRequested = true
        nativeStopRecording()
        if (projectPersistenceReady) enqueueAutosave()
        nativeStop()
        decoderExecutor.shutdownNow()
        projectExecutor.shutdown()
        recordingExecutor.shutdown()
        super.onDestroy()
    }
}