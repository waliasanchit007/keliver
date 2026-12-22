/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.compose.gatea.profile

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Every command of the A12 kit's new arms (sample/threeway-guest B1Kit.kt: `prep`, `ready`, `start`, `call`, `emit`,
 * `now`, `nowframe`, `bindwrite`, `bindready`, `bindstep`, `bindframes`, `reset`, `gone`), run once with no device
 * and no emulator, as the host's B1ShellsKit makes them, with the expected counts and a non-empty batch where one is
 * expected (docs/nf5-b1/README.md, "Review round 2"). Why here and not in the sample's own build: the sample's guest
 * links for Zipline's QuickJS only (its test target would be a browser, and `Zipline.get()` has no Node), while this
 * module compiles the kit's files (copied, `copyThreewayScreens`) and already composes the three-way app headlessly
 * against the real generated widgets and Compose runtime, with a dispatcher that runs only when told to. That
 * dispatcher is what makes the test honest about the bind: a recomposer reaches its frame request only after the
 * guest's event loop has run, as on the phone, so a frame asked for in the write's own command finds none (the first
 * emulator dry run's failure, [theFramesOfABindCannotFollowItsWriteAtOnce]).
 *
 * The sequences below MIRROR B1ShellsKit's (`measureCalls`, `measureFresh`, `measureBind`, `runAnim`): a change to one
 * is a change to the other. The host's polling (`await`) is [until] here, one [ProfileRun.kitTick] per poll.
 */
class B1KitCommandsTest {
  private class Kit(val run: ProfileRun) {
    val batches = StringBuilder()

    fun answer(command: String): JsonObject = Json.parseToJsonElement(run.kitCommand(command)).jsonObject

    /** The command's answer, failing the test on an error (the host's `checked`). */
    fun cmd(command: String): JsonObject {
      val a = answer(command)
      if ("error" in a) fail("$command: $a")
      return a
    }

    /** The host's `await`: poll [command] until [key] is true, one turn of the guest's event loop and frames between. */
    fun until(command: String, key: String) {
      repeat(50) {
        if (cmd(command)[key]!!.jsonPrimitive.boolean) return
        run.kitTick()
      }
      fail("$command: $key never true")
    }

    /** The batch bytes sent since the last call; the batch's JSON is kept in [batches]. */
    fun bytes(): Int {
      val (n, wire) = run.kitTakeBatch()
      if (n > 0) batches.append(wire)
      return n
    }

    fun reset() {
      cmd("reset")
      until("gone", "gone")
      run.kitTick()
    }
  }

  private fun withKit(block: (Kit) -> Unit) {
    val run = ProfileRun(Encoding.KOTLINX, timeCalls = false, items = 20, kit = true)
    try {
      run.first()
      val kit = Kit(run)
      kit.bytes() // the list's own batches
      block(kit)
    } finally {
      run.close()
    }
  }

  /** The host's `prepare` (prep, wait for ready) and the answer's `sections`. */
  private fun Kit.prepare(case: String): Int {
    val a = cmd("prep:$case")
    until("ready", "ready")
    return a["sections"]!!.jsonPrimitive.int
  }

  /** The host's `prepareAll`: one go or one section per call, each followed by its frame. Returns the calls made (0: one go). */
  private fun Kit.prepareAll(case: String): Int {
    val sections = prepare(case)
    if (sections == 0) {
      cmd("now")
      cmd("emit")
      return 0
    }
    cmd("start")
    cmd("emit")
    var calls = 0
    while (true) {
      val r = cmd("call")
      calls++
      cmd("emit")
      if (r["done"]!!.jsonPrimitive.boolean) return calls
      assertTrue(calls < 100, "no end to the calls")
    }
  }

  @Test fun theSectionedHeavyShellIsSevenCallsEachWithItsBatch() = withKit { kit ->
    val sections = kit.prepare("heavy-s6")
    assertEquals(6, sections)
    assertEquals(false, kit.answer("prep:heavy-s6")["bound"]!!.jsonPrimitive.boolean)
    kit.until("ready", "ready")
    kit.cmd("start")
    kit.cmd("emit")
    kit.bytes()
    var calls = 0
    var withBatch = 0
    while (true) {
      val r = kit.cmd("call")
      calls++
      kit.cmd("emit")
      if (kit.bytes() > 0) withBatch++
      if (r["done"]!!.jsonPrimitive.boolean) break
      assertTrue(calls < 20, "no end to the calls")
    }
    // The skeleton (which registers the sections) and one call per section.
    assertEquals(7, calls)
    assertEquals(7, withBatch, "every call's frame sends its batch")
    kit.reset()
    // The shell can be prepared again after a reset (the host's 3 + 20 iterations).
    assertEquals(7, kit.prepareAll("heavy-s6"))
  }

  @Test fun aFreshShellIsOneCallAndItsFrame() = withKit { kit ->
    for ((case, sections) in listOf("fresh-heavy" to 0, "fresh-heavy-s6" to 6)) {
      assertEquals(sections, kit.prepare(case), case)
      kit.bytes()
      kit.cmd("now")
      kit.cmd("emit")
      assertTrue(kit.bytes() > 0, "$case: its frame sends the batch")
      kit.reset()
    }
  }

  @Test fun theSectionedFreshShellComposesAllItsSectionsInTheOneCall() = withKit { kit ->
    kit.prepare("fresh-heavy-s6")
    kit.cmd("now")
    kit.cmd("emit")
    kit.bytes()
    // Nothing is left to prepare: the sections were composed in the chrome's own call, so the first `call` is done.
    assertEquals(true, kit.cmd("call")["done"]!!.jsonPrimitive.boolean)
    kit.reset()
  }

  @Test fun theAnimatedValueRowsComposeAndSendTheirBatchInTheOneCommand() = withKit { kit ->
    for (case in listOf("anim-plain-0", "anim-animated-0", "anim-plain-8", "anim-animated-8")) {
      kit.prepare(case)
      kit.bytes()
      kit.cmd("nowframe")
      assertTrue(kit.bytes() > 0, "$case: `nowframe` runs the frame, so the batch is in it")
      kit.reset()
    }
  }

  /** The bound shells' compositions: the entry's, and each section's (the main composition's frame is `emit`'s). */
  @Test fun theBindStepsEveryCompositionAndTheBatchesCarryTheData() = withKit { kit ->
    for ((case, clocks) in listOf("bheavy" to 1, "bheavy-s6" to 7)) {
      // Twice: the epoch and the data of the first bind must not leak into the second preparation.
      repeat(2) { round ->
        kit.batches.clear()
        val calls = kit.prepareAll(case)
        assertEquals(if (clocks == 1) 0 else 7, calls, "$case: the preparation")
        assertTrue(kit.bytes() > 0, "$case: the prepared shell's batch")
        assertTrue("A1042" !in kit.batches.toString(), "$case: the data is not in the prepared shell")
        kit.batches.clear()

        // Per composition, as measureBind: the write, the wait for every recomposer's frame request, then
        // `emit` (the main composition and the batch) and each composition's step, ONE command. The host's own
        // frame (kitTick) runs between the commands, as on the phone: a step whose batch is sent only by that
        // frame (the leak of 943fb867a's order, `bindstep` then `emit`) sends nothing inside its command.
        val w = kit.cmd("bindwrite")
        assertEquals(clocks, w["clocks"]!!.jsonPrimitive.int, "$case: compositions with a clock of their own")
        kit.until("bindready", "ready")
        kit.cmd("emit")
        kit.bytes()
        kit.run.kitTick()
        kit.bytes()
        for (k in 1..clocks) {
          kit.cmd("bindstep:$k")
          assertTrue(kit.bytes() > 0, "$case round $round: step $k sends its batch INSIDE its command (not in the host's frame after it)")
          kit.run.kitTick()
          kit.bytes()
        }
        assertTrue("A1042" in kit.batches.toString(), "$case: the bind's batches carry the data")
        kit.reset()

        // All in one: the write, the wait, then every frame in one command.
        kit.prepareAll(case)
        kit.bytes()
        kit.batches.clear()
        kit.cmd("bindwrite")
        kit.until("bindready", "ready")
        kit.cmd("bindframes")
        assertTrue(kit.bytes() > 0, "$case: the bind's frames send a batch")
        assertTrue("A1042" in kit.batches.toString(), "$case: the one-command bind's batch carries the data")
        kit.reset()
      }
    }
  }

  /** The first emulator dry run's failure, pinned: the frames cannot be asked for in the write's own command. */
  @Test fun theFramesOfABindCannotFollowItsWriteAtOnce() = withKit { kit ->
    kit.prepareAll("bheavy-s6")
    kit.cmd("bindwrite")
    assertEquals(false, kit.cmd("bindready")["ready"]!!.jsonPrimitive.boolean, "the recomposers have not run yet")
    val early = kit.answer("bindstep:1")
    assertTrue("nothing to recompose" in early["error"].toString(), "stepping at once finds nothing: $early")
    kit.until("bindready", "ready")
    kit.bytes()
    kit.cmd("bindstep:1")
    assertTrue(kit.bytes() > 0, "the step's own command sends the batch")
    kit.reset()
  }
}
