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
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonObject

/**
 * A default is part of the wire: a guest leaves out a member that equals it, and the host uses its own. The locks record each
 * one a bundle can leave out, and refuse another one (DefaultsLock.kt). One test for each kind that can break it; the extras'
 * are in [ExtrasLockTest].
 */
class DefaultsLockTest {
  private val dp = TypeRef("androidx.compose.ui.unit.Dp")
  private val bool = TypeRef("kotlin.Boolean")
  private val config = Config("g", "p", "S", emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList())

  private fun decl(kind: DeclKind, vararg params: ParamInfo) = DeclInfo(
    "x",
    "androidx.compose.foundation",
    if (kind == DeclKind.WIDGET) "Pane" else "gap",
    null,
    null,
    params.toList(),
    TypeRef(if (kind == DeclKind.WIDGET) "kotlin.Unit" else MODIFIER),
    isInline = false,
    isComposable = kind == DeclKind.WIDGET,
  )

  private fun optional(name: String, type: TypeRef, default: String) = ParamInfo(name, type, hasDefault = true, defaultText = default)

  /** The lock a generation of [decls] from [old] writes. */
  private fun lock(vararg decls: DeclInfo, old: Lock = Lock("g"), same: Map<String, String> = emptyMap()): Lock =
    LockBuilder(old, sameDefaults = same).also { plan(config, decls.toList(), it) }.build()

  private fun widgetOf(default: String) = decl(DeclKind.WIDGET, ParamInfo("a", dp, false), optional("space", dp, default))

  private fun refused(old: Lock, now: Lock, vararg parts: String) {
    val problem = checkAppendOnly(old, now).single()
    for (p in parts) assertTrue(p in problem, "`$p` in: $problem")
  }

  // ---------------------------------------------------------------- the kinds

  @Test fun aWidgetsChangedDefaultIsRefused() {
    val first = lock(widgetOf("PaneDefaults.Space"))
    assertEquals(mapOf("space" to "PaneDefaults.Space"), first.widgets.values.single().defaults)
    refused(first, lock(widgetOf("PaneDefaults.WideSpace"), old = first), "widget", "changed the default of space", "`PaneDefaults.Space`", "`PaneDefaults.WideSpace`")
  }

  @Test fun aWidgetsLiteralDefaultIsAlwaysSentSoItMayChange() {
    fun pane(default: String) = decl(DeclKind.WIDGET, ParamInfo("a", dp, false), optional("on", bool, default))
    val first = lock(pane("false"))
    assertEquals(emptyMap(), first.widgets.values.single().defaults)
    assertEquals(emptyList(), checkAppendOnly(first, lock(pane("true"), old = first)))
  }

  /** The one time a host needs a widget's literal default: the parameter joined the entry later, so older bundles do not have it. */
  @Test fun aWidgetsLateLiteralDefaultIsRecorded() {
    fun pane(default: String) = decl(DeclKind.WIDGET, ParamInfo("a", dp, false), optional("on", bool, default))
    val before = LockBuilder(Lock("g")).apply { widget(pane("false"), listOf("a")) }.build()
    val grown = lock(pane("false"), old = before)
    assertEquals(mapOf("on" to "false"), grown.widgets.values.single().defaults)
    assertEquals(emptyList(), checkAppendOnly(before, grown))
    refused(grown, lock(pane("true"), old = grown), "changed the default of on from `false` to `true`")
  }

  @Test fun aModifiersChangedDefaultIsRefused() {
    fun gap(on: String, space: String) = decl(DeclKind.MODIFIER, optional("on", bool, on), optional("space", dp, space))
    val first = lock(gap("true", "GapDefaults.Space"))
    assertEquals(mapOf("on" to "true", "space" to "GapDefaults.Space"), first.modifiers.values.single().defaults)
    refused(first, lock(gap("false", "GapDefaults.Space"), old = first), "modifier", "changed the default of on from `true` to `false`")
    refused(first, lock(gap("true", "GapDefaults.Wide"), old = first), "changed the default of space")
  }

  @Test fun aFactorysChangedDefaultIsRefused() {
    val colors = DeclInfo("x", "androidx.compose.material3", "colors", "PaneDefaults", null, listOf(optional("space", dp, "8.dp")), TypeRef("androidx.compose.material3.PaneColors"), false)
    fun with(old: Lock, default: String) = LockBuilder(old).apply { factory(colors, listOf("space"), mapOf("space" to default)) }.build()
    val first = with(Lock("g"), "8.dp")
    assertEquals(emptyList(), checkAppendOnly(first, with(first, "8.dp")))
    refused(first, with(first, "12.dp"), "factory", "changed the default of space from `8.dp` to `12.dp`")
  }

  /** Every bundle sends every argument it knows, so only one a remote object's factory gained later can be missing. */
  @Test fun aRemoteObjectsLateArgumentsChangedDefaultIsRefused() {
    val fq = "androidx.compose.foundation.PaneState"
    fun with(old: Lock, types: Map<String, String>, defaults: Map<String, String>) =
      LockBuilder(old).apply { remote(fq, listOf("value"), types, defaults) }.build()
    val types = mapOf("value" to "kotlin.Int", "@init.first" to "kotlin.Int")
    val first = with(Lock("g"), types, mapOf("@init.first" to "0"))
    assertEquals(emptyList(), checkAppendOnly(first, with(first, types, mapOf("@init.first" to "1"))), "always sent")
    val more = types + ("@init.count" to "kotlin.Int")
    val grown = with(first, more, mapOf("@init.first" to "0", "@init.count" to "3"))
    assertEquals(emptyList(), checkAppendOnly(first, grown))
    assertEquals(mapOf("@init.count" to "3"), grown.remotes.values.single().defaults)
    refused(grown, with(grown, more, mapOf("@init.first" to "0", "@init.count" to "4")), "remote object", "changed the default of @init.count from `3` to `4`")
    // One more argument later still: an append, not a default the entry gained too late.
    val again = with(grown, more + ("@init.last" to "kotlin.Int"), mapOf("@init.first" to "0", "@init.count" to "3", "@init.last" to "9"))
    assertEquals(emptyList(), checkAppendOnly(grown, again))
  }

  /** A hand-written factory (the date pickers' states) leaves out each argument that is Compose's default, so all of them are recorded. */
  @Test fun aHandWrittenFactorysChangedDefaultIsRefused() {
    val types = mapOf("value" to "kotlin.Int", "@init.first" to "kotlin.Int", "@init.years" to "kotlin.ranges.IntRange")
    fun with(old: Lock, vararg defaults: Pair<String, String>, more: Map<String, String> = emptyMap()) =
      LockBuilder(old).apply { remote("androidx.compose.foundation.PaneState", listOf("value"), types + more, defaults.toMap(), leavesOut = true) }.build()
    val first = with(Lock("g"), "@init.years" to "1900..2100")
    assertEquals(mapOf("@init.years" to "1900..2100"), first.remotes.values.single().defaults)
    refused(first, with(first, "@init.years" to "1900..2200"), "remote object", "changed the default of @init.years")
    refused(first, with(first, "@init.first" to "0", "@init.years" to "1900..2100"), "gave @init.first a default (`0`) after it was on the wire")
    val grown = with(first, "@init.years" to "1900..2100", "@init.last" to "9", more = mapOf("@init.last" to "kotlin.Int"))
    assertEquals(emptyList(), checkAppendOnly(first, grown))
    // A lock written before they were recorded gets them without a new level.
    val before = first.copy(remotes = first.remotes.mapValues { (_, e) -> e.copy(defaults = null) })
    assertEquals(first, with(before, "@init.years" to "1900..2100"))
  }

  @Test fun aCallRecordsChangedDefaultIsRefused() {
    fun with(old: ValuesLock, vararg defaults: Pair<String, String>) =
      ValuesLockBuilder(old).apply { producer("K#<init>(a:Int,b:Int)", listOf("a", "b"), setOf("a"), defaults.toMap()) }.build()
    val first = with(ValuesLock(), "b" to "1")
    assertEquals(emptyList(), checkValuesAppendOnly(first, with(first, "b" to "1")))
    assertTrue("changed the default of b from `1` to `2`" in checkValuesAppendOnly(first, with(first, "b" to "2")).single())
    assertTrue("dropped the default of b (`1`)" in checkValuesAppendOnly(first, with(first)).single())
    assertTrue("gave a a default (`0`) after it was on the wire" in checkValuesAppendOnly(first, with(first, "a" to "0", "b" to "1")).single())
  }

  @Test fun aRecordedScopeMembersChangedDefaultIsRefused() {
    fun with(default: String) = ValuesLock(scopes = mapOf("S#draw(a:Float)" to ValuesEntry(1, 1, mapOf("a" to 1), mapOf("a" to default))))
    assertTrue("scope member S#draw(a:Float) changed the default of a from `1.0f` to `0.5f`" in checkValuesAppendOnly(with("1.0f"), with("0.5f")).single())
  }

  /** A hidden overload's records fill in what they left out from its successor: what the old overload required is not among them. */
  @Test fun aHiddenCallsArgumentItsSuccessorDefaultsIsNoNewDefault() {
    val old = ValuesLock(level = 1, nextTag = 2, producers = mapOf("K" to ValuesEntry(1, 1, mapOf("a" to 1, "b" to 1), mapOf("b" to "1"))))
    fun kept(vararg successor: Pair<String, String>) = ValuesLockBuilder(old).apply { keep("K", successor.toMap()) }.build()
    assertEquals(emptyList(), checkValuesAppendOnly(old, kept("a" to "0", "b" to "1", "c" to "2")))
    assertTrue("changed the default of b" in checkValuesAppendOnly(old, kept("b" to "5")).single())
  }

  // ---------------------------------------------------------------- dropped, gained, new

  @Test fun aDroppedDefaultAndOneGainedLaterAreRefused() {
    val required = decl(DeclKind.WIDGET, ParamInfo("a", dp, false), ParamInfo("space", dp, false))
    val with = lock(widgetOf("PaneDefaults.Space"))
    val without = lock(required)

    // The wire type stays the lock's business elsewhere; here only the record is compared.
    fun swap(from: Lock, to: Lock) = from.copy(widgets = from.widgets.mapValues { (_, e) -> e.copy(defaults = to.widgets.values.single().defaults) })
    refused(with, swap(with, without), "dropped the default of space (`PaneDefaults.Space`)")
    refused(without, swap(without, with), "gave space a default (`PaneDefaults.Space`) after it was on the wire")
    refused(with, with.copy(widgets = with.widgets.mapValues { (_, e) -> e.copy(defaults = null) }), "dropped the record of its defaults")
  }

  @Test fun aNewMembersDefaultIsAnAppend() {
    val grown = decl(DeclKind.WIDGET, ParamInfo("a", dp, false), optional("space", dp, "PaneDefaults.Space"))
    val before = LockBuilder(Lock("g")).also { b ->
      b.record(Plan.Generated(grown, b.widget(grown, listOf("a")), classify(grown).filter { it.param.name == "a" }))
    }.build()
    assertEquals(emptyMap(), before.widgets.values.single().defaults)
    val after = lock(grown, old = before)
    assertEquals(mapOf("space" to "PaneDefaults.Space"), after.widgets.values.single().defaults)
    assertEquals(emptyList(), checkAppendOnly(before, after))
  }

  /** A lock written before defaults were recorded gets them in its next generation: nothing is on the wire that was not. */
  @Test fun addingTheRecordRaisesNoLevel() {
    val d = widgetOf("PaneDefaults.Space")
    val recorded = lock(d)
    val before = recorded.copy(widgets = recorded.widgets.mapValues { (_, e) -> e.copy(defaults = null) })
    assertFalse("defaults" in lockJson.encodeToString(Lock.serializer(), before), "an older lock's text does not change")
    val filled = lock(d, old = before)
    assertEquals(recorded, filled)
    assertEquals(before.level, filled.level)
    assertEquals(emptyList(), checkAppendOnly(before, filled))

    val values = ValuesLock(level = 4, nextTag = 2, producers = mapOf("K" to ValuesEntry(1, 1, mapOf("a" to 1))))
    val filledValues = ValuesLockBuilder(values).apply { producer("K", listOf("a"), defaults = mapOf("a" to "1")) }.build()
    assertEquals(4, filledValues.level)
    assertEquals(mapOf("a" to "1"), filledValues.producers.getValue("K").defaults)
    assertEquals(emptyList(), checkValuesAppendOnly(values, filledValues))
  }

  // ---------------------------------------------------------------- an equal value written differently

  @Test fun aDifferenceOfLayoutIsNoChange() {
    val same = listOf(
      "1f" to "1.0F",
      "0.50f" to ".5f",
      "1_000" to "1000",
      "0xFF00AAL" to "0xff00aaL",
      "Offset(0f, 0f)" to "Offset( 0f,0.0f, )",
      "(a + b)" to "a + b",
      "a /* the old one */ + b" to "a+b",
      "PaneDefaults\n    .colors()" to "PaneDefaults.colors()",
      "0f..1f" to "0.0f .. 1.0f",
      "if (on) a else b" to "if(on) a\n  else b",
    )
    for ((a, b) in same) assertTrue(sameDefault(a, b), "$a and $b: ${normalDefault(a)} and ${normalDefault(b)}")
    val other = listOf(
      "1f" to "1.0",
      "1" to "1L",
      "1f" to "1.1f",
      "\"a b\"" to "\"ab\"",
      "' '" to "'  '",
      "(a) + (b)" to "a) + (b",
      "a in b" to "ainb",
      "{ a\nb }" to "{ a b }",
      "Offset.Zero" to "Offset(0f, 0f)",
      "0..1" to "0..<1",
    )
    for ((a, b) in other) assertFalse(sameDefault(a, b), "$a and $b are both ${normalDefault(a)}")
  }

  @Test fun theLockKeepsItsTextWhereOnlyTheLayoutChanged() {
    val first = lock(widgetOf("PaneDefaults.space(1f, 2f)"))
    assertEquals(first, lock(widgetOf("PaneDefaults.space(\n  1.0f,\n  2.0f,\n)"), old = first))
  }

  @Test fun aRewrittenEqualDefaultNeedsTheConfigToSaySo() {
    val first = lock(widgetOf("PaneDefaults.Space"))
    val renamed = widgetOf("PaneTokens.Space")
    val key = "${first.widgets.values.single().name}#space"
    refused(first, lock(renamed, old = first), "say so in `sameDefaults`")
    val builder = LockBuilder(first, sameDefaults = mapOf(key to "PaneTokens.Space"))
    plan(config, listOf(renamed), builder)
    assertEquals(first, builder.build(), "the lock keeps its text")
    assertEquals(emptyList(), builder.defaultsProblems)
    // An entry for another text than Compose's is no acceptance of this one, and is itself reported.
    val stale = LockBuilder(first, sameDefaults = mapOf(key to "PaneTokens.OldSpace"))
    plan(config, listOf(renamed), stale)
    assertTrue(checkAppendOnly(first, stale.build()).single().contains("changed the default"))
    assertTrue("sameDefaults: $key accepts nothing" in stale.defaultsProblems.single())
  }

  // ---------------------------------------------------------------- another value on purpose

  @Test fun aDeliberateChangeSaysItsTextAndItsReason() {
    val first = lock(widgetOf("PaneDefaults.Space"))
    val moved = widgetOf("PaneDefaults.WideSpace")
    val key = "${first.widgets.values.single().name}#space"
    fun changed(old: Lock, decl: DeclInfo, vararg entries: Pair<String, ChangedDefault>): Pair<Lock, List<String>> {
      val b = LockBuilder(old, changedDefaults = entries.toMap()).also { plan(config, listOf(decl), it) }
      return b.build() to b.defaultsProblems
    }
    refused(first, lock(moved, old = first), "say why in `changedDefaults`")

    val change = ChangedDefault("PaneDefaults.WideSpace", "the narrow one hid the text")
    val (taken, problems) = changed(first, moved, key to change)
    assertEquals(emptyList(), problems)
    assertEquals(mapOf("space" to "PaneDefaults.WideSpace"), taken.widgets.values.single().defaults, "the lock has the new value, not the old text for it")
    assertEquals(mapOf("space" to change), taken.widgets.values.single().changedDefaults)
    assertEquals(first.level, taken.level)
    assertEquals(emptyList(), checkAppendOnly(first, taken))

    // Once the lock has it, the config may keep the entry or drop it; the lock keeps the reason.
    assertEquals(taken to emptyList(), changed(taken, moved, key to change))
    assertEquals(taken to emptyList(), changed(taken, moved))
    // It accepts that one text: a further change, and the way back, are refused again.
    refused(taken, changed(taken, widgetOf("PaneDefaults.Huge")).first, "changed the default of space from `PaneDefaults.WideSpace` to `PaneDefaults.Huge`")
    refused(taken, changed(taken, widgetOf("PaneDefaults.Space")).first, "changed the default of space")
    // An entry for another text accepts nothing, and says so.
    val (other, stale) = changed(first, moved, key to ChangedDefault("PaneDefaults.Huge", "a typo"))
    refused(first, other, "changed the default of space")
    assertTrue("changedDefaults: $key changes nothing" in stale.single())
    // So does one left behind by the pre-freeze reset, whose new lock has no earlier value.
    assertEquals(1, changed(Lock("g"), moved, key to change).second.size)
  }

  @Test fun aDroppedOrALateDefaultIsNoDeliberateChange() {
    val change = mapOf("space" to ChangedDefault("8.dp", "why not"))
    val old = mapOf("space" to "4.dp")
    assertTrue("dropped the default" in defaultProblems("w", old, emptyMap(), change) { true }.single())
    assertTrue("gave space a default" in defaultProblems("w", emptyMap(), mapOf("space" to "8.dp"), change) { true }.single())
  }

  @Test fun theConfigsChangedDefaultsNeedBothParts() {
    fun read(text: String) = changedDefaultsOf(lockJson.parseToJsonElement(text).jsonObject)
    assertEquals(emptyMap(), read("{}"))
    assertEquals(mapOf("A#b" to ChangedDefault("1", "why")), read("""{"changedDefaults": {"A#b": {"text": "1", "reason": "why"}}}"""))
    assertTrue("has no `reason`" in assertFailsWith<IllegalStateException> { read("""{"changedDefaults": {"A#b": {"text": "1"}}}""") }.message!!)
    assertTrue("has no `text`" in assertFailsWith<IllegalStateException> { read("""{"changedDefaults": {"A#b": {"text": " ", "reason": "why"}}}""") }.message!!)
  }

  @Test fun aCallRecordsDeliberateChange() {
    val change = ChangedDefault("2", "Compose 1.13 has 2")
    val cfg = ValuesConfig("g", "h", packages = emptyList(), excludeTypes = emptySet(), excludeKeys = emptyMap(), changedDefaults = mapOf("K#b" to change))
    val old = ValuesLock(level = 1, nextTag = 2, producers = mapOf("K" to ValuesEntry(1, 1, mapOf("b" to 1), mapOf("b" to "1"))))
    val next = ValuesLockBuilder(old, cfg.defaultsRecord).apply { producer("K", listOf("b"), defaults = mapOf("b" to "2")) }.build()
    assertEquals(mapOf("b" to change), next.producers.getValue("K").changedDefaults)
    assertEquals(emptyList(), checkValuesAppendOnly(old, next) + cfg.defaultsProblems())
  }

  @Test fun theValuesConfigPinsOrAcceptsADefault() {
    fun values(overrides: Map<String, String> = emptyMap(), same: Map<String, String> = emptyMap()) =
      ValuesConfig("g", "h", packages = emptyList(), excludeTypes = emptySet(), excludeKeys = emptyMap(), defaultOverrides = overrides, sameDefaults = same)
    val pinned = values(overrides = mapOf("K#b" to "1", "K#typo" to "2"))
    assertEquals(mapOf("a" to null, "b" to "1"), pinned.withOverrides("K", mapOf("a" to null, "b" to "7")))
    assertEquals(listOf("defaultOverrides: no parameter matches K#typo"), pinned.defaultsProblems())
    val accepted = values(same = mapOf("K#b" to "One"))
    val old = ValuesLock(level = 1, nextTag = 2, producers = mapOf("K" to ValuesEntry(1, 1, mapOf("b" to 1), mapOf("b" to "1"))))
    val next = ValuesLockBuilder(old, accepted.defaultsRecord).apply { producer("K", listOf("b"), defaults = mapOf("b" to "One")) }.build()
    assertEquals(old, next)
    assertEquals(emptyList(), accepted.defaultsProblems())
  }

  // ---------------------------------------------------------------- what is recorded

  @Test fun aHostsOwnDefaultIsRecordedBesideTheGuests() {
    assertEquals("androidx.compose.ui.graphics.Color.Red", defaultRecord("dev.keliver.compose.ui.graphics.Color.Red", "androidx.compose.ui.graphics.Color.Red"))
    assertEquals("Color.Unspecified;host:blend(a, b)", defaultRecord("Color.Unspecified", "blend(a, b)"))
    assertEquals("PaneDefaults.Space", defaultRecord("PaneDefaults.Space", null))
  }

  /** The app owns both sides of its own components, so a changed default there is an ordinary edit. */
  @Test fun anAppsComponentsRecordNone() {
    val builder = LockBuilder(Lock("g"), recordsDefaults = false)
    plan(config, listOf(widgetOf("PaneDefaults.Space")), builder)
    assertEquals(null, builder.build().widgets.values.single().defaults)
  }

  /** A successor with another default is not sent as its predecessor, whose host would fill in the old one. */
  @Test fun aSuccessorWithAnotherDefaultSendsItsOwnTag() {
    val old = widgetOf("PaneDefaults.Space")
    val first = lock(old)
    val hidden = old.copy().apply { deprecation = "HIDDEN" }
    val added = optional("shape", TypeRef("com.example.Unknown", nullable = true), "null")
    fun sent(default: String): Map<Plan.Generated, Plan.Generated> {
      val current = widgetOf(default).let { it.copy(params = it.params + added) }
      return sentAs(plan(config, listOf(hidden, current), LockBuilder(first)).filterIsInstance<Plan.Generated>())
    }
    assertEquals(1, sent("PaneDefaults.Space").size)
    assertEquals(emptyMap(), sent("PaneDefaults.WideSpace"))
  }

  /** Not vacuous: every entry of the checked-in locks has its record, and the kinds above are all among them. */
  @Test fun theCheckedInLocksRecordTheirDefaults() {
    for (group in listOf("core", "coil", "material3-pickers", "material3-overlays")) {
      val lock = lockJson.decodeFromString(Lock.serializer(), File("$group.lock.json").readText())
      for ((kind, entries) in listOf("widget" to lock.widgets, "modifier" to lock.modifiers, "factory" to lock.factories)) {
        assertEquals(emptyList(), entries.filterValues { it.defaults == null }.keys.toList(), "$group: $kind without a record")
        if (group == "core") assertTrue(entries.values.any { it.defaults!!.isNotEmpty() }, "no $kind default is recorded")
      }
    }
    val pickers = lockJson.decodeFromString(Lock.serializer(), File("material3-pickers.lock.json").readText())
    for (state in listOf("DatePickerState", "DateRangePickerState")) {
      val defaults = pickers.remotes.values.single { it.name == state }.defaults.orEmpty()
      assertEquals("DatePickerDefaults.YearRange", defaults["@init.yearRange"], state)
      for (argument in listOf("initialDisplayedMonthMillis", "initialDisplayMode", "selectableDates")) assertTrue("@init.$argument" in defaults, "$state: $argument")
    }
    val values = lockJson.decodeFromString(ValuesLock.serializer(), File("values.lock.json").readText())
    for (entries in listOf(values.producers, values.scopes)) {
      assertEquals(emptyList(), entries.filterValues { it.defaults == null }.keys.toList())
      assertTrue(entries.values.any { it.defaults!!.isNotEmpty() })
    }
    assertNotEquals(emptyMap(), values.producers)
  }
}
