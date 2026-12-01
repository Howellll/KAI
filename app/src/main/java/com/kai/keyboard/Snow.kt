package com.kai.keyboard

import kotlin.math.sin
import kotlin.random.Random

/**
 * Снегопад для «Зимнего оформления»: только состояние снежинок (позиции, размеры, скорости), без Android.
 * Рисует их [KeyboardView] на фоне, до клавиш. Размеры и скорости считаются в пикселях по density.
 */
class Snow(val count: Int = COUNT, private val rnd: Random = Random.Default) {
    val x = FloatArray(count)
    val y = FloatArray(count)
    /** Радиус, px. */
    val radius = FloatArray(count)
    /** Прозрачность снежинки, 0..1. */
    val alpha = FloatArray(count)
    private val fall = FloatArray(count)
    private val sway = FloatArray(count)
    private val phase = FloatArray(count)
    /** Поворот лучей снежинки, рад; вращаются медленно и в разные стороны. */
    val angle = FloatArray(count)
    private val spin = FloatArray(count)

    var width = 0f
        private set
    var height = 0f
        private set
    private var density = 1f
    private var time = 0f

    /** Размер области изменился (или это первый кадр) — раскидываем снежинки заново по всей высоте. */
    fun resize(w: Float, h: Float, density: Float) {
        if (w <= 0f || h <= 0f || density <= 0f) return
        if (w == width && h == height && density == this.density) return
        width = w; height = h; this.density = density
        for (i in 0 until count) spawn(i, anywhere = true)
    }

    /** Сдвинуть снежинки на [dt] секунд. Большой скачок времени (клавиатура была скрыта) обрезается. */
    fun step(dt: Float) {
        if (width <= 0f) return
        val d = dt.coerceIn(0f, MAX_DT)
        time += d
        for (i in 0 until count) {
            y[i] += fall[i] * d
            x[i] += sin(time * FREQ + phase[i]) * sway[i] * d
            angle[i] += spin[i] * d
            if (y[i] - radius[i] > height) {
                spawn(i, anywhere = false)
            } else if (x[i] < -radius[i]) {
                x[i] += width + 2 * radius[i]
            } else if (x[i] > width + radius[i]) {
                x[i] -= width + 2 * radius[i]
            }
        }
    }

    private fun spawn(i: Int, anywhere: Boolean) {
        val size = rnd.nextFloat()
        radius[i] = (MIN_R + (MAX_R - MIN_R) * size) * density
        alpha[i] = MIN_A + (MAX_A - MIN_A) * rnd.nextFloat()
        // Крупные снежинки ближе к зрителю — падают чуть быстрее.
        fall[i] = (MIN_V + (MAX_V - MIN_V) * size) * density
        sway[i] = (4f + 8f * rnd.nextFloat()) * density
        phase[i] = rnd.nextFloat() * (2f * Math.PI.toFloat())
        angle[i] = rnd.nextFloat() * (2f * Math.PI.toFloat())
        spin[i] = (rnd.nextFloat() - 0.5f) * 1.2f
        x[i] = rnd.nextFloat() * width
        y[i] = if (anywhere) rnd.nextFloat() * height else -radius[i]
    }

    companion object {
        const val COUNT = 40
        /** Радиус, dp. */
        private const val MIN_R = 2.0f
        private const val MAX_R = 4.0f
        /** Скорость падения, dp/с. */
        private const val MIN_V = 18f
        private const val MAX_V = 44f
        private const val MIN_A = 0.25f
        private const val MAX_A = 0.7f
        private const val FREQ = 0.8f
        private const val MAX_DT = 0.1f
    }
}
