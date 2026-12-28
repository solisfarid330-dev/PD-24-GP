package com.pd24gp

import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import kotlin.math.min

class SplashActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cream = Color.rgb(233, 223, 200)
        window.statusBarColor = cream
        window.navigationBarColor = cream
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        setContentView(BrandingSplashView(this))
        handler.postDelayed({
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }, 1500L)
    }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}

private class BrandingSplashView(context: android.content.Context) : View(context) {
    private val cream = Color.rgb(233, 223, 200)
    private val black = Color.rgb(23, 23, 23)
    private val orange = Color.rgb(232, 117, 39)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val italic = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
    private val bold = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    private val regular = Typeface.create("sans-serif", Typeface.NORMAL)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(cream)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val unit = min(w / 360f, h / 720f)
        val panelW = w * .94f
        val panelH = panelW * .56f
        val top = (h - panelH) / 2f
        val left = (w - panelW) / 2f

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f * unit
        paint.color = black
        canvas.drawRect(RectF(left, top, left + panelW, top + panelH), paint)
        paint.strokeWidth = 2.2f * unit
        paint.color = orange
        canvas.drawLine(left + 5*unit, top + 5*unit, left + panelW - 5*unit, top + 5*unit, paint)
        canvas.drawLine(left + 5*unit, top + panelH - 5*unit, left + panelW - 5*unit, top + panelH - 5*unit, paint)

        // Checkered accents, kept clear of the lettering.
        paint.style = Paint.Style.FILL
        val cell = 9f * unit
        for (row in 0..1) for (col in 0..7) {
            if ((row + col) % 2 == 0) {
                val x = cx - 4f * cell + col * cell
                val y1 = top + 16f*unit + row*cell
                val y2 = top + panelH - 16f*unit - (2-row)*cell
                canvas.drawRect(x, y1, x+cell, y1+cell, paint.apply { color = black })
                canvas.drawRect(x, y2, x+cell, y2+cell, paint)
            }
        }

        val brandY = top + panelH * .51f
        paint.typeface = italic
        paint.textSize = 48f * unit
        paint.color = black
        val brand = "PD-24"
        val gp = "GP"
        val gap = 5f * unit
        val brandWidth = paint.measureText(brand)
        paint.color = orange
        val gpWidth = paint.measureText(gp)
        val total = brandWidth + gap + gpWidth
        val startX = cx - total / 2f
        paint.color = black
        canvas.drawText(brand, startX + brandWidth/2f, brandY, paint)
        paint.color = orange
        canvas.drawText(gp, startX + brandWidth + gap + gpWidth/2f, brandY, paint)

        paint.typeface = bold
        paint.textSize = 11f * unit
        paint.letterSpacing = .14f
        paint.color = black
        canvas.drawText("PORTABLE SAMPLING SYSTEM", cx, brandY + 26f*unit, paint)
        paint.typeface = regular
        paint.textSize = 9f * unit
        paint.letterSpacing = .24f
        canvas.drawText("PERX ENGINEERING", cx, brandY + 47f*unit, paint)
        paint.letterSpacing = 0f

        // Racing stripes and checker panels along the lower edge.
        paint.color = black
        canvas.drawRect(left + 8*unit, top + panelH - 12*unit, left + panelW - 8*unit, top + panelH - 10*unit, paint)
        paint.color = orange
        canvas.drawRect(left + 8*unit, top + panelH - 9*unit, left + panelW - 8*unit, top + panelH - 7*unit, paint)
    }
}