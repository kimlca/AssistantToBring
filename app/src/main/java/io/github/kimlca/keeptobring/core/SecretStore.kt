package io.github.kimlca.keeptobring.core

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException

/**
 * Encrypted key-value storage for [Secret]s: one file per name in [directory],
 * holding only ciphertext. The name is bound into the encryption as associated
 * data, so a file copied or renamed to another name does not decrypt.
 *
 * All calls do blocking file and Keystore I/O; call them off the main thread.
 */
class SecretStore(
    private val directory: File,
    private val cipher: AeadCipher,
) {

    /** What [read] found. */
    sealed interface Read {
        /** Nothing stored under this name. */
        data object Missing : Read

        data class Present(val secret: Secret) : Read

        /**
         * A file is there but cannot be decrypted: the Keystore key was lost
         * (e.g. after a lock-screen reset on some devices) or the file is
         * damaged. The only way out is to enter the credential again.
         * [reason] is the exception class only, never a message or bytes.
         */
        data class Unreadable(val reason: String) : Read
    }

    @Synchronized
    fun write(name: String, secret: Secret) {
        val target = fileFor(name)
        val blob = cipher.encrypt(secret.expose().toByteArray(Charsets.UTF_8), aad(name))
        directory.mkdirs()
        val temp = File(directory, "${target.name}.tmp")
        try {
            FileOutputStream(temp).use { out ->
                out.write(blob)
                out.fd.sync()
            }
            if (!temp.renameTo(target)) throw IOException("Could not replace ${target.name}")
        } finally {
            temp.delete()
        }
    }

    @Synchronized
    fun read(name: String): Read {
        val file = fileFor(name)
        if (!file.exists()) return Read.Missing
        val blob = file.readBytes()
        return try {
            Read.Present(Secret(cipher.decrypt(blob, aad(name)).toString(Charsets.UTF_8)))
        } catch (e: GeneralSecurityException) {
            Read.Unreadable(e.javaClass.simpleName)
        } catch (e: ProviderException) {
            // Some Keystore implementations report a lost key this way.
            Read.Unreadable(e.javaClass.simpleName)
        }
    }

    @Synchronized
    fun delete(name: String) {
        val file = fileFor(name)
        if (file.exists() && !file.delete()) throw IOException("Could not delete ${file.name}")
    }

    private fun fileFor(name: String): File {
        require(NAME.matches(name)) { "Invalid secret name: $name" }
        return File(directory, "$name.bin")
    }

    private fun aad(name: String) = "keeptobring:secret:$name".toByteArray(Charsets.UTF_8)

    companion object {
        private val NAME = Regex("[a-z][a-z0-9_]{0,63}")

        /** Production store: app-private, never backed up, Keystore-encrypted. */
        fun create(context: Context): SecretStore =
            SecretStore(File(context.noBackupFilesDir, "secrets"), KeystoreAesGcm())
    }
}
