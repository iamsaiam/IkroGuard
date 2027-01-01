package com.aroet.ikroguard.ui.rules

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aroet.ikroguard.R
import com.aroet.ikroguard.data.model.FilterRule
import com.aroet.ikroguard.data.repository.SettingsRepository
import com.aroet.ikroguard.data.vpn.LocalVpnService
import com.aroet.ikroguard.ui.common.host
import com.aroet.ikroguard.util.AnalyticsManager
import com.aroet.ikroguard.util.BlocklistEntryParser
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/** Personal block / allow list. User rules always beat the built-in lists. */
class RulesFragment : Fragment(R.layout.fragment_rules) {

    private lateinit var settings: SettingsRepository
    private lateinit var list: RecyclerView
    private lateinit var empty: View
    private lateinit var fab: FloatingActionButton

    private val adapter = RuleAdapter(
        onToggle = { rule, enabled -> toggleRule(rule, enabled) },
        onDelete = { rule -> deleteRule(rule) }
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        settings = SettingsRepository(requireContext())

        list = view.findViewById(R.id.listRules)
        empty = view.findViewById(R.id.emptyRules)
        fab = view.findViewById(R.id.fabAddRule)

        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = adapter
        fab.setOnClickListener { showAddRuleDialog() }
        refresh()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) refresh()
    }

    private fun refresh() {
        if (view == null) return
        val rules = settings.getCustomRules()
            .sortedWith(compareByDescending<FilterRule> { it.isBlacklist }.thenBy { it.domain })
        adapter.submit(rules)
        empty.visibility = if (rules.isEmpty()) View.VISIBLE else View.GONE
        list.visibility = if (rules.isEmpty()) View.INVISIBLE else View.VISIBLE
    }

    private fun applyChange() {
        LocalVpnService.reloadRules(requireContext())
        refresh()
    }

    private fun toggleRule(rule: FilterRule, enabled: Boolean) {
        // Pausing a block rule or re-enabling an allow rule both weaken protection.
        val weakensProtection = rule.isBlacklist != enabled
        val apply = {
            settings.setCustomRuleEnabled(rule.domain, enabled)
            applyChange()
        }
        if (weakensProtection) {
            host().requireAuth(onDenied = { refresh() }) { apply() }
        } else {
            apply()
        }
    }

    private fun deleteRule(rule: FilterRule) {
        val remove = {
            settings.deleteCustomRule(rule.domain)
            applyChange()
            view?.let { root ->
                Snackbar.make(root, R.string.msg_rule_deleted, Snackbar.LENGTH_LONG)
                    .setAnchorView(fab)
                    .setAction(R.string.action_undo) {
                        settings.addCustomRule(rule)
                        applyChange()
                    }
                    .show()
            }
        }
        if (rule.isBlacklist) {
            host().requireAuth { remove() }
        } else {
            remove()
        }
    }

    private fun showAddRuleDialog() {
        val content = layoutInflater.inflate(R.layout.dialog_add_rule, null)
        val inputLayout = content.findViewById<TextInputLayout>(R.id.inputLayoutDomain)
        val input = content.findViewById<TextInputEditText>(R.id.editDomain)
        val toggle = content.findViewById<MaterialButtonToggleGroup>(R.id.toggleRuleType)
        val hint = content.findViewById<TextView>(R.id.txtRuleTypeHint)

        toggle.check(R.id.btnTypeBlock)
        toggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                hint.setText(if (checkedId == R.id.btnTypeBlock) R.string.rule_hint_block else R.string.rule_hint_allow)
            }
        }

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialog_add_rule_title)
            .setView(content)
            .setPositiveButton(R.string.btn_save, null)
            .setNegativeButton(R.string.btn_cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val domain = BlocklistEntryParser.parse(input.text?.toString().orEmpty())
                if (domain == null) {
                    inputLayout.error = getString(R.string.msg_invalid_domain)
                    return@setOnClickListener
                }
                val isBlock = toggle.checkedButtonId != R.id.btnTypeAllow
                dialog.dismiss()
                if (isBlock) {
                    saveRule(domain, true)
                } else {
                    // Allowing a site weakens protection, so it needs the same verification as turning it off
                    host().requireAuth { saveRule(domain, false) }
                }
            }
        }
        dialog.show()
    }

    private fun saveRule(domain: String, isBlock: Boolean) {
        settings.addCustomRule(FilterRule(domain = domain, isBlacklist = isBlock, enabled = true))
        AnalyticsManager.logRuleAdded(isBlock)
        applyChange()
        view?.let { Snackbar.make(it, R.string.msg_rule_added, Snackbar.LENGTH_SHORT).setAnchorView(fab).show() }
    }

    private class RuleAdapter(
        private val onToggle: (FilterRule, Boolean) -> Unit,
        private val onDelete: (FilterRule) -> Unit
    ) : RecyclerView.Adapter<RuleAdapter.Holder>() {

        private var items: List<FilterRule> = emptyList()

        fun submit(newItems: List<FilterRule>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val row = LayoutInflater.from(parent.context).inflate(R.layout.item_rule, parent, false)
            return Holder(row)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val rule = items[position]
            val context = holder.itemView.context

            holder.domain.text = rule.domain
            val label = context.getString(if (rule.isBlacklist) R.string.rule_label_block else R.string.rule_label_allow)
            holder.type.text = if (rule.enabled) label else context.getString(R.string.rule_label_paused, label)

            val colorRes = if (rule.isBlacklist) R.color.ik_danger else R.color.ik_primary
            holder.icon.setImageResource(if (rule.isBlacklist) R.drawable.ic_block else R.drawable.ic_check_circle)
            holder.icon.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context, colorRes))
            holder.icon.background = null

            holder.toggle.setOnCheckedChangeListener(null)
            holder.toggle.isChecked = rule.enabled
            holder.toggle.setOnCheckedChangeListener { _, checked -> onToggle(rule, checked) }
            holder.itemView.setOnClickListener { holder.toggle.performClick() }
            holder.delete.setOnClickListener { onDelete(rule) }
        }

        override fun getItemCount(): Int = items.size

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.imgRuleIcon)
            val domain: TextView = view.findViewById(R.id.txtRuleDomain)
            val type: TextView = view.findViewById(R.id.txtRuleType)
            val toggle: MaterialSwitch = view.findViewById(R.id.switchRule)
            val delete: ImageButton = view.findViewById(R.id.btnDeleteRule)
        }
    }
}
