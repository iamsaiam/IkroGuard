package com.aroet.ikroguard.ui.common

import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.text.format.DateUtils
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.aroet.ikroguard.R
import com.aroet.ikroguard.data.model.BlockCategory
import com.aroet.ikroguard.data.model.BlockedDomainEntry
import com.aroet.ikroguard.data.model.FilterRule
import com.aroet.ikroguard.data.repository.SettingsRepository
import com.aroet.ikroguard.data.vpn.LocalVpnService
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar

/** Presentation rules shared by every list that shows blocked domains. */
object BlockCategoryUi {

    class Style(val labelRes: Int, val iconRes: Int, val colorRes: Int, val containerRes: Int)

    fun styleFor(category: Int): Style {
        return when (category) {
            BlockCategory.AD -> Style(R.string.cat_ad, R.drawable.ic_ads, R.color.ik_info, R.color.ik_info_container)
            BlockCategory.CUSTOM -> Style(
                R.string.cat_custom, R.drawable.ic_nav_rules, R.color.ik_warning, R.color.ik_warning_container
            )
            else -> Style(R.string.cat_adult, R.drawable.ic_block, R.color.ik_danger, R.color.ik_danger_container)
        }
    }

    /** Fills an item_blocked_domain row. */
    fun bind(row: View, entry: BlockedDomainEntry, onClick: (() -> Unit)? = null) {
        val context = row.context
        val style = styleFor(entry.category)

        row.findViewById<TextView>(R.id.txtDomain).text = entry.domain

        val relative = DateUtils.getRelativeTimeSpanString(
            entry.timestampMillis, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
        )
        row.findViewById<TextView>(R.id.txtMeta).text = "${context.getString(style.labelRes)} · $relative"

        val icon = row.findViewById<ImageView>(R.id.imgCategory)
        icon.setImageResource(style.iconRes)
        icon.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context, style.colorRes))
        icon.background = null

        if (onClick != null) {
            row.setOnClickListener { onClick() }
        } else {
            row.setOnClickListener(null)
        }
    }

    /** Shows quick actions (Copy / Always allow) for a blocked domain row. */
    fun showQuickActions(fragment: Fragment, entry: BlockedDomainEntry) {
        val context = fragment.context ?: return
        val options = arrayOf(
            context.getString(R.string.action_copy_domain),
            context.getString(R.string.action_allow_domain),
        )
        MaterialAlertDialogBuilder(context)
            .setTitle(entry.domain)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("domain", entry.domain))
                        fragment.view?.let {
                            Snackbar.make(it, R.string.msg_domain_copied, Snackbar.LENGTH_SHORT).show()
                        }
                    }
                    1 -> {
                        fragment.host().requireAuth {
                            SettingsRepository(context).addCustomRule(
                                FilterRule(domain = entry.domain, isBlacklist = false, enabled = true),
                            )
                            LocalVpnService.reloadRules(context)
                            fragment.view?.let {
                                Snackbar.make(it, R.string.msg_rule_added, Snackbar.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }
}
