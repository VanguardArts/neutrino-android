package vip.vanguardarts.neutrino.core

import kotlinx.serialization.Serializable

/** What `latest.json`, a file next to every published app, says about it. */
@Serializable
data class Release(
    val version: String,
    val size: Long,
    /** Of the app file, in lowercase hexadecimal. */
    val sha256: String,
    val notes: String = "",
) {
    /** False for anything that must not become part of an address or be downloaded. */
    val valid: Boolean
        get() = parseVersion(version) != null && size in 1..MAX_BYTES && sha256.matches(Regex("[0-9a-f]{64}"))

    companion object {
        private const val MAX_BYTES = 200L * 1024 * 1024
    }
}

private fun parseVersion(version: String): List<Int>? =
    Regex("(\\d{1,4})\\.(\\d{1,4})\\.(\\d{1,4})").matchEntire(version)?.destructured?.toList()?.map(String::toInt)

fun isNewer(version: String, than: String): Boolean {
    val a = parseVersion(version) ?: return false
    val b = parseVersion(than) ?: return false
    return a.zip(b).firstOrNull { (x, y) -> x != y }?.let { (x, y) -> x > y } ?: false
}
