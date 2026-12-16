package com.healthplus.app.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.data.notice.NoticeRepository
import com.healthplus.app.data.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SessionViewModel @Inject constructor(
    auth: AuthRepository,
    notices: NoticeRepository,
    private val store: com.healthplus.app.data.store.StoreRepository,
    private val notifications: com.healthplus.app.data.notify.NotificationRepository,
) : ViewModel() {
    /** One check of the bell's unread count (MainActivity repeats it while the app is in front and signed in). */
    suspend fun pollNotifications() = notifications.refreshUnread()

    /**
     * Makes sure the user's role is known before the pages open: whether they own a shop (shop side) or are only a
     * Normal user (store side). Asks the store when it is not known yet; refreshes it in the background otherwise.
     */
    suspend fun resolveRole() {
        if (com.healthplus.app.data.store.AppMode.hasShop == null) {
            store.refreshMe()
        } else {
            viewModelScope.launch { store.refreshMe() }
        }
    }

    /** Tells the shop the user opened their role page (Employee management shows it as their last sign-in). */
    fun joinRole(shopId: Long) {
        viewModelScope.launch { store.joinRole(shopId) }
    }

    /** null until the stored session has been read. */
    val isLoggedIn: StateFlow<Boolean?> =
        auth.isLoggedIn.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** "Don't show for a day" is on: open on Home instead of Notice. null until read. */
    val skipNoticeOnLaunch: StateFlow<Boolean?> =
        notices.hiddenForADay.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
