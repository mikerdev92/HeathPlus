package com.healthplus.app.ui.register

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.repository.AuthRepository
import com.healthplus.app.domain.Field
import com.healthplus.app.domain.FieldError
import com.healthplus.app.domain.Gender
import com.healthplus.app.domain.RegistrationForm
import com.healthplus.app.domain.SimpleDate
import com.healthplus.app.domain.Validation
import com.healthplus.app.ui.messageRes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RegisterUiState(
    val form: RegistrationForm = RegistrationForm(),
    /** Errors shown so far: a field's error appears once it was edited, or after a submit attempt. */
    val errors: Map<Field, FieldError> = emptyMap(),
    val loading: Boolean = false,
    @StringRes val serverError: Int? = null,
)

@HiltViewModel
class RegisterViewModel @Inject constructor(private val auth: AuthRepository) : ViewModel() {
    private val _state = MutableStateFlow(RegisterUiState())
    val state: StateFlow<RegisterUiState> = _state
    private var submitted = false

    fun onCid(v: String) = edit(Field.CID) { copy(cid = v.trim().uppercase().take(32)) }
    /** Digits only, at most 11. */
    fun onMobile(v: String) = edit(Field.MOBILE) { copy(mobile = v.filter(Char::isDigit).take(11)) }
    fun onName(v: String) = edit(Field.NAME) { copy(name = v.take(100)) }
    fun onGender(v: Gender) = edit(Field.GENDER) { copy(gender = v) }
    fun onBirthday(v: SimpleDate) = edit(Field.BIRTHDAY) { copy(birthday = v) }
    fun onJob(v: String) = edit(Field.JOB) { copy(job = v.take(100)) }
    fun onNetId(v: String) = edit(Field.NET_ID) { copy(netId = v.trim().take(32)) }
    fun onPassword(v: String) = edit(Field.PASSWORD) { copy(password = v) }
    fun onPasswordConfirm(v: String) = edit(Field.PASSWORD_CONFIRM) { copy(passwordConfirm = v) }

    private fun edit(field: Field, change: RegistrationForm.() -> RegistrationForm) = _state.update { s ->
        val form = s.form.change()
        val all = Validation.validate(form)
        val shown = if (submitted) all else {
            // Before the first submit, only re-check the field being edited (and keep the confirm check in sync).
            val keep = s.errors.filterKeys { it != field && it != Field.PASSWORD_CONFIRM }
            val now = all.filterKeys { it == field || (it == Field.PASSWORD_CONFIRM && form.passwordConfirm.isNotEmpty()) }
            // A half-typed mobile number is not wrong yet: only a wrong start is (199 / 197).
            if (field == Field.MOBILE) keep + listOfNotNull(Validation.mobileWhileTyping(form.mobile)?.let { Field.MOBILE to it })
            else keep + now
        }
        s.copy(form = form, errors = shown, serverError = null)
    }

    fun submit() {
        submitted = true
        val form = _state.value.form
        val errors = Validation.validate(form)
        _state.update { it.copy(errors = errors, serverError = null) }
        if (errors.isNotEmpty() || _state.value.loading) return

        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            val result = auth.register(form)
            // On success the session flow flips and navigation moves to Home.
            _state.update { it.copy(loading = false, serverError = (result as? ApiResult.Failure)?.messageRes()) }
        }
    }
}
