package com.healthplus.app.ui.user

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.data.remote.UserDto
import com.healthplus.app.data.repository.UserRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UserViewModel @Inject constructor(private val users: UserRepository) : ViewModel() {
    val profile: StateFlow<UserDto?> = users.profile

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch { users.refresh() }
    }
}
