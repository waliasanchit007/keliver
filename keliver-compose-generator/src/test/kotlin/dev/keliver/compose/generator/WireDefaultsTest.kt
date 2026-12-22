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

  @Test fun anEntryThatAlreadyShippedAFieldIsNotNew() {
    val d = decl(DeclKind.MODIFIER, "gap", ParamInfo("a", dp, false), ParamInfo("b", dp, false))
    assertEquals(emptyList(), problems(d, shipped = listOf("a", "b")))
  }

  /**
   * The record: the modifier fields the checked-in locks hold that joined the wire after their entry's own level, and that
   * the new check would have refused (accepted until the freeze: the check applies to what is added from now on). Exactly the
   * three `animateItem` modifiers' three specs (MS4-20c, core level 31). Every late WIDGET field (45, read in the host's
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
    assertEquals(scopes.flatMap { s -> specs.map { "core Gen${s}AnimateItem1 $it" } }.toSet(), late.toSet())
  }
}
