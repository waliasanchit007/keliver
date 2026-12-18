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
import kotlin.test.assertTrue

/** MS4-23 (design §33.2): the hand-written extras' lock, the `extras` key of `keliver.compose`. */
class ExtrasLockTest {
  private val core = loadConfig(File("core.json"))
  private val apiXml = File("../keliver-compose-core-schema/keliver-api.xml")
  private val api = readApiExtras(apiXml)
  private val checkedIn = lockJson.decodeFromString(ExtrasLock.serializer(), File("core-extras.lock.json").readText())

  private fun update(old: ExtrasLock?, api: ApiExtras = this.api, widgets: List<String> = core.extras, modifiers: List<String> = core.extraModifiers) =
    updateExtrasLock(old, api, widgets, modifiers)

  /** An API with one more extra modifier (tag [tag]) or member, as a schema change would give. */
  private fun withModifier(tag: Int, name: String, members: Map<String, Pair<String, String>>) =
    ApiExtras(api.widgets, api.modifiers + (tag to ApiExtra(name, members)))

  @Test fun theCheckedInLockIsWhatCoresRunWrites() {
    val (now, problems) = update(checkedIn)
    assertEquals(emptyList(), problems)
    assertEquals(checkedIn, now, "core-extras.lock.json is stale: run :keliver-compose-generator:generateComposeApiCore")
    // Every extra of the schema is in it, by tag, and nothing else: core's widgets 500-508 (508: MS4-46's
    // ExtraSharedTransitionLayout, #473) and modifiers 500 and up.
    assertEquals(api.widgets.keys.map { "$it" }.toSet(), checkedIn.widgets.keys)
    assertEquals(api.modifiers.keys.map { "$it" }.toSet(), checkedIn.modifiers.keys)
    assertEquals((500..508).map { "$it" }.toSet(), checkedIn.widgets.keys)
    assertTrue(checkedIn.modifiers.keys.containsAll((500..514).map { "$it" }), "${checkedIn.modifiers.keys}")
    assertEquals("ExtraSemantics", checkedIn.modifiers.getValue("511").name)
    assertEquals("kotlin.String", checkedIn.modifiers.getValue("511").members.getValue("property:actions").type)
    assertEquals("(kotlin.String)", checkedIn.widgets.getValue("502").members.getValue("event:2").type)
  }

  @Test fun aFreshLockIsLevelOne() {
    val (fresh, problems) = update(null)
    assertEquals(emptyList(), problems)
    assertEquals(1, fresh.level)
    assertTrue((fresh.widgets.values + fresh.modifiers.values).all { e -> e.since == 1 && e.members.values.all { it.since == 1 } })
  }

  @Test fun anUnchangedSchemaKeepsTheLevel() {
    val (again, problems) = update(checkedIn)
    assertEquals(emptyList(), problems)
    assertEquals(checkedIn.level, again.level)
  }

  @Test fun aNewExtraMovesTheLevelByOne() {
    val (next, problems) = update(checkedIn, withModifier(599, "ExtraNew", mapOf("property:a" to ("a" to "kotlin.Int"))), modifiers = core.extraModifiers + "New")
    assertEquals(emptyList(), problems)
    assertEquals(checkedIn.level + 1, next.level)
    assertEquals(next.level, next.modifiers.getValue("599").since)
    assertEquals(next.level, next.modifiers.getValue("599").members.getValue("property:a").since)
    // What was there keeps its own level.
    assertEquals(checkedIn.modifiers.getValue("511"), next.modifiers.getValue("511"))
    assertEquals(emptyList(), checkExtrasAppendOnly(checkedIn, next))
  }

  @Test fun aNewMemberOfAnExtraMovesTheLevelToo() {
    val semantics = api.modifiers.getValue(511)
    val grown = withModifier(511, semantics.name, semantics.members + ("property:zNew" to ("zNew" to "kotlin.Int")))
    val (next, problems) = update(checkedIn, grown)
    assertEquals(emptyList(), problems)
    assertEquals(checkedIn.level + 1, next.level)
    val entry = next.modifiers.getValue("511")
    assertEquals(checkedIn.modifiers.getValue("511").since, entry.since)
    assertEquals(next.level, entry.members.getValue("property:zNew").since)
    // Two additions in one run move it by one.
    val twice = withModifier(511, semantics.name, semantics.members + ("property:zNew" to ("zNew" to "kotlin.Int")) + ("property:zOther" to ("zOther" to "kotlin.Int")))
    assertEquals(checkedIn.level + 1, update(checkedIn, twice).first.level)
  }

  @Test fun aRemovalOrATypeChangeIsRefused() {
    val semantics = api.modifiers.getValue(511)
    val lost = update(checkedIn, withModifier(511, semantics.name, semantics.members - "property:actions")).second
    assertEquals(listOf("extra modifier 511 (ExtraSemantics) lost its member property:actions (actions): add a new member instead"), lost)
    val retyped = update(checkedIn, withModifier(511, semantics.name, semantics.members + ("property:actions" to ("actions" to "kotlin.Int")))).second
    assertEquals(listOf("extra modifier 511 (ExtraSemantics) changed member property:actions (actions) from kotlin.String to kotlin.Int: add a new member instead"), retyped)
    val removed = update(checkedIn, ApiExtras(api.widgets, api.modifiers - 512), modifiers = core.extraModifiers - "ProgressSemantics").second
    assertEquals(listOf("extra modifier 512 (ExtraProgressSemantics) was removed (an extra's tag stays for ever: add a new one instead)"), removed)
    assertEquals(
      listOf("the extras lock's level went from ${checkedIn.level} to ${checkedIn.level - 1}"),
      checkExtrasAppendOnly(checkedIn, checkedIn.copy(level = checkedIn.level - 1)),
    )
  }

  @Test fun coreJsonAndTheSchemaApiNameTheSameExtras() {
    val notInXml = update(checkedIn, modifiers = core.extraModifiers + "Missing").second
    assertEquals(1, notInXml.size, "$notInXml")
    assertTrue("redwoodApiGenerate" in notInXml.single(), notInXml.single())
    val notListed = update(checkedIn, modifiers = core.extraModifiers - "Press").second
    assertEquals(listOf("keliver-api.xml has the extra modifier ExtraPress, which core.json's extraModifiers does not list"), notListed)
  }

  /** After the freeze (MS4_PLAN section 3) the lock's copy holds every later lock to appends; vacuous until it exists. */
  @Test fun theLockIsAppendOnlyFromTheFrozenCopy() {
    val copy = File("src/test/resources/product-0.5.0/core-extras.lock.json")
    if (!copy.exists()) return
    assertEquals(emptyList(), checkExtrasAppendOnly(lockJson.decodeFromString(ExtrasLock.serializer(), copy.readText()), checkedIn))
  }
}
