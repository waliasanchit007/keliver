/*
 * The guest's system bar icons (`SystemBarIcons`): declared because KeliverPage (KeliverLine.kt) does what they say on both platforms.
 * Keliver 0.5.1 and later; an app on 0.5.0 gets groups/no-guest-bars-level.kt.
 */
package @@PACKAGE@@

internal fun guestBarsFeatures(): Set<String> = setOf("keliver.systemBars@1")
