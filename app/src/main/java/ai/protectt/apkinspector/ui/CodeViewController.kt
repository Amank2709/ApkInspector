package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.databinding.ViewCodeBinding
import ai.protectt.apkinspector.util.CodeColors
import ai.protectt.apkinspector.util.Highlighter
import ai.protectt.apkinspector.util.Prefs
import ai.protectt.apkinspector.util.dp
import ai.protectt.apkinspector.util.show
import ai.protectt.apkinspector.util.spPx
import android.content.Context
import android.graphics.Typeface
import android.text.TextPaint
import android.view.ViewGroup
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Drives a `view_code` include: content, wrapping, line numbers, font size and
 * find-in-file with next/previous jumping.
 */
class CodeViewController(
    private val context: Context,
    private val binding: ViewCodeBinding,
    highlighter: Highlighter
) {

    private val adapter = CodeAdapter(CodeColors.from(context), highlighter)
    private val layoutManager = LinearLayoutManager(context)

    private var lines: List<String> = emptyList()
    private var fullText: String = ""
    private var matches: List<Int> = emptyList()
    private var matchIndex = -1

    val matchCount: Int get() = matches.size
    val currentMatch: Int get() = matchIndex

    private val measurePaint = TextPaint().apply {
        typeface = try {
            ResourcesCompat.getFont(context, ai.protectt.apkinspector.R.font.jetbrains_mono)
        } catch (t: Throwable) {
            Typeface.MONOSPACE
        }
        textSize = context.spPx(Prefs.fontSizeSp(context))
    }

    init {
        binding.codeList.layoutManager = layoutManager
        binding.codeList.adapter = adapter
        binding.codeList.itemAnimator = null
        binding.codeList.setItemViewCacheSize(40)
        adapter.fontSp = Prefs.fontSizeSp(context)
    }

    fun setContent(text: String) {
        fullText = text
        lines = if (text.isEmpty()) emptyList() else text.split('\n')
        adapter.submit(lines)
        applyWidth()
        showError(null)
        showLoading(false)
    }

    fun text(): String = fullText

    fun lineCount(): Int = lines.size

    fun isEmpty(): Boolean = lines.isEmpty()

    fun setWrap(wrap: Boolean) {
        adapter.wrap = wrap
        applyWidth()
    }

    fun setLineNumbers(enabled: Boolean) {
        adapter.showLineNumbers = enabled
        applyWidth()
    }

    fun setFontSize(sizeSp: Float) {
        adapter.fontSp = sizeSp
        measurePaint.textSize = context.spPx(sizeSp)
        applyWidth()
    }

    fun showLoading(loading: Boolean, message: String? = null) {
        binding.codeProgress.show(loading)
        binding.codeProgressText.text = message ?: ""
        binding.hScroll.show(!loading)
        if (loading) binding.codeErrorBox.show(false)
    }

    fun showError(message: String?, retry: (() -> Unit)? = null) {
        binding.codeErrorBox.show(message != null)
        binding.codeError.text = message ?: ""
        binding.codeRetry.show(message != null && retry != null)
        binding.codeRetry.setOnClickListener { retry?.invoke() }
        if (message != null) {
            binding.hScroll.show(false)
            binding.codeProgress.show(false)
        }
    }

    /** Recomputes the horizontal extent so long lines can be scrolled to when wrap is off. */
    private fun applyWidth() {
        val params: ViewGroup.LayoutParams = binding.codeList.layoutParams
        if (adapter.wrap) {
            params.width = ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            val longest = lines.maxByOrNull { it.length } ?: ""
            val gutter = if (adapter.showLineNumbers) context.dp(66f) else context.dp(8f)
            val needed = measurePaint.measureText(longest).toInt() + gutter + context.dp(32f)
            val screen = context.resources.displayMetrics.widthPixels
            params.width = maxOf(needed, screen)
        }
        binding.codeList.layoutParams = params
        binding.codeList.requestLayout()
    }

    fun search(query: String): Int {
        if (query.isBlank()) {
            matches = emptyList()
            matchIndex = -1
            adapter.setQuery("", -1)
            return 0
        }
        val found = ArrayList<Int>()
        lines.forEachIndexed { index, line ->
            if (line.contains(query, ignoreCase = true)) found.add(index)
        }
        matches = found
        matchIndex = if (found.isEmpty()) -1 else 0
        adapter.setQuery(query, matches.getOrElse(matchIndex.coerceAtLeast(0)) { -1 })
        if (matchIndex >= 0) scrollToLine(matches[matchIndex])
        return matches.size
    }

    fun nextMatch() = step(1)

    fun previousMatch() = step(-1)

    private fun step(delta: Int) {
        if (matches.isEmpty()) return
        matchIndex = (matchIndex + delta + matches.size) % matches.size
        val line = matches[matchIndex]
        adapter.setActive(line)
        scrollToLine(line)
    }

    /** Highlights a line and brings it into view — used when jumping to a member. */
    fun focusLine(index: Int) {
        if (index !in lines.indices) return
        adapter.setActive(index)
        scrollToLine(index)
    }

    /** First line matching [needle], or -1. Used to land on a method definition. */
    fun findLine(needle: String, from: Int = 0): Int {
        for (i in from until lines.size) {
            if (lines[i].contains(needle)) return i
        }
        return -1
    }

    fun scrollToLine(index: Int) {
        if (index !in lines.indices) return
        layoutManager.scrollToPositionWithOffset(index, context.dp(80f))
    }

    fun recycler(): RecyclerView = binding.codeList
}
