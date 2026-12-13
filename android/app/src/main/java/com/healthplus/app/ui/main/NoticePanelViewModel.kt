package com.healthplus.app.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.data.notice.NoticeRepository
import com.healthplus.app.domain.Notice
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** State of the bottom notice area: the red panel (important/unread) and the white "Don't show for a day" strip. */
@HiltViewModel
class NoticePanelViewModel @Inject constructor(private val repository: NoticeRepository) : ViewModel() {

    val panelNotice: StateFlow<Notice?> =
        repository.panelNotice.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val stripNotice: StateFlow<Notice?> =
        repository.stripNotice.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch { repository.refresh() }
    }

    /** X on the red panel: hidden until a new notice is posted. */
    fun dismissPanel() {
        viewModelScope.launch {
            val maxId = repository.notices.first().maxOfOrNull { it.id } ?: return@launch
            repository.dismissPanelUntilNewNotice(maxId)
        }
    }

    /** Checkbox ticked: the strip disappears until tomorrow. */
    fun hideStripForToday() {
        viewModelScope.launch { repository.hideStripForToday() }
    }
}
