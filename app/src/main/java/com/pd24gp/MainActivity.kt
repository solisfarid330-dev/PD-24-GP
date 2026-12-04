package com.pd24gp

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.nio.ByteOrder
import java.util.concurrent.Executors

class MainActivity : Activity() {

    companion object {
        private const val REQUEST_AUDIO_FILE = 2401
        init { System.loadLibrary("pd24_audio") }

        @JvmStatic external fun nativeStart(): Boolean
        @JvmStatic external fun nativeStop()
        @JvmStatic external fun nativeTriggerPad(pad: Int)
        @JvmStatic external fun nativeLoadSample(pad: Int, samples: FloatArray, sampleRate: Int): Boolean
        @JvmStatic external fun nativeIsRunning(): Boolean
        @JvmStatic external fun nativeSampleRate(): Int
        @JvmStatic external fun nativeFramesPerBurst(): Int
    }

    private lateinit var audioStatus: TextView
    private lateinit var startAudioButton: Button
    private lateinit var stopAudioButton: Button
    private lateinit var padStatus: TextView
    private lateinit var sampleStatus: TextView
    private lateinit var importButton: Button
    private val loadedPads = BooleanArray(16)
    private var selectedPad = 0
    private val decoderExecutor = Executors.newSingleThreadExecutor()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(18, 18, 18)
        window.navigationBarColor = Color.rgb(18, 18, 18)
        window.decorView.setBackgroundColor(Color.rgb(18, 18, 18))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(16))
        }
        root.addView(TextView(this).apply {
            text = "PD-24 GP"; textSize = 25f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD); letterSpacing = 0.12f
        })
        root.addView(TextView(this).apply {
            text = "PORTABLE DEVICE  /  GRAND PRIX"; textSize = 10f
            setTextColor(Color.LTGRAY); letterSpacing = 0.16f
            setPadding(0, dp(3), 0, dp(16))
        })
        root.addView(TextView(this).apply {
            text = "SAMPLE DECK"; gravity = Gravity.CENTER; textSize = 14f
            typeface = Typeface.MONOSPACE; setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(35, 35, 35))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58))
                .apply { bottomMargin = dp(8) }
        })

        val padGrid = GridLayout(this).apply { columnCount = 4; rowCount = 4; useDefaultMargins = false }
        for (index in 0 until 16) {
            val pad = Button(this).apply {
                text = (index + 1).toString().padStart(2, '0')
                textSize = 19f; setTextColor(Color.WHITE)
                setBackgroundColor(Color.rgb(48, 48, 48)); isAllCaps = false
                minHeight = 0; minimumHeight = 0
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; height = dp(112)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    rowSpec = GridLayout.spec(GridLayout.UNDEFINED)
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
                setOnClickListener {
                    selectedPad = index
                    padStatus.text = "SELECTED PAD: ${(index + 1).toString().padStart(2, '0')}"
                    if (loadedPads[index]) {
                        nativeTriggerPad(index)
                        sampleStatus.text = "PLAYING PAD ${index + 1}"
                    } else {
                        sampleStatus.text = "EMPTY PAD  •  LOAD AN AUDIO FILE"
                    }
                }
            }
            padGrid.addView(pad)
        }
        root.addView(padGrid)

        padStatus = TextView(this).apply {
            text = "SELECTED PAD: 01"; textSize = 11f; setTextColor(Color.LTGRAY)
            typeface = Typeface.MONOSPACE; setPadding(0, dp(6), 0, 0)
        }
        root.addView(padStatus)
        sampleStatus = TextView(this).apply {
            text = "16 EMPTY PADS  •  SELECT A PAD TO LOAD"; textSize = 11f
            setTextColor(Color.LTGRAY); typeface = Typeface.MONOSPACE
            setPadding(0, dp(5), 0, dp(4))
        }
        root.addView(sampleStatus)

        importButton = Button(this).apply {
            text = "LOAD SAMPLE TO SELECTED PAD"; isAllCaps = false
            setOnClickListener { chooseAudioFile() }
        }
        root.addView(importButton)

        audioStatus = TextView(this).apply {
            text = "AUDIO: CHECKING…"; textSize = 11f; setTextColor(Color.LTGRAY)
            typeface = Typeface.MONOSPACE; setPadding(0, dp(8), 0, dp(6))
        }
        root.addView(audioStatus)
        val audioControls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        startAudioButton = Button(this).apply {
            text = "START AUDIO"; isAllCaps = false
            setOnClickListener { val ok = nativeStart(); refreshAudioStatus(!ok) }
        }
        audioControls.addView(startAudioButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { rightMargin = dp(6) })
        stopAudioButton = Button(this).apply {
            text = "STOP AUDIO"; isAllCaps = false
            setOnClickListener { nativeStop(); refreshAudioStatus() }
        }
        audioControls.addView(stopAudioButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { leftMargin = dp(6) })
        root.addView(audioControls)
        setContentView(root)

        val started = nativeStart()
        refreshAudioStatus(!started)
        updateSampleCount()
    }

    private fun chooseAudioFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
        }
        startActivityForResult(intent, REQUEST_AUDIO_FILE)
    }

    @Deprecated("Use Activity Result APIs in a later UI cleanup")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_AUDIO_FILE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        importButton.isEnabled = false
        sampleStatus.text = "DECODING AUDIO…"
        decoderExecutor.execute {
            try {
                val decoded = decodeAudio(uri)
                runOnUiThread {
                    try {
                        nativeStop()
                        val loaded = nativeLoadSample(selectedPad, decoded.samples, decoded.sampleRate)
                        val restarted = nativeStart()
                        if (loaded && restarted) {
                            loadedPads[selectedPad] = true
                            sampleStatus.text = "LOADED: ${decoded.samples.size} FRAMES  •  ${decoded.sampleRate} HZ"
                            padStatus.text = "SAMPLE ASSIGNED TO PAD ${selectedPad + 1}"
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

    private fun updateSampleCount() {
        val count = loadedPads.count { it }
        sampleStatus.text = "$count / 16 PADS LOADED  •  SELECT A PAD TO ASSIGN AUDIO"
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

    override fun onDestroy() {
        nativeStop()
        decoderExecutor.shutdown()
        super.onDestroy()
    }
}
