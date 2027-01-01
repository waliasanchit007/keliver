/*
 * This app's one screen: the Keliver screen of the host its Application owns
 * (KeliverHost.kt has what the host does). A rotation recreates this activity,
 * not the host: nothing is looked up or loaded again. Scaffolded by
 * keliver-new-production-host.sh.
 *
 * Back: the manifest has enableOnBackInvokedCallback="true" (Android's predictive back), so from
 * Android 14 the system calls neither Activity.onBackPressed() nor a KEYCODE_BACK handler here. For a
 * back of your own use onBackPressedDispatcher.addCallback or Compose's BackHandler.
 */
package @@PACKAGE@@

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
  /**
   * K1: the route this activity was opened with (a deep link's path), and a re-delivered
   * intent's new one. Only [ROUTE_QUERY_KEYS] of its query reach the screen. This host's
   * manifest declares no deep link, so no link is a route: any app can start this exported
   * activity with any URI. For each deep link you add to the manifest, name its scheme (and a web
   * link's host) in [ROUTE_SCHEMES] and [ROUTE_HOSTS], and its route arrives here.
   */
  private var route by mutableStateOf<KeliverRoute?>(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    // Edge to edge on every Android version, as Android Studio's own Compose template is: the screens
    // handle the window insets (statusBarsPadding, imePadding, a Scaffold's padding, …). The keyboard's
    // inset needs this and windowSoftInputMode="adjustResize" (the manifest).
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    Log.d(TAG, "screen created (the host is the Application's, not this activity's)")
    route = KeliverRoute.from(intent?.dataString, ROUTE_QUERY_KEYS, ROUTE_SCHEMES, ROUTE_HOSTS)
    // keliver.padRoot=true (gradle.properties) brings back the padded root, for an app whose screens do
    // not handle insets. The host's own screens (loading, unavailable) keep clear of the bars either way.
    val root = if (BuildConfig.KELIVER_PAD_ROOT) Modifier.fillMaxSize().safeDrawingPadding() else Modifier.fillMaxSize()
    setContent { KeliverScreen((application as HostApp).keliver, root, route = route) }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    route = KeliverRoute.from(intent.dataString, ROUTE_QUERY_KEYS, ROUTE_SCHEMES, ROUTE_HOSTS)
  }

  // With keliver.updates=on-resume, back in the foreground: look for a newer
  // bundle and apply it in place (W5). Otherwise this does nothing.
  override fun onResume() {
    super.onResume()
    (application as HostApp).keliver.resumed()
  }

  private companion object {
    /**
     * The deep-link query keys a screen may see; every other parameter is dropped (a debug build logs its name). A new key needs a new
     * app release, so list the keys of coming screens before one.
     */
    val ROUTE_QUERY_KEYS: Set<String> = emptySet()

    /** The schemes of the deep links the manifest declares (`myshop`, `https`); any other link is no route. */
    val ROUTE_SCHEMES: Set<String> = emptySet()

    /** The hosts of its web links (`shop.example.com`): an https link to any other host is no route. */
    val ROUTE_HOSTS: Set<String> = emptySet()
  }
}
