/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.sample.host.threeway

import app.cash.zipline.Zipline
import dev.keliver.sample.threeway.ThreewayB1
import dev.keliver.treehouse.TreehouseApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * NF5 B1's A12 kit, the host's half (`--es x b1 --es bench b1`; docs/nf5-b1/README.md, "A12 shells
 * run"). After the list's data is drawn, for each case (a loading shell of B1Shells.kt, or `full`,
 * the detail with its data; `x=b1,heavy` makes `full` the heavy detail), it has the guest compose it
 * HIDDEN in its own sub-composition (the guest's B1Kit.kt), [warmup] + [iterations] times each way:
 *  - unpaused: `now` composes and applies it in one call;
 *  - per budget (pause checks per slice): `start`, then one `slice` per call until the last applies.
 * Each guest call is made on the Zipline thread and timed there with [System.nanoTime] (QuickJS's
 * `Date.now` steps in milliseconds; the guest's own reading is logged as `guestMs`, a cross-check).
 * The guest's next frame sends the batch; that is not timed here. Between two compositions the host
 * waits for the guest's frame that makes (`ready`) or removes (`gone`) the hidden entry.
 *
 * One JSON line per case (`"b1":"case"`), then `"b1":"end"`; the activity logs `"done":true` after.
 */
internal class B1ShellsKit(
  private val app: TreehouseApp<*>,
  private val zipline: Zipline,
  private val cases: List<String>,
  private val budgets: List<Int>,
  private val warmup: Int,
  private val iterations: Int,
  private val log: (String) -> Unit,
) {
  private var service: ThreewayB1? = null

  /** One guest command on the Zipline thread: its wall time there (ms) and its answer. */
  private suspend fun call(command: String): Pair<Double, JSONObject> = withContext(app.dispatchers.zipline) {
    // Taken once, on the Zipline thread, and kept: closing a taken service closes the guest's binding.
    val s = service ?: zipline.take<ThreewayB1>("threewayB1").also { service = it }
    val began = System.nanoTime()
    val answer = s.b1(command)
    (System.nanoTime() - began) / 1e6 to JSONObject(answer)
  }

  private suspend fun checked(command: String): Pair<Double, JSONObject> {
    val r = call(command)
    check(!r.second.has("error")) { "$command: ${r.second.getString("error")}" }
    return r
  }

  /** Polls [command] until its answer's [key] is true (the guest's next frames), at most 5 s. */
  private suspend fun await(command: String, key: String) {
    repeat(300) {
      if (call(command).second.optBoolean(key)) return
      delay(16)
    }
    error("$command: $key never true")
  }

  suspend fun run() {
    call("nop") // takes the service
    val nop = List(200) { call("nop").first }
    for (case in cases) {
      val line = JSONObject().put("b1", "case").put("case", case).put("warmup", warmup).put("iterations", iterations)
        .put("nopMs", median(nop).r())
      val ok = runCatching { measure(case, line) }
      if (ok.isFailure) line.put("error", ok.exceptionOrNull().toString())
      log(line.toString())
    }
    log(JSONObject().put("b1", "end").toString())
  }

  private suspend fun measure(case: String, line: JSONObject) {
    val unpaused = ArrayList<Double>()
    val unpausedGuest = ArrayList<Double>()
    repeat(warmup + iterations) { i ->
      checked("prep:$case")
      await("ready", "ready")
      val (ms, r) = checked("now")
      reset()
      if (i >= warmup) {
        unpaused += ms
        unpausedGuest += r.getDouble("guestMs")
      }
    }
    line.put("unpausedMs", median(unpaused).r()).put("unpausedP90Ms", p90(unpaused).r()).put("unpausedMaxMs", unpaused.max().r())
      .put("unpausedGuestMs", median(unpausedGuest).r())
    val parts = JSONArray()
    for (budget in budgets) {
      val starts = ArrayList<Double>()
      val counts = ArrayList<Double>()
      val maxes = ArrayList<Double>()
      val sums = ArrayList<Double>()
      val all = ArrayList<Double>()
      repeat(warmup + iterations) { i ->
        checked("prep:$case")
        await("ready", "ready")
        val (startMs, _) = checked("start")
        val slices = ArrayList<Double>()
        while (true) {
          check(slices.size < 10_000) { "$case budget $budget: no end to the slices" }
          val (ms, r) = checked("slice:$budget")
          slices += ms
          if (r.getBoolean("done")) break
        }
        reset()
        if (i >= warmup) {
          starts += startMs
          counts += slices.size.toDouble()
          maxes += slices.max()
          sums += slices.sum()
          all += slices
        }
      }
      parts.put(
        JSONObject().put("budget", budget).put("startMs", median(starts).r()).put("slices", median(counts).r())
          .put("sliceMedianMs", median(all).r()).put("sliceMaxMedianMs", median(maxes).r()).put("sliceMaxP90Ms", p90(maxes).r())
          .put("sliceMaxMaxMs", maxes.max().r()).put("sumMs", median(sums).r()),
      )
    }
    line.put("budgets", parts)
  }

  private suspend fun reset() {
    checked("reset")
    await("gone", "gone")
  }

  private fun median(xs: List<Double>): Double {
    val s = xs.sorted()
    return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
  }

  private fun p90(xs: List<Double>): Double {
    val s = xs.sorted()
    return s[minOf(s.size - 1, kotlin.math.ceil(0.9 * s.size).toInt() - 1)]
  }

  private fun Double.r(): Double = Math.round(this * 100) / 100.0
}
