package com.gurru.music.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthValidationTest {

    @Test
    fun `isValidEmail validates standard email addresses`() {
        assertTrue(AuthValidation.isValidEmail("usuario@ejemplo.com"))
        assertTrue(AuthValidation.isValidEmail("  user.name+tag@dominio.mx  "))
        assertFalse(AuthValidation.isValidEmail(""))
        assertFalse(AuthValidation.isValidEmail("sin-arroba.com"))
        assertFalse(AuthValidation.isValidEmail("usuario@"))
        assertFalse(AuthValidation.isValidEmail("usuario@dominio"))
        assertFalse(AuthValidation.isValidEmail("con espacios@ejemplo.com"))
    }

    @Test
    fun `validateSignIn checks email and non-empty password`() {
        assertNotNull(AuthValidation.validateSignIn("mal", "123456"))
        assertNotNull(AuthValidation.validateSignIn("usuario@ejemplo.com", "   "))
        assertNull(AuthValidation.validateSignIn("usuario@ejemplo.com", "123456"))
    }

    @Test
    fun `validateSignUp checks email, minimum password length, and confirmation`() {
        assertNotNull(AuthValidation.validateSignUp("mal", "123456", "123456"))
        assertNotNull(AuthValidation.validateSignUp("usuario@ejemplo.com", "12345", "12345"))
        assertNotNull(AuthValidation.validateSignUp("usuario@ejemplo.com", "123456", "654321"))
        assertNull(AuthValidation.validateSignUp("usuario@ejemplo.com", "clave123", "clave123"))
    }

    @Test
    fun `mapAuthErrorToSpanish returns clear Spanish messages`() {
        assertTrue(AuthValidation.mapAuthErrorToSpanish("ERROR_INVALID_EMAIL", null).contains("válido"))
        assertTrue(AuthValidation.mapAuthErrorToSpanish("ERROR_WRONG_PASSWORD", null).contains("incorrectos"))
        assertTrue(AuthValidation.mapAuthErrorToSpanish("ERROR_INVALID_CREDENTIAL", null).contains("incorrectos"))
        assertTrue(AuthValidation.mapAuthErrorToSpanish("ERROR_USER_NOT_FOUND", null).contains("No existe"))
        assertTrue(AuthValidation.mapAuthErrorToSpanish("ERROR_EMAIL_ALREADY_IN_USE", null).contains("Ya existe"))
        assertTrue(AuthValidation.mapAuthErrorToSpanish("ERROR_WEAK_PASSWORD", null).contains("débil"))
        assertTrue(AuthValidation.mapAuthErrorToSpanish("ERROR_TOO_MANY_REQUESTS", null).contains("intentos"))
        assertTrue(AuthValidation.mapAuthErrorToSpanish("ERROR_NETWORK_REQUEST_FAILED", null).contains("conexión"))
    }
}
