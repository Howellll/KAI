package com.kai.keyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Визуальный редактор своего стиля — отдельным экраном: сетка клавиш занимает всю ширину,
 * как на самой клавиатуре, и палец попадает туда, куда целится.
 *
 * Меняются только порядок клавиш в ряду и символ на клавише (см. [StyleEditorView] и [StyleApply]).
 * Цвета и тема живут в настройках внешнего вида — здесь их нет намеренно: свой стиль их не переопределяет,
 * иначе один и тот же «свой стиль» на светлой и тёмной теме выглядел бы по-разному.
 *
 * Экран ничего не сохраняет сам: он правит рабочую копию и отдаёт её в [Prefs] по кнопке «Сохранить»,
 * а при «Отмене» новый стиль удаляется вместе с правкой.
 */
class StyleEditorActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var editor: StyleEditorView
    private lateinit var name: EditText
    private lateinit var tabs: LinearLayout
    private lateinit var hint: TextView
    private lateinit var reset: TextView

    /** Что правим: сам стиль и рабочая копия его форм (в настройки попадает только по «Сохранить»). */
    private lateinit var style: CustomStyle
    private val forms = HashMap<String, FormEdit>()
    private var form = CustomStyle.RU
    /** Стиль ещё не в настройках: его заведёт «Сохранить». */
    private val created: Boolean get() = style.id.isEmpty()

    /**
     * Свободный номер для нового стиля: своя нумерация начинается после встроенных, иначе первый свой
     * стиль назывался бы «Стиль 1», как встроенный.
     */
    private fun freeTitle(): String {
        val used = prefs.customStyles.map { it.title }.toSet()
        var n = CustomStyle.BUILTIN + 1
        while (used.contains(getString(R.string.st_style_n, n)) && n < 1000) n++
        return getString(R.string.st_style_n, n)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Сейф нужен ещё до клавиатуры: от него зависит, есть ли в сетке кнопка 📋 (см. LayoutPrefs).
        Brain.init(this)
        prefs = Prefs(this)
        Palette.apply(this)

        val id = intent.getStringExtra(EXTRA_ID).orEmpty()
        val found = prefs.customStyles.firstOrNull { it.id == id }
        // Правка живёт только на этом экране: новый стиль появляется в настройках по «Сохранить»,
        // поэтому у него пока пустой id — по нему и понятно, что стиль новый (см. [save], [cancel]).
        style = found ?: CustomStyle("", freeTitle(), prefs.styleIndex)
        forms.putAll(style.forms)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(32))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(Palette.bg)
            addView(root)
        })

        root.addView(text(getString(R.string.st_back), 17f, Palette.accent).apply {
            setPadding(0, dp(4), dp(16), dp(10))
            setOnClickListener { cancel() }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        root.addView(text(getString(R.string.st_editor_title), 30f, Palette.text, bold = true))
        root.addView(text(getString(R.string.st_style_rename), 13.5f, Palette.secondary)
            .apply { setPadding(0, dp(10), 0, 0) })
        name = EditText(this).apply {
            textSize = 17f
            setTextColor(Palette.text); setHintTextColor(Palette.secondary)
            hint = getString(R.string.st_style_rename)
            background = rounded(Palette.surface, 14)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isSingleLine = true
            isSaveEnabled = false // набранное здесь не сохраняется в состоянии экрана
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(InputFilter.LengthFilter(CustomStyle.MAX_TITLE))
            setText(style.title)
        }
        root.addView(name, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })

        // ---- формы: буквы RU/EN и две страницы символов ----
        tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(Palette.surface, 12)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) }
        }
        root.addView(tabs)
        for ((key, label) in listOf(
            CustomStyle.RU to getString(R.string.st_editor_form_ru),
            CustomStyle.EN to getString(R.string.st_editor_form_en),
            CustomStyle.S1 to getString(R.string.st_editor_form_s1),
            CustomStyle.S2 to getString(R.string.st_editor_form_s2),
        )) {
            val cell = text(label, 13.5f, Palette.text).apply {
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(10), dp(2), dp(10))
                setOnClickListener { switchForm(key) }
            }
            cell.tag = key
            tabs.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }

        editor = StyleEditorView(this)
        editor.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) }
        editor.onRename = { askSymbol(it) }
        // Правки берём из самого редактора: он держит их с полным порядком рядов (см. StyleApply.editing).
        editor.onChange = { forms.putAll(editor.current()); mark() }
        root.addView(editor)
        editor.bind(style.base, form, forms)

        hint = text(getString(R.string.st_editor_hint), 13f, Palette.secondary)
            .apply { setPadding(0, dp(12), 0, 0) }
        root.addView(hint)

        reset = text(getString(R.string.st_editor_reset), 15f, Palette.accent).apply {
            setPadding(0, dp(14), dp(20), dp(10))
            setOnClickListener {
                editor.resetForm()
                toast(getString(R.string.st_editor_reset_done))
                mark()
            }
        }
        root.addView(reset, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

        root.addView(save())
        mark()
    }

    // ================= формы =================

    private fun switchForm(key: String) {
        form = key
        editor.switchTo(key)
        mark()
    }

    /** Текущая форма в переключателе и подписи: у выбранной — акцентная плашка. */
    private fun mark() {
        for (i in 0 until tabs.childCount) {
            val v = tabs.getChildAt(i) as TextView
            val on = v.tag == form
            v.setTextColor(if (on) Palette.onAccent else Palette.text)
            v.background = if (on) rounded(Palette.accent, 10) else null
        }
        // «Вернуть как в основе» — только когда этой форме и правда есть что возвращать.
        reset.visibility = if (editor.edited(form)) View.VISIBLE else View.INVISIBLE
    }

    // ================= назначение символа =================

    /**
     * Долгое нажатие клавиши: что она печатает. Служебной клавише (⇧ ⌫ ⏎ 🌐 пробел) символ
     * не назначаем — у неё своя работа, и ввод после такой подмены ломался бы.
     */
    private fun askSymbol(key: Key) {
        if (key.kind != KeyKind.LETTER && key.kind != KeyKind.CHAR) {
            toast(getString(R.string.st_editor_fixed, editor.shownLabel(key).ifEmpty { key.label }))
            return
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val current = editor.symbolOf(key)
        val input = EditText(this).apply {
            textSize = 20f
            setTextColor(Palette.text); setHintTextColor(Palette.secondary)
            this.hint = getString(R.string.st_editor_assign_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            isSingleLine = true
            filters = arrayOf(InputFilter.LengthFilter(1))
            // Пустое поле = вернуть встроенный символ. Сам символ не подставляем: иначе его не стереть
            // одной кнопкой, а «очистить» здесь и означает «как в основе».
            if (current.isNotEmpty() && current != key.label) setText(current)
        }
        box.addView(input, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val dialog = android.app.AlertDialog.Builder(this, Palette.dialog)
            .setTitle(getString(R.string.st_editor_assign_title, editor.shownLabel(key)))
            .setView(box)
            .setPositiveButton(getString(R.string.cf_done), null)
            .setNegativeButton(getString(R.string.cf_cancel), null)
            .create()
        dialog.setOnShowListener {
            // Проверяем до закрытия: «занято» не должно оставлять человека с закрытым диалогом.
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val s = input.text.toString().trim()
                val ok = runCatching { editor.setRename(key, s.ifEmpty { null }) }.getOrDefault(false)
                if (ok) { dialog.dismiss(); mark() }
                else input.error = getString(R.string.st_editor_assign_busy)
            }
        }
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
        input.setSelection(input.text.length)
    }

    // ================= сохранение =================

    private fun save() = TextView(this).apply {
        text = getString(R.string.ai_save) // «Сохранить» — то же слово, что в остальных диалогах
        textSize = 16f; setTextColor(Palette.onAccent); typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = pressable(Palette.accent, dp(12).toFloat())
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(50)).apply { topMargin = dp(18) }
        setOnClickListener {
            val title = name.text.toString().trim().take(CustomStyle.MAX_TITLE).ifEmpty { style.title }
            // Новый стиль появляется и выбирается именно здесь: до «Сохранить» в настройках его нет.
            if (created) prefs.addStyle(System.currentTimeMillis(), style.base, title, editor.current())
            else prefs.saveStyle(style.copy(title = title, forms = editor.current()))
            toast(getString(R.string.st_editor_saved))
            finish()
        }
    }

    /** Отмена: правка жила только на этом экране — в настройках ничего не менялось и убирать нечего. */
    private fun cancel() {
        finish()
    }

    override fun onStart() { super.onStart(); AppGate.onStart() }
    override fun onStop() { super.onStop(); AppGate.onStop() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { cancel() }

    // ================= мелочи интерфейса =================

    private fun rounded(color: Int, r: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat()
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setLineSpacing(0f, 1.1f)
    }

    private fun toast(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show()

    companion object {
        const val EXTRA_ID = "style_id"

        /**
         * Открыть редактор: [id] — существующий стиль; пусто — новый, которого в настройках ещё нет
         * (его заведёт «Сохранить», «Отмена» ничего не оставит).
         */
        fun intent(ctx: Context, id: String = ""): Intent =
            Intent(ctx, StyleEditorActivity::class.java).putExtra(EXTRA_ID, id)
    }
}
