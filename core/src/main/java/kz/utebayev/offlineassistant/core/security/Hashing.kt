package kz.utebayev.offlineassistant.core.security

import java.security.MessageDigest

object Hashing {
    fun sha256Hex(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
