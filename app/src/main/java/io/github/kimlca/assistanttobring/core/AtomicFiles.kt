package io.github.kimlca.assistanttobring.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Replaces [target] with [bytes] so that a crash leaves either the old or the new content, never half. */
internal fun writeAtomically(target: File, bytes: ByteArray) {
    target.parentFile?.mkdirs()
    val temp = File(target.parentFile, "${target.name}.tmp")
    try {
        FileOutputStream(temp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        if (!temp.renameTo(target)) throw IOException("Could not replace ${target.name}")
    } finally {
        temp.delete()
    }
}
