/*
 * The JVM tests' stand-in for the platform half of the links (KeliverLine.kt's KeliverUriHandler): it opens nothing. NOT
 * scaffolded into a host.
 */
package @@PACKAGE@@

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.UriHandler

internal fun isPlatformUriHandler(handler: UriHandler): Boolean =
  handler::class.qualifiedName?.startsWith("androidx.compose.ui.platform.") == true

@Composable
internal fun rememberPlatformLinkOpener(): (url: String, route: KeliverLink) -> Boolean = { _, _ -> false }
