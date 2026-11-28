package com.example.robotcontrol

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

class RobotView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var command: Command = Command.STOP
        set(value) {
            field = value
            lastNs = 0L
            invalidate()
        }

    var connected: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var speed: Int = 150
        set(value) {
            field = value.coerceIn(0, 255)
            invalidate()
        }

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF37474F.toInt() }
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF546E7A.toInt() }
    private val wheelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val treadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val pupilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111111.toInt() }
    private val ledPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF5A623.toInt() }
    private val stopPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE53935.toInt() }
    private val stopIconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }

    private val rect = RectF()
    private val arrow = Path()

    private var phase = 0f
    private var lastNs = 0L

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val u = min(width, height) / 2f
        val cx = width / 2f
        val cy = height / 2f
        val moving = command != Command.STOP

        val now = System.nanoTime()
        if (moving) {
            if (lastNs != 0L) {
                val dt = (now - lastNs) / 1_000_000_000f
                phase += dt * u * (0.5f + 1.5f * speed / 255f)
            }
            lastNs = now
        } else {
            lastNs = 0L
        }

        val (left, right) = when (command) {
            Command.FORWARD -> 1f to 1f
            Command.BACK -> -1f to -1f
            Command.LEFT -> -1f to 1f
            Command.RIGHT -> 1f to -1f
            Command.FORWARD_LEFT -> 0.4f to 1f
            Command.FORWARD_RIGHT -> 1f to 0.4f
            Command.BACK_LEFT -> -0.4f to -1f
            Command.BACK_RIGHT -> -1f to -0.4f
            Command.STOP -> 0f to 0f
        }

        drawWheel(canvas, cx - 0.52f * u, cy, u, left)
        drawWheel(canvas, cx + 0.52f * u, cy, u, right)

        rect.set(cx - 0.42f * u, cy - 0.55f * u, cx + 0.42f * u, cy + 0.55f * u)
        canvas.drawRoundRect(rect, 0.12f * u, 0.12f * u, bodyPaint)

        rect.set(cx - 0.34f * u, cy - 0.47f * u, cx + 0.34f * u, cy - 0.08f * u)
        canvas.drawRoundRect(rect, 0.08f * u, 0.08f * u, facePaint)

        val goesLeft = command == Command.LEFT || command == Command.FORWARD_LEFT || command == Command.BACK_LEFT
        val goesRight = command == Command.RIGHT || command == Command.FORWARD_RIGHT || command == Command.BACK_RIGHT
        val goesFwd = command == Command.FORWARD || command == Command.FORWARD_LEFT || command == Command.FORWARD_RIGHT
        val goesBack = command == Command.BACK || command == Command.BACK_LEFT || command == Command.BACK_RIGHT
        val lookX = (if (goesLeft) -0.025f else if (goesRight) 0.025f else 0f) * u
        val lookY = (if (goesFwd) -0.025f else if (goesBack) 0.025f else 0f) * u
        for (side in intArrayOf(-1, 1)) {
            val ex = cx + side * 0.15f * u
            val ey = cy - 0.27f * u
            canvas.drawCircle(ex, ey, 0.09f * u, eyePaint)
            canvas.drawCircle(ex + lookX, ey + lookY, 0.045f * u, pupilPaint)
        }

        if (!moving) {
            canvas.drawCircle(cx, cy + 0.18f * u, 0.17f * u, stopPaint)
            rect.set(cx - 0.07f * u, cy + 0.11f * u, cx + 0.07f * u, cy + 0.25f * u)
            canvas.drawRect(rect, stopIconPaint)
        } else {
            wheelPaint.color = 0xFF4CAF50.toInt()
            canvas.drawCircle(cx, cy + 0.18f * u, 0.17f * u, wheelPaint)
        }

        ledPaint.color = if (connected) 0xFF69F0AE.toInt() else 0xFFFF5252.toInt()
        canvas.drawCircle(cx, cy + 0.44f * u, 0.05f * u, ledPaint)

        if (moving) {
            val angle = when (command) {
                Command.FORWARD -> 0f
                Command.FORWARD_RIGHT -> 45f
                Command.RIGHT -> 90f
                Command.BACK_RIGHT -> 135f
                Command.BACK -> 180f
                Command.BACK_LEFT -> 225f
                Command.LEFT -> 270f
                else -> 315f
            }
            val w = 0.14f * u
            val h = 0.16f * u
            arrow.reset()
            arrow.moveTo(0f, -h)
            arrow.lineTo(w, 0f)
            arrow.lineTo(w * 0.4f, 0f)
            arrow.lineTo(w * 0.4f, h * 0.9f)
            arrow.lineTo(-w * 0.4f, h * 0.9f)
            arrow.lineTo(-w * 0.4f, 0f)
            arrow.lineTo(-w, 0f)
            arrow.close()

            canvas.save()
            canvas.rotate(angle, cx, cy)
            canvas.translate(cx, cy - 0.80f * u)
            canvas.drawPath(arrow, arrowPaint)
            canvas.restore()

            postInvalidateOnAnimation()
        }
    }

    private fun drawWheel(canvas: Canvas, wx: Float, wy: Float, u: Float, dir: Float) {
        val hw = 0.10f * u
        val hh = 0.36f * u
        rect.set(wx - hw, wy - hh, wx + hw, wy + hh)
        wheelPaint.color = if (dir != 0f) 0xFF2E7D32.toInt() else 0xFF263238.toInt()
        canvas.drawRoundRect(rect, hw * 0.6f, hw * 0.6f, wheelPaint)

        val gap = 0.12f * u
        val offset = (((-dir * phase) % gap) + gap) % gap
        canvas.save()
        canvas.clipRect(rect)
        var y = rect.top - gap
        while (y < rect.bottom) {
            canvas.drawRect(rect.left, y + offset, rect.right, y + offset + gap * 0.3f, treadPaint)
            y += gap
        }
        canvas.restore()
    }
}
