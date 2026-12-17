package com.healthplus.app.domain

import java.util.Calendar

enum class Gender { MALE, FEMALE }

/** Calendar date without java.time (java.time needs API 26; minSdk is 23). */
data class SimpleDate(val year: Int, val month: Int, val day: Int) {
    fun toIso(): String = "%04d-%02d-%02d".format(year, month, day)

    fun isBefore(other: SimpleDate): Boolean =
        compareValuesBy(this, other, SimpleDate::year, SimpleDate::month, SimpleDate::day) < 0

    companion object {
        fun today(): SimpleDate = Calendar.getInstance().let {
            SimpleDate(it.get(Calendar.YEAR), it.get(Calendar.MONTH) + 1, it.get(Calendar.DAY_OF_MONTH))
        }

        /** From a UTC epoch-millis date (what the Material date picker returns). */
        fun fromUtcMillis(millis: Long): SimpleDate =
            Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis }.let {
                SimpleDate(it.get(Calendar.YEAR), it.get(Calendar.MONTH) + 1, it.get(Calendar.DAY_OF_MONTH))
            }
    }
}

data class RegistrationForm(
    val cid: String = "",
    val mobile: String = "",
    val name: String = "",
    val gender: Gender? = null,
    val birthday: SimpleDate? = null,
    val job: String = "",
    val netId: String = "",
    val password: String = "",
    val passwordConfirm: String = "",
)

enum class Field { CID, MOBILE, NAME, GENDER, BIRTHDAY, JOB, NET_ID, PASSWORD, PASSWORD_CONFIRM }

enum class FieldError { REQUIRED, CID_FORMAT, MOBILE_FORMAT, MOBILE_PREFIX, TOO_LONG, BIRTHDAY_FUTURE, NET_ID_FORMAT, PASSWORD_SHORT, PASSWORD_MISMATCH }

/** Same rules as the backend (libs/common Patterns + auth-service RegisterRequest). */
object Validation {
    val CID = Regex("^[A-Za-z0-9]{1,32}$")
    /** 11 digits starting with 199 or 197. */
    val MOBILE = Regex("^(199|197)\\d{8}$")
    val NET_ID = Regex("^[A-Za-z0-9._-]{3,32}$")
    const val PASSWORD_MIN = 8

    /**
     * What is wrong with a mobile number typed so far, as a string resource taking the digit count; null when nothing is
     * wrong yet. A wrong start is wrong at once; a short number only once the user is [finished] with the field.
     */
    fun mobileProblem(value: String, finished: Boolean): Int? = when {
        value.isEmpty() -> null
        !(value.length >= 3 && MOBILE_START.any(value::startsWith) || MOBILE_START.any { it.startsWith(value) }) -> com.healthplus.app.R.string.phone_err_prefix
        !MOBILE.matches(value) && (finished || value.length > 11) -> com.healthplus.app.R.string.phone_err_length
        else -> null
    }
    private val MOBILE_START = listOf("199", "197")

    /** While the number is being typed: only a wrong start counts until all 11 digits are in. */
    fun mobileWhileTyping(value: String): FieldError? = when {
        value.isEmpty() -> null
        mobileProblem(value, finished = false) != null -> FieldError.MOBILE_PREFIX
        value.length == 11 -> mobile(value)
        else -> null
    }

    fun mobile(value: String): FieldError? = when {
        value.isBlank() -> FieldError.REQUIRED
        !MOBILE.matches(value) -> FieldError.MOBILE_FORMAT
        else -> null
    }

    fun validate(f: RegistrationForm, today: SimpleDate = SimpleDate.today()): Map<Field, FieldError> = buildMap {
        when {
            f.cid.isBlank() -> put(Field.CID, FieldError.REQUIRED)
            !CID.matches(f.cid.trim()) -> put(Field.CID, FieldError.CID_FORMAT)
        }
        mobile(f.mobile)?.let { put(Field.MOBILE, it) }
        when {
            f.name.isBlank() -> put(Field.NAME, FieldError.REQUIRED)
            f.name.trim().length > 100 -> put(Field.NAME, FieldError.TOO_LONG)
        }
        if (f.gender == null) put(Field.GENDER, FieldError.REQUIRED)
        when {
            f.birthday == null -> put(Field.BIRTHDAY, FieldError.REQUIRED)
            !f.birthday.isBefore(today) -> put(Field.BIRTHDAY, FieldError.BIRTHDAY_FUTURE)
        }
        when {
            f.job.isBlank() -> put(Field.JOB, FieldError.REQUIRED)
            f.job.trim().length > 100 -> put(Field.JOB, FieldError.TOO_LONG)
        }
        when {
            f.netId.isBlank() -> put(Field.NET_ID, FieldError.REQUIRED)
            !NET_ID.matches(f.netId.trim()) -> put(Field.NET_ID, FieldError.NET_ID_FORMAT)
        }
        when {
            f.password.isEmpty() -> put(Field.PASSWORD, FieldError.REQUIRED)
            f.password.length < PASSWORD_MIN -> put(Field.PASSWORD, FieldError.PASSWORD_SHORT)
        }
        when {
            f.passwordConfirm.isEmpty() -> put(Field.PASSWORD_CONFIRM, FieldError.REQUIRED)
            f.passwordConfirm != f.password -> put(Field.PASSWORD_CONFIRM, FieldError.PASSWORD_MISMATCH)
        }
    }
}
