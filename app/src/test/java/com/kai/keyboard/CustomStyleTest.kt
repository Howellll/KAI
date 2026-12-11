package com.kai.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomStyleTest {

    // ================= правка раскладки =================

    private fun ru() = Layouts.letters(Langs.RU, false, globe = true)

    private fun sum(row: List<Key>) = row.sumOf { it.width.toDouble() }.toFloat()

    private fun KbLayout.find(src: Int) = keys.first { it.src == src }

    /** Правка без перестановок ничего не меняет — и не копирует раскладку зря. */
    @Test
    fun emptyEditKeepsLayout() {
        val l = ru()
        assertTrue(l === StyleApply.apply(l, FormEdit()))
        assertTrue(l === StyleApply.apply(l, CustomStyle("s1", "x", 2), CustomStyle.RU))
    }

    /** Перестановка меняет порядок внутри ряда, но не набор клавиш и не ширины. */
    @Test
    fun swapKeepsKeysAndWidths() {
        val l = ru()
        val full = StyleApply.editing(l, FormEdit())
        val order = full.rows[0].reversed()
        val out = StyleApply.apply(l, FormEdit(rows = listOf(order) + full.rows.drop(1)))
        // ряд 0 — верхний: переставлен, остальные как были
        assertEquals(order, out.rows[0].map { it.src })
        for ((a, b) in l.rows.zip(out.rows)) {
            assertEquals(a.map { it.src }.toSet(), b.map { it.src }.toSet())
            assertEquals(l.units, sum(b), 0.01f)
        }
        // соседние ряды не тронуты
        assertEquals(l.rows[1].map { it.src }, out.rows[1].map { it.src })
    }

    /** Правка считается от нижнего края: с рядом цифр все четыре ряда правок всё равно попадают в свои ряды. */
    @Test
    fun editIgnoresNumberRow() {
        val withDigits = Layouts.letters(Langs.RU, true, numberRow = true)
        assertEquals(5, withDigits.rows.size)
        val edit = StyleApply.editing(withDigits, FormEdit())
        assertEquals(StyleApply.ROW_COUNT, edit.rows.size)
        // тот же порядок рядов, что и у раскладки без цифр (с тем же alt): ряд цифр в правку не входит
        assertEquals(StyleApply.editing(Layouts.letters(Langs.RU, true), FormEdit()).rows, edit.rows)
        // переставляем верхний ряд букв (он второй в раскладке с цифрами)
        val order = edit.rows[0].reversed()
        val out = StyleApply.apply(withDigits, FormEdit(rows = listOf(order) + edit.rows.drop(1)))
        assertEquals(withDigits.rows[0].map { it.src }, out.rows[0].map { it.src })
        assertEquals(order, out.rows[1].map { it.src })
    }

    /** Новый символ: клавиша печатает его, попап прежнего символа сброшен. */
    @Test
    fun renameChangesSymbol() {
        val l = ru()
        val edit = FormEdit(rename = mapOf('й'.code to "ф"))
        val out = StyleApply.apply(l, edit)
        val k = out.find('й'.code)
        assertEquals("ф", k.label)
        assertEquals('ф'.code, k.code)
        assertTrue(k.popup.isEmpty())
        // остальные клавиши как были
        assertEquals("ц", out.find('ц'.code).label)
    }

    /** Переименование служебной клавиши и не-символ не применяются: клавиатура должна остаться рабочей. */
    @Test
    fun renameRejectsUnsafe() {
        val l = ru()
        for (bad in listOf("ab", " ", "\n", "")) {
            val out = StyleApply.apply(l, FormEdit(rename = mapOf('й'.code to bad)))
            assertEquals("й", out.find('й'.code).label)
        }
        val shift = l.keys.first { it.code == Code.SHIFT }
        val out = StyleApply.apply(l, FormEdit(rename = mapOf(Code.SHIFT to "x")))
        assertEquals(shift.label, out.keys.first { it.src == Code.SHIFT }.label)
        // тот же символ — клавиша и попап остаются прежними
        val same = StyleApply.apply(l, FormEdit(rename = mapOf('й'.code to "й"))).find('й'.code)
        assertEquals("й", same.label)
        assertEquals(l.find('й'.code).popup, same.popup)
    }

    /** Мусор от другой версии не ломает раскладку: неизвестные коды, лишние ряды, отрицательные. */
    @Test
    fun garbageEditIsSafe() {
        val l = ru()
        val cases = listOf(
            FormEdit(rows = listOf(listOf(999_999, -50, 0))),
            FormEdit(rows = List(9) { listOf(1, 2, 3) }),
            FormEdit(rows = listOf(emptyList())),
            FormEdit(rows = listOf(List(60) { it }), rename = mapOf(-1 to "x", 999_999 to "y")),
        )
        for (e in cases) {
            val out = StyleApply.apply(l, e)
            assertEquals(l.units, out.units, 0.01f)
            assertEquals(l.keys.size, out.keys.size)
            for (r in out.rows) assertEquals(l.units, sum(r), 0.01f)
            assertTrue(out.keys.all { it.label.isNotEmpty() && it.width > 0f })
        }
    }

    /**
     * Обмен клавиш из разных рядов: символ переезжает, ширина остаётся у клавиши. Пробел — единственная
     * гибкая клавиша: он забирает остаток ряда, поэтому сумма ширин ряда по-прежнему units.
     */
    @Test
    fun swapAcrossRowsKeepsWidths() {
        val l = ru()
        val full = StyleApply.editing(l, FormEdit())
        val rows = full.rows.map { it.toMutableList() }
        // буква из верхнего ряда меняется местами с клавишей «123» из нижнего
        val top = rows[0][3]
        val bottom = rows[3][0]
        rows[0][3] = bottom
        rows[3][0] = top
        val out = StyleApply.apply(l, FormEdit(rows = rows))
        // набор клавиш и порядок — как в правке
        assertEquals(rows.map { it.toList() }, out.rows.map { row -> row.map { it.src } })
        assertEquals(l.keys.size, out.keys.size)
        for ((a, b) in l.rows.zip(out.rows)) assertEquals(l.units, sum(b), 0.01f)
        // буква в нижнем ряду сохранила свою ширину, а в верхнем — ширину места: там гибкой клавиши нет
        assertEquals(l.rows[0][3].width, out.rows[3][0].width, 0.001f)
        assertEquals(l.rows[0][3].width, out.rows[0][3].width, 0.001f)
        // разницу забрал пробел: он и есть остаток ряда
        val space = out.rows[3].first { it.kind == KeyKind.SPACE }
        val base = l.rows[3].first { it.kind == KeyKind.SPACE }
        assertEquals(base.width + l.rows[3][0].width - l.rows[0][3].width, space.width, 0.001f)
    }

    /**
     * 🌐 включают и выключают настройкой, и состав нижнего ряда от этого меняется. Правка, снятая при одной
     * сетке, не должна съедать пробел на другой: он остаётся самой широкой клавишей ряда, а не получает
     * ширину чужой позиции (владелец видел «узкий пробел и пустой широкий блок»).
     */
    @Test
    fun editSurvivesLangKeyToggle() {
        val clip = settings(clipboard = true, clipBottomKey = true)
        val on = LayoutFor.letters(Langs.RU, clip)
        val off = LayoutFor.letters(Langs.RU, clip.copy(langSwipe = true))
        assertTrue(on.keys.any { it.code == Code.LANG })
        assertFalse(off.keys.any { it.code == Code.LANG })
        // правка, снятая на одной сетке (со сдвигом нижнего ряда), встаёт на другую
        for ((a, b) in listOf(on to off, off to on)) {
            val base = StyleApply.editing(a, FormEdit()).rows
            val moved = base.dropLast(1) + listOf(base.last().let { r -> r.drop(2) + r.take(2) })
            val out = StyleApply.apply(b, FormEdit(moved))
            assertEquals(b.units, sum(out.rows.last()), 0.01f)
            val space = out.rows.last().first { it.kind == KeyKind.SPACE }
            assertEquals(space, out.rows.last().maxByOrNull { it.width })
            assertEquals(b.find(Code.SPACE).width, space.width, 0.001f)
        }
    }

    /**
     * Ровно тот случай, что видел владелец: правка снята при одной сетке (🌐 включён), а применяется к другой
     * (🌐 выключен настройкой свайпа). Порядок клавиш остаётся правкой, а ширины — свои: пробел остаётся
     * широким, точка не раздувается. Раньше ширины раздавались по позициям, и в широкую клетку вставала чужая.
     */
    @Test
    fun editKeepsKeyWidthsWhenCompositionChanges() {
        val clip = settings(clipboard = true, clipBottomKey = true)
        val on = LayoutFor.letters(Langs.RU, clip)
        val off = LayoutFor.letters(Langs.RU, clip.copy(langSwipe = true))
        for ((a, b) in listOf(on to off, off to on)) {
            val moved = StyleApply.editing(a, FormEdit()).rows
            val out = StyleApply.apply(b, FormEdit(moved))
            // каждая клавиша основы на месте со своей шириной: правка — про порядок, а не про ширины
            for (k in b.rows.last()) {
                val o = out.rows.last().first { it.src == k.src }
                assertEquals(k.width, o.width, 0.001f)
            }
            assertEquals(b.units, sum(out.rows.last()), 0.01f)
            // и наоборот: порядок названных клавиш — из правки (не названные основой остаются на своих местах)
            val outSrcs = out.rows.last().map { it.src }
            assertEquals(moved.last().filter { it in outSrcs }, outSrcs.filter { it in moved.last() })
        }
    }

    /** Правка, названная частично: клавиши, которых в ней нет, не исчезают и встают по своим долям. */
    @Test
    fun partialOrderKeepsOmittedKeys() {
        val l = ru()
        val full = StyleApply.editing(l, FormEdit())
        // названы только три последние клавиши верхнего ряда
        val order = full.rows[0].takeLast(3)
        val out = StyleApply.apply(l, FormEdit(rows = listOf(order) + full.rows.drop(1)))
        assertEquals(l.rows[0].size, out.rows[0].size)
        assertEquals(l.rows[0].map { it.src }.toSet(), out.rows[0].map { it.src }.toSet())
        assertEquals(l.units, sum(out.rows[0]), 0.01f)
    }

    /** Символьные формы: своя правка и свои клавиши, служебные остаются. */
    @Test
    fun symbolsFormsApply() {
        for (page2 in listOf(false, true)) {
            for (alt in listOf(false, true)) {
                val l = Layouts.symbols(Langs.RU, page2, alt)
                val form = if (page2) CustomStyle.S2 else CustomStyle.S1
                val full = StyleApply.editing(l, FormEdit())
                val order = full.rows[0].reversed()
                val st = CustomStyle("s1", "x", 2,
                    mapOf(form to FormEdit(listOf(order) + full.rows.drop(1))))
                val out = StyleApply.apply(l, st, form)
                assertEquals(order, out.rows[0].map { it.src })
                for (r in out.rows) assertEquals(l.units, sum(r), 0.01f)
                // другая форма тот же стиль не трогает
                val other = if (page2) CustomStyle.S1 else CustomStyle.S2
                assertTrue(l === StyleApply.apply(l, st, other))
            }
        }
    }

    /** Редактор работает с полным порядком рядов: иначе не понять, что с чем меняется. */
    @Test
    fun editingGivesFullOrder() {
        val l = ru()
        val e = StyleApply.editing(l, FormEdit())
        assertEquals(StyleApply.ROW_COUNT, e.rows.size)
        assertEquals(l.rows.map { row -> row.map { it.src } }, e.rows)
        // повторно — как есть, без пересчёта
        assertTrue(e === StyleApply.editing(l, e))
        // символы сохраняются вместе с порядком
        val withRename = StyleApply.editing(l, FormEdit(rename = mapOf('й'.code to "ф")))
        assertEquals("ф", withRename.rename['й'.code])
    }

    @Test
    fun styleAltAndStyle3() {
        assertFalse(CustomStyle("s", "x", 0).alt)
        assertFalse(CustomStyle("s", "x", 0).style3)
        assertTrue(CustomStyle("s", "x", 1).alt)
        assertFalse(CustomStyle("s", "x", 1).style3)
        assertTrue(CustomStyle("s", "x", 2).style3)
    }

    /** Пустая правка не хранится: форма остаётся как в основе. */
    @Test
    fun withDropsEmptyForm() {
        val st = CustomStyle("s1", "x").with(CustomStyle.RU, FormEdit())
        assertTrue(st.forms.isEmpty())
        val kept = st.with(CustomStyle.RU, FormEdit(rename = mapOf('й'.code to "ф")))
        assertEquals(1, kept.forms.size)
        assertEquals(FormEdit(), st.form(CustomStyle.EN))
        assertEquals(kept.forms[CustomStyle.RU], kept.form(CustomStyle.RU))
    }

    // ================= хранение =================

    private fun sample() = listOf(
        CustomStyle("s1", "Мой стиль", 1, mapOf(
            CustomStyle.RU to FormEdit(listOf(listOf('й'.code, 'ц'.code)), mapOf('й'.code to "ф", 'я'.code to ";")),
        )),
        CustomStyle("s2", "Стиль 2", 0),
        CustomStyle("s3", "Третий", 2, mapOf(
            CustomStyle.S1 to FormEdit(rows = listOf(listOf(1, 2, 3))),
            CustomStyle.S2 to FormEdit(rename = mapOf('['.code to "{")),
        )),
    )

    @Test
    fun storeRoundTrip() {
        val list = sample()
        assertEquals(list, StyleStore.decode(StyleStore.encode(list)))
    }

    /** Название — свободный текст: табуляции, переводы строк и обратные слэши не должны ломать разбор. */
    @Test
    fun storeEscapesTitle() {
        val odd = listOf(CustomStyle("s1", "a\tb\nc\\d\r=e|f", 2))
        val out = StyleStore.decode(StyleStore.encode(odd))
        assertEquals(1, out.size)
        assertEquals("a\tb\nc\\d\r=e|f", out[0].title)
        assertEquals(2, out[0].base)
    }

    /** Символ может быть любым печатным — и тем, что совпадает с разделителями записи. */
    @Test
    fun storeKeepsSeparatorSymbols() {
        val syms = listOf(";", "|", "=", "\\", "№", "ж", "₽")
        for (s in syms) {
            val list = listOf(CustomStyle("s1", "x", 2, mapOf(
                CustomStyle.RU to FormEdit(rename = mapOf('й'.code to s)))))
            val out = StyleStore.decode(StyleStore.encode(list))
            assertEquals(s, out[0].form(CustomStyle.RU).rename['й'.code])
        }
    }

    /** Пробел и управляющие символы клавише не назначаются: они ломают разбиение на слова и ввод. */
    @Test
    fun printableRejectsInvisible() {
        for (bad in listOf(" ", "\t", "\n", "\r", "", "ab", "\u0000", "\uD800", "😀")) {
            assertFalse(bad, printableChar(bad) != null)
            val l = ru()
            val out = StyleApply.apply(l, FormEdit(rename = mapOf('й'.code to bad)))
            assertEquals(bad, "й", out.find('й'.code).label)
        }
        // символ — ровно одна единица UTF-16: эмодзи из двух не назначается (в настройках хранится код символа)
        for (good in listOf("ф", ";", "№", "₽", "ж")) assertEquals(good, printableChar(good), good[0])
        // в настройках такие символы тоже не сохраняются
        val st = listOf(CustomStyle("s1", "x", 2, mapOf(
            CustomStyle.RU to FormEdit(rename = mapOf('й'.code to " ", 'ц'.code to "\n", 'у'.code to "я")))))
        val back = StyleStore.decode(StyleStore.encode(st)).single()
        assertEquals(mapOf('у'.code to "я"), back.form(CustomStyle.RU).rename)
    }

    /** Битый или чужой вход — пустой список, а не падение: стиль читается при каждом открытии клавиатуры. */
    @Test
    fun storeRejectsGarbage() {
        val bad = listOf(
            "",
            "   ",
            "не наш формат",
            "KAI-STYLE 2\ns=s1\t2\tx",
            "KAI-STYLE 1",
            "KAI-STYLE 1\ns=\n",
            "KAI-STYLE 1\ns=ПЛОХОЙ-ID\t2\tx",
            "KAI-STYLE 1\no=ru|1,2,3",
            "KAI-STYLE 1\ns=s1\t2\tx\no=zz|1,2",
            "KAI-STYLE 1\ns=s1\t2\tx\nx=ru|й=999999999",
            "KAI-STYLE 1\ns=s1\t\t\n",
        )
        for (raw in bad) {
            val out = StyleStore.decode(raw)
            // мусор либо отвергнут целиком, либо разобран в годный стиль — но не падает и не отдаёт пустых id
            assertTrue(raw, out.all { it.id.isNotEmpty() && it.base in 0..2 })
            assertTrue(out.size <= CustomStyle.MAX)
        }
        assertEquals(0, StyleStore.decode("KAI-STYLE 1\no=ru|1,2,3").size)
        assertEquals(0, StyleStore.decode("не наш формат").size)
    }

    /** Слишком большая запись не читается: стиль — это килобайты. */
    @Test
    fun storeRejectsHugeInput() {
        val huge = "KAI-STYLE 1\n" + "s=s1\t2\t" + "я".repeat(StyleStore.MAX_RAW) + "\n"
        assertEquals(0, StyleStore.decode(huge).size)
    }

    /** Стилей не больше MAX — и при записи, и при чтении. */
    @Test
    fun storeLimitsCount() {
        val many = (1..CustomStyle.MAX * 2).map { CustomStyle("s$it", "Стиль $it", 2) }
        val out = StyleStore.decode(StyleStore.encode(many))
        assertEquals(CustomStyle.MAX, out.size)
        // лишние отсекаются по порядку
        assertEquals("s1", out.first().id)
    }

    /** Незаконный id не проходит в настройки (он же попадает в ключ состояния). */
    @Test
    fun storeDropsBadIds() {
        val list = listOf(CustomStyle("S 1", "x"), CustomStyle("s1", "ok"))
        val out = StyleStore.decode(StyleStore.encode(list))
        assertEquals(listOf("s1"), out.map { it.id })
    }

    /** Правка, прочитанная из настроек, применима: именно так стиль и попадает на клавиатуру. */
    @Test
    fun storedStyleApplies() {
        val l = ru()
        val full = StyleApply.editing(l, FormEdit())
        // верхний ряд прокручен на одну клавишу, «й» печатает «ф»
        val rows = listOf(full.rows[0].drop(1) + full.rows[0].take(1)) + full.rows.drop(1)
        val st = CustomStyle("s1", "x", 2, mapOf(
            CustomStyle.RU to FormEdit(rows, mapOf('й'.code to "ф"))))
        val back = StyleStore.decode(StyleStore.encode(listOf(st))).single()
        val out = StyleApply.apply(l, back, CustomStyle.RU)
        assertEquals(rows[0], out.rows[0].map { it.src })
        // клавиша узнаётся по src, хотя печатает уже другое
        assertEquals("ф", out.rows[0].first { it.src == 'й'.code }.label)
        for (r in out.rows) assertEquals(out.units, sum(r), 0.01f)
    }

    /** Ограничения на длину названия и на число стилей — те же, что в интерфейсе. */
    @Test
    fun limitsHold() {
        val long = CustomStyle("s1", "я".repeat(80), 2)
        val back = StyleStore.decode(StyleStore.encode(listOf(long))).single()
        assertEquals(CustomStyle.MAX_TITLE, back.title.length)
        assertNull(back.forms[CustomStyle.RU])
        assertTrue(CustomStyle.MAX in 2..10)
    }

    // ================= сетка одна на клавиатуру и редактор =================

    private fun settings(
        alt: Boolean = true, style3: Boolean = true, langSwipe: Boolean = false, symbols: Boolean = false,
        numberRow: Boolean = false, doubles: Boolean = false,
        clipboard: Boolean = false, clipBottomKey: Boolean = false,
    ) = LayoutPrefs(alt, style3, langSwipe, symbols, numberRow, doubles, clipboard, clipBottomKey)

    /** Настройки владельца действительно попадают в сетку — ту самую, что покажет редактор. */
    @Test
    fun layoutPrefsShapeGrid() {
        assertEquals(4, LayoutFor.letters(Langs.RU, settings()).rows.size)
        // ряд цифр — только по настройке
        assertEquals(5, LayoutFor.letters(Langs.RU, settings(numberRow = true)).rows.size)
        // 🌐 есть, пока язык меняется клавишей; свайп по пробелу его убирает
        assertTrue(LayoutFor.letters(Langs.RU, settings()).keys.any { it.code == Code.LANG })
        assertFalse(LayoutFor.letters(Langs.RU, settings(langSwipe = true)).keys.any { it.code == Code.LANG })
        // 📋 в нижнем ряду букв — когда буфер есть И кнопка включена
        val clip = settings(clipboard = true, clipBottomKey = true)
        assertTrue(LayoutFor.letters(Langs.RU, clip).keys.any { it.code == Code.CLIPBOARD })
        assertFalse(LayoutFor.letters(Langs.RU, settings(clipboard = true)).keys.any { it.code == Code.CLIPBOARD })
        assertFalse(LayoutFor.letters(Langs.RU, settings(clipBottomKey = true)).keys.any { it.code == Code.CLIPBOARD })
        // в символах 📋 появляется от одного буфера: кнопка нижнего ряда тут ни при чём
        assertTrue(LayoutFor.symbols(Langs.RU, false, settings(clipboard = true)).keys.any { it.code == Code.CLIPBOARD })
        // нижний ряд всегда собран ровно в units — при любом составе (ряд цифр, 🌐, 📋)
        for (p in listOf(settings(), clip, settings(numberRow = true, langSwipe = true), settings(alt = false, style3 = false))) {
            for (lang in listOf(Langs.RU, Langs.EN)) {
                val l = LayoutFor.letters(lang, p)
                assertEquals(l.units, sum(l.rows.last()), 0.01f)
                // ряд цифр ровно по units: десяток клавиш по unit / 10
                assertEquals(l.units, sum(l.rows.first()), 0.01f)
            }
        }
    }

    /**
     * 📋 отнимает место у пробела: без неё нижний ряд шире, и все его клавиши стоят не там.
     * Ровно это и видел владелец, когда редактор собирал ряд без 📋, — «съехала кнопка пробела».
     */
    @Test
    fun clipboardKeyNarrowsSpace() {
        val withClip = LayoutFor.letters(Langs.RU, settings(clipboard = true, clipBottomKey = true))
        val noClip = LayoutFor.letters(Langs.RU, settings())
        val clipW = withClip.find(Code.CLIPBOARD).width
        assertTrue(clipW > 0f)
        assertEquals(noClip.find(Code.SPACE).width - clipW, withClip.find(Code.SPACE).width, 0.001f)
        assertEquals(withClip.units, sum(withClip.rows.last()), 0.01f)
        assertEquals(noClip.units, sum(noClip.rows.last()), 0.01f)
    }

    /** Редактор правит основу стиля: alt и style3 — из неё, остальное — из настроек владельца. */
    @Test
    fun baseOverridesAltAndStyle3() {
        val p = settings(alt = false, style3 = false)
        // основа 2: 🌐 между точкой и Enter (перед Enter по порядку), как на style3
        val s3 = LayoutFor.letters(Langs.RU, p, base = 2).rows.last()
        assertEquals(Code.LANG, s3[s3.size - 2].code)
        // основа 0: нижний ряд классический — «123», а не «?123»
        val plain = LayoutFor.letters(Langs.RU, p, base = 0)
        assertTrue(plain.keys.any { it.label == "123" })
        assertFalse(plain.keys.any { it.label == "?123" })
        assertTrue(LayoutFor.letters(Langs.RU, p, base = 1).keys.any { it.label == "?123" })
    }

    /**
     * Ряд цифр в правку не входит, поэтому правка, сохранённая при нём, встаёт на те же места
     * и после того, как ряд цифр выключили: она считается от нижнего края.
     */
    @Test
    fun editSurvivesNumberRowToggle() {
        val edit = StyleApply.editing(LayoutFor.letters(Langs.RU, settings(numberRow = true)), FormEdit())
        assertEquals(StyleApply.ROW_COUNT, edit.rows.size)
        val order = edit.rows[0].reversed()
        val e = FormEdit(listOf(order) + edit.rows.drop(1))
        // с рядом цифр переставленный ряд — второй (первый остался цифрами)
        val withDigits = StyleApply.apply(LayoutFor.letters(Langs.RU, settings(numberRow = true)), e)
        assertEquals("1234567890".map { it.toString() }, withDigits.rows[0].map { it.label })
        assertEquals(order, withDigits.rows[1].map { it.src })
        // без ряда цифр — первый
        val plain = StyleApply.apply(LayoutFor.letters(Langs.RU, settings()), e)
        assertEquals(order, plain.rows[0].map { it.src })
        for (r in plain.rows) assertEquals(plain.units, sum(r), 0.01f)
    }

    /**
     * Карточки встроенных стилей различаются только alt/style3 — значит, и миниатюра обязана строиться
     * по своей карточке, а не по активному стилю владельца. Иначе все три карточки выглядят одинаково.
     */
    @Test
    fun builtinStyleCardsDiffer() {
        // активный стиль — не тот, что у карточек; символы на долгом нажатии включены, иначе «№» не видно
        val p = settings(alt = false, style3 = false, symbols = true)
        fun card(alt: Boolean, style3: Boolean) = p.copy(alt = alt, style3 = style3 && alt)
        val one = LayoutFor.letters(Langs.RU, card(false, false))
        val two = LayoutFor.letters(Langs.RU, card(true, false))
        val three = LayoutFor.letters(Langs.RU, card(true, true))
        // нижний ряд: «123 🌐 , …» → «?123 , 🌐 …» → «?123 , … . 🌐 ⏎»
        assertEquals(listOf(Code.SYMBOLS, Code.LANG, ','.code, Code.SPACE, '.'.code, Code.ENTER),
            one.rows.last().map { it.code })
        assertEquals(listOf(Code.SYMBOLS, ','.code, Code.LANG, Code.SPACE, '.'.code, Code.ENTER),
            two.rows.last().map { it.code })
        assertEquals(listOf(Code.SYMBOLS, ','.code, Code.SPACE, '.'.code, Code.LANG, Code.ENTER),
            three.rows.last().map { it.code })
        // символьная страница: набор символов у основы alt другой
        assertNotEquals(LayoutFor.symbols(Langs.RU, false, card(false, false)).rows[1].map { it.label },
            LayoutFor.symbols(Langs.RU, false, card(true, false)).rows[1].map { it.label })
        // стиль 3 отличается ещё и попапом «№» рядом с «#»
        assertTrue(three.keys.any { "№" in it.popup })
        assertFalse(two.keys.any { "№" in it.popup })
    }

    /**
     * Подписи в редакторе те же, что на клавиатуре: у ⏎ — слово действия, у пробела — язык.
     * Раньше редактор рисовал «⏎» и пустой пробел, и сетка выглядела съехавшей, хотя ширины у неё те же:
     * подпись на ширину не влияет, клавиатура ею только уменьшает кегль.
     */
    @Test
    fun keyLabelsAreShared() {
        val ru = LayoutFor.letters(Langs.RU, settings())
        assertEquals(KeyLabel.enter(Langs.RU), KeyLabel.shown(ru.find(Code.ENTER), Langs.RU))
        assertEquals("Готово", KeyLabel.shown(ru.find(Code.ENTER), Langs.RU))
        assertEquals("Done", KeyLabel.shown(LayoutFor.letters(Langs.EN, settings()).find(Code.ENTER), Langs.EN))
        assertEquals(Langs.RU.title, KeyLabel.shown(ru.find(Code.SPACE), Langs.RU))
        assertEquals(Langs.EN.title, KeyLabel.shown(LayoutFor.letters(Langs.EN, settings()).find(Code.SPACE), Langs.EN))
        // у символьных форм пробел без подписи — там клавиатура его тоже не подписывает
        assertEquals("", KeyLabel.shown(LayoutFor.symbols(Langs.RU, false, settings()).find(Code.SPACE), null))
        assertEquals("🌐", KeyLabel.shown(LayoutFor.letters(Langs.RU, settings()).find(Code.LANG), Langs.RU))
        assertEquals("📋", KeyLabel.shown(
            LayoutFor.letters(Langs.RU, settings(clipboard = true, clipBottomKey = true)).find(Code.CLIPBOARD), Langs.RU))
        // подпись ⏎ передаётся: на клавиатуре она зависит от действия поля («Найти», «Отпр.»)
        assertEquals("Найти", KeyLabel.shown(ru.find(Code.ENTER), Langs.RU, "Найти"))
        // и она не трогает ширины: ⏎ и пробел занимают свои доли при любой подписи
        assertEquals(1.85f, ru.find(Code.ENTER).width, 0.001f)
        assertEquals(ru.units, sum(ru.rows.last()), 0.01f)
    }
}
