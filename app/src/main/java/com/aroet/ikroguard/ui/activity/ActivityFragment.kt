package com.aroet.ikroguard.ui.activity

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aroet.ikroguard.R
import com.aroet.ikroguard.data.model.BlockCategory
import com.aroet.ikroguard.data.model.BlockedDomainEntry
import com.aroet.ikroguard.data.repository.StatsRepository
import com.aroet.ikroguard.ui.common.BlockCategoryUi
import com.aroet.ikroguard.ui.common.host
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.chip.ChipGroup
import com.google.android.material.snackbar.Snackbar

/** Full log of everything IkroGuard blocked, with category filters. */
class ActivityFragment : Fragment(R.layout.fragment_activity) {

    private lateinit var stats: StatsRepository
    private lateinit var list: RecyclerView
    private lateinit var empty: View
    private lateinit var chipFilter: ChipGroup
    private val adapter = BlockedAdapter { entry ->
        BlockCategoryUi.showQuickActions(this, entry)
    }

    private val statsListener = object : StatsRepository.Listener {
        override fun onStatsChanged() {
            refresh()
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        stats = StatsRepository.get(requireContext())

        list = view.findViewById(R.id.listActivity)
        empty = view.findViewById(R.id.emptyActivity)
        chipFilter = view.findViewById(R.id.chipFilter)

        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = adapter

        chipFilter.setOnCheckedStateChangeListener { _, _ -> refresh() }
        view.findViewById<View>(R.id.btnClear).setOnClickListener { confirmClear() }
    }

    override fun onStart() {
        super.onStart()
        stats.addListener(statsListener)
        refresh()
    }

    override fun onStop() {
        stats.removeListener(statsListener)
        super.onStop()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) refresh()
    }

    private fun refresh() {
        if (view == null) return
        val all = stats.recentBlocked()
        var adultCount = 0
        var adsCount = 0
        var customCount = 0

        for (item in all) {
            when (item.category) {
                BlockCategory.ADULT -> adultCount++
                BlockCategory.AD -> adsCount++
                BlockCategory.CUSTOM -> customCount++
            }
        }

        view?.findViewById<View>(R.id.btnClear)?.visibility =
            if (all.isEmpty()) View.GONE else View.VISIBLE

        view?.findViewById<com.google.android.material.chip.Chip>(R.id.chipAll)?.text =
            "${getString(R.string.filter_all)} (${all.size})"
        view?.findViewById<com.google.android.material.chip.Chip>(R.id.chipAdult)?.text =
            "${getString(R.string.filter_adult)} ($adultCount)"
        view?.findViewById<com.google.android.material.chip.Chip>(R.id.chipAds)?.text =
            "${getString(R.string.filter_ads)} ($adsCount)"
        view?.findViewById<com.google.android.material.chip.Chip>(R.id.chipCustom)?.text =
            "${getString(R.string.filter_custom)} ($customCount)"

        val category = when (chipFilter.checkedChipId) {
            R.id.chipAdult -> BlockCategory.ADULT
            R.id.chipAds -> BlockCategory.AD
            R.id.chipCustom -> BlockCategory.CUSTOM
            else -> 0
        }
        val filtered = if (category == 0) all else all.filter { it.category == category }
        adapter.submit(filtered)
        empty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        list.visibility = if (filtered.isEmpty()) View.INVISIBLE else View.VISIBLE
    }

    private fun confirmClear() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialog_clear_title)
            .setMessage(R.string.dialog_clear_message)
            .setPositiveButton(R.string.btn_clear_history) { _, _ ->
                host().requireAuth {
                    stats.clearHistory()
                    refresh()
                    view?.let { Snackbar.make(it, R.string.msg_history_cleared, Snackbar.LENGTH_SHORT).show() }
                }
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private class BlockedAdapter(
        private val onClick: (BlockedDomainEntry) -> Unit,
    ) : RecyclerView.Adapter<BlockedAdapter.Holder>() {

        private var items: List<BlockedDomainEntry> = emptyList()

        fun submit(newItems: List<BlockedDomainEntry>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val row = LayoutInflater.from(parent.context).inflate(R.layout.item_blocked_domain, parent, false)
            return Holder(row)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val entry = items[position]
            BlockCategoryUi.bind(holder.itemView, entry) { onClick(entry) }
        }

        override fun getItemCount(): Int = items.size

        class Holder(view: View) : RecyclerView.ViewHolder(view)
    }
}
