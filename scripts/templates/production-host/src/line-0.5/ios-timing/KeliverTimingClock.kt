/*
 * The guest frame profile's clock on iOS, the one KeliverTiming.kt times a frame with. In the Debug and Benchmark
 * configurations only (src/timing). Scaffolded by keliver-new-ios-host.sh; the Android host has its own (android-timing).
 */
package @@PACKAGE@@

import platform.QuartzCore.CACurrentMediaTime

internal fun timingNanos(): Long = (CACurrentMediaTime() * 1_000_000_000.0).toLong()
