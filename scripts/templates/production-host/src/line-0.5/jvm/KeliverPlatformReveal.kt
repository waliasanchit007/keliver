/*
 * The JVM tests' stand-in for the platform half of the reveal (KeliverReveal.kt's KeliverRevealHost): the Android file needs the
 * Android SDK and the iOS file UIKit, neither of which compiles on the desktop JVM where Keliver's own tests build the 0.5 line's
 * KeliverLine.kt. It gives the container no back dispatcher, posts nothing and writes no timing mark. NOT scaffolded into a host:
 * the scaffolders copy only line-0.5/android and line-0.5/ios.
 */
package @@PACKAGE@@

import androidx.compose.runtime.Composable

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun PlatformRevealBack(enabled: Boolean, content: @Composable () -> Unit) = content()

internal fun platformScreenChanged() = Unit

@Suppress("UNUSED_PARAMETER")
internal fun platformRevealMark(line: String) = Unit

@Suppress("UNUSED_PARAMETER")
internal fun platformRevealLog(line: String) = Unit
