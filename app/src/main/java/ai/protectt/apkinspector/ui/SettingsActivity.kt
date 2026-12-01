package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.databinding.ActivitySettingsBinding
import ai.protectt.apkinspector.databinding.ItemSectionBinding
import ai.protectt.apkinspector.databinding.ItemSettingBinding
import ai.protectt.apkinspector.util.Prefs
import ai.protectt.apkinspector.util.padForSystemBars
import ai.protectt.apkinspector.util.show
import ai.protectt.apkinspector.util.toast
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()
        binding.toolbar.setNavigationOnClickListener { finish() }
        build()
    }

    private fun build() {
        val container = binding.container
        container.removeAllViews()

        section(container, getString(R.string.settings_appearance))
        choice(
            container,
            R.drawable.ic_palette,
            getString(R.string.settings_theme),
            themeLabel()
        ) { showThemeDialog() }

        if (Build.VERSION.SDK_INT >= 31) {
            toggle(
                container,
                R.drawable.ic_palette,
                getString(R.string.settings_dynamic),
                getString(R.string.settings_dynamic_body),
                Prefs.dynamicColor(this)
            ) { value ->
                Prefs.setDynamicColor(this, value)
                toast(getString(R.string.restart_needed))
            }
        }

        section(container, getString(R.string.settings_code))
        choice(
            container,
            R.drawable.ic_hash,
            getString(R.string.settings_font_size),
            fontLabel()
        ) { showFontDialog() }
        toggle(
            container,
            R.drawable.ic_wrap,
            getString(R.string.action_wrap),
            getString(R.string.settings_wrap_body),
            Prefs.wrap(this)
        ) { Prefs.setWrap(this, it) }
        toggle(
            container,
            R.drawable.ic_hash,
            getString(R.string.action_line_numbers),
            getString(R.string.settings_lines_body),
            Prefs.lineNumbers(this)
        ) { Prefs.setLineNumbers(this, it) }

        section(container, getString(R.string.settings_engine))
        toggle(
            container,
            R.drawable.ic_java,
            getString(R.string.settings_java),
            getString(R.string.settings_java_body),
            Prefs.javaEnabled(this)
        ) { Prefs.setJavaEnabled(this, it) }
        toggle(
            container,
            R.drawable.ic_filter,
            getString(R.string.settings_synthetic),
            getString(R.string.settings_synthetic_body),
            Prefs.hideSynthetic(this)
        ) { Prefs.setHideSynthetic(this, it) }
    }

    private fun section(parent: LinearLayout, title: String) {
        val row = ItemSectionBinding.inflate(LayoutInflater.from(this), parent, false)
        row.sectionTitle.text = title
        parent.addView(row.root)
    }

    private fun toggle(
        parent: LinearLayout,
        iconRes: Int,
        title: String,
        subtitle: String,
        initial: Boolean,
        onChange: (Boolean) -> Unit
    ) {
        val row = ItemSettingBinding.inflate(LayoutInflater.from(this), parent, false)
        row.icon.setImageResource(iconRes)
        row.title.text = title
        row.subtitle.text = subtitle
        row.toggle.show(true)
        row.toggle.isChecked = initial
        row.root.setOnClickListener {
            row.toggle.isChecked = !row.toggle.isChecked
            onChange(row.toggle.isChecked)
        }
        parent.addView(row.root)
    }

    private fun choice(
        parent: LinearLayout,
        iconRes: Int,
        title: String,
        value: String,
        onClick: () -> Unit
    ) {
        val row = ItemSettingBinding.inflate(LayoutInflater.from(this), parent, false)
        row.icon.setImageResource(iconRes)
        row.title.text = title
        row.subtitle.text = value
        row.value.show(false)
        row.root.setOnClickListener { onClick() }
        parent.addView(row.root)
    }

    private fun themeLabel(): String = when (Prefs.themeMode(this)) {
        AppCompatDelegate.MODE_NIGHT_NO -> getString(R.string.theme_light)
        AppCompatDelegate.MODE_NIGHT_YES -> getString(R.string.theme_dark)
        else -> getString(R.string.theme_system)
    }

    private fun fontLabel(): String = when (Prefs.fontChoice(this)) {
        Prefs.FONT_SMALL -> getString(R.string.font_small)
        Prefs.FONT_LARGE -> getString(R.string.font_large)
        else -> getString(R.string.font_medium)
    }

    private fun showThemeDialog() {
        val modes = intArrayOf(
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            AppCompatDelegate.MODE_NIGHT_NO,
            AppCompatDelegate.MODE_NIGHT_YES
        )
        val labels = arrayOf(
            getString(R.string.theme_system),
            getString(R.string.theme_light),
            getString(R.string.theme_dark)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_theme)
            .setSingleChoiceItems(labels, modes.indexOf(Prefs.themeMode(this)).coerceAtLeast(0)) { dialog, which ->
                Prefs.setThemeMode(this, modes[which])
                dialog.dismiss()
                build()
            }
            .show()
    }

    private fun showFontDialog() {
        val labels = arrayOf(
            getString(R.string.font_small),
            getString(R.string.font_medium),
            getString(R.string.font_large)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_font_size)
            .setSingleChoiceItems(labels, Prefs.fontChoice(this)) { dialog, which ->
                Prefs.setFontChoice(this, which)
                dialog.dismiss()
                build()
            }
            .show()
    }
}
