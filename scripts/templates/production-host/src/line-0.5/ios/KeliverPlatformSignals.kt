/*
 * The iOS half of the 0.5 line's host signals (KeliverLine.kt's KeliverHostSignals; NF5 B3b, docs/nf5-b2/DESIGN.md 3.4): the
 * system's memory warning, `UIApplicationDidReceiveMemoryWarningNotification` (what `didReceiveMemoryWarning` posts), one message
 * to the guest per warning. Scaffolded by keliver-new-ios-host.sh; the Android host has its own file of this name.
 */
package @@PACKAGE@@

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.treehouse.HostSignals
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidReceiveMemoryWarningNotification

/** The platform's memory warnings, fed to [signals] while this is composed. */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
internal fun PlatformMemorySignals(signals: HostSignals) {
  DisposableEffect(signals) {
    val center = NSNotificationCenter.defaultCenter
    val token = center.addObserverForName(
      name = UIApplicationDidReceiveMemoryWarningNotification,
      `object` = null,
      queue = NSOperationQueue.mainQueue,
    ) { signals.memoryPressure() }
    onDispose { center.removeObserver(token) }
  }
}
