/*
 * The reveal counts' timing marks in a build that HAS timing marks (Xcode's KELIVER_TIMING = YES: Debug and Benchmark; src/timing,
 * like KeliverTiming.kt). Any other build gets ios-notiming's file of this name: no mark, and no text built for one.
 * Scaffolded by keliver-new-ios-host.sh into src/timing; the Android host has its own (android-timing).
 */
package @@PACKAGE@@

/** Marks exist in this build: a report builds its mark's text and writes it into the host's timing log. */
internal const val PLATFORM_REVEAL_MARKS: Boolean = true

/** One report as a timing mark (`KeliverTiming.mark`). Only called where [PLATFORM_REVEAL_MARKS]. */
internal fun platformRevealMark(name: String, kind: String, detail: String?) = KeliverTiming.mark(revealMarkName(name, kind, detail))
