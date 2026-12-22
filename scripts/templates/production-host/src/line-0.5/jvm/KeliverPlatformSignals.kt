/*
 * The JVM tests' stand-in for the platform half of the host signals (KeliverLine.kt's KeliverHostSignals): the Android file needs
 * the Android SDK and the iOS file UIKit, neither of which compiles on the desktop JVM where Keliver's own tests build the 0.5
 * line's KeliverLine.kt (as the iOS theme file stands in for the Android one). It feeds no memory warning. NOT scaffolded into a
 * host: the scaffolders copy only line-0.5/android and line-0.5/ios.
 */
package @@PACKAGE@@

import androidx.compose.runtime.Composable
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.treehouse.HostSignals

@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
internal fun PlatformMemorySignals(signals: HostSignals) {}
