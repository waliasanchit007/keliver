/*
 * Which NSURLSession errors a first start's lookup asks again after (StartPolicy.kt's askAgain): pure Kotlin over the
 * error's domain and code, so that a JVM test holds the table. The Android host's twin is `lookupStalled` in KeliverHost.kt
 * (an exception class per case; here the codes of NSURLErrorDomain).
 */
package @@PACKAGE@@

/** The domain of the errors NSURLSession reports for a request. */
internal const val NS_URL_ERROR_DOMAIN = "NSURLErrorDomain"

// The NSURLError codes (Foundation's NSURLError.h).
internal const val URL_ERROR_TIMED_OUT = -1001L
internal const val URL_ERROR_CANNOT_FIND_HOST = -1003L
internal const val URL_ERROR_CANNOT_CONNECT_TO_HOST = -1004L
internal const val URL_ERROR_NETWORK_CONNECTION_LOST = -1005L
internal const val URL_ERROR_NOT_CONNECTED_TO_INTERNET = -1009L

/**
 * A lookup request that failed because a connection STALLED or BROKE, so that another try can change the answer:
 * timed out (-1001), cannot connect to host (-1004: refused, or no route yet) and network connection lost (-1005:
 * closed before a response). Never: not connected to the internet ([lookupOffline], the screen says so at once), a name
 * that does not resolve (-1003, -1006), TLS (-1200 to -1206), App Transport Security (-1022), a cancelled request (-999),
 * or any other error. Those are the app's setup or the user's, and another try changes nothing.
 */
internal fun urlErrorStalled(domain: String?, code: Long): Boolean =
  domain == NS_URL_ERROR_DOMAIN &&
    (code == URL_ERROR_TIMED_OUT || code == URL_ERROR_CANNOT_CONNECT_TO_HOST || code == URL_ERROR_NETWORK_CONNECTION_LOST)

/**
 * The system says the device has no network (-1009; also international roaming off, -1018, a call in progress, -1019,
 * and data not allowed, -1020): nothing is asked again, and nothing changes before the user comes back or taps.
 */
internal fun urlErrorOffline(domain: String?, code: Long): Boolean =
  domain == NS_URL_ERROR_DOMAIN &&
    (code == URL_ERROR_NOT_CONNECTED_TO_INTERNET || code == -1018L || code == -1019L || code == -1020L)
