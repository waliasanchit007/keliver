/*
 * The Android half of the 0.5 line's host signals (KeliverLine.kt's KeliverHostSignals; NF5 B3b, docs/nf5-b2/DESIGN.md 3.4):
 * the system's memory warning. Below API 34 it is `ComponentCallbacks2.onTrimMemory` (HostSignals.onTrimMemory keeps
 * RUNNING_LOW, RUNNING_CRITICAL and BACKGROUND and worse); from API 34 the system no longer delivers the running levels to apps
 * (checked in the SDK's ComponentCallbacks2 sources), so the host reads `ActivityManager.MemoryInfo.lowMemory` once the input is
 * idle, from a posted block (a binder call, kept out of the frame callback), at most once per 10 s and only while the guest wants
 * signals (HostSignals does the counting). Scaffolded by
 * keliver-new-production-host.sh; the iOS host has its own file of this name (`didReceiveMemoryWarning`).
 */
package @@PACKAGE@@

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.treehouse.HostSignals

/** The platform's memory warnings, fed to [signals] while this is composed. */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
internal fun PlatformMemorySignals(signals: HostSignals) {
  val context = LocalContext.current.applicationContext
  DisposableEffect(signals, context) {
    val registration = registerMemorySignals(context, signals, Build.VERSION.SDK_INT)
    onDispose { registration.close() }
  }
}

/** [PlatformMemorySignals]' wiring for [sdkInt], without Compose (a unit test passes its own SDK level and context). */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
internal fun registerMemorySignals(context: Context, signals: HostSignals, sdkInt: Int): AutoCloseable {
  if (sdkInt >= 34) {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    // `getMemoryInfo` is a binder call, and HostSignals asks for it from the frame in which the touch settles: POST the read so
    // it runs after that frame, on the main thread, and report a warning from there (the reader itself answers false at once).
    val main = Handler(Looper.getMainLooper())
    val reader: (() -> Boolean)? = manager?.let { m ->
      {
        main.post { if (ActivityManager.MemoryInfo().also { m.getMemoryInfo(it) }.lowMemory) signals.memoryPressure() }
        false
      }
    }
    signals.lowMemoryReader = reader
    // Only the reader this registration set: another content's registration may have replaced it since.
    return AutoCloseable { if (signals.lowMemoryReader === reader) signals.lowMemoryReader = null }
  }
  val callbacks = object : ComponentCallbacks2 {
    override fun onTrimMemory(level: Int) = signals.onTrimMemory(level)

    override fun onConfigurationChanged(newConfig: Configuration) {}

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {}
  }
  context.registerComponentCallbacks(callbacks)
  return AutoCloseable { context.unregisterComponentCallbacks(callbacks) }
}
