package com.jarvis.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class OrbView(context: Context) : View(context) {
    var targetEnergy = 0.35f
    private var energy = 0.35f
    private var t = 0.0
    private var last = System.nanoTime()
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()
    private val cyan = Color.rgb(63, 224, 255)
    private val blue = Color.rgb(27, 107, 255)

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        val dt = ((now - last) / 1e9).toFloat().coerceAtMost(0.05f)
        last = now
        energy += (targetEnergy - energy) * min(1f, dt * 5f)
        t += dt * (1.0 + energy * 4.0)
        val cx = width / 2f
        val cy = height * 0.42f
        val r = min(width, height) * 0.16f
        canvas.drawColor(Color.rgb(2, 6, 12))

        // Halo de luz
        val pulse = 1f + 0.15f * energy * (sin(t * 3.1) + sin(t * 5.3 + 1.0)).toFloat()
        val hr = r * 3.4f * pulse
        fill.shader = RadialGradient(
            cx, cy, hr,
            intArrayOf(Color.argb(120, 63, 224, 255), Color.argb(45, 27, 107, 255), Color.TRANSPARENT),
            floatArrayOf(0.2f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, hr, fill)

        // Aros que se expanden, se contraen y giran de forma errática
        for (i in 0 until 5) {
            val k = i + 1
            val wob = (sin(t * (1.3 + k * 0.7) + k) + sin(t * (2.9 + k * 0.4) + k * 2.1)).toFloat()
            val rr = r * (1.3f + i * 0.3f) * (1f + 0.13f * energy * wob)
            ring.color = if (i % 2 == 0) cyan else blue
            ring.alpha = (70 + 170 * abs(sin(t * (0.9 + k * 0.45)))).toInt()
            ring.strokeWidth = r * (0.015f + 0.03f * abs(sin(t * (1.7 + k * 0.3))).toFloat())
            box.set(cx - rr, cy - rr, cx + rr, cy + rr)
            val dir = if (i % 2 == 0) 1 else -1
            val start = (t * (40 + k * 25) * dir + k * 70).toFloat()
            val sweep = (70 + 200 * abs(sin(t * (0.6 + k * 0.35)))).toFloat()
            canvas.drawArc(box, start, sweep, false, ring)
        }

        // Borde eléctrico irregular
        path.reset()
        val n = 96
        for (j in 0..n) {
            val a = j * 2.0 * PI / n
            val jit = (Random.nextFloat() - 0.5f) * r * 0.12f * (0.3f + energy)
            val rad = r * 1.05f + jit + r * 0.05f * energy * sin(a * 6 + t * 5).toFloat()
            val x = cx + rad * cos(a).toFloat()
            val y = cy + rad * sin(a).toFloat()
            if (j == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        ring.color = Color.rgb(210, 250, 255)
        ring.alpha = 235
        ring.strokeWidth = r * 0.035f
        canvas.drawPath(path, ring)

        // Núcleo
        val cr = r * (0.97f + 0.03f * energy * sin(t * 9).toFloat())
        fill.shader = RadialGradient(
            cx, cy, cr,
            intArrayOf(Color.argb(255, 235, 253, 255), Color.argb(230, 63, 224, 255), Color.argb(200, 27, 107, 255), Color.argb(0, 27, 107, 255)),
            floatArrayOf(0f, 0.35f, 0.8f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, cr, fill)

        postInvalidateOnAnimation()
    }
}
