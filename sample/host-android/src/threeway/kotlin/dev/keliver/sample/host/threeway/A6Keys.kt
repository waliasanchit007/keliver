/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.sample.host.threeway

import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * NF5 A6's pure pieces (docs/nf5-a6/README.md), free of Android so the host's unit tests run them:
 * the configuration part of the frame key, the key as flat fields (what the bench remembers of the
 * last frame it wrote, so a miss can name the field that differs: gate A-7), the lookup's throttle
 * model (gate A-2b), and the A-5 draw sequence's encoding.
 */
internal object A6Keys {
  /**
   * The key's configuration (docs/SHOW_BEFORE_COMPUTE.md 5.1), the fields this bench reads in onCreate:
   * the window's size in dp rounded to 8, the density, the orientation, the font scale rounded to 0.05,
   * the locale, the layout direction, dark mode, the time zone and the 24-hour setting. Insets and
   * navigation mode are not in it (the window is not attached yet in onCreate); the A12 does not
   * change them between launches.
   */
  fun configuration(
    widthDp: Float,
    heightDp: Float,
    density: Float,
    landscape: Boolean,
    fontScale: Float,
    locale: String,
    rtl: Boolean,
    night: Boolean,
    timeZone: String,
    is24Hour: Boolean,
  ): String = listOf(
    "w" to round8(widthDp).toString(),
    "h" to round8(heightDp).toString(),
    "density" to String.format(Locale.US, "%.2f", density),
    "orientation" to if (landscape) "landscape" else "portrait",
    "fontScale" to String.format(Locale.US, "%.2f", (fontScale * 20f).roundToInt() / 20f),
    "locale" to locale,
    "direction" to if (rtl) "rtl" else "ltr",
    "night" to if (night) "yes" else "no",
    "timeZone" to timeZone,
    "h24" to if (is24Hour) "yes" else "no",
  ).joinToString(";") { (k, v) -> "$k=$v" }

  private fun round8(dp: Float): Int = (dp / 8f).roundToInt() * 8

  /**
   * The key as flat fields: each part of the frame key, the session's label (a hash, never the id),
   * the host build, and each configuration field as `configuration.<name>`.
   */
  fun fields(
    release: String,
    engine: String,
    widgetVersion: String,
    schemaHash: String,
    route: String,
    configuration: String,
    variant: String,
    session: String,
    hostBuild: String,
  ): Map<String, String> {
    val out = linkedMapOf(
      "release" to release,
      "engine" to engine,
      "widgetVersion" to widgetVersion,
      "schemaHash" to schemaHash,
      "route" to route,
      "variant" to variant,
      "session" to session,
      "hostBuild" to hostBuild,
    )
    for (part in configuration.split(';')) {
      if (part.isEmpty()) continue
      out["configuration." + part.substringBefore('=')] = part.substringAfter('=', "")
    }
    return out
  }

  /** The fields whose values differ between [last] and [now] (a field in one only counts), sorted. */
  fun diff(last: Map<String, String>, now: Map<String, String>): List<String> =
    (last.keys + now.keys).filter { last[it] != now[it] }.sorted()

  /** One field per line, `name=value`; values never hold a line break (they are built above). */
  fun encode(fields: Map<String, String>): String =
    fields.entries.joinToString("\n") { (k, v) -> "$k=" + v.replace('\n', ' ') }

  fun decode(text: String?): Map<String, String> {
    if (text.isNullOrEmpty()) return emptyMap()
    return text.split('\n').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
  }

  /**
   * The throttled lookup's model (gate A-2b: "a server behind a 3G profile: 300 ms RTT, 1.6 Mbit/s,
   * cold DNS and TLS"): [setupRoundTrips] round trips before the request can go (DNS, TCP and TLS 1.3:
   * 3), then the request's own round trip, then [bytes] at [kilobitsPerSecond]. No loss, no slow start.
   */
  fun lookupDelayMillis(roundTripMillis: Int, kilobitsPerSecond: Int, setupRoundTrips: Int, bytes: Int): Long {
    require(roundTripMillis >= 0 && kilobitsPerSecond > 0 && setupRoundTrips >= 0 && bytes >= 0)
    val transfer = ceil(bytes * 8.0 / kilobitsPerSecond).toLong()
    return (setupRoundTrips + 1L) * roundTripMillis + transfer
  }

  /**
   * A-5's pixel check: how many of two equally sized ARGB images' pixels differ, and their bounding
   * box (`differing=<n>` and, when any differ, `;box=<x0>,<y0>-<x1>,<y1>`). [width] is both images'.
   */
  fun pixelDiff(a: IntArray, b: IntArray, width: Int): String {
    require(a.size == b.size && width > 0 && a.size % width == 0)
    var differing = 0
    var x0 = Int.MAX_VALUE
    var y0 = Int.MAX_VALUE
    var x1 = -1
    var y1 = -1
    for (i in a.indices) {
      if (a[i] == b[i]) continue
      differing++
      val x = i % width
      val y = i / width
      if (x < x0) x0 = x
      if (y < y0) y0 = y
      if (x > x1) x1 = x
      if (y > y1) y1 = y
    }
    return if (differing == 0) "differing=0" else "differing=$differing;box=$x0,$y0-$x1,$y1"
  }

  /**
   * The A-5 draw sequence, run-length encoded: each run of window draws in one state as
   * `<state>@<ms of its first draw>x<count>`, comma-separated. States: `N` nothing of the screen
   * (before the frame or the guest's content), `F` the cached frame, `D` the guest's tree with the
   * list's data, `L` the guest's tree without it (its loading state).
   */
  class DrawSequence {
    private val runs = ArrayList<Triple<Char, Long, Int>>()

    fun add(state: Char, atMillis: Long) {
      val last = runs.lastOrNull()
      if (last != null && last.first == state) {
        runs[runs.size - 1] = Triple(state, last.second, last.third + 1)
      } else {
        runs += Triple(state, atMillis, 1)
      }
    }

    fun encode(offsetMillis: Long): String =
      runs.joinToString(",") { (state, at, n) -> "$state@${at - offsetMillis}x$n" }

    val isEmpty: Boolean get() = runs.isEmpty()
  }
}
