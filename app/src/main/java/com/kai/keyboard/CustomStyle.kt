package com.kai.keyboard

/**
 * Правка одной формы раскладки: порядок клавиш по рядам и новые символы на клавишах.
 *
 * Клавиша узнаётся по [Key.src] — коду, который был у неё во встроенной раскладке. По коду, а не по
 * позиции: состав рядов зависит от настроек (ряд цифр, 🌐, 📋), а код клавиши переживает такие сдвиги,
 * и правка остаётся на своём месте.
 */
data class FormEdit(
    /** Ряды как списки кодов клавиш основы. Пустой список — ряд как в основе. */
    val rows: List<List<Int>> = emptyList(),
    /** Код клавиши в основе → символ, который она теперь печатает. */
    val rename: Map<Int, String> = emptyMap(),
) {
    val isEmpty: Boolean get() = rows.isEmpty() && rename.isEmpty()
}

/**
 * Свой стиль — это встроенная раскладка ([base]) с правками, а не самостоятельная сетка.
 *
 * Ширины клавиш, служебные клавиши (⇧ ⌫ ⏎ пробел 🌐) и попапы остаются от основы, поэтому правка
 * физически не может нарушить сумму ширин в ряду и не может выкинуть нужную клавишу: меняются только
 * порядок клавиш в ряду и символ на буквенной/символьной клавише. Так же не может и «стиль из файла»
 * принести раскладку, которой клавиатура не ждёт (см. инвариант про внешний вход).
 */
data class CustomStyle(
    val id: String,
    val title: String,
    /** Встроенный стиль-основа: 0, 1 или 2 (см. [Prefs.styleIndex]). */
    val base: Int = 2,
    /** Правки по формам: [RU], [EN], [S1], [S2]. */
    val forms: Map<String, FormEdit> = emptyMap(),
) {
    val alt: Boolean get() = base >= 1
    val style3: Boolean get() = base == 2

    fun form(key: String): FormEdit = forms[key] ?: FormEdit()

    /** Правка одной формы; пустая правка не хранится (форма остаётся как в основе). */
    fun with(key: String, edit: FormEdit): CustomStyle =
        if (edit.isEmpty) copy(forms = forms - key) else copy(forms = forms + (key to edit))

    companion object {
        const val RU = "ru"
        const val EN = "en"
        /** Первая страница символов (та, что по «123»). */
        const val S1 = "s1"
        /** Вторая страница символов («?123» → «#+=»). */
        const val S2 = "s2"
        val FORMS = listOf(RU, EN, S1, S2)
        /**
         * Сколько стилей встроено: столько же карточек идёт первыми в списке. Нумерация своих стилей
         * начинается сразу за ними — иначе первый свой стиль назывался бы «Стиль 1», как встроенный.
         */
        const val BUILTIN = 3
        /** Сколько своих стилей можно завести: список в настройках должен оставаться списком. */
        const val MAX = 6
        const val MAX_TITLE = 24
    }
}

/**
 * Свой стиль в SharedPreferences — обычным текстом: строки по элементу, разбор терпимый к мусору.
 * Никакого JSON: и хранение, и разбор проверяются юнит-тестами без Android.
 */
object StyleStore {
    private const val HEADER = "KAI-STYLE 1"
    /** Сколько строк и кодов принимаем от одной формы (с запасом к любой раскладке). */
    private const val ROWS = 6
    private const val CODES = 24
    /** Больше этого из настроек не читаем: стиль — это килобайты, а не мегабайты. */
    const val MAX_RAW = 60_000
    private val ID_RE = Regex("[a-z0-9]{1,16}")

    fun encode(list: List<CustomStyle>): String = buildString {
        append(HEADER).append('\n')
        for (s in list.take(CustomStyle.MAX)) {
            if (!ID_RE.matches(s.id)) continue
            append("s=").append(s.id).append('\t').append(s.base.coerceIn(0, 2))
                .append('\t').append(esc(s.title)).append('\n')
            for (f in CustomStyle.FORMS) {
                val e = s.forms[f] ?: continue
                if (e.rows.isNotEmpty()) {
                    append("o=").append(f).append('|').append(e.rows.take(ROWS).joinToString(";") { row ->
                        row.take(CODES).joinToString(",")
                    }).append('\n')
                }
                // Символ переименования — кодом: на клавишу могут назначить и «;», и «|», и «=».
                if (e.rename.isNotEmpty()) {
                    append("x=").append(f).append('|').append(e.rename.entries.take(ROWS * CODES).joinToString(";") {
                        it.key.toString() + "=" + (it.value.firstOrNull()?.code ?: 0)
                    }).append('\n')
                }
            }
        }
    }

    fun decode(raw: String): List<CustomStyle> {
        if (raw.isBlank() || raw.length > MAX_RAW) return emptyList()
        val lines = raw.split('\n')
        if (lines.firstOrNull()?.trim() != HEADER) return emptyList()
        val out = ArrayList<CustomStyle>()
        var cur: CustomStyle? = null
        for (line in lines.drop(1)) {
            val t = line.trim()
            when {
                t.startsWith("s=") -> {
                    cur?.let { out.add(it) }
                    cur = parseStyle(t.substring(2))
                    if (out.size >= CustomStyle.MAX) break
                }
                t.startsWith("o=") || t.startsWith("x=") -> {
                    val c = cur ?: continue
                    val p = t.substring(2).split('|', limit = 2)
                    val f = p.getOrNull(0).orEmpty()
                    if (f !in CustomStyle.FORMS) continue
                    val body = p.getOrNull(1).orEmpty()
                    val e = c.form(f)
                    cur = if (t.startsWith("o=")) c.with(f, e.copy(rows = parseRows(body)))
                    else c.with(f, e.copy(rename = parseRename(body)))
                }
            }
        }
        cur?.let { out.add(it) }
        return out.take(CustomStyle.MAX)
    }

    private fun parseStyle(s: String): CustomStyle? {
        val p = s.split('\t')
        val id = p.getOrNull(0).orEmpty()
        if (!ID_RE.matches(id)) return null
        val base = p.getOrNull(1)?.trim()?.toIntOrNull()?.coerceIn(0, 2) ?: 2
        val title = unesc(p.getOrNull(2).orEmpty()).trim().take(CustomStyle.MAX_TITLE)
        return CustomStyle(id, title.ifEmpty { "Стиль" }, base)
    }

    private fun parseRows(s: String): List<List<Int>> = s.split(';').take(ROWS).mapNotNull { row ->
        row.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it != 0 }.take(CODES).ifEmpty { null }
    }

    private fun parseRename(s: String): Map<Int, String> = s.split(';').take(ROWS * CODES).mapNotNull { pair ->
        val i = pair.indexOf('=')
        if (i <= 0) return@mapNotNull null
        val from = pair.substring(0, i).trim().toIntOrNull() ?: return@mapNotNull null
        val to = pair.substring(i + 1).trim().toIntOrNull() ?: return@mapNotNull null
        // Печатать можно только видимый символ: управляющие коды ломали бы ввод.
        if (to > 0xFFFF || !printable(to.toChar())) return@mapNotNull null
        from to to.toChar().toString()
    }.toMap()

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun unesc(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                i++
                out.append(when (s[i]) { 't' -> '\t'; 'n' -> '\n'; 'r' -> '\r'; else -> s[i] })
            } else out.append(c)
            i++
        }
        return out.toString()
    }
}

/**
 * Можно ли назначить клавише этот символ. Печатать можно ровно один видимый символ: управляющие коды
 * (пробел тоже — он сломал бы разбиение на слова), суррогатные половины и «ничего» не годятся.
 * Правило одно на всех: им пользуются и запись в настройки, и применение стиля, и редактор.
 */
fun printable(c: Char): Boolean = c > ' ' && c !in '\uD800'..'\uDFFF'

/** То же для строки из поля ввода: null — вернуть встроенный символ. */
fun printableChar(s: String?): Char? = s?.trim()?.takeIf { it.length == 1 }?.get(0)?.takeIf { printable(it) }

/**
 * Клавиша нижнего ряда, которой можно уйти в другой ряд (и встать в нижний): «.» и «,». Роль у них одна —
 * напечатать знак, ширина у всех обычная, поэтому переезд ничего не ломает. Остальные клавиши нижнего
 * ряда ходят только внутри него: там пробел и служебные «123», 🌐, 📋, ⏎.
 */
fun freeSymbolKey(k: Key): Boolean =
    k.kind == KeyKind.CHAR && (k.label == "," || k.label == ".")

/**
 * Применение своего стиля к готовой раскладке. Ничего не создаёт и не удаляет: только порядок клавиш
 * в ряду и символ на клавише. Любая неожиданность (правка от другой версии, чужой мусор) — возвращаем
 * раскладку как есть: клавиатура обязана открыться в любом случае.
 */object StyleApply {
    /** Столько рядов правят редактор и стиль: у букв это четыре ряда без ряда цифр. */
    const val ROW_COUNT = 4
    /** Меньше этого пробел не оставляем: правка, которая его съела, отменяется для этого ряда. */
    private const val MIN_SPACE = 1f

    fun apply(layout: KbLayout, style: CustomStyle?, form: String): KbLayout =
        if (style == null) layout else apply(layout, style.form(form))

    fun apply(layout: KbLayout, edit: FormEdit): KbLayout {
        if (edit.isEmpty) return layout
        return try {
            val rows = layout.rows
            // Ряды правки считаем от нижнего края: сверху может появиться ряд цифр, и тогда всё сдвигается.
            val from = (rows.size - edit.rows.size).coerceAtLeast(0)
            // Клавиша ищется по всей раскладке, а не только в своём ряду: менять можно клавиши из разных
            // рядов, и тогда в ряду оказывается код из другого ряда.
            val bySrc = HashMap<Int, Key>()
            for (row in rows) for (k in row) bySrc.getOrPut(k.src) { k }
            // Пробел живёт только в нижнем ряду. Правка, которая его оттуда унесла, убирается из верхних
            // рядов целиком: иначе буква переехала бы в нижний ряд, а пробел пропал бы совсем — раскладка
            // без пробела хуже, чем не применённая правка. Ряд с пробелом после такой чистки не сходится
            // по числу клавиш, и [reorder] возвращает его как в основе — то есть меняются оба ряда сразу.
            val space = rows.lastOrNull()?.firstOrNull { it.kind == KeyKind.SPACE }?.src
            val orders = edit.rows.mapIndexed { i, order ->
                if (space == null || from + i == rows.lastIndex) order else order.filter { it != space }
            }
            // Все коды, названные в правке: клавиша, названная в другом ряду, из своего уезжает.
            val named = HashSet<Int>()
            for (order in orders) named.addAll(order)
            KbLayout(layout.mode, rows.mapIndexed { i, row ->
                val order = orders.getOrNull(i - from)
                (if (order == null) row
                 else reorder(row, order, bySrc, named, layout.units, allowSpace = i == rows.lastIndex))
                    .map { rename(it, edit.rename) }
            }, layout.units)
        } catch (e: Exception) {
            layout
        }
    }

    /**
     * Порядок клавиш одного ряда. Клавиши, которых в правке нет (🌐 и 📋 включают позже, цифры — отдельным
     * рядом), остаются на своём месте: их место считается по доле в основе, а не «в конец ряда».
     *
     * @param allowSpace это нижний ряд. Только в нём может стоять пробел: он забирает остаток ряда, и в
     *   буквах съел бы ширину соседей. Правка с пробелом не в нижнем ряду (сохранённая до этого правила
     *   или приехавшая в файле переноса) для этого ряда отменяется — ряд остаётся как в основе.
     */
    private fun reorder(row: List<Key>, order: List<Int>, bySrc: Map<Int, Key>, named: Set<Int>,
                        units: Float, allowSpace: Boolean): List<Key> {
        if (row.isEmpty() || order.isEmpty()) return row
        val placed = ArrayList<Key>(row.size)
        val used = HashSet<Int>()
        for (code in order) {
            if (code in used) continue
            val k = row.firstOrNull { it.src == code } ?: bySrc[code] ?: continue
            used.add(code)
            placed.add(k)
        }
        val scale = order.size.toFloat() / row.size
        val items = ArrayList<Pair<Float, Key>>(row.size)
        placed.forEachIndexed { i, k -> items.add(i.toFloat() to k) }
        for ((i, k) in row.withIndex()) {
            if (k.src !in used && k.src !in named) items.add(i * scale + 0.5f to k)
        }
        val sorted = items.sortedBy { it.first }.map { it.second }
        // Клавиши разъехались (правка от другой версии, чужой мусор) — ряд оставляем как был: сумму ширин
        // и наличие клавиш важнее правки.
        if (sorted.size != row.size) return row
        // Пробел — только в нижнем ряду (см. [allowSpace]). Правка, которая его оттуда унесла, отменяется:
        // иначе на его широком месте стояла бы буква, а пробел получал бы чужую ширину.
        if (!allowSpace && sorted.any { it.kind == KeyKind.SPACE }) return row
        return sized(sorted, row, units)
    }

    /**
     * Ширины после перестановки. Ширина — свойство клавиши, а не места: ⇧ ⌫ ⏎ 🌐 📋 «123» имеют свою,
     * и клавиша, приехавшая из другого ряда, приносит сюда свою же.
     *
     * Пробел — единственная гибкая клавиша: он забирает остаток ряда (units минус ширины остальных).
     * Раньше ширины раздавались по позициям, и этого хватало, пока состав ряда не менялся: стоило включить
     * или выключить 🌐 или 📋, как пробел вставал на чужую позицию и получал её ширину, а в его широкую
     * клетку вставала другая клавиша — на экране узкий пробел и пустой широкий блок.
     *
     * Ряд без пробела (буквы, символы) ширины берёт по позициям — там менять нечего, все клавиши одной ширины.
     */
    private fun sized(sorted: List<Key>, row: List<Key>, units: Float): List<Key> {
        val space = sorted.firstOrNull { it.kind == KeyKind.SPACE } ?: return byPlace(sorted, row)
        val fixed = sorted.filter { it !== space }.sumOf { it.width.toDouble() }.toFloat()
        val w = units - fixed
        // Пробелу не осталось места: правку для этого ряда не применяем — пробел важнее перестановки.
        if (w < MIN_SPACE) return row
        return sorted.map { if (it === space) withWidth(it, w) else it }
    }

    /** Ширины по позициям — для рядов без гибкой клавиши: сумма ширин при этом не меняется. */
    private fun byPlace(sorted: List<Key>, row: List<Key>): List<Key> =
        sorted.mapIndexed { i, k -> withWidth(k, row[i].width) }

    private fun withWidth(k: Key, w: Float): Key =
        if (k.width == w) k else Key(k.label, k.code, k.kind, w, k.popup, k.src)

    /**
     * Новый символ на клавише. Попап сбрасываем: он принадлежал прежнему символу (ё, цифры, скобки),
     * и «чужое» долгое нажатие было бы загадкой.
     */
    private fun rename(k: Key, map: Map<Int, String>): Key {
        val s = map[k.src] ?: return k
        if (s.length != 1) return k
        if (k.kind != KeyKind.LETTER && k.kind != KeyKind.CHAR) return k
        if (k.label.length != 1) return k
        val c = s[0]
        if (!printable(c)) return k
        if (c == k.label[0]) return k
        return Key(c.toString(), c.code, k.kind, k.width, emptyList(), k.src)
    }

    /**
     * Правка с явными порядками всех рядов — то, с чем работает визуальный редактор: переставлять
     * клавиши можно, только зная полный порядок ряда.
     */
    fun editing(layout: KbLayout, edit: FormEdit): FormEdit {
        if (edit.rows.isNotEmpty()) return edit
        val shown = apply(layout, FormEdit(rename = edit.rename))
        val from = (shown.rows.size - ROW_COUNT).coerceAtLeast(0)
        val rows = shown.rows.drop(from).map { row -> row.map { it.src } }
        return FormEdit(rows, edit.rename)
    }
}
