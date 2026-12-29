package com.qblite.app.ui.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qblite.app.QbLiteApp
import com.qblite.app.model.FormatUtils
import com.qblite.app.model.SessionStats
import com.qblite.app.model.TorrentFilter
import com.qblite.app.model.TorrentSortField
import com.qblite.app.model.TorrentSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = QbLiteApp.from(application)
    private val controller = app.controller

    private val _searchQuery = MutableStateFlow("")
    private val _filter = MutableStateFlow(TorrentFilter.ALL)
    private val _sortField = MutableStateFlow(TorrentSortField.ADDED)
    private val _sortAscending = MutableStateFlow(false)

    val filter: StateFlow<TorrentFilter> = _filter
    val sortField: StateFlow<TorrentSortField> = _sortField
    val sortAscending: StateFlow<Boolean> = _sortAscending

    val sessionStats: StateFlow<SessionStats> = controller.sessionStats

    val totalTorrentCount: StateFlow<Int> = controller.torrents
        .combine(_filter) { list, _ -> list.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val visibleTorrents: StateFlow<List<TorrentSummary>> = combine(
        controller.torrents,
        _searchQuery,
        _filter,
        _sortField,
        _sortAscending
    ) { items, query, filter, sortField, ascending ->
        FormatUtils.filterAndSort(
            items = items,
            query = query,
            filter = filter,
            sortField = sortField,
            ascending = ascending
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setFilter(filter: TorrentFilter) {
        _filter.value = filter
    }

    fun setSort(field: TorrentSortField, ascending: Boolean) {
        _sortField.value = field
        _sortAscending.value = ascending
    }
}
