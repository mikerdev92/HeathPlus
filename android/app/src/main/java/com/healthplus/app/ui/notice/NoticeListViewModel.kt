package com.healthplus.app.ui.notice

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.notice.NoticeRepository
import com.healthplus.app.domain.Notice
import com.healthplus.app.ui.messageRes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NoticeListUiState(
    val query: String = "",
    val notices: List<Notice> = emptyList(),
    val loading: Boolean = true,
    @StringRes val error: Int? = null,
)

@HiltViewModel
class NoticeListViewModel @Inject constructor(private val repository: NoticeRepository) : ViewModel() {
    private val query = MutableStateFlow("")
    private val status = MutableStateFlow<Pair<Boolean, Int?>>(true to null)
    private var refreshStarted = false

    val state: StateFlow<NoticeListUiState> = combine(repository.notices, query, status) { all, q, (loading, error) ->
        val filtered = if (q.isBlank()) all else all.filter {
            it.title.contains(q.trim(), ignoreCase = true) || it.body.contains(q.trim(), ignoreCase = true)
        }
        NoticeListUiState(q, filtered, loading, error)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NoticeListUiState())

    init {
        refresh()
    }

    fun onQuery(v: String) {
        query.value = v
    }

    /** Pull down at the top or keep scrolling at the bottom of the list. Ignored while a refresh runs. */
    fun refresh() {
        if (status.value.first && refreshStarted) return
        refreshStarted = true
        status.value = true to null
        viewModelScope.launch {
            val result = repository.refresh()
            status.value = false to (result as? ApiResult.Failure)?.messageRes()
        }
    }
}
