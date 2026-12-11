package com.kai.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Свои стили в файле переноса и правило нижнего ряда.
 *
 * Первое: стиль должен доехать до другого телефона целиком (порядок клавиш, новые символы, основа),
 * а привезённая запись проходит тот же разбор, что и из настроек.
 *
 * Второе: пробел живёт только в нижнем ряду — он единственная гибкая клавиша и забирает остаток ряда.
 * Правка, которая унесла его в буквы (сохранённая до этого правила или приехавшая в файле), не должна
 * разъезжать раскладку, а «.» и «,» — обычные знаки, им переезд разрешён.
 */
class StyleTransferTest {

    private fun sample() = CustomStyle(
        id = "s1a2b",
        title = "Мой\tстиль",
        base = 2,
        forms = mapOf(
            CustomStyle.RU to FormEdit(
                rows = listOf(listOf(0x439, 0x446, Code.SPACE), listOf(0x2E, 0x2C)),
                rename = mapOf(0x2E to ";"),
            ),
            CustomStyle.S1 to FormEdit(rows = listOf(listOf(0x31, 0x32))),
        ),
    )

    @Test
    fun `custom styles survive the transfer file`() {
        val style = sample()
        val settings = linkedMapOf<String, Any>(
            Prefs.CUSTOM_STYLES to StyleStore.encode(listOf(style)),
            Prefs.CUSTOM_STYLE to style.id,
        )
        val bytes = Backup.encode(Backup.Data(settings, emptyList()), null)
        val read = Backup.decode(bytes, null) as Backup.Read.Ok
        assertEquals(style.id, read.data.settings[Prefs.CUSTOM_STYLE])
        // В файле запись ушла типом «e» (в стиле переводы строк) — и вернулась ровно тем же стилем.
        assertEquals(listOf(style), StyleStore.decode(read.data.settings[Prefs.CUSTOM_STYLES] as String))
    }

    @Test
    fun `foreign style list is cleaned before it reaches the settings`() {
        // Чужой файл — не повод верить записи на слово: id не по правилу, основа вне 0..2,
        // пустой символ в rename и строки без стиля отсеиваются тем же разбором, что и в настройках.
        val junk = "KAI-STYLE 1\ns=плохой id\t9\tЧужой\no=ru|1,2,3\ns=ok1\t9\tСтиль\nx=ru|0=0\n"
        val list = StyleStore.decode(StyleStore.encode(StyleStore.decode(junk)))
        assertEquals(1, list.size)
        assertEquals("ok1", list[0].id)
        assertEquals(2, list[0].base)
        assertTrue(list[0].forms.isEmpty())
    }

    // ================= нижний ряд =================

    private fun ru() = Layouts.letters(Langs.RU, alt = true)

    /** Правка: те же ряды, что у основы, с двумя переставленными клавишами. */
    private fun swap(base: KbLayout, from: Pair<Int, Int>, to: Pair<Int, Int>): FormEdit {
        val rows = base.rows.map { row -> row.map { it.src }.toMutableList() }
        val a = base.rows[from.first][from.second].src
        val b = base.rows[to.first][to.second].src
        rows[from.first][from.second] = b
        rows[to.first][to.second] = a
        return FormEdit(rows.map { it.toList() })
    }

    private fun assertSums(base: KbLayout, shown: KbLayout) {
        assertEquals(base.rows.size, shown.rows.size)
        for ((i, row) in shown.rows.withIndex()) {
            assertEquals("ряд $i", base.units.toDouble(), row.sumOf { it.width.toDouble() }, 1e-3)
            assertEquals("ряд $i", base.rows[i].size, row.size)
        }
    }

    @Test
    fun `a style that moved the space into the letters does not break the row`() {
        val base = ru()
        val space = base.rows.last().indexOfFirst { it.kind == KeyKind.SPACE }
        val shown = StyleApply.apply(base, swap(base, 1 to 0, base.rows.lastIndex to space))
        // Пробел остался в нижнем ряду, буквы — на своих местах: правка для этих рядов отменена.
        assertEquals(Code.SPACE, shown.rows.last().first { it.kind == KeyKind.SPACE }.src)
        assertEquals(base.rows[1].map { it.src }, shown.rows[1].map { it.src })
        assertSums(base, shown)
    }

    @Test
    fun `letters still swap between rows`() {
        val base = ru()
        val shown = StyleApply.apply(base, swap(base, 1 to 0, 2 to 1))
        assertEquals(base.rows[2][1].src, shown.rows[1][0].src)
        assertEquals(base.rows[1][0].src, shown.rows[2][1].src)
        assertSums(base, shown)
    }

    @Test
    fun `comma may go up from the bottom row`() {
        val base = ru()
        val comma = base.rows.last().indexOfFirst { freeSymbolKey(it) }
        val shown = StyleApply.apply(base, swap(base, base.rows.lastIndex to comma, 0 to 3))
        // Запятая переехала в буквы, а буква встала на её место в нижнем ряду — и ряды не разъехались:
        // пробел пересчитал свою ширину.
        assertEquals(",", shown.rows[0][3].label)
        assertEquals(base.rows[0][3].src, shown.rows.last()[comma].src)
        assertSums(base, shown)
    }

    @Test
    fun `only comma and period may leave the bottom row`() {
        val bottom = ru().rows.last()
        assertEquals(setOf(",", "."), bottom.filter { freeSymbolKey(it) }.map { it.label }.toSet())
        assertFalse(freeSymbolKey(bottom.first { it.kind == KeyKind.SPACE }))
        assertFalse(freeSymbolKey(bottom.first { it.code == Code.SYMBOLS }))
        assertFalse(freeSymbolKey(bottom.first { it.code == Code.ENTER }))
        assertFalse(freeSymbolKey(bottom.first { it.kind == KeyKind.FUNCTION && it.code == Code.LANG }))
    }
}
