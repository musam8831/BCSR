package org.pide.bcsr.core.sensing

import java.security.MessageDigest

/** Salted SHA-256 of a package name (TH-09 / ARC-04). Never store the raw package string in the event tables. */
fun packageHash(packageName: String, saltHex: String): String {
    val md = MessageDigest.getInstance("SHA-256")
    md.update(saltHex.toByteArray(Charsets.UTF_8))
    md.update(packageName.toByteArray(Charsets.UTF_8))
    return md.digest().joinToString("") { b -> "%02x".format(b) }
}
