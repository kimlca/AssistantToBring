package io.github.kimlca.assistanttobring.core

import java.security.GeneralSecurityException

/**
 * Authenticated encryption. [encrypt] returns one self-contained blob (nonce
 * included). [decrypt] throws [GeneralSecurityException] when the blob was
 * altered, belongs to a different [associatedData], or the key is gone.
 */
interface AeadCipher {
    fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray

    @Throws(GeneralSecurityException::class)
    fun decrypt(blob: ByteArray, associatedData: ByteArray): ByteArray
}
