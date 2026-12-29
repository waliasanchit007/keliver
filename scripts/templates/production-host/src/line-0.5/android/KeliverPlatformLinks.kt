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

internal fun openLink(context: Context, url: String, route: KeliverLink): Boolean {
  val scheme = url.substringBefore(':')
  // An `https` address is checked where it is opened, in the policy, however the link reached it.
  if (route == KeliverLink.AppPolicy || scheme == "https") return ExternalLinkPolicy.open(context, url)
  return try {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    when (keliverLinkView(scheme, handlers(context, intent), context.packageName)) {
      KeliverLinkView.Resolve -> {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
      }
      KeliverLinkView.Browser -> ExternalLinkPolicy.inBrowser(context, Uri.parse(url))
      KeliverLinkView.Refuse -> false.also { Log.w("KeliverLinks", "a $scheme: link may not open this app") }
    }
  } catch (_: ActivityNotFoundException) {
    false.also { Log.w("KeliverLinks", "no app opens a $scheme: link") }
  } catch (e: Exception) { // it needs a permission this app lacks, or is too long for the system (a RuntimeException)
    false.also { Log.w("KeliverLinks", "a $scheme: link was not opened (${e.javaClass.simpleName})") }
  }
}

private fun handlers(context: Context, intent: Intent): List<String?> =
  context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo?.packageName }
