package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.core.CodeIndex
import ai.protectt.apkinspector.databinding.ItemRowBinding
import ai.protectt.apkinspector.model.ApkNode
import ai.protectt.apkinspector.util.Formatters
import ai.protectt.apkinspector.util.RecentApk
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView

class RowHolder(val binding: ItemRowBinding) : RecyclerView.ViewHolder(binding.root)

private fun inflateRow(parent: ViewGroup) =
    RowHolder(ItemRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

// ------------------------------------------------------------------ recents

class RecentsAdapter(
    private var items: List<RecentApk>,
    private val onClick: (RecentApk) -> Unit
) : RecyclerView.Adapter<RowHolder>() {

    fun submit(newItems: List<RecentApk>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = inflateRow(parent)

    override fun onBindViewHolder(holder: RowHolder, position: Int) {
        val item = items[position]
        holder.binding.bindRow(
            title = item.name,
            subtitle = item.packageName ?: Formatters.date(item.openedAt),
            meta = Formatters.bytes(item.size) + "  ·  " + Formatters.date(item.openedAt),
            badgeIconRes = R.drawable.ic_package,
            badgeColorRes = R.color.type_folder,
            chevron = true,
            onClick = { onClick(item) }
        )
    }
}

// ------------------------------------------------------------------ installed apps

data class InstalledApp(
    val label: String,
    val packageName: String,
    val sourceDir: String,
    val versionName: String?,
    val size: Long,
    val isSystem: Boolean,
    val isUpdatedSystem: Boolean
)

class AppsAdapter(
    private var items: List<InstalledApp>,
    private val onClick: (InstalledApp) -> Unit
) : RecyclerView.Adapter<RowHolder>() {

    /** Icons are loaded per visible row: eagerly loading 300+ system app icons is not free. */
    private val iconCache = LruCache<String, Drawable>(150)

    fun submit(newItems: List<InstalledApp>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = inflateRow(parent)

    override fun onBindViewHolder(holder: RowHolder, position: Int) {
        val item = items[position]
        val context = holder.binding.root.context
        val icon = iconCache.get(item.packageName) ?: try {
            context.packageManager.getApplicationIcon(item.packageName)
                .also { iconCache.put(item.packageName, it) }
        } catch (t: Throwable) {
            null
        }

        val marker = when {
            item.isUpdatedSystem -> context.getString(R.string.apps_updated_system_marker)
            item.isSystem -> context.getString(R.string.apps_system_marker)
            else -> null
        }

        holder.binding.bindRow(
            title = item.label,
            subtitle = item.packageName,
            meta = marker,
            badgeDrawable = icon,
            badgeText = item.label.take(1).uppercase(),
            badgeColorRes = if (item.isSystem) R.color.type_other else R.color.type_folder,
            trailing = Formatters.bytes(item.size),
            onClick = { onClick(item) }
        )
    }
}

// ------------------------------------------------------------------ files

class FilesAdapter(
    private var items: List<ApkNode>,
    private val onClick: (ApkNode) -> Unit
) : RecyclerView.Adapter<RowHolder>() {

    fun submit(newItems: List<ApkNode>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = inflateRow(parent)

    override fun onBindViewHolder(holder: RowHolder, position: Int) {
        val node = items[position]
        val context = holder.binding.root.context
        val type = Formatters.typeOf(node.name, node.isDirectory)

        if (node.isDirectory) {
            holder.binding.bindRow(
                title = node.name,
                subtitle = context.resources.getQuantityString(
                    R.plurals.folder_summary,
                    node.fileCount,
                    node.fileCount,
                    Formatters.bytes(node.totalSize)
                ),
                badgeIconRes = R.drawable.ic_folder,
                badgeColorRes = R.color.type_folder,
                chevron = true,
                onClick = { onClick(node) }
            )
        } else {
            val ratio = if (node.size > 0) {
                " · " + (100 - node.compressedSize * 100 / node.size).coerceIn(0, 100) + "% packed"
            } else ""
            holder.binding.bindRow(
                title = node.name,
                subtitle = Formatters.bytes(node.size) + ratio,
                badgeText = type.label,
                badgeColorRes = type.colorRes,
                onClick = { onClick(node) }
            )
        }
    }
}

// ------------------------------------------------------------------ permissions

class PermissionsAdapter(
    private var items: List<Pair<String, String>>
) : RecyclerView.Adapter<RowHolder>() {

    fun submit(newItems: List<Pair<String, String>>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = inflateRow(parent)

    override fun onBindViewHolder(holder: RowHolder, position: Int) {
        val (short, full) = items[position]
        holder.binding.bindRow(
            title = short,
            subtitle = full,
            badgeIconRes = R.drawable.ic_shield,
            badgeColorRes = R.color.type_cert
        )
    }
}

/** Badge letter and colour per class kind. */
object KindStyle {
    fun letter(kind: CodeIndex.ClassKind): String = when (kind) {
        CodeIndex.ClassKind.INTERFACE -> "I"
        CodeIndex.ClassKind.ENUM -> "E"
        CodeIndex.ClassKind.ANNOTATION -> "@"
        CodeIndex.ClassKind.ABSTRACT -> "A"
        CodeIndex.ClassKind.CLASS -> "C"
    }

    fun color(kind: CodeIndex.ClassKind): Int = when (kind) {
        CodeIndex.ClassKind.INTERFACE -> R.color.kind_interface
        CodeIndex.ClassKind.ENUM -> R.color.kind_enum
        CodeIndex.ClassKind.ANNOTATION -> R.color.kind_annotation
        CodeIndex.ClassKind.ABSTRACT -> R.color.kind_abstract
        CodeIndex.ClassKind.CLASS -> R.color.kind_class
    }

    fun label(kind: CodeIndex.ClassKind): String = when (kind) {
        CodeIndex.ClassKind.INTERFACE -> "INTERFACE"
        CodeIndex.ClassKind.ENUM -> "ENUM"
        CodeIndex.ClassKind.ANNOTATION -> "ANNOTATION"
        CodeIndex.ClassKind.ABSTRACT -> "ABSTRACT CLASS"
        CodeIndex.ClassKind.CLASS -> "CLASS"
    }
}
