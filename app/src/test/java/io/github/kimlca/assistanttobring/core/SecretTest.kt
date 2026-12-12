package io.github.kimlca.assistanttobring.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SecretTest {

    private val token = Secret("aas_et/VERY-SECRET-VALUE")

    @Test
    fun `toString hides the value`() {
        assertEquals("Secret(***)", token.toString())
    }

    @Test
    fun `string templates hide the value`() {
        assertFalse("token=$token".contains("VERY-SECRET"))
    }

    @Test
    fun `data classes holding a secret hide it`() {
        data class Credentials(val email: String, val masterToken: Secret)
        val text = Credentials("someone@example.com", token).toString()
        assertFalse(text, text.contains("VERY-SECRET"))
    }

    @Test
    fun `exception messages hide the value`() {
        val message = IllegalStateException("bad token $token").message.orEmpty()
        assertFalse(message.contains("VERY-SECRET"))
    }

    @Test
    fun `expose returns the value`() {
        assertEquals("aas_et/VERY-SECRET-VALUE", token.expose())
    }
}
