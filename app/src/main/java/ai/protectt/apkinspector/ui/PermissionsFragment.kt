package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.core.ApkSession
import ai.protectt.apkinspector.databinding.FragmentPermissionsBinding
import ai.protectt.apkinspector.util.show
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager

class PermissionsFragment : Fragment() {

    private var binding: FragmentPermissionsBinding? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val b = FragmentPermissionsBinding.inflate(inflater, container, false)
        binding = b
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = binding ?: return
        val all = (ApkSession.info?.permissions ?: emptyList()).map { full ->
            full.substringAfterLast('.') to full
        }
        val adapter = PermissionsAdapter(all)
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.txtSummary.text = "${all.size} permissions requested"
        b.search.edtSearch.hint = getString(R.string.tab_permissions)

        b.search.edtSearch.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                b.search.btnClearSearch.show(q.isNotEmpty())
                val filtered = if (q.isEmpty()) all
                else all.filter { it.second.contains(q, ignoreCase = true) }
                adapter.submit(filtered)
                b.txtSummary.text =
                    if (q.isEmpty()) "${all.size} permissions requested"
                    else "${filtered.size} of ${all.size} match"
            }

            override fun beforeTextChanged(s: CharSequence?, a: Int, b1: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b1: Int, c: Int) = Unit
        })
        b.search.btnClearSearch.setOnClickListener { b.search.edtSearch.setText("") }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
    }
}
