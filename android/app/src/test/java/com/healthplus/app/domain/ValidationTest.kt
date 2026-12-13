package com.healthplus.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidationTest {

    private val today = SimpleDate(2026, 12, 13)
    private val valid = RegistrationForm(
        cid = "A100001",
        mobile = "19912345678",
        name = "Wang Wei",
        gender = Gender.MALE,
        birthday = SimpleDate(1990, 5, 1),
        job = "Engineer",
        netId = "wangwei",
        password = "Secret123",
        passwordConfirm = "Secret123",
    )

    @Test
    fun `valid form has no errors`() {
        assertTrue(Validation.validate(valid, today).isEmpty())
    }

    @Test
    fun `mobile must be 11 digits starting with 199 or 197`() {
        assertNull(Validation.mobile("19912345678"))
        assertNull(Validation.mobile("19712345678"))
        assertEquals(FieldError.MOBILE_FORMAT, Validation.mobile("19812345678"))
        assertEquals(FieldError.MOBILE_FORMAT, Validation.mobile("13912345678"))
        assertEquals(FieldError.MOBILE_FORMAT, Validation.mobile("1991234567"))
        assertEquals(FieldError.MOBILE_FORMAT, Validation.mobile("199123456789"))
        assertEquals(FieldError.REQUIRED, Validation.mobile(""))
    }

    @Test
    fun `every field is required`() {
        val errors = Validation.validate(RegistrationForm(), today)
        assertEquals(Field.entries.toSet(), errors.keys)
        assertTrue(errors.values.all { it == FieldError.REQUIRED })
    }

    @Test
    fun `password confirmation must match`() {
        val errors = Validation.validate(valid.copy(passwordConfirm = "Secret124"), today)
        assertEquals(mapOf(Field.PASSWORD_CONFIRM to FieldError.PASSWORD_MISMATCH), errors)
    }

    @Test
    fun `birthday must be before today`() {
        assertEquals(FieldError.BIRTHDAY_FUTURE, Validation.validate(valid.copy(birthday = today), today)[Field.BIRTHDAY])
    }

    @Test
    fun `cid and net id formats`() {
        val errors = Validation.validate(valid.copy(cid = "A-1", netId = "ab"), today)
        assertEquals(FieldError.CID_FORMAT, errors[Field.CID])
        assertEquals(FieldError.NET_ID_FORMAT, errors[Field.NET_ID])
    }
}
