package com.pd24gp

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    companion object {
        init {
            System.loadLibrary("pd24_audio")
        }

        @JvmStatic external fun nativeStart(): Boolean
        @JvmStatic external fun nativeStop()
        @JvmStatic external fun nativeTriggerPad(pad: Int)
        @JvmStatic external fun nativeIsRunning(): Boolean
        @JvmStatic external fun nativeSampleRate(): Int
        @JvmStatic external fun nativeFramesPerBurst(): Int
    }

    private lateinit var audioStatus: TextView
    private lateinit var startAudioButton: Button
    private lateinit var stopAudioButton: Button
    private lateinit var padStatus: TextView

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

        val title = TextView(this).apply {
            text = "PD-24 GP"
            textSize = 25f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            letterSpacing = 0.12f
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "PORTABLE DEVICE  /  GRAND PRIX"
            textSize = 10f
            setTextColor(Color.LTGRAY)
            letterSpacing = 0.16f
            setPadding(0, dp(3), 0, dp(16))
        }
        root.addView(subtitle)

        val display = TextView(this).apply {
            text = "READY"
            gravity = Gravity.CENTER
            textSize = 14f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(35, 35, 35))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(58)
            ).apply { bottomMargin = dp(8) }
        }
        root.addView(display)

        val padGrid = GridLayout(this).apply {
            columnCount = 4
            rowCount = 4
            useDefaultMargins = false
        }
        for (index in 1..16) {
            val pad = Button(this).apply {
                text = index.toString().padStart(2, '0')
                textSize = 19f
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.rgb(48, 48, 48))
                isAllCaps = false
                minHeight = 0
                minimumHeight = 0
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = dp(92)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    rowSpec = GridLayout.spec(GridLayout.UNDEFINED)
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
                setOnClickListener {
                    nativeTriggerPad(index - 1)
                    padStatus.text = "LAST PAD: ${index.toString().padStart(2, '0')}  •  TEST SAMPLE"
                }
            }
            padGrid.addView(pad)
        }
        root.addView(padGrid)

        padStatus = TextView(this).apply {
            text = "LAST PAD: --  •  TAP A PAD TO PLAY"
            textSize = 11f
            setTextColor(Color.LTGRAY)
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(6), 0, 0)
        }
        root.addView(padStatus)

        audioStatus = TextView(this).apply {
            text = "AUDIO: CHECKING…"
            textSize = 11f
            setTextColor(Color.LTGRAY)
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(8), 0, dp(6))
        }
        root.addView(audioStatus)

        val audioControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        startAudioButton = Button(this).apply {
            text = "START AUDIO"
            isAllCaps = false
            setOnClickListener {
                val startAccepted = nativeStart()
                refreshAudioStatus(startFailed = !startAccepted)
            }
        }
        audioControls.addView(startAudioButton, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ).apply { rightMargin = dp(6) })

        stopAudioButton = Button(this).apply {
            text = "STOP AUDIO"
            isAllCaps = false
            setOnClickListener {
                nativeStop()
                refreshAudioStatus()
            }
        }
        audioControls.addView(stopAudioButton, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ).apply { leftMargin = dp(6) })

        root.addView(audioControls)
        setContentView(root)

        val startAccepted = nativeStart()
        refreshAudioStatus(startFailed = !startAccepted)
    }

    private fun refreshAudioStatus(startFailed: Boolean = false) {
        val running = nativeIsRunning()
        audioStatus.text = when {
            running -> "AUDIO: RUNNING  •  ${nativeSampleRate()} Hz  •  BURST ${nativeFramesPerBurst()}  •  SAMPLE LOADED"
            startFailed -> "AUDIO: START FAILED"
            else -> "AUDIO: STOPPED"
        }
        startAudioButton.isEnabled = !running
        stopAudioButton.isEnabled = running
    }

    override fun onDestroy() {
        nativeStop()
        super.onDestroy()
    }
}
