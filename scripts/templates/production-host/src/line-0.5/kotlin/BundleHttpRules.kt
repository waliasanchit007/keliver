/*
 * What both hosts hold an app's own bundle connection settings to (KeliverBundleHttp.kt, one for each platform;
 * docs/DEVICE_HOST.md, "Hardening the connection to the bundle server"): how a key pin is written, which headers an app
 * may add, and how a request that did not pass is told. The same file in both hosts.
 */
package @@PACKAGE@@

import okio.ByteString
import okio.ByteString.Companion.decodeBase64
import okio.IOException

/** How long an app's own headers may take, for one request. */
internal const val BUNDLE_HEADERS_LIMIT_MILLIS = 5_000L

/** What a report's reason `pin-mismatch` is read from ([reportReason]). */
internal const val PIN_REFUSED = "pin refused: the bundle server's certificates hold none of the public keys this app pins"

/** What a report's reason `config` is read from: the app's own headers were not there, or are not headers. */
internal const val BUNDLE_HEADERS_REFUSED = "bundle headers refused"

/** A request to the bundle server that the app's own settings (KeliverBundleHttp) stopped: like a server that was not reached. */
internal class BundleHttpRefused(message: String) : IOException(message)

/**
 * The SHA-256 of each pinned key. One pin alone is refused: the day that key is replaced, every installed app would stop
 * getting bundles, so the key that comes next is pinned beside it.
 */
internal fun pinnedKeys(pins: List<String>): List<ByteString> {
  val keys = pins.map { pin ->
    val key = if (pin.startsWith("sha256/")) pin.removePrefix("sha256/").decodeBase64() else null
    requireNotNull(key?.takeIf { it.size == 32 }) { "publicKeyPins: '$pin' is not sha256/ and the base64 of a key's SHA-256" }
  }
  require(keys.isEmpty() || keys.distinct().size >= 2) {
    "publicKeyPins: pin at least two different keys, the one in use and the one that replaces it: with one, no installed app gets a bundle after the key changes"
  }
  return keys
}

/** Why the app's [headers] cannot go out with a bundle request; null: they can. Names a header, never its value. */
internal fun bundleHeadersProblem(headers: Map<String, String>): String? {
  for ((name, value) in headers) {
    if (!HEADER_NAME.matches(name) || value.any { it != '\t' && it !in ' '..'~' }) return "'$name' is not a header name with a value in printable ASCII"
    if (name.lowercase() in HOSTS_OWN_HEADERS) return "'$name' is the host's own to set"
  }
  return null
}

private val HEADER_NAME = Regex("^[!#$%&'*+.^_`|~0-9A-Za-z-]+$")

/** They say where a request goes, how its bytes travel, and which of them come back (the size limits count the whole file). */
private val HOSTS_OWN_HEADERS = setOf(
  "host", "connection", "content-length", "transfer-encoding", "keep-alive", "proxy-connection", "te", "trailer", "upgrade",
  "accept-encoding", "range", "if-range",
)
