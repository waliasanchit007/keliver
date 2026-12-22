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

  private fun rootLockOf(path: String) = lockJson.decodeFromString(RootLock.serializer(), File(path).readText())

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
    // The lock freezes with the v0.5.0 release step (RELEASING.md F3), which also copies it: frozen exactly when its copy exists.
    assertEquals(File("src/test/resources/product-0.5.0/core.lock.json").exists(), core.frozen, "core is frozen only by the release step that copies it")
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
    // What moved: TimeInput and the picker states to the pickers, the sheet and tooltip states to the overlays. (MS4-18 added the
    // pickers' other five widgets to the group directly: TimePicker, DatePicker, DateRangePicker and the two dialogs.)
    assertEquals(6, pickers.widgets.size)
    assertEquals(
      setOf("androidx.compose.material3.DatePickerState", "androidx.compose.material3.DateRangePickerState", "androidx.compose.material3.TimePickerState"),
      pickers.remotes.keys,
    )
    // MS4-18 added the overlays' eight widgets to the group directly (none moved: none was ever core's), and MS4-17b the
    // tooltips (TooltipBox and its two TooltipScope receivers, design §31), and MS4-17h the exposed dropdown box and its member menu (§40).
    assertEquals(
      listOf(
        "AlertDialog", "BasicAlertDialog", "BottomSheetScaffold", "DockedSearchBar", "DropdownMenu", "DropdownMenuItem",
        "ExposedDropdownMenuBox", "ExposedDropdownMenuBoxScope.ExposedDropdownMenu", "ModalBottomSheet", "SearchBar",
        "TooltipBox", "TooltipScope.PlainTooltip", "TooltipScope.RichTooltip",
      ),
      overlays.widgets.keys.map { it.substringAfter('/').substringBefore('(') }.sorted(),
    )
    assertEquals(setOf("androidx.compose.material3.SheetState", "androidx.compose.material3.TooltipState"), overlays.remotes.keys)
    // Navigation and container states stay in core.
    for (stays in listOf("DrawerState", "SnackbarHostState", "TopAppBarState", "SwipeToDismissBoxState")) {
      assertTrue(core.remotes.keys.any { it.endsWith(".$stays") }, stays)
    }
  }

  @Test fun everyFrozen050LockCopyStillHoldsInTheCheckedInLock_vacuousUntilTheReleaseStepCopiesThem() {
    // The release step of v0.5.0 copies each frozen lock to src/test/resources/product-0.5.0/ (RELEASING.md): the four group
    // locks (frozen) and root.lock.json, values.lock.json and core-extras.lock.json (append-only, no frozen flag; the extras
    // are held by ExtrasLockTest, and a copy that is missing is caught by the test below). Until then the folder holds no
    // lock and this passes VACUOUSLY (the name says so); once it holds copies, each is checked against the checked-in lock.
    val copies = File("src/test/resources/product-0.5.0").listFiles { f -> f.name.endsWith(".lock.json") }.orEmpty().sortedBy { it.name }
    println("product-0.5.0 frozen fixtures: ${copies.map { it.name }.ifEmpty { listOf("none yet: vacuous pass") }}")
    for (copy in copies) {
      val problems = when (copy.name) {
        // The extras lock has no `frozen` flag; ExtrasLockTest holds it to its copy.
        "core-extras.lock.json" -> continue
        "root.lock.json" -> checkRootAppendOnly(rootLockOf(copy.path), rootLockOf(copy.name))
        "values.lock.json" -> checkValuesAppendOnly(
          lockJson.decodeFromString(ValuesLock.serializer(), copy.readText()),
          lockJson.decodeFromString(ValuesLock.serializer(), File(copy.name).readText()),
        )
        else -> {
          val frozen = lockOf(copy.path)
          assertTrue(frozen.frozen, "${copy.name} is not marked frozen")
          assertTrue(lockOf(copy.name).frozen, "${copy.name}: the checked-in lock is no longer frozen")
          checkAppendOnly(frozen, lockOf(copy.name))
        }
      }
      assertEquals(emptyList(), problems, "${copy.name}: the checked-in lock no longer holds the frozen one")
    }
  }

  /** The seven locks the freeze copies (RELEASING.md): the four group locks (frozen), root and values, and core's extras. */
  private val copiedLocks = listOf("core", "coil", "material3-pickers", "material3-overlays", "root", "values", "core-extras")

  @Test fun onceTheFreezeHasStartedEveryLockIsFrozenAndCopied_aMissingCopyOrFlagFailsInsteadOfPassingVacuously() {
    // The per-copy test above passes for a lock whose copy is MISSING (it only checks the copies that exist), so a freeze
    // that forgot one lock would guard nothing for it. Once any group lock is frozen or any copy exists, all seven copies
    // must exist and the four group locks must be frozen, in the checked-in tree and in its copy.
    val folder = File("src/test/resources/product-0.5.0")
    val present = folder.listFiles { f -> f.name.endsWith(".lock.json") }.orEmpty().map { it.name.removeSuffix(".lock.json") }.toSet()
    val groups = copiedLocks.take(4)
    val flagged = groups.filter { lockOf("$it.lock.json").frozen }
    if (present.isEmpty() && flagged.isEmpty()) return // before the freeze: nothing to hold yet
    assertEquals(emptyList<String>(), copiedLocks - present, "the freeze copied only ${present.sorted()}: every lock must be copied to $folder")
    assertEquals(emptySet<String>(), present - copiedLocks.toSet(), "an unexpected lock in $folder")
    assertEquals(groups, flagged, "the freeze set \"frozen\": true in only ${flagged}: every group lock must be frozen")
    for (g in groups) assertTrue(lockOf("${folder.path}/$g.lock.json").frozen, "the copy of $g.lock.json is not frozen")
  }

  @Test fun everyLockTheReleaseStepCopiesExistsNow() {
    // The seven locks RELEASING.md names are checked in, so the release step is only the copy.
    for (name in copiedLocks) {
      assertTrue(File("$name.lock.json").isFile, "$name.lock.json")
    }
  }

  @Test fun aMissingSiblingGuestFolderFailsLoudly() {
    val here = File(".").absoluteFile
    assertEquals(listOf(here), siblingRoots(here.path))
    val e = assertFailsWith<IllegalArgumentException> { siblingRoots(here.path + File.pathSeparator + "no/such/guest/folder") }
    assertTrue("--sibling-guest" in e.message.orEmpty() && "no/such/guest/folder" in e.message.orEmpty(), e.message)
  }

  @Test fun aMovedEntryCannotAlsoBeDeclaredOrListedAsARemoteObject() {
    fun config(text: String) = File.createTempFile("moved", ".json").apply {
      deleteOnExit()
      writeText(text)
    }
    val head = """"group": "g", "schemaPackage": "p", "schemaName": "G""""
    val widget = "a.B(x)"
    val declared = runCatching {
      loadConfig(config("""{$head, "declarations": ["$widget"], "moved": [{"widget": "$widget", "to": "h"}]}"""))
    }.exceptionOrNull()
    assertTrue("still listed in declarations or remoteObjects" in declared?.message.orEmpty(), declared?.message)
    val remote = runCatching {
      loadConfig(config("""{$head, "remoteObjects": ["a.S|x=y"], "moved": [{"remote": "a.S", "to": "h"}]}"""))
    }.exceptionOrNull()
    assertTrue("still listed in declarations or remoteObjects" in remote?.message.orEmpty(), remote?.message)
  }

  @Test fun aKeyRecordedAsMovedCannotBeAddedAgain() {
    val moved = old.copy(widgets = emptyMap(), moved = mapOf(movedKey to "material3-pickers"))
    val readded = moved.copy(widgets = mapOf(key to entry.copy(tag = 41)))
    val problems = checkAppendOnly(moved, readded)
    assertTrue(problems.any { "recorded as moved to material3-pickers and cannot be added to this lock again" in it }, problems.toString())
  }

  @Test fun aMoveOfAKeyTheLockDoesNotHaveIsRefused() {
    val e = assertFailsWith<IllegalArgumentException> { LockBuilder(old).move("widget", "androidx.compose.material3/TimeInptu(state:X)", "material3-pickers") }
    assertTrue("nothing to move" in e.message.orEmpty(), e.message)
    assertFailsWith<IllegalArgumentException> { LockBuilder(old).move("remote object", "no.such.Class", "material3-pickers") }
    // An already recorded move stays idempotent even though the entry is gone.
    val built = LockBuilder(old).apply { move("widget", key, "material3-pickers") }.build()
    LockBuilder(built).move("widget", key, "material3-pickers")
  }

  @Test fun noNameOfTheSharedMaterial3GuestPackageIsDeclaredByTwoModules() {
    // Core and the optional material3 groups write into dev.keliver.compose.material3: a name two of them declare is a
    // duplicate on JS, wasm and iOS, and a classpath-order lottery on the JVM (the review of #385, H1).
    // The modules are derived from the configs, as build.gradle's `--sibling-guest` is: core, and every group config with a
    // `guestFileSuffix` (it writes into core's guest package; its guest module is keliver-compose-<group>-compose).
    val writers = File(".").listFiles { f -> f.name.endsWith(".json") && !f.name.endsWith(".lock.json") }.orEmpty()
      .filter { Regex("\"guestFileSuffix\"\\s*:\\s*\"[^\"]+\"").containsMatchIn(it.readText()) }.map { it.name.removeSuffix(".json") }.sorted()
    assertEquals(listOf("material3-overlays", "material3-pickers"), writers, "the groups that share core's guest package")
    val roots = (listOf("core") + writers).associateWith { "../keliver-compose-$it-compose/src/commonMain/kotlin" }
    val pkg = "dev.keliver.compose.material3"
    val byModule = roots.mapValues { (_, dir) -> scanDeclaredNames(listOf(File(dir)), emptySet())[pkg].orEmpty() }
    assertTrue(byModule.values.all { it.isNotEmpty() }, "every module declares something in $pkg: $byModule")
    val modules = byModule.keys.toList()
    for (i in modules.indices) {
      for (j in i + 1 until modules.size) {
        val both = byModule.getValue(modules[i]) intersect byModule.getValue(modules[j])
        assertEquals(emptySet(), both, "${modules[i]} and ${modules[j]} both declare these names in $pkg")
      }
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
