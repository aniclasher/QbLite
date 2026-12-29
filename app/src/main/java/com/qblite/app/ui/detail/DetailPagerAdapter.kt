package com.qblite.app.ui.detail

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.viewpager2.adapter.FragmentStateAdapter

class DetailPagerAdapter(activity: FragmentActivity) : FragmentStateAdapter(activity) {

    override fun getItemCount(): Int = TAB_COUNT

    override fun createFragment(position: Int): Fragment = when (position) {
        TAB_STATS -> StatsTabFragment()
        TAB_FILES -> FilesTabFragment()
        TAB_TRACKERS -> TrackersTabFragment()
        TAB_PEERS -> PeersTabFragment()
        TAB_PIECES -> PiecesTabFragment()
        else -> throw IllegalArgumentException("Invalid tab position: $position")
    }

    companion object {
        const val TAB_STATS = 0
        const val TAB_FILES = 1
        const val TAB_TRACKERS = 2
        const val TAB_PEERS = 3
        const val TAB_PIECES = 4
        const val TAB_COUNT = 5
    }
}
