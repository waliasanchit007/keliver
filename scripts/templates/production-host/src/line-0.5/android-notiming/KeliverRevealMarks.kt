/*
 * The reveal counts' timing marks in a build WITHOUT timing marks (every build type but debug and benchmark: src/notiming, like
 * KeliverTiming.kt): none. [PLATFORM_REVEAL_MARKS] is a constant false, so a report builds no mark text and calls nothing: it is
 * one map lookup and one increment. Scaffolded by keliver-new-production-host.sh into src/notiming.
 */
package @@PACKAGE@@

internal const val PLATFORM_REVEAL_MARKS: Boolean = false

/** No layout-shift probe in a build without marks. */
internal const val PLATFORM_MEASURES_SHIFT: Boolean = false

@Suppress("UNUSED_PARAMETER")
internal fun platformRevealMark(name: String, kind: String, detail: String?) = Unit
