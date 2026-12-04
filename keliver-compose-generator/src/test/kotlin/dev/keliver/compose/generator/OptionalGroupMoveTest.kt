/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.keliver.compose.generator

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * SIZE_OPTIONS step 3: a pre-freeze move of a declaration from core into an optional group. [checkAppendOnly] still refuses
 * every removal; the one exception is a `moved` record, accepted only while the old lock is not frozen.
 */
class OptionalGroupMoveTest {
  private val key = "androidx.compose.material3/TimeInput(state:X)"
  private val entry = LockEntry(tag = 3, name = "GenTimeInput1", params = mapOf("state" to 1), since = 1, wire = mapOf("state" to 1))
  private val old = Lock("core", level = 4, nextWidgetTag = 4, widgets = mapOf(key to entry))
  private val movedKey = "widget $key"

  private fun lockOf(path: String) = lockJson.decodeFromString(Lock.serializer(), File(path).readText())

  @Test fun aRemovalWithoutARecordIsStillRefused() {
    val new = old.copy(widgets = emptyMap())
    assertEquals(listOf("widget $key was removed (retire it with reserved tags instead)"), checkAppendOnly(old, new))
  }

  @Test fun aRecordedMoveOfAnUnfrozenLockIsTheOneRemovalAccepted() {
    val new = old.copy(widgets = emptyMap(), moved = mapOf(movedKey to "material3-pickers"))
    assertEquals(emptyList(), checkAppendOnly(old, new))
    // The record then stays: a later generation that still lists it passes, one that drops it does not.
    assertEquals(emptyList(), checkAppendOnly(new, new))
    assertEquals(
      listOf("the record that $movedKey moved to material3-pickers was dropped or changed"),
      checkAppendOnly(new, new.copy(moved = emptyMap())),
    )
    assertEquals(
      listOf("the record that $movedKey moved to material3-pickers was dropped or changed"),
      checkAppendOnly(new, new.copy(moved = mapOf(movedKey to "material3-overlays"))),
    )
  }

  @Test fun aMoveIsRefusedAfterTheFreeze() {
    val frozen = old.copy(frozen = true)
    val new = frozen.copy(widgets = emptyMap(), moved = mapOf(movedKey to "material3-pickers"))
    val problems = checkAppendOnly(frozen, new)
    assertTrue(problems.any { "cannot move to material3-pickers: the lock is frozen" in it }, problems.toString())
    assertTrue(problems.any { "widget $key was removed" in it }, problems.toString())
    // The generator refuses it before it writes anything.
    val e = assertFailsWith<IllegalArgumentException> { LockBuilder(frozen).move("widget", key, "material3-pickers") }
    assertTrue("frozen" in e.message.orEmpty(), e.message)
  }

  @Test fun aFrozenLockNeverUnfreezes() {
    val frozen = old.copy(frozen = true)
    assertEquals(listOf("the lock was unfrozen"), checkAppendOnly(frozen, frozen.copy(frozen = false)))
    assertEquals(emptyList(), checkAppendOnly(frozen, frozen))
  }

  @Test fun aRecordedMoveCannotLeaveTheEntryInTheLock() {
    val new = old.copy(moved = mapOf(movedKey to "material3-pickers"))
    assertEquals(listOf("widget $key is recorded as moved to material3-pickers but is still in this lock"), checkAppendOnly(old, new))
  }

  @Test fun theBuilderDropsTheEntryRecordsTheMoveAndKeepsItsTagReserved() {
    val builder = LockBuilder(old)
    builder.move("widget", key, "material3-pickers")
    val built = builder.build()
    assertEquals(emptyMap(), built.widgets)
    assertEquals(mapOf(movedKey to "material3-pickers"), built.moved)
    assertEquals(old.nextWidgetTag, built.nextWidgetTag, "the tag stays reserved: the counter does not go back")
    assertEquals(emptyList(), checkAppendOnly(old, built))
    // Idempotent: a second generation from the built lock changes nothing.
    val again = LockBuilder(built).apply { move("widget", key, "material3-pickers") }.build()
    assertEquals(built, again)
    assertFailsWith<IllegalArgumentException> { LockBuilder(built).move("widget", key, "material3-overlays") }
    assertFailsWith<IllegalArgumentException> { LockBuilder(old).move("widget", key, "core") }
  }

  @Test fun theCheckedInCoreLockRecordsEveryMoveAndTheTargetsOwnThem() {
    val core = lockOf("core.lock.json")
    val pickers = lockOf("material3-pickers.lock.json")
    val overlays = lockOf("material3-overlays.lock.json")
    val targets = mapOf("material3-pickers" to pickers, "material3-overlays" to overlays)
    val config = loadConfig(File("core.json"))
    assertEquals(config.moved.size, core.moved.size, "every move in core.json is in the lock")
    assertFalse(core.frozen, "the lock freezes at the v0.5.0 tag, not before")
    for ((record, group) in core.moved) {
      val kind = record.substringBefore(' ').let { if (it == "remote") "remote object" else it }
      val id = record.removePrefix("$kind ")
      val target = targets[group] ?: error("$record moved to an unknown group $group")
      val owns = when (kind) {
        "widget" -> id in target.widgets
        "remote object" -> id in target.remotes
        else -> error("kind $kind")
      }
      assertTrue(owns, "$record: group $group's lock has no such entry")
      val inCore = when (kind) {
        "widget" -> id in core.widgets
        else -> id in core.remotes
      }
      assertFalse(inCore, "$record is still in core's lock")
    }
    // What moved: TimeInput and the picker states to the pickers, the sheet and tooltip states to the overlays.
    assertEquals(1, pickers.widgets.size)
    assertEquals(
      setOf("androidx.compose.material3.DatePickerState", "androidx.compose.material3.DateRangePickerState", "androidx.compose.material3.TimePickerState"),
      pickers.remotes.keys,
    )
    assertEquals(emptyMap(), overlays.widgets)
    assertEquals(setOf("androidx.compose.material3.SheetState", "androidx.compose.material3.TooltipState"), overlays.remotes.keys)
    // Navigation and container states stay in core.
    for (stays in listOf("DrawerState", "SnackbarHostState", "TopAppBarState", "SwipeToDismissBoxState")) {
      assertTrue(core.remotes.keys.any { it.endsWith(".$stays") }, stays)
    }
  }

  @Test fun theFreezeRefusesTheCheckedInProductLocksTooIfTheyAreFrozenAfterAMove() {
    // At the v0.5.0 tag the release step sets "frozen": true; what the lock then records is the whole history: the moves too.
    val core = lockOf("core.lock.json")
    val frozen = core.copy(frozen = true)
    assertEquals(emptyList(), checkAppendOnly(frozen, frozen))
    // A further move (a new record) is refused from then on.
    val another = frozen.copy(moved = frozen.moved + ("widget androidx.compose.material3/Text(x)" to "material3-pickers"))
    assertTrue(checkAppendOnly(frozen, another).isNotEmpty())
  }
}
