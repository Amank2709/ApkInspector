package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.core.ApkSession
import ai.protectt.apkinspector.core.CodeIndex
import ai.protectt.apkinspector.core.IndexLoader
import ai.protectt.apkinspector.databinding.ActivityOverviewBinding
import ai.protectt.apkinspector.util.Formatters
import ai.protectt.apkinspector.util.padForSystemBars
import ai.protectt.apkinspector.util.shareFile
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.google.android.material.tabs.TabLayoutMediator
import kotlinx.coroutines.launch

class ApkOverviewActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOverviewBinding

    private val tabs = listOf<Pair<Int, () -> Fragment>>(
        R.string.tab_code to { CodeFragment() },
        R.string.tab_files to { FilesFragment() },
        R.string.tab_info to { InfoFragment() },
        R.string.tab_manifest to { ManifestFragment() },
        R.string.tab_permissions to { PermissionsFragment() },
        R.string.tab_dex to { DexFragment() }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!ApkSession.isOpen) {
            // Process was killed while we were in the background; the session is gone.
            finish()
            return
        }
        binding = ActivityOverviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars(bottom = false)
        binding.pager.padForSystemBars(top = false)

        val info = ApkSession.info
        binding.toolbar.title = getString(R.string.title_overview)
        binding.toolbar.subtitle = ApkSession.displayName
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_share_apk -> {
                    ApkSession.apkFile?.let {
                        shareFile(it, "application/vnd.android.package-archive", "Share APK")
                    }
                    true
                }
                R.id.action_settings -> {
                    startActivity(Intent(this, SettingsActivity::class.java)); true
                }
                R.id.action_close -> {
                    ApkSession.clear()
                    finish()
                    true
                }
                else -> false
            }
        }

        ApkSession.icon?.let { binding.imgIcon.setImageDrawable(it) }
        binding.txtLabel.text = info?.label ?: ApkSession.displayName
        binding.txtPackage.text = info?.packageName ?: "package unknown"
        binding.txtMeta.text = buildString {
            if (!info?.versionName.isNullOrEmpty()) append("v").append(info?.versionName)
            if (info != null && info.versionCode > 0) {
                append("  (").append(info.versionCode).append(")")
            }
            if (info != null && info.minSdk > 0) {
                if (isNotEmpty()) append("  ·  ")
                append("min ").append(info.minSdk).append(" → target ").append(info.targetSdk)
            }
        }

        binding.statDex.text = ApkSession.dexEntries.size.toString()
        binding.statFiles.text = Formatters.count(ApkSession.root?.fileCount ?: 0)
        binding.statSize.text = Formatters.bytes(info?.fileSize ?: 0)
        binding.statClasses.text = "—"

        binding.pager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount() = tabs.size
            override fun createFragment(position: Int) = tabs[position].second()
        }
        binding.pager.offscreenPageLimit = 1
        TabLayoutMediator(binding.tabs, binding.pager) { tab, position ->
            tab.text = getString(tabs[position].first)
        }.attach()

        IndexLoader.ensure()
        lifecycleScope.launch {
            IndexLoader.state.collect { state ->
                binding.statClasses.text = when (state) {
                    is IndexLoader.State.Ready -> Formatters.count(CodeIndex.classes.size)
                    is IndexLoader.State.Working -> "${state.percent}%"
                    is IndexLoader.State.Failed -> "—"
                    IndexLoader.State.Idle -> "…"
                }
            }
        }
    }
}
