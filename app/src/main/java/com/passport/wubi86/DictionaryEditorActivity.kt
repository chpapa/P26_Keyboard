package com.passport.wubi86

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class DictionaryEditorActivity : Activity() {
    private lateinit var repository: DictionaryRepository
    private lateinit var kind: DictionaryKind
    private lateinit var pages: PagedTextBuffer
    private lateinit var editor: EditText
    private lateinit var status: TextView
    private lateinit var previous: Button
    private lateinit var next: Button
    private var pageIndex = 0

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(InputPreferences(base).profile.localized(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(InputPreferences(applicationContext).themeMode.activityStyle(resources.configuration))
        super.onCreate(savedInstanceState)
        val name = intent.getStringExtra(SettingsActivity.STATE_DICTIONARY)
        kind = DictionaryKind.entries.firstOrNull { it.name == name } ?: DictionaryKind.WUBI
        repository = DictionaryRepository(this, kind)
        runCatching { repository.initialize() }
        val draft = lastNonConfigurationInstance as? Draft
        pages = draft?.pages ?: PagedTextBuffer(runCatching { repository.currentText() }.getOrDefault(""))
        pageIndex = draft?.pageIndex ?: 0

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        status = TextView(this).apply {
            setPadding(dp(4), 0, dp(4), dp(8))
        }
        val navigation = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        previous = Button(this).apply {
            setText(R.string.dict_previous)
            setOnClickListener { movePage(-1) }
        }
        next = Button(this).apply {
            setText(R.string.dict_next_page)
            setOnClickListener { movePage(1) }
        }
        navigation.addView(previous, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        navigation.addView(next, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        editor = EditText(this).apply {
            gravity = Gravity.TOP or Gravity.START
            typeface = Typeface.MONOSPACE
            textSize = 14f
            setHorizontallyScrolling(true)
        }
        val save = Button(this).apply {
            setText(R.string.dict_save)
            setOnClickListener { save() }
        }
        root.addView(status, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        root.addView(navigation, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        root.addView(editor, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(save, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        setContentView(root)
        showPage()
        if (draft != null) {
            editor.setSelection(draft.selectionStart.coerceIn(0, editor.length()), draft.selectionEnd.coerceIn(0, editor.length()))
        }
    }

    override fun onRetainNonConfigurationInstance(): Any {
        val start = editor.selectionStart
        val end = editor.selectionEnd
        storePage()
        return Draft(pages, pageIndex, start, end)
    }

    private fun save() {
        storePage()
        runCatching { repository.replaceText(pages.text()) }
            .onSuccess {
                status.text = repository.info()
                Toast.makeText(this, R.string.dict_saved, Toast.LENGTH_SHORT).show()
            }
            .onFailure { error ->
                status.text = error.message ?: getString(R.string.dict_failed)
                Toast.makeText(this, status.text, Toast.LENGTH_LONG).show()
            }
    }

    private fun movePage(delta: Int) {
        storePage()
        pageIndex = (pageIndex + delta).coerceIn(0, pages.pageCount - 1)
        showPage()
    }

    private fun storePage() {
        pages.replacePage(pageIndex, editor.text.toString())
        pageIndex = pageIndex.coerceIn(0, pages.pageCount - 1)
    }

    private fun showPage() {
        editor.setText(pages.page(pageIndex))
        editor.setSelection(0)
        status.text = "${getString(kind.title)}\n${getString(kind.format)}\n" +
            getString(R.string.dict_page, pageIndex + 1, pages.pageCount)
        previous.isEnabled = pageIndex > 0
        next.isEnabled = pageIndex < pages.pageCount - 1
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private data class Draft(
        val pages: PagedTextBuffer,
        val pageIndex: Int,
        val selectionStart: Int,
        val selectionEnd: Int,
    )
}
