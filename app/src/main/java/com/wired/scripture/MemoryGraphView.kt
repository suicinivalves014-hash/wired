package com.wired.scripture

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Compact, pannable relationship map; the accompanying list remains the accessible alternative. */
class MemoryGraphView(
    context: Context,
    private val nodes: List<ArchiveEntity>,
    private val edges: List<Pair<String, String>>,
    private val onSelect: (ArchiveEntity) -> Unit
) : View(context) {
    private val density = resources.displayMetrics.density
    private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 142, 118, 184); strokeWidth = 1.2f * density }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(216, 197, 242); textSize = 9f * density; typeface = Typeface.create("monospace", Typeface.NORMAL) }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * density }
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean { zoom = (zoom * detector.scaleFactor).coerceIn(0.65f, 2.8f); invalidate(); return true }
    })
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var downX = 0f
    private var downY = 0f
    private var moved = false

    private val positions: Map<String, Pair<Float, Float>>
        get() {
            val count = nodes.size.coerceAtLeast(1)
            val radius = min(width, height) * 0.34f
            return nodes.mapIndexed { i, node ->
                val angle = (2.0 * Math.PI * i / count) - Math.PI / 2.0
                node.id to (width / 2f + cos(angle).toFloat() * radius to height / 2f + sin(angle).toFloat() * radius)
            }.toMap()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(7, 9, 13))
        if (nodes.isEmpty()) {
            val step = 28f * density
            val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(16, 181, 138, 232); strokeWidth = density }
            var x = 0f
            while (x < width) { canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint); x += step }
            var y = 0f
            while (y < height) { canvas.drawLine(0f, y, width.toFloat(), y, gridPaint); y += step }
            val cx = width / 2f
            val cy = height / 2f
            edgePaint.color = Color.argb(125, 57, 255, 20)
            canvas.drawCircle(cx, cy - 12f * density, 15f * density, accentPaint.apply { color = Color.argb(150, 57, 255, 20) })
            canvas.drawLine(cx - 23f * density, cy - 12f * density, cx + 23f * density, cy - 12f * density, edgePaint)
            canvas.drawLine(cx, cy - 35f * density, cx, cy + 11f * density, edgePaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = Color.rgb(181, 138, 232)
            textPaint.textSize = 9f * density
            canvas.drawText("MEMORY / SIN NODOS", cx, cy + 18f * density, textPaint)
            textPaint.color = Color.rgb(130, 116, 159)
            textPaint.textSize = 7f * density
            canvas.drawText("GUARDÁ EL PRIMER REGISTRO PARA EMPEZAR", cx, cy + 34f * density, textPaint)
            textPaint.textAlign = Paint.Align.LEFT
            return
        }
        val points = positions
        canvas.save()
        canvas.translate(panX, panY)
        canvas.scale(zoom, zoom, width / 2f, height / 2f)
        edges.forEach { (a, b) ->
            val from = points[a] ?: return@forEach
            val to = points[b] ?: return@forEach
            canvas.drawLine(from.first, from.second, to.first, to.second, edgePaint)
        }
        nodes.forEach { node ->
            val point = points[node.id] ?: return@forEach
            val hue = if (node.kind == "IDEA" || node.kind == "ENTITY") Color.rgb(181, 138, 232) else Color.rgb(57, 255, 20)
            nodePaint.color = Color.argb(48, Color.red(hue), Color.green(hue), Color.blue(hue))
            accentPaint.color = Color.argb(220, Color.red(hue), Color.green(hue), Color.blue(hue))
            canvas.drawCircle(point.first, point.second, 7f * density, nodePaint)
            canvas.drawCircle(point.first, point.second, 7f * density, accentPaint)
            canvas.drawText(node.name.take(21), point.first + 10f * density, point.second + 3f * density, textPaint)
        }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; moved = false; return true }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount == 1 && !scaleDetector.isInProgress) {
                    val dx = event.x - downX; val dy = event.y - downY
                    if (hypot(dx, dy) > 5f * density) moved = true
                    if (moved) { panX += dx; panY += dy; downX = event.x; downY = event.y; invalidate() }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!moved && !scaleDetector.isInProgress) selectAt(event.x, event.y)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return true
    }

    private fun selectAt(x: Float, y: Float) {
        val localX = (x - panX - width / 2f) / zoom + width / 2f
        val localY = (y - panY - height / 2f) / zoom + height / 2f
        val point = positions.entries.minByOrNull { hypot(it.value.first - localX, it.value.second - localY) } ?: return
        if (hypot(point.value.first - localX, point.value.second - localY) < 28f * density) nodes.firstOrNull { it.id == point.key }?.let(onSelect)
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}

