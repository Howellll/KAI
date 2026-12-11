package com.kai.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/**
 * Визуальный редактор своего стиля: сетка ровно та же, что на клавиатуре владельца (её собирает [LayoutFor]
 * из тех же настроек), только клавиши можно менять местами и назначать им другие символы.
 *
 * Что редактор НЕ меняет: ширины клавиш, служебные клавиши (⇧ ⌫ ⏎ пробел 🌐 📋) и число рядов. Правка —
 * это перестановка готовых клавиш внутри ряда и новый символ на буквенной или символьной клавише,
 * поэтому сумма ширин ряда остаётся той же, что у основы (инвариант «сумма ширин ряда = units»),
 * и нужная клавиша не может пропасть. Ряд цифр показан, но не правится: его включает настройка.
 *
 * Управление: касание клавиши, затем касание другой — клавиши меняются местами. Между рядами меняются
 * любые клавиши, кроме нижнего ряда: в нём пробел, и его клавиши ходят только внутри него. Исключение —
 * «.» и «,»: это обычные знаки, их можно унести в любой ряд. Удержание клавиши — назначить, что она печатает.
 */
@SuppressLint("ViewConstructor")
class StyleEditorView(ctx: Context) : View(ctx) {

    private val prefs = Prefs(ctx)
    private val d = resources.displayMetrics.density
    private val theme = Theme.of(prefs.theme)
    private val accent = theme.accentFor(prefs.accent)
    /**
     * Настройки, от которых зависит состав сетки, — тот же снимок, что берёт клавиатура (см. [LayoutFor]).
     * Поэтому в редакторе стоят ровно те клавиши, что владелец видит под пальцами: 🌐 и 📋 на своих местах,
     * ряд цифр — если он включён, символы на долгом нажатии — если включены.
     */
    private var lp = prefs.layoutPrefs(Brain.safeExists())
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = theme.text }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    private var base = 2
    private var form = CustomStyle.RU
    private var forms: MutableMap<String, FormEdit> = HashMap()

    private var rows: List<List<Key>> = emptyList()
    private var flat: List<Key> = emptyList()
    /** Ряд каждой клавиши из [flat]. */
    private var rowOf: List<Int> = emptyList()
    private var units = 11f
    /** Прямоугольники клавиш: по ним же ищем касание (рисуем раньше, чем касаются). */
    private val boxes = ArrayList<RectF>()

    private var selected = -1
    private var downKey: Key? = null
    private var downX = 0f
    private var downY = 0f
    /** Удержание уже сработало: отпускание не должно ещё и выбрать клавишу. */
    private var held = false
    private val longPress = Runnable { downKey?.let { held = true; selected = -1; invalidate(); onRename?.invoke(it) } }

    /** Удержание клавиши: спросить, что она теперь печатает. */
    var onRename: ((Key) -> Unit)? = null
    /** Правка изменилась (стиль уже не равен основе). */
    var onChange: (() -> Unit)? = null

    fun bind(base: Int, form: String, forms: MutableMap<String, FormEdit>) {
        this.base = base.coerceIn(0, 2)
        this.form = form
        this.forms = forms
        lp = prefs.layoutPrefs(Brain.safeExists())
        rebuild()
    }

    fun switchTo(f: String) {
        if (form == f) return
        form = f
        rebuild()
    }

    /** Вернуть текущую форму к основе. */
    fun resetForm() {
        forms.remove(form)
        rebuild()
        onChange?.invoke()
    }

    /** Правки всех форм — то, что сохраняем в стиль. */
    fun current(): Map<String, FormEdit> = forms.filterValues { !it.isEmpty }

    /** Есть ли отличия от основы в этой форме: по нему кнопка «Вернуть как в основе» показывается или нет. */
    fun edited(f: String = form): Boolean = forms[f] != null

    /**
     * Что печатает клавиша. null — вернуть символ основы.
     * @return false, если такой символ уже есть на другой клавише этой формы: две клавиши с одним
     *   кодом клавиатура различает плохо (умные зоны, обучение), поэтому не даём их завести.
     */
    fun setRename(key: Key, symbol: String?): Boolean {
        ensure()
        val map = (forms[form]?.rename ?: emptyMap()).toMutableMap()
        // Печатать можно ровно один видимый символ: управляющие коды ломали бы ввод,
        // а основа клавиши (буква/знак) — это всегда один символ.
        val one = printableChar(symbol)
        if (one == null) map.remove(key.src) else {
            val busy = flat.any { k ->
                k !== key && (k.kind == KeyKind.LETTER || k.kind == KeyKind.CHAR) &&
                    k.label.length == 1 && k.label[0] == one
            }
            if (busy) return false
            map[key.src] = one.toString()
        }
        forms[form] = FormEdit(order(rows), map)
        rebuild()
        onChange?.invoke()
        return true
    }

    /** Символ, который клавиша печатает сейчас (для поля в диалоге назначения). */
    fun symbolOf(key: Key): String = key.label.takeIf {
        key.kind == KeyKind.LETTER || key.kind == KeyKind.CHAR
    }.orEmpty()

    /**
     * Подпись клавиши в редакторе — та же, что на клавиатуре (см. [KeyLabel]): ⏎ словом действия,
     * пробел — языком, служебные — значками.
     */
    fun shownLabel(k: Key): String = KeyLabel.shown(k, formLang())

    /** Язык формы: у символьных форм пробел и на клавиатуре без подписи. */
    private fun formLang(): Lang? = when (form) {
        CustomStyle.EN -> Langs.EN
        CustomStyle.S1, CustomStyle.S2 -> null
        else -> Langs.RU
    }

    // ================= раскладка =================

    /**
     * Раскладка-основа для показа: ровно та сетка, что у клавиатуры с этими же настройками (см. [LayoutFor]).
     * alt и style3 берутся из основы стиля — её и правит редактор; всё остальное — из настроек владельца.
     */
    private fun baseLayout(): KbLayout = when (form) {
        CustomStyle.EN -> LayoutFor.letters(Langs.EN, lp, base)
        CustomStyle.S1 -> LayoutFor.symbols(Langs.RU, false, lp, base)
        CustomStyle.S2 -> LayoutFor.symbols(Langs.RU, true, lp, base)
        else -> LayoutFor.letters(Langs.RU, lp, base)
    }

    /**
     * Сколько верхних рядов показано, но не правится. Ряд цифр включается настройкой и общий для всех форм,
     * в правку стиля он не входит (см. [StyleApply.ROW_COUNT]) — иначе стиль, сохранённый с цифрами,
     * разъехался бы, стоило их выключить.
     */
    private fun fixedRows() = (rows.size - StyleApply.ROW_COUNT).coerceAtLeast(0)

    /** Порядок рядов для правки: показанные, но без ряда цифр (он один на все формы). */
    private fun order(shown: List<List<Key>>) = shown.drop(fixedRows()).map { row -> row.map { it.src } }

    /** Правка текущей формы с полным порядком рядов: без него не понять, что с чем меняется. */
    private fun ensure(): FormEdit {
        val e = forms[form]
        if (e != null && e.rows.isNotEmpty()) return e
        val made = StyleApply.editing(baseLayout(), e ?: FormEdit())
        forms[form] = made
        return made
    }

    private fun rebuild() {
        val shown = StyleApply.apply(baseLayout(), forms[form] ?: FormEdit())
        units = shown.units
        rows = shown.rows
        flat = rows.flatten()
        rowOf = ArrayList<Int>(flat.size).also { list ->
            rows.forEachIndexed { ri, row -> repeat(row.size) { list.add(ri) } }
        }
        selected = -1
        boxes.clear()
        requestLayout()
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), ((rows.size.coerceAtLeast(1)) * ROW_DP * d).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        boxes.clear()
    }

    private fun place() {
        boxes.clear()
        if (rows.isEmpty() || width == 0 || height == 0) return
        val rowH = height / rows.size.toFloat()
        val pitch = width / units
        val gap = 2 * d
        for ((ri, row) in rows.withIndex()) {
            val sum = row.sumOf { it.width.toDouble() }.toFloat()
            var x = (units - sum) / 2f * pitch
            for (k in row) {
                val kw = k.width * pitch
                boxes.add(RectF(x + gap, ri * rowH + gap, x + kw - gap, (ri + 1) * rowH - gap))
                x += kw
            }
        }
    }

    private fun keyAt(x: Float, y: Float): Key? {
        if (boxes.size != flat.size) place()
        for ((i, r) in boxes.withIndex()) if (x >= r.left && x < r.right && y >= r.top && y < r.bottom) return flat[i]
        return null
    }

    // ================= рисование =================

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        place()
        val rowH = if (rows.isEmpty()) 0f else height / rows.size.toFloat()
        val fixed = fixedRows()
        for ((i, k) in flat.withIndex()) {
            val r = boxes.getOrNull(i) ?: continue
            val body = k.kind == KeyKind.LETTER || k.kind == KeyKind.CHAR || k.kind == KeyKind.SPACE
            // Ряд цифр не правится — показываем его бледнее: он есть, но клавиши здесь не трогаются.
            val locked = (rowOf.getOrNull(i) ?: 0) < fixed
            if (theme.shadow != 0) {
                fill.color = theme.shadow
                c.drawRoundRect(r.left, r.top + d, r.right, r.bottom + d, 6 * d, 6 * d, fill)
            }
            fill.color = if (body) theme.key else theme.fn
            if (locked) fill.alpha = LOCKED_ALPHA
            c.drawRoundRect(r, 6 * d, 6 * d, fill)
            fill.alpha = 255
            if (i == selected) {
                stroke.color = accent
                stroke.strokeWidth = 2 * d
                c.drawRoundRect(r, 6 * d, 6 * d, stroke)
            }
            val label = shownLabel(k)
            if (label.isNotEmpty()) {
                text.color = if (i == selected) accent else theme.text
                if (locked) text.alpha = LOCKED_ALPHA
                fitLabel(label, r, rowH)
                c.drawText(label, r.centerX(), r.centerY() - (text.descent() + text.ascent()) / 2, text)
                text.alpha = 255
            }
        }
    }

    /**
     * Кегль подписи — как на клавиатуре: буква крупно, служебная надпись («123», «Готово», язык) мельче
     * и с подгонкой по ширине места. Без подгонки длинное слово действия вылезло бы за клавишу, а именно
     * из-за подписи редактор раньше и выглядел иначе, чем клавиатура.
     */
    private fun fitLabel(label: String, r: RectF, rowH: Float) {
        text.textSize = if (label.length > 1) minOf(rowH * 0.34f, 15 * d) else minOf(rowH * 0.52f, 17 * d)
        val maxW = r.width() - 6 * d
        val w = text.measureText(label)
        if (w > maxW && w > 0f) text.textSize = maxOf(minOf(rowH * 0.2f, 9 * d), text.textSize * maxW / w)
    }

    // ================= касания =================

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // В прокрутке настроек вертикальный жест уводил бы нажатие в скролл — здесь оно наше.
                parent?.requestDisallowInterceptTouchEvent(true)
                held = false
                downKey = keyAt(e.x, e.y)
                downX = e.x; downY = e.y
                if (downKey != null) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!held && downKey != null &&
                    (kotlin.math.abs(e.x - downX) > slop || kotlin.math.abs(e.y - downY) > slop)) {
                    removeCallbacks(longPress)
                    downKey = null
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                val k = downKey
                downKey = null
                if (!held && k != null && keyAt(e.x, e.y) === k) tap(k)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                downKey = null
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    private fun tap(k: Key) {
        val i = flat.indexOfFirst { it === k }
        if (i < 0) return
        // Ряд цифр не правится: он включается настройкой и общий для всех форм стиля.
        if ((rowOf.getOrNull(i) ?: return) < fixedRows()) return
        val prev = selected
        if (prev >= 0 && prev != i) { swapAt(prev, i); return }
        selected = if (prev == i) -1 else i
        invalidate()
    }

    /**
     * Обмен двух клавиш: ширина едет вместе с клавишей (см. [StyleApply]).
     *
     * Между рядами меняются не все: нижний ряд держим вместе, потому что в нём пробел — единственная
     * гибкая клавиша. Стоило пробелу уехать в буквы, как на его широком месте оказывалась буква,
     * а сам он получал ширину чужой клавиши, и раскладка выглядела сломанной. Исключение — «.» и «,»
     * ([freeSymbolKey]): за ними ничего не закреплено, и владелец вправе унести их в любой ряд.
     */
    private fun swapAt(a: Int, b: Int) {
        val ra = rowOf.getOrNull(a) ?: return
        val rb = rowOf.getOrNull(b) ?: return
        if (ra !in rows.indices || rb !in rows.indices) return
        if (ra < fixedRows() || rb < fixedRows()) return
        val bottom = rows.lastIndex
        if (ra != rb && (ra == bottom || rb == bottom) &&
            !freeSymbolKey(flat[a]) && !freeSymbolKey(flat[b])) return
        val startA = rowOf.indexOf(ra)
        val startB = rowOf.indexOf(rb)
        val ia = a - startA
        val ib = b - startB
        val codes = rows.map { row -> row.map { it.src }.toMutableList() }
        if (ia !in codes[ra].indices || ib !in codes[rb].indices) return
        val t = codes[ra][ia]
        codes[ra][ia] = codes[rb][ib]
        codes[rb][ib] = t
        // Ряд цифр в правку не входит: его показывает настройка, и она же решает, быть ему или нет.
        forms[form] = FormEdit(codes.drop(fixedRows()).map { it.toList() }, forms[form]?.rename ?: emptyMap())
        rebuild()
        onChange?.invoke()
    }

    private companion object {
        const val ROW_DP = 46
        /** Бледнее — ряд, который показан, но не правится (ряд цифр). */
        const val LOCKED_ALPHA = 110
    }
}
