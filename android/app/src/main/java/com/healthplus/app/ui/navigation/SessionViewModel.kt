package com.healthplus.app.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.data.notice.NoticeRepository
import com.healthplus.app.data.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class SessionViewModel @Inject constructor(auth: AuthRepository, notices: NoticeRepository) : ViewModel() {
    /** null until the stored session has been read. */
    val isLoggedIn: StateFlow<Boolean?> =
        auth.isLoggedIn.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** "Don't show for a day" is on: open on Home instead of Notice. null until read. */
    val skipNoticeOnLaunch: StateFlow<Boolean?> =
        notices.hiddenForADay.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
