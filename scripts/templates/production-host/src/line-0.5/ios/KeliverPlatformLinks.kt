/*
 * The iOS half of the 0.5 line's links (KeliverLine.kt's KeliverUriHandler; design §45.8): the schemes of KELIVER_LINK_SCHEMES
 * go to the system (`tel` asks before calling). There is no ExternalLinkPolicy on iOS, so `intent:` and an app's own schemes are
 * refused unless the app lists them in KELIVER_LINK_SCHEMES. The system says later whether it opened a link; a failure is logged.
 */
package @@PACKAGE@@

import androidx.compose.runtime.Composable
import platform.Foundation.NSURL
import platform.UIKit.UIApplication

@Composable
internal fun rememberPlatformLinkOpener(): (url: String, route: KeliverLink) -> Boolean = ::openLink

private fun openLink(url: String, route: KeliverLink): Boolean {
  if (route != KeliverLink.Open) return false
  val target = NSURL.URLWithString(url) ?: return false
  val scheme = url.substringBefore(':')
  UIApplication.sharedApplication.openURL(target, options = emptyMap<Any?, Any>()) { opened ->
    if (!opened) println("keliver: the system did not open a $scheme: link")
  }
  return true
}
