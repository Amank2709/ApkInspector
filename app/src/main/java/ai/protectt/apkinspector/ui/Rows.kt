package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.databinding.ItemRowBinding
import ai.protectt.apkinspector.util.dp
import ai.protectt.apkinspector.util.show
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat

/**
 * Every list in the app draws the same row: a coloured badge, one or two lines of text,
 * an optional trailing count and chevron. Binding it in one place is what keeps the
 * screens looking like one product.
 */
fun ItemRowBinding.bindRow(
    title: String,
    subtitle: String? = null,
    meta: String? = null,
    badgeText: String? = null,
    badgeColorRes: Int? = null,
    badgeIconRes: Int? = null,
    badgeDrawable: Drawable? = null,
    trailing: String? = null,
    chevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null
) {
    val context = root.context

    this.title.text = title
    this.subtitle.text = subtitle.orEmpty()
    this.subtitle.show(!subtitle.isNullOrEmpty())
    this.meta.text = meta.orEmpty()
    this.meta.show(!meta.isNullOrEmpty())

    val tint = badgeColorRes?.let { ContextCompat.getColor(context, it) }

    when {
        badgeDrawable != null -> {
            badge.text = ""
            badge.backgroundTintList = null
            badge.setBackgroundResource(0)
            badgeIcon.show(true)
            badgeIcon.imageTintList = null
            badgeIcon.setPadding(0, 0, 0, 0)
            badgeIcon.setImageDrawable(badgeDrawable)
        }
        badgeIconRes != null -> {
            badge.text = ""
            badge.setBackgroundResource(ai.protectt.apkinspector.R.drawable.bg_badge_squircle)
            badge.backgroundTintList = tint?.let { ColorStateList.valueOf(it) }
            badgeIcon.show(true)
            val pad = context.dp(9f)
            badgeIcon.setPadding(pad, pad, pad, pad)
            badgeIcon.imageTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
            badgeIcon.setImageResource(badgeIconRes)
        }
        else -> {
            badge.setBackgroundResource(ai.protectt.apkinspector.R.drawable.bg_badge_squircle)
            badge.backgroundTintList = tint?.let { ColorStateList.valueOf(it) }
            badge.text = badgeText.orEmpty()
            badgeIcon.show(false)
        }
    }

    this.trailing.text = trailing.orEmpty()
    this.trailing.show(!trailing.isNullOrEmpty())
    this.chevron.show(chevron)

    root.setOnClickListener { onClick?.invoke() }
    if (onLongClick != null) {
        root.setOnLongClickListener {
            onLongClick()
            true
        }
    } else {
        root.setOnLongClickListener(null)
        root.isLongClickable = false
    }
}
