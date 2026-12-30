package com.dfirzen.noctube

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Camada leve de estrelas animadas sobre o fundo estático (bg_sky.webp).
 *
 * Teste sutil da v0.4.2: ~90 estrelinhas piscando devagar (alpha senoidal,
 * fases e períodos variados) com deriva mínima, e algumas poucas em cruz
 * brilhando um pouco mais — as "três marias" que o Diego adorou.
 *
 * Cuidados: ~30fps via Handler, pausa fora da tela (attach/detach e
 * visibilidade da janela), respeita animações desligadas no sistema
 * (ANIMATOR_DURATION_SCALE == 0 → estrelas estáticas) e nunca intercepta
 * toques — fica atrás de todo o conteúdo interativo.
 */
class StarfieldView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private data class Star(
        val x: Float,          // posição normalizada 0..1
        val y: Float,
        val radiusDp: Float,
        val phase: Float,      // fase do piscar, radianos
        val periodMs: Float,   // período do piscar
        val driftDp: Float,    // amplitude da deriva
        val driftPeriodMs: Float,
        val color: Int,
        val cross: Boolean,    // estrela em cruz, brilha um pouco mais
    )

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val stars: List<Star> = run {
        val rnd = Random(20261229) // semente fixa: o céu é sempre o mesmo
        val colors = intArrayOf(
            Color.rgb(244, 240, 255), // branco-lavanda
            Color.rgb(245, 196, 81),  // dourado da lua
            Color.rgb(184, 169, 217), // lilás suave
        )
        List(STAR_COUNT) { i ->
            val cross = i % 9 == 0 // ~10 estrelas em cruz
            Star(
                x = rnd.nextFloat(),
                y = rnd.nextFloat(),
                radiusDp = if (cross) 1.6f + rnd.nextFloat() * 0.9f
                           else 0.7f + rnd.nextFloat() * 1.1f,
                phase = rnd.nextFloat() * (2 * PI).toFloat(),
                periodMs = 2800f + rnd.nextFloat() * 3200f,
                driftDp = 1.5f + rnd.nextFloat() * 2.5f,
                driftPeriodMs = 9000f + rnd.nextFloat() * 9000f,
                color = colors[rnd.nextInt(colors.size)],
                cross = cross,
            )
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var startTimeMs = 0L

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            invalidate()
            handler.postDelayed(this, FRAME_MS)
        }
    }

    init {
        // Decorativo: não rouba foco nem toques de ninguém.
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun animationsEnabled(): Boolean {
        val scale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        return scale != 0f
    }

    private fun start() {
        if (running || !animationsEnabled()) {
            if (!animationsEnabled()) invalidate() // desenha o céu parado
            return
        }
        running = true
        if (startTimeMs == 0L) startTimeMs = System.currentTimeMillis()
        handler.post(frameRunnable)
    }

    private fun stop() {
        running = false
        handler.removeCallbacks(frameRunnable)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) start() else stop()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) start() else stop()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val animated = animationsEnabled()
        val t = if (animated && startTimeMs != 0L)
            (System.currentTimeMillis() - startTimeMs).toFloat() else 0f

        for (star in stars) {
            // Piscar senoidal bem sutil: alpha entre ~12% e ~55%
            // (cruz um pouco mais presente: ~20% a ~75%).
            val wave = if (animated)
                0.5f + 0.5f * sin(star.phase + (2 * PI * t / star.periodMs).toFloat())
            else 0.65f
            val alpha = if (star.cross)
                (50 + wave * 140).toInt()
            else
                (30 + wave * 110).toInt()

            // Deriva mínima, como poeira de estrela.
            val driftX = if (animated)
                sin(star.phase + (2 * PI * t / star.driftPeriodMs).toFloat()) *
                    star.driftDp * density
            else 0f
            val driftY = if (animated)
                sin(star.phase * 1.7f + (2 * PI * t / (star.driftPeriodMs * 1.3f)).toFloat()) *
                    star.driftDp * 0.6f * density
            else 0f

            val cx = star.x * w + driftX
            val cy = star.y * h + driftY
            val r = star.radiusDp * density

            paint.color = star.color
            paint.alpha = alpha
            canvas.drawCircle(cx, cy, r, paint)

            if (star.cross) {
                val arm = r * 3.2f
                strokePaint.color = star.color
                strokePaint.alpha = (alpha * 0.75f).toInt()
                strokePaint.strokeWidth = density * 0.9f
                canvas.drawLine(cx - arm, cy, cx + arm, cy, strokePaint)
                canvas.drawLine(cx, cy - arm, cx, cy + arm, strokePaint)
            }
        }
    }

    companion object {
        private const val STAR_COUNT = 90
        private const val FRAME_MS = 33L // ~30fps, de sobra para piscar devagar
    }
}
