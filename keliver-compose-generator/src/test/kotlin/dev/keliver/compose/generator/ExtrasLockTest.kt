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

/** The extras' level history (levels 4 to 8) is pinned until the freeze: once the frozen copy exists the reset has rewritten it. */
internal fun extrasHistoryIsPinned(copyExists: Boolean): Boolean = !copyExists

/** MS4-23 (design §33.2): the hand-written extras' lock, the `extras` key of `keliver.compose`. */
class ExtrasLockTest {
  private val core = loadConfig(File("core.json"))
  private val apiXml = File("../keliver-compose-core-schema/keliver-api.xml")
  private val api = readApiExtras(apiXml)
  private val checkedIn = lockJson.decodeFromString(ExtrasLock.serializer(), File("core-extras.lock.json").readText())

  /** U67: defaults come from the schema sources, not the XML. */
  private val sourceDefaults = readExtraDefaults(File("../keliver-compose-core-schema/src/main/kotlin/dev/keliver/compose/core"))

  /** What a schema change would add to the sources: [extra] with a member and its default's text (null: none). */
  private fun withSourceMember(extra: String, member: String, default: String?) =
    sourceDefaults + (extra to (sourceDefaults.getValue(extra) + (member to default)))

  private fun update(
    old: ExtrasLock?,
    api: ApiExtras = this.api,
    widgets: List<String> = core.extras,
    modifiers: List<String> = core.extraModifiers,
    defaults: Map<String, Map<String, String?>> = sourceDefaults,
    shapes: Map<String, Map<String, String>> = sourceShapes,
  ) = updateExtrasLock(old, api, widgets, modifiers, defaults, shapes)

  /** U68: the JSON shapes the sources declare with `@jsonShape`. */
  private val sourceShapes = readExtraShapes(File("../keliver-compose-core-schema/src/main/kotlin/dev/keliver/compose/core"))

  /** An API with one more extra modifier (tag [tag]) or member, as a schema change would give. */
  private fun withModifier(tag: Int, name: String, members: Map<String, Pair<String, String>>) =
    ApiExtras(api.widgets, api.modifiers + (tag to ApiExtra(name, members)))

  @Test fun theCheckedInLockIsWhatCoresRunWrites() {
    val (now, problems) = update(checkedIn)
    assertEquals(emptyList(), problems)
    assertEquals(checkedIn, now, "core-extras.lock.json is stale: run :keliver-compose-generator:generateComposeApiCore")
    // Every extra of the schema is in it, by tag, and nothing else: core's widgets 500-509 (508: MS4-46's
    // ExtraSharedTransitionLayout, #473; 509: NF5 B0's ExtraContentEpoch) and modifiers 500 and up.
    assertEquals(api.widgets.keys.map { "$it" }.toSet(), checkedIn.widgets.keys)
    assertEquals(api.modifiers.keys.map { "$it" }.toSet(), checkedIn.modifiers.keys)
    assertEquals((500..511).map { "$it" }.toSet(), checkedIn.widgets.keys)
    assertTrue(checkedIn.modifiers.keys.containsAll((500..514).map { "$it" }), "${checkedIn.modifiers.keys}")
    assertEquals("ExtraSemantics", checkedIn.modifiers.getValue("511").name)
    assertEquals("kotlin.String", checkedIn.modifiers.getValue("511").members.getValue("property:actions").type)
    assertEquals("(kotlin.String)", checkedIn.widgets.getValue("502").members.getValue("event:2").type)
  }

  /**
   * NF5 B0 (docs/SHOW_BEFORE_COMPUTE.md 3.5): the retained entry's state and epoch and the epoch marker `ExtraContentEpoch` (tag 509)
   * are the extras level 4 additions. The entry's two new members carry a default (an older bundle carries the entry without them,
   * and a host that has them reads them as "undeclared"), and what level 3 locked is unchanged.
   */
  /**
   * The pre-freeze reset (C3a, RELEASING.md row F2) deletes the extras lock and regenerates it at level 1 with every `since` 1:
   * the level history the tests below pin (levels 4 to 8) is gone by design, so they are SKIPPED (visible in the report, not
   * passed) once the FROZEN COPY exists, never by the level's number: after the freeze a third addition brings the lock back to
   * level 4, which would revive the level-4 test against a lock whose `since` is 1. The freeze's own guards (the append-only
   * check against the frozen copy, the level-went-backwards check) do not depend on the history.
   */
  private fun historyUpTo(level: Int) =
    org.junit.Assume.assumeTrue("the extras lock was frozen (C3a): its level history up to $level is gone", extrasHistoryIsPinned(frozenCopyExists))

  private val frozenCopyExists = File("src/test/resources/product-0.5.0/core-extras.lock.json").exists()

  /** The rule itself, with the copy's existence as its only input: a lock at the old level number after the freeze is still skipped. */
  @Test fun theHistoryTestsSkipWhenTheFrozenCopyExistsWhateverTheLevel() {
    for (level in 1..9) {
      val lock = checkedIn.copy(level = level)
      assertEquals(false, extrasHistoryIsPinned(copyExists = true), "a lock at level ${lock.level} with the copy in the tree")
      assertEquals(true, extrasHistoryIsPinned(copyExists = false), "a lock at level ${lock.level} before the freeze")
    }
  }

  @Test fun theEntryStatesAreLockedAtLevelFourWithDefaults() {
    historyUpTo(4)
    val entry = checkedIn.widgets.getValue("503")
    assertEquals("ExtraRetainedEntry", entry.name)
    assertEquals(1, entry.since)
    assertEquals(1, entry.members.getValue("property:1").since)
    assertEquals(1, entry.members.getValue("property:2").since)
    for ((member, name) in listOf("property:3" to "state", "property:4" to "epoch")) {
      val m = entry.members.getValue(member)
      assertEquals(name, m.name)
      assertEquals("kotlin.Int", m.type)
      assertEquals(4, m.since)
      assertTrue(m.default, "$name has a default: an old guest's entry has none")
    }
    val epoch = checkedIn.widgets.getValue("509")
    assertEquals("ExtraContentEpoch", epoch.name)
    assertEquals(4, epoch.since)
    assertEquals("kotlin.Int", epoch.members.getValue("property:1").type)
    assertTrue(checkedIn.level >= 4)
  }

  /**
   * NF5 B0b (docs/SHOW_BEFORE_COMPUTE.md 3.5, I14): the entry's section `ExtraEntrySection` (tag 510) is the extras level 5
   * addition, a new extra (so its members may be required: a host below level 5 refuses a bundle that carries it), and
   * everything level 4 locked is unchanged.
   */
  @Test fun theEntrySectionIsLockedAtLevelFive() {
    historyUpTo(5)
    assertTrue(checkedIn.level >= 5)
    val section = checkedIn.widgets.getValue("510")
    assertEquals("ExtraEntrySection", section.name)
    assertEquals(5, section.since)
    val epoch = section.members.getValue("property:1")
    assertEquals("contentEpoch", epoch.name)
    assertEquals("kotlin.Int", epoch.type)
    assertEquals(5, epoch.since)
    assertEquals("content", section.members.getValue("children:1").name)
    // Level 4 is as B0 locked it.
    assertEquals(4, checkedIn.widgets.getValue("509").since)
    assertEquals(4, checkedIn.widgets.getValue("503").members.getValue("property:3").since)
    assertEquals(4, checkedIn.widgets.getValue("503").members.getValue("property:4").since)
  }

  /**
   * NF5 B4a (docs/SHOW_BEFORE_COMPUTE.md 3.2, I13): the reveal's wire is the extras level 6 addition, on the retained container
   * (tag 502): two JSON-in-string properties (the guest's answers and its newest ack) and three events (`reveal`,
   * `cancelReveal`, `revealLive`), every one with a default, so an older bundle (which carries the container without them) and
   * an older host (which never receives them from a guest that checked `keliver.nav.reveal@1`) keep working. What levels 1 to 5
   * locked is unchanged, and the two JSON shapes are locked as text (U68).
   */
  @Test fun theRevealWireIsLockedAtLevelSixWithDefaults() {
    historyUpTo(6)
    assertTrue(checkedIn.level >= 6)
    val container = checkedIn.widgets.getValue("502")
    assertEquals("ExtraRetained", container.name)
    assertEquals(1, container.since)
    for (member in listOf("property:1", "event:2", "children:1")) assertEquals(1, container.members.getValue(member).since, member)
    val added = mapOf(
      "property:3" to ("revealAnswers" to "kotlin.String"),
      "property:4" to ("revealAck" to "kotlin.String"),
      "event:5" to ("reveal" to "(kotlin.Int,kotlin.String)?"),
      "event:6" to ("cancelReveal" to "(kotlin.Int)?"),
      "event:7" to ("revealLive" to "(kotlin.Int)?"),
    )
    for ((key, nameAndType) in added) {
      val m = container.members.getValue(key)
      assertEquals(nameAndType.first, m.name, key)
      assertEquals(nameAndType.second, m.type, key)
      assertEquals(6, m.since, key)
      assertTrue(m.default, "${m.name} has a default: an older bundle's container carries none of it")
    }
    assertTrue(checkedIn.jsonShapes.getValue("widget:502:property:3").contains("\"noNavigation\""))
    assertTrue(checkedIn.jsonShapes.getValue("widget:502:property:4").contains("\"e\""))
    // Level 5 is as B0b locked it.
    assertEquals(5, checkedIn.widgets.getValue("510").since)
  }

  /**
   * NF5 B4c (docs/SHOW_BEFORE_COMPUTE.md 3.2): the click's two markers are the extras level 7 addition, both new modifiers (so no
   * existing extra changed: an entry's bytes, and every widget's, are what level 6 locked): a row's `revealsPrepared(kind)` (519)
   * and an entry's `kind` (520). Each takes its kind as the id text.
   */
  @Test fun theRevealMarkersAreLockedAtLevelSeven() {
    historyUpTo(7)
    assertTrue(checkedIn.level >= 7)
    for ((tag, name) in listOf("519" to "ExtraRevealsPrepared", "520" to "ExtraEntryKind")) {
      val m = checkedIn.modifiers.getValue(tag)
      assertEquals(name, m.name)
      assertEquals(7, m.since, name)
      assertEquals("kotlin.String", m.members.getValue("property:kind").type, name)
    }
    // Nothing level 6 locked moved: the container's reveal wire and the entry's four members keep their levels.
    assertEquals(6, checkedIn.widgets.getValue("502").members.getValue("event:5").since)
    assertEquals(setOf("property:1", "property:2", "property:3", "property:4", "children:1"), checkedIn.widgets.getValue("503").members.keys)
  }

  /**
   * NF5 B4d (docs/SHOW_BEFORE_COMPUTE.md 3.2): the shell's own back button's marker is the extras level 8 addition, one new modifier
   * (521) with one defaulted member, so nothing level 7 locked moved.
   */
  @Test fun theRevealBackMarkerIsLockedAtLevelEight() {
    historyUpTo(8)
    assertTrue(checkedIn.level >= 8)
    val m = checkedIn.modifiers.getValue("521")
    assertEquals("ExtraRevealBack", m.name)
    assertEquals(8, m.since)
    assertEquals("kotlin.Boolean", m.members.getValue("property:enabled").type)
    assertEquals(true, m.members.getValue("property:enabled").default)
    assertEquals(7, checkedIn.modifiers.getValue("519").since)
    assertEquals(7, checkedIn.modifiers.getValue("520").since)
  }

  /**
   * The platform locals (design §45.8): one new modifier (522) at extras level 9, whose two members have no default (a new entry is
   * not a late field: no older bundle's modifier of this tag exists), so nothing level 8 locked moved.
   */
  @Test fun thePlatformCommandsAreLockedAtLevelNine() {
    historyUpTo(9)
    assertTrue(checkedIn.level >= 9)
    val m = checkedIn.modifiers.getValue("522")
    assertEquals("ExtraPlatformCommands", m.name)
    assertEquals(9, m.since)
    assertEquals("dev.keliver.compose.remote.RemoteObjectWire", m.members.getValue("property:commands").type)
    assertEquals("kotlin.Int", m.members.getValue("property:onReport").type)
    assertEquals(8, checkedIn.modifiers.getValue("521").since)
    // What the commands carry, with the haptic codes, is wire of ours and is locked as text (design §45.8).
    val shape = checkedIn.jsonShapes.getValue("modifier:522:property:commands")
    for (part in listOf("1:openUri", "2:setClipboardText", "3:showKeyboard", "4:hideKeyboard", "5:performHapticFeedback", "11:VirtualKey", "12:KeyboardTap")) {
      assertTrue(part in shape, "$part: $shape")
    }
  }

  /** The reported interaction source (design §46b): one new modifier (523) at extras level 10, its target a number (0 the element itself). */
  @Test fun theInteractionReportIsLockedAtLevelTen() {
    historyUpTo(10)
    assertTrue(checkedIn.level >= 10)
    val m = checkedIn.modifiers.getValue("523")
    assertEquals("ExtraInteraction", m.name)
    assertEquals(10, m.since)
    assertEquals(setOf("property:onState", "property:mask", "property:ack", "property:target"), m.members.keys)
    assertTrue(m.members.values.all { it.type == "kotlin.Int" })
    assertEquals(9, checkedIn.modifiers.getValue("522").since)
  }

  /** `transformable(canPan = …)` (design §49): one late member of 515 at extras level 11, with a default an older bundle leaves it at. */
  @Test fun canPanIsLockedAtLevelElevenWithADefault() {
    historyUpTo(11)
    assertTrue(checkedIn.level >= 11)
    val m = checkedIn.modifiers.getValue("515")
    assertEquals("ExtraTransformable", m.name)
    assertEquals(1, m.since)
    val canPan = m.members.getValue("property:canPan")
    assertEquals("canPan", canPan.name)
    assertEquals("kotlin.Int", canPan.type)
    assertEquals(11, canPan.since)
    assertTrue(canPan.default, "an older bundle sends no canPan")
    assertEquals(listOf("property:canPan"), m.members.filterValues { it.since != 1 }.keys.toList())
    assertEquals(10, checkedIn.modifiers.getValue("523").since)
  }

  /** A `ScrollState`'s remote object on the element that scrolls (design §45.9): one new modifier (524) at extras level 12. */
  @Test fun theScrollStateReportIsLockedAtLevelTwelve() {
    historyUpTo(12)
    assertTrue(checkedIn.level >= 12)
    val m = checkedIn.modifiers.getValue("524")
    assertEquals("ExtraScrollStateReport", m.name)
    assertEquals(12, m.since)
    assertEquals(setOf("property:state", "property:stateId", "property:onReport"), m.members.keys)
    assertEquals(10, checkedIn.modifiers.getValue("523").since)
  }

  /**
   * The theme scope (docs/COMPOSE_GENERATOR_DESIGN.md §51) is the extras level 13 addition: one new widget (511), so nothing level 12
   * locked moved. Its values are typed, so a changed type is refused; their own forms are the codecs' (`ThemeScopeCodecTest`).
   */
  @Test fun theThemeScopeIsLockedAtLevelThirteen() {
    historyUpTo(13)
    assertTrue(checkedIn.level >= 13)
    val w = checkedIn.widgets.getValue("511")
    assertEquals("ExtraThemeScope", w.name)
    assertEquals(13, w.since)
    assertEquals(
      mapOf(
        "property:1" to "kotlin.Boolean",
        "property:2" to "dev.keliver.compose.material3.ColorScheme?",
        "property:3" to "dev.keliver.compose.material3.Typography?",
        "property:4" to "dev.keliver.compose.material3.Shapes?",
        "property:5" to "dev.keliver.compose.ui.graphics.Color?",
        "property:6" to "dev.keliver.compose.ui.text.TextStyle?",
        "property:7" to "kotlin.Boolean",
        "property:8" to "dev.keliver.compose.ui.unit.Dp?",
      ),
      w.members.filterKeys { it.startsWith("property:") }.mapValues { it.value.type },
    )
    assertTrue(w.members.filterKeys { it.startsWith("property:") }.values.all { it.default }, "every value is optional")
    assertEquals(12, checkedIn.modifiers.getValue("524").since)
  }

  /** An app's own look of a snackbar (§58) is the extras level 14 addition: two new widgets (512, 513), nothing older moved. */
  @Test fun theSnackbarsAreLockedAtLevelFourteen() {
    historyUpTo(14)
    assertTrue(checkedIn.level >= 14)
    val host = checkedIn.widgets.getValue("512")
    assertEquals("ExtraSnackbarHost", host.name)
    assertEquals(14, host.since)
    assertEquals("kotlin.String?", host.members.getValue("property:3").type)
    val look = checkedIn.widgets.getValue("513")
    assertEquals("ExtraSnackbar", look.name)
    assertEquals(14, look.since)
    // The shape and the five colours: null, or absent, is Compose's own.
    assertTrue((5..10).all { look.members.getValue("property:$it").default }, "every look is optional")
    assertEquals(13, checkedIn.widgets.getValue("511").since)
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
    // A NEW extra may have required members: a host that does not know it refuses the bundle on the level.
    val (next, problems) = update(
      checkedIn,
      withModifier(599, "ExtraNew", mapOf("property:a" to ("a" to "kotlin.Int"))),
      modifiers = core.extraModifiers + "New",
      defaults = sourceDefaults + ("ExtraNew" to mapOf("a" to null)),
    )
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
    val withNew = withSourceMember("ExtraSemantics", "zNew", default = "0")
    val (next, problems) = update(checkedIn, grown, defaults = withNew)
    assertEquals(emptyList(), problems)
    assertEquals(checkedIn.level + 1, next.level)
    val entry = next.modifiers.getValue("511")
    assertEquals(checkedIn.modifiers.getValue("511").since, entry.since)
    assertEquals(next.level, entry.members.getValue("property:zNew").since)
    assertTrue(entry.members.getValue("property:zNew").default)
    // Two additions in one run move it by one.
    val twice = withModifier(511, semantics.name, semantics.members + ("property:zNew" to ("zNew" to "kotlin.Int")) + ("property:zOther" to ("zOther" to "kotlin.Int")))
    val twiceDefaults = sourceDefaults + ("ExtraSemantics" to (sourceDefaults.getValue("ExtraSemantics") + ("zNew" to "0") + ("zOther" to "0")))
    assertEquals(checkedIn.level + 1, update(checkedIn, twice, defaults = twiceDefaults).first.level)
  }

  /** U67: a new property of an existing extra without a default breaks a newer host on an older bundle: generation refuses it, by name. */
  @Test fun aNewMemberWithoutADefaultIsRefusedByName() {
    val semantics = api.modifiers.getValue(511)
    val grown = withModifier(511, semantics.name, semantics.members + ("property:zNew" to ("zNew" to "kotlin.Int")))
    val problems = update(checkedIn, grown, defaults = withSourceMember("ExtraSemantics", "zNew", default = null)).second
    assertEquals(1, problems.size, "$problems")
    assertTrue("ExtraSemantics" in problems.single() && "property:zNew" in problems.single() && "without a default" in problems.single(), problems.single())
    // The same member of a widget: a property is refused too.
    val shimmer = api.widgets.getValue(500)
    val widgetGrown = ApiExtras(api.widgets + (500 to ApiExtra(shimmer.name, shimmer.members + ("property:2" to ("tint" to "kotlin.Int")))), api.modifiers)
    val widgetProblems = update(checkedIn, widgetGrown, defaults = withSourceMember("ExtraShimmer", "tint", default = null)).second
    assertEquals(1, widgetProblems.size, "$widgetProblems")
    assertTrue("ExtraShimmer" in widgetProblems.single() && "property:2" in widgetProblems.single(), widgetProblems.single())
    // A member the sources do not declare at all is refused as well (the XML and the sources disagree).
    val missing = update(checkedIn, grown).second
    assertTrue(missing.any { "zNew" in it }, "$missing")
  }

  /**
   * U67 (#497): the rule holds from the lock alone. A lock this branch already wrote has the member (so it is not "new" to the run);
   * its `since` above its extra's still marks it as added later, and without a default it is refused.
   */
  @Test fun aMemberAddedLaterWithoutADefaultIsRefusedEvenWhenTheLockAlreadyHasIt() {
    // A fixture made by hand, so the rule stays guarded after the C3a reset (the real lock has every `since` at 1 then):
    // the extra is at level 1, the member at level 2, and the lock at level 2.
    val real = checkedIn.modifiers.getValue("516")
    val fling = real.copy(since = 1, members = real.members + ("property:fling" to real.members.getValue("property:fling").copy(since = 2, default = true)))
    val lock = checkedIn.copy(level = maxOf(checkedIn.level, 2), modifiers = checkedIn.modifiers + ("516" to fling))
    val member = fling.members.getValue("property:fling")
    assertTrue(member.since > fling.since && member.default, "$member")
    assertEquals(emptyList(), update(lock).second)
    val noDefault = withSourceMember("ExtraAnchoredDraggable", "fling", default = null)
    val problems = update(lock, defaults = noDefault).second
    assertTrue(problems.any { "ExtraAnchoredDraggable" in it && "property:fling" in it && "has no default" in it }, "$problems")
  }

  /** U67: a default is recorded for every member, from the sources, and a lost default is refused. */
  @Test fun theLockRecordsEachMembersDefault() {
    assertEquals(false, checkedIn.modifiers.getValue("511").members.getValue("property:block").default)
    assertEquals(true, checkedIn.modifiers.getValue("511").members.getValue("property:actions").default)
    assertEquals(true, checkedIn.modifiers.getValue("500").members.getValue("property:label").default)
    assertEquals(true, checkedIn.widgets.getValue("500").members.getValue("event:1000").default)
    val lost = update(checkedIn, defaults = withSourceMember("ExtraSemantics", "actions", default = null)).second
    assertEquals(listOf("extra modifier 511 (ExtraSemantics) member property:actions (actions) lost its default: add a new member instead"), lost)
  }

  /** A modifier's serializer leaves out a member that equals its default: another default is another meaning of the same bundle. */
  @Test fun aModifierExtrasChangedDefaultIsRefused() {
    val actions = checkedIn.modifiers.getValue("511").members.getValue("property:actions")
    assertEquals("\"[]\"", actions.value)
    val changed = update(checkedIn, defaults = withSourceMember("ExtraSemantics", "actions", default = "\"\"")).second
    assertTrue(changed.single().startsWith("extra modifier 511 (ExtraSemantics) changed the default of member property:actions (actions) from `\"[]\"` to `\"\"`"), "$changed")
    // One a member gains after it was on the wire is left out by newer bundles, and a released host has none for it.
    val gained = update(checkedIn, defaults = withSourceMember("ExtraSemantics", "block", default = "\"\"")).second
    assertTrue("member property:block (block) gained a default" in gained.single(), "$gained")
    // The same default written differently: the lock keeps its text. (`enabled` of the back marker is `true`.)
    assertEquals("true", checkedIn.modifiers.getValue("521").members.getValue("property:enabled").value)
    val (same, none) = update(checkedIn, defaults = withSourceMember("ExtraRevealBack", "enabled", default = "( true ) // on"))
    assertEquals(emptyList(), none)
    assertEquals(checkedIn, same)
  }

  /** A widget sends every property whatever its default is, so its default may change, and is not recorded. */
  @Test fun aWidgetExtrasDefaultMayChange() {
    assertTrue(checkedIn.widgets.values.flatMap { it.members.values }.all { it.value == null })
    val (same, none) = update(checkedIn, defaults = withSourceMember("ExtraRetainedEntry", "epoch", default = "-7"))
    assertEquals(emptyList(), none)
    assertEquals(checkedIn, same)
  }

  /** The lock as it was before defaults were recorded: the next generation adds them and raises no level. */
  @Test fun recordingTheDefaultsRaisesNoLevel() {
    val before = checkedIn.copy(
      modifiers = checkedIn.modifiers.mapValues { (_, e) -> e.copy(members = e.members.mapValues { (_, m) -> m.copy(value = null) }) },
    )
    val (filled, none) = update(before)
    assertEquals(emptyList(), none)
    assertEquals(checkedIn, filled)
    assertEquals(before.level, filled.level)
  }

  /**
   * The hidden events a widget has beside its own members: 1000 is every widget's modifier channel, 1001 is kept for back
   * inside a window. The group locks do not record them, and `redwoodApiGenerate` writes any change into the XML, so they are
   * pinned here. Add a line for a new one; never change one (docs/COMPATIBILITY_RULES.md).
   */
  @Test fun theHiddenEventTagsAreReserved() {
    val reserved = mapOf(
      "1000" to """name="modifierEvent" params="kotlin.Int"""",
      "1001" to """name="windowBack"""",
    )
    assertEquals(1000, MODIFIER_EVENT_TAG)
    val member = Regex("""<(?:event|property|children) tag="(\d{4,})" ([^>]*)""")
    for (group in listOf("core", "coil", "material3-pickers", "material3-overlays")) {
      val xml = File("../keliver-compose-$group-schema/keliver-api.xml").readText()
      for (widget in xml.split("<widget ").drop(1)) {
        val name = widget.substringBefore('>')
        val hidden = member.findAll(widget).associate { it.groupValues[1] to it.groupValues[2] }
        assertTrue(".Extra" in name || "1000" in hidden, "$group: $name has no modifierEvent")
        for ((tag, text) in hidden) assertTrue(reserved[tag]?.let { text.startsWith(it) } == true, "$group: $name: tag $tag is not reserved for $text")
      }
      val lock = lockJson.decodeFromString(Lock.serializer(), File("$group.lock.json").readText())
      assertEquals(emptyList(), lock.widgets.filterValues { e -> e.params.values.any { it >= 1000 } }.keys.toList())
    }
  }

  /** U68: 511's `actions` and 505's `transition` carry JSON the member type cannot show; their declared shape is locked as text. */
  @Test fun aChangeOfAJsonInStringMembersShapeIsRefused() {
    assertEquals(
      setOf(
        "modifier:511:property:actions",
        "modifier:516:property:fling",
        "modifier:518:property:boundsTransform",
        // The platform commands' members, arguments and haptic codes (design §45.8).
        "modifier:522:property:commands",
        // A ScrollState's remote object, as JSON text (design §45.9, extras level 12).
        "modifier:524:property:state",
        // NF5 B4a: the reveal's answers and ack on the retained container (extras level 6).
        "widget:502:property:3",
        "widget:502:property:4",
        "widget:505:property:2",
      ),
      checkedIn.jsonShapes.keys,
    )
    // 518's boundsTransform holds no JSON today: its empty shape means a later spec in it is refused and needs a new member.
    assertEquals("\"\"", checkedIn.jsonShapes.getValue("modifier:518:property:boundsTransform"))
    assertEquals("""[{"k":kind,"l":label,"n":true,"t":text}]""", checkedIn.jsonShapes.getValue("modifier:511:property:actions"))
    // A new action kind is a new key in the entry: the line changes, the type (a String) does not, and the lock refuses it.
    val edited = sourceShapes + ("ExtraSemantics" to mapOf("actions" to """[{"k":kind,"l":label,"n":true,"t":text,"x":extra}]"""))
    val problems = update(checkedIn, shapes = edited).second
    assertEquals(1, problems.size, "$problems")
    assertTrue("modifier:511:property:actions" in problems.single() && "changed its JSON shape" in problems.single() && "add a new member" in problems.single(), problems.single())
    // Deleting the marker is refused too, and so is a marker on a member that does not exist.
    val removed = update(checkedIn, shapes = sourceShapes - "ExtraSemantics").second
    assertEquals(1, removed.size, "$removed")
    assertTrue("lost its @jsonShape" in removed.single(), removed.single())
    val stray = update(checkedIn, shapes = sourceShapes + ("ExtraPress" to mapOf("nope" to "{}"))).second
    assertTrue(stray.any { "ExtraPress" in it && "nope" in it }, "$stray")
    // The same shape with a NEW member is how the change is made: the level moves and the old line stays.
    val semantics = api.modifiers.getValue(511)
    val grown = withModifier(511, semantics.name, semantics.members + ("property:actions2" to ("actions2" to "kotlin.String")))
    val defaults = sourceDefaults + ("ExtraSemantics" to (sourceDefaults.getValue("ExtraSemantics") + ("actions2" to "\"\"")))
    val shapes = sourceShapes + ("ExtraSemantics" to (sourceShapes.getValue("ExtraSemantics") + ("actions2" to """[{"k":kind,"x":extra}]""")))
    val (next, none) = update(checkedIn, grown, defaults = defaults, shapes = shapes)
    assertEquals(emptyList(), none)
    assertEquals(checkedIn.level + 1, next.level)
    assertEquals(checkedIn.jsonShapes.getValue("modifier:511:property:actions"), next.jsonShapes.getValue("modifier:511:property:actions"))
  }

  @Test fun theShapeReaderTakesTheMarkerAboveAParameter() {
    val parsed = parseExtraShapes(
      """
      @Modifier(520)
      public data class ExtraFixture(
        val plain: String,
        /**
         * Prose.
         * @jsonShape {"a":1,"b":[x]}
         */
        val json: String = "",
        /** @jsonShape [1]  */
        val other: String,
      )
      """.trimIndent(),
    )
    assertEquals(mapOf("ExtraFixture" to mapOf("json" to """{"a":1,"b":[x]}""", "other" to "[1]")), parsed)
  }

  @Test fun theSourceReaderSeesDefaultsThroughCommentsStringsAndLambdaTypes() {
    val parsed = parseExtraDefaults(
      """
      @Modifier(520)
      public data class ExtraFixture(
        /** A comment with = and a ( paren. */
        val plain: String,
        @NeverCached val withText: String = "a = (b), c",
        val lambda: ((Int) -> Unit)? = null,
        val lambdaNoDefault: (Int) -> Unit,
        val generic: Map<String, List<Int>>,
        val num: Int = 3, // trailing = comment
      )

      @Modifier(10)
      public data class Below(val a: Int = 1)
      """.trimIndent(),
    )
    assertEquals(
      mapOf("ExtraFixture" to mapOf("plain" to null, "withText" to "\"a = (b), c\"", "lambda" to "null", "lambdaNoDefault" to null, "generic" to null, "num" to "3")),
      parsed,
    )
  }

  @Test fun aRemovalOrATypeChangeIsRefused() {
    val semantics = api.modifiers.getValue(511)
    val lost = update(checkedIn, withModifier(511, semantics.name, semantics.members - "property:actions")).second
    // (The member's JSON shape goes with it, and the sources still declare it: both say so too.)
    assertTrue("extra modifier 511 (ExtraSemantics) lost its member property:actions (actions): add a new member instead" in lost, "$lost")
    assertTrue(lost.any { "lost its @jsonShape" in it }, "$lost")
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
    if (!copy.exists()) {
      println("extras lock: no frozen copy yet, vacuous pass")
      return
    }
    // The freeze rehearsal (scripts/keliver-freeze-rehearsal.sh) reads this line to show the guard compared something.
    val frozen = lockJson.decodeFromString(ExtrasLock.serializer(), copy.readText())
    println("extras lock compared with its frozen copy (level ${frozen.level})")
    assertEquals(emptyList(), checkExtrasAppendOnly(frozen, checkedIn))
    assertEquals(emptyList(), modifierDefaultsGained(frozen, checkedIn))
  }

  /**
   * Modifier members with a default that [frozen] required. A guest leaves out a member that equals its default, so a host built
   * from [frozen] cannot decode the modifier, and no level moves.
   */
  private fun modifierDefaultsGained(frozen: ExtrasLock, now: ExtrasLock): List<String> = frozen.modifiers.flatMap { (tag, e) ->
    e.members.filter { (k, m) -> !m.default && now.modifiers[tag]?.members?.get(k)?.default == true }.keys.map { "$tag $it" }
  }

  @Test fun aDefaultAddedAfterTheFreezeIsFound() {
    val semantics = checkedIn.modifiers.getValue("511")
    val block = semantics.members.getValue("property:block").copy(default = true)
    val now = checkedIn.copy(modifiers = checkedIn.modifiers + ("511" to semantics.copy(members = semantics.members + ("property:block" to block))))
    assertEquals(listOf("511 property:block"), modifierDefaultsGained(checkedIn, now))
  }
}
