package com.pd24gp

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

class SplashActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(233, 223, 200)
        window.navigationBarColor = Color.rgb(233, 223, 200)
        window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val cream = Color.rgb(233, 223, 200)
        val orange = Color.rgb(232, 117, 39)
        val black = Color.rgb(23, 23, 23)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 40, 28, 40)
            setBackgroundColor(cream)
        }
        val top = TextView(this).apply {
            text = "▧ ▧ ▧ ▧ ▧ ▧ ▧ ▧"
            textSize = 16f
            letterSpacing = .10f
            setTextColor(black)
            gravity = Gravity.CENTER
        }
        root.addView(top, LinearLayout.LayoutParams(-1, 42))
        val brand = TextView(this).apply {
            text = android.text.SpannableString("PD-24 GP").also {
                it.setSpan(android.text.style.ForegroundColorSpan(black), 0, 5, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                it.setSpan(android.text.style.ForegroundColorSpan(orange), 6, 8, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            textSize = 54f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        root.addView(brand, LinearLayout.LayoutParams(-1, 100))
        val rule = TextView(this).apply {
            text = "━━━━━━━━━━━━━━━━━━━━━━━━"
            textSize = 15f
            setTextColor(orange)
            gravity = Gravity.CENTER
        }
        root.addView(rule, LinearLayout.LayoutParams(-1, 38))
        val sub = TextView(this).apply {
            text = "PORTABLE SAMPLING SYSTEM"
            textSize = 12f
            letterSpacing = .18f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            setTextColor(black)
            gravity = Gravity.CENTER
        }
        root.addView(sub, LinearLayout.LayoutParams(-1, 36))
        val maker = TextView(this).apply {
            text = "PERX ENGINEERING"
            textSize = 10f
            letterSpacing = .22f
            setTextColor(black)
            gravity = Gravity.CENTER
        }
        root.addView(maker, LinearLayout.LayoutParams(-1, 32))
        val bottom = TextView(this).apply {
            text = "▧ ▧ ▧ ▧ ▧ ▧ ▧ ▧"
            textSize = 16f
            letterSpacing = .10f
            setTextColor(black)
            gravity = Gravity.CENTER
        }
        root.addView(bottom, LinearLayout.LayoutParams(-1, 54))
        setContentView(root)
        handler.postDelayed({
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }, 1250L)
    }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}