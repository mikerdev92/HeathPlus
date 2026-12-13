package com.healthplus.app.ui.login

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.repository.AuthRepository
import com.healthplus.app.ui.messageRes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LoginUiState(
    val cid: String = "",
    val netId: String = "",
    val password: String = "",
    val loading: Boolean = false,
    @StringRes val error: Int? = null,
) {
    val canSubmit get() = cid.isNotBlank() && netId.isNotBlank() && password.isNotEmpty() && !loading
}

@HiltViewModel
class LoginViewModel @Inject constructor(private val auth: AuthRepository) : ViewModel() {
    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state

    fun onCid(v: String) = _state.update { it.copy(cid = v.trim(), error = null) }
    fun onNetId(v: String) = _state.update { it.copy(netId = v.trim(), error = null) }
    fun onPassword(v: String) = _state.update { it.copy(password = v, error = null) }

    fun submit() {
        val s = _state.value
        if (!s.canSubmit) return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val result = auth.login(s.cid, s.netId, s.password)
            // On success the session flow flips and navigation moves to Home.
            val error = (result as? ApiResult.Failure)?.let {
                if (it.kind == ApiResult.Kind.UNAUTHORIZED) R.string.error_invalid_credentials else it.messageRes()
            }
            _state.update { it.copy(loading = false, error = error) }
        }
    }
}
