package io.github.hazymorning.ginko.data

import java.security.MessageDigest

internal fun sha256(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).toHexString()
