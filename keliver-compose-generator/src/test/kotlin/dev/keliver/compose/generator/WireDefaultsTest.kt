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

/** KNOWN_BUGS U67's open half: a new wire field of an existing modifier or widget needs a default an older bundle can lean on. */
class WireDefaultsTest {
  private val dp = TypeRef("androidx.compose.ui.unit.Dp")
  private val string = TypeRef("kotlin.String")

  private fun decl(kind: DeclKind, name: String, vararg params: ParamInfo) = DeclInfo(
    "x",
    "androidx.compose.foundation",
    name,
    null,
    null,
    params.toList(),
    TypeRef(if (kind == DeclKind.WIDGET) "kotlin.Unit" else MODIFIER),
    isInline = false,
  ).let { if (kind == DeclKind.WIDGET) it.copy(isComposable = true) else it }

  /** The old lock already has the entry, with only [shipped] on the wire; the plan now sends every parameter. */
  private fun problems(d: DeclInfo, shipped: List<String>): List<String> {
    val first = LockBuilder(Lock("g")).apply { if (d.kind == DeclKind.WIDGET) widget(d, shipped) else modifier(d, shipped) }.build()
    val entry = (first.widgets + first.modifiers).getValue(d.key)
    val plan = Plan.Generated(d, entry, classify(d))
    return newWireFieldsWithoutDefault(first, listOf(plan))
  }

  @Test fun aModifierFieldWithoutADefaultIsRefused() {
    val d = decl(DeclKind.MODIFIER, "gap", ParamInfo("a", dp, false), ParamInfo("b", dp, false))
    val found = problems(d, shipped = listOf("a"))
    assertEquals(1, found.size, found.toString())
    assertTrue("field b" in found.single() && "no default" in found.single(), found.single())
  }

  @Test fun aModifierBooleanWithALiteralDefaultPasses() {
    val d = decl(DeclKind.MODIFIER, "gap", ParamInfo("a", dp, false), ParamInfo("on", TypeRef("kotlin.Boolean"), true, "true"))
    assertEquals(emptyList(), problems(d, shipped = listOf("a")))
  }

  @Test fun aWidgetRequiredNonNullFieldIsRefused() {
    val d = decl(DeclKind.WIDGET, "Pane", ParamInfo("title", string, false), ParamInfo("subtitle", string, false))
    val found = problems(d, shipped = listOf("title"))
    assertEquals(1, found.size, found.toString())
    assertTrue("widget" in found.single() && "field subtitle" in found.single(), found.single())
  }

  @Test fun aWidgetFieldComposeDefaultsOrNullsPasses() {
    val d = decl(
      DeclKind.WIDGET,
      "Pane",
      ParamInfo("title", string, false),
      ParamInfo("subtitle", string, true, "\"\""),
      ParamInfo("hint", TypeRef("kotlin.String", nullable = true), false),
    )
    assertEquals(emptyList(), problems(d, shipped = listOf("title")))
  }

  @Test fun aNullableModifierFieldWhoseComposeDefaultIsNullIsAccepted() {
    // (The classifier drops a mapped nullable modifier parameter that has a default, so such a field rarely reaches the wire; the rule
    // is for the one that does. The plan is built by hand here.)
    val hint = ParamInfo("hint", TypeRef("androidx.compose.ui.unit.Dp", nullable = true), true, "null")
    val d = decl(DeclKind.MODIFIER, "gap", ParamInfo("a", dp, false), hint)
    val entry = LockBuilder(Lock("g")).apply { modifier(d, listOf("a")) }.build().modifiers.getValue(d.key)
    val plan = Plan.Generated(d, entry, listOf(Classified(d.params[0], ParamKind.VALUE, DefaultCase.NONE), Classified(hint, ParamKind.VALUE, DefaultCase.LITERAL)))
    assertTrue(modifierProps(plan).any { (name, _, default) -> name == "hint" && default == "null" }, modifierProps(plan).toString())
  }

  /** A hand edit of the lock's `wire` map (the field "shipped" at a later level) gets past the check against the previous lock, not this one. */
  @Test fun aLateFieldRecordedInTheLockIsFoundWheneverItWasRecorded() {
    val d = decl(DeclKind.MODIFIER, "gap", ParamInfo("a", dp, false), ParamInfo("b", dp, false))
    val first = LockBuilder(Lock("g")).apply { modifier(d, listOf("a")) }.build()
    val handEdited = first.copy(modifiers = first.modifiers.mapValues { (_, e) -> e.copy(wire = e.wire.orEmpty() + ("b" to e.since + 1)) })
    val plan = Plan.Generated(d, handEdited.modifiers.getValue(d.key), classify(d))
    assertEquals(emptyList(), newWireFieldsWithoutDefault(handEdited, listOf(plan)), "the previous-lock check sees nothing")
    val late = wireFieldsWithoutDefaultSince(handEdited, listOf(plan))
    assertEquals(1, late.size, late.toString())
    assertTrue(ACCEPTED_LATE_FIELDS.none { it in late.single() }, "only the 9 named fields are accepted")
    // The accepted ones are matched by entry name and field, as the message names them.
    assertEquals(9, ACCEPTED_LATE_FIELDS.size)
    assertTrue("(GenLazyItemScopeAnimateItem1) field fadeInSpec" in ACCEPTED_LATE_FIELDS)
  }

  @Test fun aSyntheticCounterAnExistingEntryGainsLaterIsRefused() {
    val d = decl(DeclKind.WIDGET, "Pane", ParamInfo("title", string, false))
    val builder = LockBuilder(Lock("g")).apply { widget(d, listOf("title")) }
    val next = LockBuilder(builder.build())
    next.widget(d, listOf("title"), listOf("title.answered"))
    assertTrue(next.lateSynthetic.single().contains("synthetic title.answered"), next.lateSynthetic.toString())
    // The number of a model's request has a default (null: nobody asked), so an entry may gain it.
    val numbered = LockBuilder(builder.build())
    val entry = numbered.widget(d, listOf("title"), listOf("title.request"))
    assertEquals(emptyList(), numbered.lateSynthetic)
    assertTrue("title.request" in entry.params, entry.toString())
    // A new entry's counters, and an existing entry's old ones, are not late.
    val fresh = LockBuilder(Lock("g")).apply { widget(d, listOf("title"), listOf("title.answered")) }
    assertEquals(emptyList(), fresh.lateSynthetic)
    val again = LockBuilder(fresh.build()).apply { widget(d, listOf("title"), listOf("title.answered")) }
    assertEquals(emptyList(), again.lateSynthetic)
  }

  /** The lazy lists' later members: an event a host may not find, or a text whose default is "none" (design §45.9 and §56). */
  @Test fun onlyAListsOwnMembersMayBeGainedLater() {
    val d = decl(DeclKind.WIDGET, "Pane", ParamInfo("content", string, false))
    val first = LockBuilder(Lock("g")).apply { widget(d, listOf("content")) }.build()
    val scroll = LockBuilder(first).apply { widget(d, listOf("content"), listOf("content.scroll")) }
    assertEquals(emptyList(), scroll.lateSynthetic)
    val shape = listOf("content.sticky", "content.pinned", "content.spans", "content.lanes")
    assertEquals(emptyList(), LockBuilder(first).apply { widget(d, listOf("content"), shape) }.lateSynthetic)
    val other = LockBuilder(first).apply { widget(d, listOf("content"), listOf("title.scroll")) }
    assertTrue(other.lateSynthetic.single().contains("title.scroll"), other.lateSynthetic.toString())
  }

  /** A bundle that says "I have this slot" with one flag is not read by a host that knows only the other. */
  @Test fun aSlotsFlagNeverChangesFromTwoStatesToThreeOrBack() {
    val d = decl(DeclKind.WIDGET, "Sheet", ParamInfo("dragHandle", string, false))
    for ((had, gains) in listOf("dragHandle.present" to "dragHandle.passed", "dragHandle.passed" to "dragHandle.present")) {
      val old = LockBuilder(Lock("g")).apply { widget(d, listOf("dragHandle"), listOf(had)) }.build()
      val next = LockBuilder(old).apply { widget(d, listOf("dragHandle"), listOf(gains)) }
      assertTrue(next.lateSynthetic.any { "slot dragHandle:" in it }, "$had to $gains: ${next.lateSynthetic}")
      assertEquals(emptyList(), LockBuilder(old).apply { widget(d, listOf("dragHandle"), listOf(had)) }.lateSynthetic)
    }
  }

  /** The date pickers' `title` had a two-state flag in the lock and no stub that could send it: the one case where the change is safe. */
  @Test fun aSlotNoStubEverHadMayChangeItsFlag() {
    val d = decl(DeclKind.WIDGET, "DatePicker", ParamInfo("title", string, false)).copy(pkg = "androidx.compose.material3")
    val old = LockBuilder(Lock("g")).apply { widget(d, listOf("title"), listOf("title.present")) }.build()
    val next = LockBuilder(old)
    val entry = next.widget(d, listOf("title"), listOf("title.passed"))
    // The old tag stays reserved.
    assertEquals(mapOf("title" to 1, "title.present" to 2, "title.passed" to 3), entry.params)
    assertEquals(emptyList(), next.lateSynthetic)
  }

  /** MS4-08: never sent reads as null, "the screen left the slot out". */
  @Test fun aThreeStateSlotFlagAnExistingEntryGainsLaterIsAnAppend() {
    val d = decl(DeclKind.WIDGET, "Sheet", ParamInfo("dragHandle", string, false))
    val old = LockBuilder(Lock("g")).apply { widget(d, listOf("dragHandle")) }.build()
    val next = LockBuilder(old)
    val entry = next.widget(d, listOf("dragHandle"), listOf("dragHandle.passed"))
    assertEquals(emptyList(), next.lateSynthetic)
    assertEquals(mapOf("dragHandle" to 1, "dragHandle.passed" to 2), entry.params)
    assertEquals(old.level + 1, next.build().level)
    // Beside a counter, the counter alone is refused.
    val mixed = LockBuilder(old).apply { widget(d, listOf("dragHandle"), listOf("dragHandle.passed", "dragHandle.answered")) }
    assertTrue("synthetic dragHandle.answered:" in mixed.lateSynthetic.single(), mixed.lateSynthetic.toString())
  }

  @Test fun aLateValuesFieldWithoutAComposeDefaultIsRefused() {
    val existing = ValuesEntry(tag = 7, since = 1, wire = mapOf("a" to 1))
    assertEquals(null, lateRequiredFields("producer", "k", existing, listOf("a", "b"), required = setOf("a")))
    val problem = lateRequiredFields("producer", "k", existing, listOf("a", "b"), required = setOf("a", "b"))
    assertTrue(problem != null && "new wire field b" in problem && "no Compose default" in problem, problem)
    val builder = ValuesLockBuilder(ValuesLock(level = 1, nextTag = 8, producers = mapOf("k" to existing)))
    builder.producer("k", listOf("a", "b"), required = setOf("b"))
    assertEquals(1, builder.problems.size)
    // A key that is not in the old lock is a new entry: nothing is late.
    builder.producer("new", listOf("a"), required = setOf("a"))
    assertEquals(1, builder.problems.size)
  }

  @Test fun anEntryThatAlreadyShippedAFieldIsNotNew() {
    val d = decl(DeclKind.MODIFIER, "gap", ParamInfo("a", dp, false), ParamInfo("b", dp, false))
    assertEquals(emptyList(), problems(d, shipped = listOf("a", "b")))
  }

  /**
   * The record: the modifier fields the checked-in locks hold that joined the wire after their entry's own level, and that
   * the new check would have refused (accepted until the freeze: the check applies to what is added from now on). Exactly the
   * three `animateItem` modifiers' three specs (MS4-20c, core level 31). Every late WIDGET field (43, read in the host's
   * renderers) has a Compose default or a nullable wire type, so none would have failed.
   */
  @Test fun theOnlyLateModifierFieldsInTheLocksAreAnimateItemsSpecs() {
    val late = listOf("core", "coil", "material3-pickers", "material3-overlays").flatMap { g ->
      val lock = lockJson.decodeFromString(Lock.serializer(), File("$g.lock.json").readText())
      lock.modifiers.values.flatMap { e ->
        e.wire.orEmpty().filter { (_, level) -> level > e.since }.keys.map { "$g ${e.name} $it" }
      }
    }
    val specs = listOf("fadeInSpec", "placementSpec", "fadeOutSpec")
    val scopes = listOf("LazyGridItemScope", "LazyStaggeredGridItemScope", "LazyItemScope")
    // Design §46 (core level 33): `role` and `onClickLabel` joined the click modifiers; each has a wire default (null, flagged by `…IsDefault`),
    // so an older bundle that does not send them is read as "not set".
    val clicks = listOf("core GenSelectable1 role", "core GenToggleable1 role", "core GenTriStateToggleable1 role", "core GenClickable1 onClickLabel", "core GenClickable1 role")
    assertEquals((scopes.flatMap { s -> specs.map { "core Gen${s}AnimateItem1 $it" } } + clicks).toSet(), late.toSet())
  }
}
