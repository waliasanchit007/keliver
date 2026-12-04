/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.sample.benchmarks

import android.content.Intent
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The three-way benchmark's cold start (prototype builds only; docs/THREE_WAY_BENCHMARK.md):
 * `ThreewayActivity` as native Compose, a Keliver guest and a web page in a WebView, each showing the
 * list of 20 items from the fixture API (the Mac's, through `adb reverse`, with a fixed delay).
 * `timeToFullDisplayMs` ends at the frame the route reports fully drawn in: the first draw after
 * the list's data is in the form's tree.
 */
@RunWith(AndroidJUnit4::class)
class ThreewayStartupBenchmark {
  @get:Rule
  val rule = MacrobenchmarkRule()

  @Test fun native() = start("native")

  @Test fun guest() = start("guest")

  @Test fun web() = start("web")

  /**
   * NF5 A6 (docs/nf5-a6/README.md): the guest with the cached first frame, `x=cachedframe` added to
   * the run's own experiments (`-e x parallel` gives the `parallel` arm). The series' unmeasured
   * first launch records the frame; every measured launch then starts with it. Under `cache-first`
   * the frame is composed in the activity's first frame, so `timeToInitialDisplayMs` is about the
   * frame's first draw, and `timeToFullDisplayMs` (the guest's list data drawn) is about the guest
   * taking over. The in-app marks (`frameDrawn`, `tookOver`) are the gates' readings; this is the
   * system's view of the same launches.
   */
  @Test fun cachedFrame() = start("guest", extra = "cachedframe")

  /**
   * Instrumentation argument `localApi=true`: the app serves the fixture itself (LocalFixture; no
   * Mac and no `adb reverse`), as the in-app series do since the second session (NF0's cold start).
   */
  private val localApi: Boolean =
    InstrumentationRegistry.getArguments().getString("localApi").toBoolean()

  /**
   * Instrumentation argument `x`: the activity's experiments (comma-separated; empty = as shipped),
   * e.g. NF4's `prestart,prefetch`. The process acts on `prestart` from what the previous launch
   * recorded (ThreewayPrestart.kt), so the series' setup makes one unmeasured launch with this
   * series' form and experiments first: every measured process then prestarts if, and only if, its
   * own series asks for it (a native or as-shipped series after a prestart one no longer starts a
   * guest code load in its first process).
   */
  private val runExperiments: String = InstrumentationRegistry.getArguments().getString("x").orEmpty()

  /** This series' experiments: the run's, with [extra] (a test's own) added. */
  private var experiments: String = runExperiments

  private fun start(form: String, extra: String = "") {
    experiments = listOf(runExperiments, extra).filter { it.isNotEmpty() }.joinToString(",")
    GatebPhone.recordAndCheck("threeway startup $form localApi=$localApi x=$experiments")
    var primed = false
    rule.measureRepeated(
      packageName = TARGET_PACKAGE,
      metrics = listOf(StartupTimingMetric()),
      iterations = ITERATIONS,
      startupMode = StartupMode.COLD,
      setupBlock = {
        device.wakeUp()
        if (!primed) {
          // Records this series' preference (the activity writes it), then leaves and kills the
          // process, so the measured launch below is still cold.
          startActivityAndWait(launch(form))
          device.wait(Until.hasObject(By.textContains("Order #10001")), 20_000)
          pressHome() // the activity stops: its preference write is flushed
          killProcess()
          primed = true
        }
        pressHome()
      },
    ) {
      startActivityAndWait(launch(form))
      // The list's first row (the WebView's text is visible to UiAutomator through accessibility).
      // Not part of the metric: if it is not found, the trace still has the report.
      device.wait(Until.hasObject(By.textContains("Order #10001")), 20_000)
      // Keep tracing past the report (see GatebStartupBenchmark).
      Thread.sleep(1_000)
    }
  }

  private fun launch(form: String): Intent =
    Intent().setClassName(TARGET_PACKAGE, "dev.keliver.sample.host.threeway.ThreewayActivity")
      .putExtra("form", form)
      .putExtra("overLockScreen", true)
      .putExtra("localApi", localApi)
      .putExtra("x", experiments)

  private companion object {
    const val TARGET_PACKAGE = "dev.keliver.sample"
    const val ITERATIONS = 10
  }
}
