package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.core.CodeIndex
import ai.protectt.apkinspector.databinding.ActivityClassBinding
import ai.protectt.apkinspector.util.Prefs
import ai.protectt.apkinspector.util.padForSystemBars
import ai.protectt.apkinspector.util.copyToClipboard
import androidx.activity.viewModels
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.google.android.material.tabs.TabLayoutMediator
import kotlinx.coroutines.launch

/**
 * One class in three tabs: what it contains, the same code as readable Java, and the
 * exact bytecode as smali.
 */
class ClassActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FQ_NAME = "fq_name"

        /** Used when the class list came straight from a DEX, before the index exists. */
        const val EXTRA_DEX_PATH = "dex_path"
        const val EXTRA_DEX_NAME = "dex_name"
        const val EXTRA_TYPE = "type"
    }

    private lateinit var binding: ActivityClassBinding
    private val model: ClassViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityClassBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()

        val ref = resolveRef()
        if (ref == null) {
            finish()
            return
        }

        binding.toolbar.title = ref.simpleName
        binding.toolbar.subtitle = ref.packageName.ifEmpty { ref.dexName }
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.menu.findItem(R.id.action_wrap)?.isChecked = Prefs.wrap(this)
        binding.toolbar.menu.findItem(R.id.action_line_numbers)?.isChecked =
            Prefs.lineNumbers(this)
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_copy_name -> {
                    copyToClipboard("class", ref.fqName); true
                }
                R.id.action_wrap -> {
                    item.isChecked = !item.isChecked
                    Prefs.setWrap(this, item.isChecked)
                    notifySourcePanes()
                    true
                }
                R.id.action_line_numbers -> {
                    item.isChecked = !item.isChecked
                    Prefs.setLineNumbers(this, item.isChecked)
                    notifySourcePanes()
                    true
                }
                else -> false
            }
        }

        model.start(ref)

        binding.pager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount() = 3
            override fun createFragment(position: Int): Fragment = when (position) {
                ClassViewModel.TAB_JAVA -> SourceFragment.create(SourceFragment.KIND_JAVA)
                ClassViewModel.TAB_SMALI -> SourceFragment.create(SourceFragment.KIND_SMALI)
                else -> MembersFragment()
            }
        }
        binding.pager.offscreenPageLimit = 2
        TabLayoutMediator(binding.tabs, binding.pager) { tab, position ->
            tab.text = when (position) {
                ClassViewModel.TAB_JAVA -> getString(R.string.tab_java)
                ClassViewModel.TAB_SMALI -> getString(R.string.tab_smali)
                else -> getString(R.string.tab_members)
            }
        }.attach()

        lifecycleScope.launch {
            model.jump.collect { jump ->
                if (jump != null && binding.pager.currentItem != jump.tab) {
                    binding.pager.setCurrentItem(jump.tab, true)
                }
            }
        }
    }

    private fun notifySourcePanes() {
        supportFragmentManager.fragments.forEach {
            if (it is SourceFragment) it.applyViewPrefs()
        }
    }

    private fun resolveRef(): CodeIndex.ClassRef? {
        val fq = intent.getStringExtra(EXTRA_FQ_NAME)
        if (fq != null) {
            CodeIndex.classFor(fq)?.let { return it }
        }
        val dexPath = intent.getStringExtra(EXTRA_DEX_PATH) ?: return null
        val type = intent.getStringExtra(EXTRA_TYPE) ?: return null
        val dexName = intent.getStringExtra(EXTRA_DEX_NAME) ?: "classes.dex"
        val name = type.trim('L', ';').replace('/', '.')
        val dot = name.lastIndexOf('.')
        return CodeIndex.ClassRef(
            type = type,
            fqName = name,
            packageName = if (dot > 0) name.substring(0, dot) else "",
            simpleName = if (dot > 0) name.substring(dot + 1) else name,
            accessFlags = 0,
            dexName = dexName,
            dexPath = dexPath
        )
    }
}
