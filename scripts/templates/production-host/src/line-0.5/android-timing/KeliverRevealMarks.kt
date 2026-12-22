/*
 * The reveal counts' timing marks in a build that HAS timing marks (the debug and benchmark build types: src/timing, like
 * KeliverTiming.kt). The release build gets android-notiming's file of this name instead: no mark, and no text built for one.
 * Scaffolded by keliver-new-production-host.sh into src/timing; the iOS host has its own (ios-timing).
 */
package @@PACKAGE@@

/** Marks exist in this build: a report builds its mark's text and writes it into the host's timing log. */
internal const val PLATFORM_REVEAL_MARKS: Boolean = true

/** One report as a timing mark (`KeliverTiming.mark`). Only called where [PLATFORM_REVEAL_MARKS]. */
internal fun platformRevealMark(name: String, kind: String, detail: String?) = KeliverTiming.mark(revealMarkName(name, kind, detail))
