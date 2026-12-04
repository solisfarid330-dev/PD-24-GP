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
        @JvmStatic external fun nativeSampleRate(): Int
        @JvmStatic external fun nativeFramesPerBurst(): Int
    }

    private lateinit var audioStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(18, 18, 18)
        window.navigationBarColor = Color.rgb(18, 18, 18)
        window.decorView.setBackgroundColor(Color.rgb(18, 18, 18))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 28, 20, 20)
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
            setPadding(0, 3, 0, 22)
        }
        root.addView(subtitle)

        val display = TextView(this).apply {
            text = "READY\n\nAUDIO ENGINE FOUNDATION"
            gravity = Gravity.CENTER
            textSize = 14f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(35, 35, 35))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 132
            ).apply { bottomMargin = 22 }
        }
        root.addView(display)

        val padGrid = GridLayout(this).apply {
            columnCount = 4
            rowCount = 4
            useDefaultMargins = true
        }
        for (index in 1..16) {
            val pad = Button(this).apply {
                text = index.toString().padStart(2, '0')
                textSize = 16f
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.rgb(48, 48, 48))
                isAllCaps = false
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = 76
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    rowSpec = GridLayout.spec(GridLayout.UNDEFINED)
                    setMargins(4, 4, 4, 4)
                }
                setOnClickListener {
                    // Pad triggering will be connected when the sampler voice engine is implemented.
                }
            }
            padGrid.addView(pad)
        }
        root.addView(padGrid)

        audioStatus = TextView(this).apply {
            text = "AUDIO: STARTING…"
            textSize = 11f
            setTextColor(Color.LTGRAY)
            typeface = Typeface.MONOSPACE
            setPadding(0, 18, 0, 0)
        }
        root.addView(audioStatus)

        setContentView(root)
        val started = nativeStart()
        audioStatus.text = if (started) {
            "AUDIO: RUNNING  •  ${nativeSampleRate()} Hz  •  BURST ${nativeFramesPerBurst()}"
        } else {
            "AUDIO: UNAVAILABLE ON THIS DEVICE"
        }
    }

    override fun onDestroy() {
        nativeStop()
        super.onDestroy()
    }
}
