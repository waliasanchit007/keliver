/*
 * The iOS half of the 0.5 line's links (KeliverLine.kt's KeliverUriHandler; design §45.8): the schemes of KELIVER_LINK_SCHEMES
 * go to the system (`tel` asks before calling). There is no ExternalLinkPolicy on iOS, so `intent:` and an app's own schemes are
 * refused unless the app lists them in KELIVER_LINK_SCHEMES. A scheme this app declares itself (CFBundleURLTypes) is refused:
 * it would open this app. The app's own universal links go to Safari (iOS does not hand an app its own link back), so they need
 * no rule here. The system says later whether it opened a link; a failure is logged.
 */
package @@PACKAGE@@

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.UriHandler
import platform.Foundation.NSBundle
import platform.Foundation.NSURL
import platform.UIKit.UIApplication

/** Whether [handler] is Compose's own (the app set none): not a handler of the app's. */
internal fun isPlatformUriHandler(handler: UriHandler): Boolean =
  handler::class.qualifiedName?.startsWith("androidx.compose.ui.platform.") == true

@Composable
internal fun rememberPlatformLinkOpener(): (url: String, route: KeliverLink) -> Boolean = ::openLink

private fun openLink(url: String, route: KeliverLink): Boolean {
  if (route != KeliverLink.Open) return false
  val target = NSURL.URLWithString(url) ?: return false
  val scheme = url.substringBefore(':')
  if (scheme in ownSchemes()) {
    println("keliver: a $scheme: link may not open this app")
    return false
  }
  UIApplication.sharedApplication.openURL(target, options = emptyMap<Any?, Any>()) { opened ->
    if (!opened) println("keliver: the system did not open a $scheme: link")
  }
  return true
}

private fun ownSchemes(): List<String> =
  (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleURLTypes") as? List<*>).orEmpty()
    .flatMap { (it as? Map<*, *>)?.get("CFBundleURLSchemes") as? List<*> ?: emptyList<Any>() }
    .mapNotNull { (it as? String)?.lowercase() }
