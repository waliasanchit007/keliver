/*
 * The Android half of the 0.5 line's links (KeliverLine.kt's KeliverUriHandler; design §45.8): `https` in the app's browser tab
 * and `intent:` as ExternalLinkPolicy handles them; `http`, `tel`, `mailto`, `sms` and whatever else the app lists in
 * KELIVER_LINK_SCHEMES, with a VIEW intent that declares BROWSABLE and names no component. A link this app would itself take
 * (its own deep and app links) never opens this app: an `https` or `http` one goes to the browser, any other is refused.
 * `tel` opens the dialer, which asks before calling.
 */
package @@PACKAGE@@

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.AndroidUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.UriHandler

/** Whether [handler] is Compose's own (the app set none): not a handler of the app's. */
internal fun isPlatformUriHandler(handler: UriHandler): Boolean = handler is AndroidUriHandler

@Composable
internal fun rememberPlatformLinkOpener(): (url: String, route: KeliverLink) -> Boolean {
  val context = LocalContext.current
  return remember(context) { { url, route -> openLink(context, url, route) } }
}

private fun openLink(context: Context, url: String, route: KeliverLink): Boolean {
  if (route == KeliverLink.AppPolicy) return ExternalLinkPolicy.open(context, url)
  val scheme = url.substringBefore(':')
  val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
  when (keliverLinkView(scheme, handlers(context, intent), context.packageName)) {
    KeliverLinkView.Resolve -> if (scheme == "https") return ExternalLinkPolicy.open(context, url)
    KeliverLinkView.Browser -> {
      // The selector is what is resolved (a browser), the VIEW of the link is what it is given. A selector needs no <queries>.
      val browser = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
      if (keliverOpensThisApp(handlers(context, browser), context.packageName)) {
        return false.also { Log.w("KeliverLinks", "a $scheme: link may not open this app") }
      }
      intent.selector = browser
    }
    KeliverLinkView.Refuse -> return false.also { Log.w("KeliverLinks", "a $scheme: link may not open this app") }
  }
  if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  return try {
    context.startActivity(intent)
    true
  } catch (_: ActivityNotFoundException) {
    false.also { Log.w("KeliverLinks", "no app opens a $scheme: link") }
  } catch (_: SecurityException) {
    false.also { Log.w("KeliverLinks", "a $scheme: link needs a permission this app lacks") }
  }
}

private fun handlers(context: Context, intent: Intent): List<String?> =
  context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo?.packageName }
