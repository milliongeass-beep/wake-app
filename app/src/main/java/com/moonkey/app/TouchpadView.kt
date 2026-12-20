package com.moonkey.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max

class TouchpadView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var sensitivity = 1.6f

    private val density = resources.displayMetrics.density
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
        color = Color.parseColor("#4A4570")
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#26224A") }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8C87B8")
        textSize = 14 * density
    }
    private val hint = "TOUCHPAD\nslide = move mouse · tap = click\n2-finger tap = right click · 2-finger slide = scroll"

    private var lastX = 0f
    private var lastY = 0f
    private var downTime = 0L
    private var moved = 0f
    private var maxPointers = 1
    private var fx = 0f
    private var fy = 0f
    private var scrollAcc = 0f

    override fun onDraw(canvas: Canvas) {
        val r = 16 * density
        canvas.drawRoundRect(1f, 1f, width - 1f, height - 1f, r, r, fill)
        canvas.drawRoundRect(1f, 1f, width - 1f, height - 1f, r, r, border)
        val w = (width - 32 * density).toInt().coerceAtLeast(1)
        val layout = StaticLayout.Builder.obtain(hint, 0, hint.length, textPaint, w)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        canvas.save()
        canvas.translate(16 * density, (height - layout.height) / 2f)
        layout.draw(canvas)
        canvas.restore()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; lastY = e.y
                downTime = e.eventTime
                moved = 0f; maxPointers = 1
                fx = 0f; fy = 0f; scrollAcc = 0f
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                maxPointers = max(maxPointers, e.pointerCount)
                lastX = e.getX(0); lastY = e.getY(0)
            }
            MotionEvent.ACTION_MOVE -> {
                val x = e.getX(0)
                val y = e.getY(0)
                val dx = x - lastX
                val dy = y - lastY
                lastX = x; lastY = y
                moved += abs(dx) + abs(dy)
                if (e.pointerCount >= 2) {
                    scrollAcc += dy
                    val step = 30 * density
                    val steps = (scrollAcc / step).toInt()
                    if (steps != 0) {
                        Hid.scroll(steps)
                        scrollAcc -= steps * step
                    }
                } else {
                    fx += dx * sensitivity
                    fy += dy * sensitivity
                    val ix = fx.toInt()
                    val iy = fy.toInt()
                    if (ix != 0 || iy != 0) {
                        Hid.move(ix, iy)
                        fx -= ix; fy -= iy
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val keep = if (e.actionIndex == 0) 1 else 0
                lastX = e.getX(keep); lastY = e.getY(keep)
            }
            MotionEvent.ACTION_UP -> {
                if (e.eventTime - downTime < 250 && moved < 24 * density) {
                    Hid.click(if (maxPointers >= 2) 2 else 1)
                    performClick()
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
