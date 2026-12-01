package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.databinding.ItemCodeLineBinding
import ai.protectt.apkinspector.util.CodeColors
import ai.protectt.apkinspector.util.Highlighter
import ai.protectt.apkinspector.util.show
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.BackgroundColorSpan
import android.util.LruCache
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView

/**
 * One row per source line. Keeping the code in a RecyclerView (rather than one giant
 * TextView) is what makes 200k-line dumps scroll smoothly.
 */
class CodeAdapter(
    private val colors: CodeColors,
    private val highlighter: Highlighter
) : RecyclerView.Adapter<CodeAdapter.VH>() {

    private var lines: List<String> = emptyList()
    private val cache = LruCache<Int, CharSequence>(600)

    var showLineNumbers: Boolean = true
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    var wrap: Boolean = true
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    var fontSp: Float = 12f
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    var query: String = ""
        private set

    var activeLine: Int = -1
        private set

    fun submit(newLines: List<String>) {
        lines = newLines
        cache.evictAll()
        notifyDataSetChanged()
    }

    fun setQuery(value: String, active: Int) {
        query = value
        activeLine = active
        notifyDataSetChanged()
    }

    fun setActive(active: Int) {
        val previous = activeLine
        activeLine = active
        if (previous in lines.indices) notifyItemChanged(previous)
        if (active in lines.indices) notifyItemChanged(active)
    }

    override fun getItemCount(): Int = lines.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemCodeLineBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val raw = lines[position]
        val binding = holder.binding

        binding.txtGutter.show(showLineNumbers)
        if (showLineNumbers) binding.txtGutter.text = (position + 1).toString()
        binding.txtGutter.textSize = fontSp
        binding.txtCode.textSize = fontSp

        val lp = binding.txtCode.layoutParams
        if (wrap) {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT
            binding.txtCode.setSingleLine(false)
        } else {
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
            binding.txtCode.setSingleLine(true)
        }
        binding.txtCode.layoutParams = lp

        var text = cache.get(position)
        if (text == null) {
            text = highlighter.highlight(raw, colors)
            cache.put(position, text)
        }

        if (query.isNotEmpty()) {
            val decorated = SpannableStringBuilder(text)
            var from = 0
            while (true) {
                val hit = raw.indexOf(query, from, ignoreCase = true)
                if (hit < 0) break
                decorated.setSpan(
                    BackgroundColorSpan(
                        if (position == activeLine) colors.hitActive else colors.hit
                    ),
                    hit,
                    (hit + query.length).coerceAtMost(decorated.length),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                from = hit + query.length
            }
            binding.txtCode.text = decorated
        } else {
            binding.txtCode.text = text
        }

        binding.txtCode.setBackgroundColor(
            if (position == activeLine) colors.currentLine else 0
        )
    }

    class VH(val binding: ItemCodeLineBinding) : RecyclerView.ViewHolder(binding.root)
}
