/*
 * The Android half of the 0.5 line's links (KeliverLine.kt's KeliverUriHandler; design §45.8): `https` in the app's browser tab
 * and `intent:` as ExternalLinkPolicy handles them; `http`, `tel`, `mailto`, `sms` and whatever else the app lists in
 * KELIVER_LINK_SCHEMES, with a VIEW intent. `tel` opens the dialer, which asks before calling.
 */
package @@PACKAGE@@

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun rememberPlatformLinkOpener(): (url: String, route: KeliverLink) -> Boolean {
  val context = LocalContext.current
  return remember(context) { { url, route -> openLink(context, url, route) } }
}

private fun openLink(context: Context, url: String, route: KeliverLink): Boolean {
  val scheme = url.substringBefore(':').lowercase()
  if (route == KeliverLink.AppPolicy || scheme == "https") return ExternalLinkPolicy.open(context, url)
  val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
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
