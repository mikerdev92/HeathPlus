package com.healthplus.app.ui.home

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.repository.AuthRepository
import com.healthplus.app.data.repository.TranslationRepository
import com.healthplus.app.domain.AppLanguage
import com.healthplus.app.ui.messageRes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val input: String = "",
    val output: String = "",
    val loading: Boolean = false,
    @StringRes val error: Int? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val translations: TranslationRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state

    fun onInput(v: String) = _state.update { it.copy(input = v, error = null) }

    /** Translates into the opposite of the current UI language (zh ↔ en). */
    fun translate() {
        val text = _state.value.input.trim()
        if (text.isEmpty()) return
        val target = if (AppLanguage.current() == AppLanguage.CHINESE) AppLanguage.ENGLISH else AppLanguage.CHINESE
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            when (val r = translations.translate(listOf(text), target)) {
                is ApiResult.Success -> _state.update { it.copy(loading = false, output = r.data.first()) }
                is ApiResult.Failure -> _state.update { it.copy(loading = false, error = r.messageRes()) }
            }
        }
    }

    fun signOut() {
        viewModelScope.launch { auth.logout() }
    }
}
