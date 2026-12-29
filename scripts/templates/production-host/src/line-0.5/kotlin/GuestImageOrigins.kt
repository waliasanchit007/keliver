@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package @@PACKAGE@@

import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicReference

/**
 * Where the guests' images may come from: the host's setting beside its request policy (`KeliverConfig.imageOrigins` on
 * Android, `Keliver.shared.imageOrigins` on iOS; docs/DEVICE_HOST.md, "Guest images and the request policy").
 *
 * Null, the default, follows the request policy: with one, images come only from the policy's origin and the bundle server's;
 * with none, from any https address, as before. [Also] names more origins beside those two; [AnyHttps] says "any address"
 * with a policy too. An image address outside the list, or a redirect out of it, is refused before any connection, and the
 * guest gets the image library's fixed "refused" text. Images already in the disk cache, and images that need no network
 * (`data:`, the app's assets), are not affected.
 */
public sealed class ImageOrigins {
  /** Any http(s) address, with or without a request policy: no list (the release network settings still refuse cleartext). */
  public object AnyHttps : ImageOrigins()

  /**
   * The policy's origin and the bundle server's, and [origins] besides: each `https://host` or `https://host:port` (`http`
   * only for a debug server), no path. An entry that is not an origin fails when the host makes its image loader, at the first
   * screen, with an IllegalArgumentException that names it.
   */
  public class Also(origins: Set<String>) : ImageOrigins() {
    public val origins: Set<String> = origins.toSet()
  }
}

/** The setting's name in the host's lines. */
internal const val IMAGE_ORIGINS_SETTING = "imageOrigins"

/**
 * The `allowedImageOrigins` of the guests' image loader for [setting], with the request policy's origin [policyOrigin] (null:
 * no policy) and the bundle server [bundleServer]; null is no list (any address). A default origin the image library cannot
 * list (an IPv6 literal, a host with an `_`) is left out and handed to [skipped].
 */
internal fun guestImageOriginList(setting: ImageOrigins?, policyOrigin: String?, bundleServer: String, skipped: (String) -> Unit = {}): Set<String>? {
  if (setting is ImageOrigins.AnyHttps) return null
  if (setting == null && policyOrigin == null) return null
  val list = LinkedHashSet<String>()
  for (url in listOfNotNull(policyOrigin, bundleServer)) {
    val origin = imageOriginOf(url)
    if (origin == null) skipped(url) else list += origin
  }
  if (setting is ImageOrigins.Also) list += setting.origins
  return list
}

/** `scheme://host:port` of an http(s) [url] whose host the image library can list, else null. */
internal fun imageOriginOf(url: String): String? {
  val separator = url.indexOf("://")
  if (separator <= 0) return null
  val scheme = url.substring(0, separator).lowercase()
  val defaultPort = when (scheme) {
    "https" -> 443
    "http" -> 80
    else -> return null
  }
  val authority = url.substring(separator + 3).takeWhile { it != '/' && it != '?' && it != '#' }
  if ('@' in authority) return null
  val colon = authority.lastIndexOf(':')
  val host = (if (colon < 0) authority else authority.substring(0, colon)).lowercase()
  if (host.isEmpty() || host.any { !(it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-') }) return null
  val port = if (colon < 0) defaultPort else authority.substring(colon + 1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
  return "$scheme://$host:$port"
}

/** The image library's message for an address, or a redirect, outside the list (its RefusedImages.outsideOrigins). */
internal fun isOutsideImageOrigins(message: String?): Boolean =
  message != null && message.startsWith("the image is not loaded (refused): ") && "allowedImageOrigins" in message

/**
 * The host's one line for the first image refused for its origin in this process. It names the setting; a debug build adds the
 * host the image's address names, and a release line holds no address, host, path or query.
 */
internal object ImageOriginRefusals {
  private val said = AtomicBoolean(false)

  /** The line for a refused image at [address], the first time in this process; null after that. */
  fun line(address: String, debug: Boolean): String? {
    if (!said.compareAndSet(false, true)) return null
    val base = "an image was not loaded: its origin is outside the guest image origins ($IMAGE_ORIGINS_SETTING). With a request " +
      "policy, images come only from its origin and the bundle server's: name more with ImageOrigins.Also, or allow any with " +
      "ImageOrigins.AnyHttps. The guest was told the image was refused; later refusals are not logged"
    if (!debug) return base
    val host = imageOriginOf(address)?.substringAfter("://")?.substringBeforeLast(':') ?: "(not an http(s) address)"
    return "$base. The image's address names the host $host (when that host is listed, a redirect from it was refused)"
  }

  /** For tests: forget the line was said. */
  internal fun reset() = said.store(false)
}

/**
 * A debug build's line for each address an image did not load from, the first time: the guest is told only the failure's kind.
 * A release build has none, as an address can hold a token. An image refused for its origin has [ImageOriginRefusals]' line instead.
 */
internal object ImageFailures {
  /** The addresses remembered; the oldest is forgotten for a new one, and would be told again. */
  internal const val MAX_ADDRESSES = 200

  /** A `data:` image is its whole address, and an error of the platform's can be long. */
  private const val MAX_LENGTH = 300

  /** Never changed in place: Coil calls its listener on any thread. */
  private val told = AtomicReference<Set<String>>(emptySet())

  /** The line for an image at [address] that failed with [reason], the first time for this address; null after that, and unless [debug]. */
  fun line(address: String, reason: Throwable, debug: Boolean): String? {
    if (!debug) return null
    val shown = short(address)
    while (true) {
      val now = told.load()
      if (shown in now) return null
      // A set made with `+` keeps the order its elements were added in, so the first ones are the oldest.
      val next = (if (now.size < MAX_ADDRESSES) now else now.drop(now.size - MAX_ADDRESSES + 1).toSet()) + shown
      if (told.compareAndSet(now, next)) break
    }
    return "an image was not loaded: $shown (${short("${reason::class.simpleName}: ${reason.message}")}). Said once for each address, in a debug build only"
  }

  /** [text] on one line, cut at [MAX_LENGTH]. */
  private fun short(text: String): String {
    val start = text.take(MAX_LENGTH).replace('\n', ' ').replace('\r', ' ')
    return if (text.length > MAX_LENGTH) "$start..." else start
  }

  /** For tests: forget the addresses. */
  internal fun reset() = told.store(emptySet())
}
