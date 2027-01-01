/*
 * What the guest on show says about the system bars (KeliverLine.kt's KeliverPage asks): nothing, because this app is on Keliver 0.5.0,
 * whose libraries cannot tell. The icons suit the host's own look. From 0.5.1 the scaffolder writes groups/guest-bars.kt here.
 */
package @@PACKAGE@@

import androidx.compose.runtime.Composable

private val NOTHING_SAID = GuestBars(null, null, null)

@Composable
internal fun WithGuestBars(content: @Composable (GuestBars) -> Unit) = content(NOTHING_SAID)
