package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.BuildConfig
import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.databinding.ActivityAboutBinding
import ai.protectt.apkinspector.databinding.ItemEngineBinding
import ai.protectt.apkinspector.util.padForSystemBars
import android.os.Bundle
import android.view.LayoutInflater
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class AboutActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAboutBinding

    /** What the app does, in the order it does it. */
    private val pipeline = listOf(
        Triple("Unpacker", "ZIP", "Reads the archive and writes every entry to disk"),
        Triple("Manifest decoder", "AXML", "Turns compiled binary XML back into readable XML"),
        Triple("Class indexer", "DEX", "Builds the package tree and member lists"),
        Triple("Disassembler", "SMALI", "Renders a class as exact bytecode"),
        Triple("Decompiler", "JAVA", "Rebuilds readable Java from the bytecode")
    )

    /**
     * Licence notices for the open source components the app links against. Apache-2.0
     * and BSD-3-Clause both require these to ship with the binary.
     */
    private val notices = """
        This app links against open source components:

        • Class/DEX reader and disassembler — Copyright (C) 2010 Ben Gruver, Google LLC.
          BSD 3-Clause Licence.

        • Java decompilation engine — Copyright skylot and contributors.
          Apache Licence 2.0.

        • Guava — Copyright Google LLC. Apache Licence 2.0.

        • Material Components for Android — Copyright Google LLC. Apache Licence 2.0.

        • AndroidX libraries — Copyright The Android Open Source Project.
          Apache Licence 2.0.

        • JetBrains Mono — Copyright 2020 The JetBrains Mono Project Authors.
          SIL Open Font Licence 1.1.

        Full licence texts are available from each project.
    """.trimIndent()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.txtVersion.text =
            "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})  ·  ${BuildConfig.APPLICATION_ID}"

        val inflater = LayoutInflater.from(this)
        for ((name, tag, role) in pipeline) {
            val row = ItemEngineBinding.inflate(inflater, binding.engines, false)
            row.txtName.text = name
            row.txtLicense.text = tag
            row.txtRole.text = role
            binding.engines.addView(row.root)
        }

        val licences = ItemEngineBinding.inflate(inflater, binding.engines, false)
        licences.txtName.setText(R.string.about_licenses)
        licences.txtLicense.text = "›"
        licences.txtRole.setText(R.string.about_licenses_body)
        licences.root.isClickable = true
        licences.root.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.about_licenses)
                .setMessage(notices)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
        binding.engines.addView(licences.root)
    }
}
