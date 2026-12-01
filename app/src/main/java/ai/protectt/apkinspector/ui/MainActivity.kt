package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.core.ApkOpener
import ai.protectt.apkinspector.core.ApkSession
import ai.protectt.apkinspector.databinding.ActivityMainBinding
import ai.protectt.apkinspector.databinding.DialogInstalledAppsBinding
import ai.protectt.apkinspector.util.Errors
import ai.protectt.apkinspector.util.Prefs
import ai.protectt.apkinspector.util.padForSystemBars
import ai.protectt.apkinspector.util.RecentApk
import ai.protectt.apkinspector.util.show
import ai.protectt.apkinspector.util.toast
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var recents: RecentsAdapter
    private var busy = false

    private val picker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (t: Throwable) {
                // Not every provider allows this; we can still read it once.
            }
            openUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()

        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_settings -> {
                    startActivity(Intent(this, SettingsActivity::class.java)); true
                }
                R.id.action_about -> {
                    startActivity(Intent(this, AboutActivity::class.java)); true
                }
                else -> false
            }
        }

        binding.btnPick.setOnClickListener { picker.launch(arrayOf("*/*")) }
        binding.btnInstalled.setOnClickListener { showInstalledApps() }

        recents = RecentsAdapter(emptyList()) { openRecent(it) }
        binding.listRecents.layoutManager = LinearLayoutManager(this)
        binding.listRecents.adapter = recents
        binding.listRecents.isNestedScrollingEnabled = false

        binding.btnClearRecents.setOnClickListener {
            Prefs.clearRecents(this)
            refreshRecents()
        }

        handleIncoming(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncoming(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshRecents()
    }

    private fun handleIncoming(incoming: Intent?) {
        if (incoming == null) return
        val uri = when (incoming.action) {
            Intent.ACTION_VIEW -> incoming.data
            Intent.ACTION_SEND ->
                IntentCompat.getParcelableExtra(incoming, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        } ?: return
        // Clear the action so a configuration change does not reopen the same APK.
        incoming.action = null
        openUri(uri)
    }

    private fun refreshRecents() {
        val items = Prefs.recents(this)
        recents.submit(items)
        binding.emptyRecents.show(items.isEmpty())
        binding.btnClearRecents.show(items.isNotEmpty())
    }

    private fun openRecent(item: RecentApk) {
        val path = item.filePath
        if (path != null) {
            val file = File(path)
            if (!file.exists()) {
                toast("That file is gone — pick it again")
                return
            }
            openLocalFile(file, item.name, item.packageName ?: "Installed app")
        } else if (item.uri != null) {
            openUri(Uri.parse(item.uri))
        }
    }

    private fun openUri(uri: Uri) {
        if (busy) return
        busy = true
        showProgress(true)
        lifecycleScope.launch {
            val result = ApkOpener.openUri(applicationContext, uri) { progress ->
                lifecycleScope.launch { publish(progress.stage, progress.percent) }
            }
            busy = false
            showProgress(false)
            result.fold(
                onSuccess = {
                    remember(ApkSession.displayName, uri.toString(), null)
                    startActivity(Intent(this@MainActivity, ApkOverviewActivity::class.java))
                },
                onFailure = { showFailure(it) }
            )
        }
    }

    private fun openLocalFile(file: File, name: String, sourceLabel: String) {
        if (busy) return
        if (!file.canRead()) {
            // Some /system/priv-app packages are not readable by normal apps.
            MaterialAlertDialogBuilder(this)
                .setTitle(name)
                .setMessage(
                    "Android will not let this app read " + file.absolutePath +
                            ". That happens with a few protected system packages — pull the " +
                            "APK with adb and open it from storage instead."
                )
                .setPositiveButton("OK", null)
                .show()
            return
        }
        busy = true
        showProgress(true)
        lifecycleScope.launch {
            val result =
                ApkOpener.openFile(applicationContext, file, name, sourceLabel) { progress ->
                    lifecycleScope.launch { publish(progress.stage, progress.percent) }
                }
            busy = false
            showProgress(false)
            result.fold(
                onSuccess = {
                    remember(name, null, file.absolutePath)
                    startActivity(Intent(this@MainActivity, ApkOverviewActivity::class.java))
                },
                onFailure = { showFailure(it) }
            )
        }
    }

    private fun remember(name: String, uri: String?, path: String?) {
        Prefs.addRecent(
            this,
            RecentApk(
                name = name,
                uri = uri,
                filePath = path,
                packageName = ApkSession.info?.packageName,
                size = ApkSession.info?.fileSize ?: 0L,
                openedAt = System.currentTimeMillis()
            )
        )
    }

    private fun showFailure(error: Throwable) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Could not open that file")
            .setMessage(
                Errors.userMessage(error) +
                        "\n\nIt has to be a ZIP-based archive (.apk, .apks, .aab, .jar, .zip)."
            )
            .setPositiveButton("OK", null)
            .show()
    }

    private fun publish(stage: String, percent: Int) {
        binding.progressOverlay.progressStage.text = stage
        binding.progressOverlay.progressBar.setProgressCompat(percent, true)
    }

    private fun showProgress(visible: Boolean) {
        binding.progressOverlay.root.show(visible)
        if (visible) {
            binding.progressOverlay.progressBar.progress = 0
            binding.progressOverlay.progressStage.text = getString(R.string.loading)
        }
    }

    private fun showInstalledApps() {
        val sheet = DialogInstalledAppsBinding.inflate(layoutInflater)
        val dialog = BottomSheetDialog(this)
        dialog.setContentView(sheet.root)

        var all: List<InstalledApp> = emptyList()
        var userApps: List<InstalledApp> = emptyList()
        var systemApps: List<InstalledApp> = emptyList()

        val adapter = AppsAdapter(emptyList()) { app ->
            dialog.dismiss()
            openLocalFile(File(app.sourceDir), app.label + ".apk", app.packageName)
        }
        sheet.list.layoutManager = LinearLayoutManager(this)
        sheet.list.adapter = adapter
        sheet.search.edtSearch.hint = getString(R.string.installed_apps)
        sheet.txtCount.text = getString(R.string.loading)

        for (label in intArrayOf(R.string.apps_user, R.string.apps_system, R.string.apps_all)) {
            sheet.tabs.addTab(sheet.tabs.newTab().setText(getString(label)))
        }

        fun source(): List<InstalledApp> = when (sheet.tabs.selectedTabPosition) {
            1 -> systemApps
            2 -> all
            else -> userApps
        }

        fun apply() {
            val query = sheet.search.edtSearch.text?.toString()?.trim().orEmpty()
            val shown = source().filter {
                query.isEmpty() ||
                        it.label.contains(query, true) ||
                        it.packageName.contains(query, true)
            }
            adapter.submit(shown)
            sheet.txtEmpty.show(all.isNotEmpty() && shown.isEmpty())
            sheet.txtEmpty.setText(
                if (query.isEmpty()) R.string.apps_none else R.string.no_matches
            )
            sheet.txtCount.text = getString(
                R.string.apps_summary, shown.size, userApps.size, systemApps.size
            )
        }

        sheet.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = apply()
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        sheet.search.edtSearch.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                sheet.search.btnClearSearch.show(!s.isNullOrEmpty())
                apply()
            }

            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
        })
        sheet.search.btnClearSearch.setOnClickListener { sheet.search.edtSearch.setText("") }

        dialog.show()
        lifecycleScope.launch {
            all = loadInstalledApps()
            userApps = all.filter { !it.isSystem }
            systemApps = all.filter { it.isSystem }
            sheet.loading.show(false)
            sheet.tabs.getTabAt(0)?.text =
                getString(R.string.apps_tab, getString(R.string.apps_user), userApps.size)
            sheet.tabs.getTabAt(1)?.text =
                getString(R.string.apps_tab, getString(R.string.apps_system), systemApps.size)
            sheet.tabs.getTabAt(2)?.text =
                getString(R.string.apps_tab, getString(R.string.apps_all), all.size)
            apply()
        }
    }

    private suspend fun loadInstalledApps(): List<InstalledApp> = withContext(Dispatchers.IO) {
        val pm = packageManager
        val packages = try {
            pm.getInstalledPackages(PackageManager.GET_META_DATA)
        } catch (t: Throwable) {
            emptyList<PackageInfo>()
        }
        packages.mapNotNull { pkg ->
            val info = pkg.applicationInfo ?: return@mapNotNull null
            val dir = info.sourceDir ?: return@mapNotNull null
            val file = File(dir)
            if (!file.exists()) return@mapNotNull null
            val updatedSystem = (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            InstalledApp(
                label = try {
                    pm.getApplicationLabel(info).toString()
                } catch (t: Throwable) {
                    info.packageName
                },
                packageName = info.packageName,
                sourceDir = dir,
                versionName = pkg.versionName,
                size = file.length(),
                // Updated system apps keep FLAG_SYSTEM, so they stay in the System list.
                isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 || updatedSystem,
                isUpdatedSystem = updatedSystem
            )
        }.sortedBy { it.label.lowercase() }
    }
}
