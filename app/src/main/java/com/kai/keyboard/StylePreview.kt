package com.kai.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/**
 * Мини-превью стиля для настроек: первый ряд символов и нижний ряд букв,
 * нарисованные из тех же раскладок, что и сама клавиатура, — чтобы стиль узнавали глазами.
 *
 * Сетку собирает [LayoutFor] из тех же настроек, что и клавиатура (ряд цифр, 🌐, 📋), поэтому миниатюра
 * не может разойтись с тем, что владелец видит под пальцами: раньше она собирала `Layouts` вручную
 * и показывала нижний ряд без 📋 — «пробел не на своём месте».
 *
 * @param style свой стиль: тогда превью показывает его правки (порядок клавиш и новые символы),
 *   а alt/style3 берутся из самого стиля — так карточка в списке не расходится с клавиатурой.
 */
@SuppressLint("ViewConstructor")
class StylePreview(ctx: Context, alt: Boolean, style3: Boolean = false, style: CustomStyle? = null) : View(ctx) {
    private val prefs = Prefs(ctx)
    private val theme = Theme.of(prefs.theme)
    /**
     * Снимок настроек владельца, но с alt/style3 своей карточки: у встроенных стилей они и есть всё отличие
     * друг от друга (см. `SettingsActivity`), и взять их из активного стиля значило бы нарисовать три
     * одинаковые миниатюры — что и видел владелец. У своего стиля alt/style3 задаёт основа (аргумент `base`
     * у [LayoutFor]), поэтому снимок остаётся как есть.
     */
    private val lp = prefs.layoutPrefs(Brain.safeExists()).let { p ->
        if (style != null) p else p.copy(alt = alt, style3 = style3 && alt)
    }
    private val altAll = style?.alt ?: alt
    private val style3All = style?.style3 ?: style3
    private val base = style?.base
    private val letters = StyleApply.apply(LayoutFor.letters(Langs.RU, lp, base), style, CustomStyle.RU)
    private val symbols = StyleApply.apply(LayoutFor.symbols(Langs.RU, false, lp, base), style, CustomStyle.S1)
    private val rows = listOfNotNull(
        // Стиль 3: верхний ряд букв — с символами долгого нажатия в углу клавиши. Ряд цифр сюда не берём:
        // миниатюра про символы и нижний ряд, а не про цифры.
        if (style3All) letters.rows.firstOrNull { row -> row.any { it.kind == KeyKind.LETTER } } else null,
        symbols.rows[1],
        letters.rows.last(),
    )
    private val units = letters.units
    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = theme.text; textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (rows.size * 34 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val pitch = width / units
        val rowH = height / rows.size.toFloat()
        val gap = 3 * d
        for ((r, row) in rows.withIndex()) {
            val sum = row.sumOf { it.width.toDouble() }.toFloat()
            var x = (units - sum) / 2f * pitch
            for (k in row) {
                val w = k.width * pitch
                rect.set(x + gap / 2, r * rowH + gap, x + w - gap / 2, (r + 1) * rowH - gap)
                val key = k.kind == KeyKind.CHAR || k.kind == KeyKind.SPACE
                if (theme.shadow != 0) {
                    fill.color = theme.shadow
                    c.drawRoundRect(rect.left, rect.top + d, rect.right, rect.bottom + d, 4 * d, 4 * d, fill)
                }
                fill.color = if (key) theme.key else theme.fn
                c.drawRoundRect(rect, 4 * d, 4 * d, fill)
                // Подписи — те же, что на клавиатуре (у ⏎ слово действия, у пробела — язык): иначе
                // карточка стиля и клавиатура выглядели бы разными раскладками при одинаковых ширинах.
                val label = KeyLabel.shown(k, Langs.RU)
                if (label.isNotEmpty()) {
                    text.textSize = (if (label.length > 1) 10 else 13) * d
                    c.drawText(label, rect.centerX(), rect.centerY() - (text.descent() + text.ascent()) / 2, text)
                }
                if (k.kind == KeyKind.LETTER && k.popup.isNotEmpty()) {
                    val savedColor = text.color
                    val savedAlign = text.textAlign
                    text.color = theme.textDim
                    text.textAlign = Paint.Align.RIGHT
                    text.textSize = 8 * d
                    c.drawText(k.popup[0], rect.right - 2 * d, rect.top + 9 * d, text)
                    text.color = savedColor
                    text.textAlign = savedAlign
                }
                x += w
            }
        }
    }
}
