/*
 * The guest frame profile's clock on Android, the one KeliverTiming.kt times a frame with. In the debug and benchmark
 * build types only (src/timing). Scaffolded by keliver-new-production-host.sh; the iOS host has its own (ios-timing).
 */
package @@PACKAGE@@

internal fun timingNanos(): Long = System.nanoTime()
