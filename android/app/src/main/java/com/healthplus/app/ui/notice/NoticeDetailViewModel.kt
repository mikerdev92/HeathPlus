package com.healthplus.app.ui.notice

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.data.notice.NoticeRepository
import com.healthplus.app.domain.Notice
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NoticeDetailUiState(
    val notice: Notice? = null,
    /** Notice above this one on the board (Previous), or null at the top. */
    val previousId: Long? = null,
    /** Notice below this one on the board (Next), or null at the end. */
    val nextId: Long? = null,
)

@HiltViewModel
class NoticeDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: NoticeRepository,
) : ViewModel() {
    private val id = checkNotNull(savedState.get<Long>(ARG_NOTICE_ID)) { "notice id" }

    val state: StateFlow<NoticeDetailUiState> = repository.notices.map { all ->
        val index = all.indexOfFirst { it.id == id }
        if (index < 0) NoticeDetailUiState()
        else NoticeDetailUiState(all[index], all.getOrNull(index - 1)?.id, all.getOrNull(index + 1)?.id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NoticeDetailUiState())

    init {
        viewModelScope.launch { repository.markRead(id) }
    }
}

/** Fragment argument (and SavedStateHandle key) holding the notice id. */
const val ARG_NOTICE_ID = "id"
