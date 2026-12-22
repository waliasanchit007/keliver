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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** MS4-20c (design §36.2): [TypeMap.modifierExplicitNull] is narrow: only a modifier's nullable generic spec with a non-null default. */
class ModifierExplicitNullTest {
  private val spec = TypeRef("androidx.compose.animation.core.FiniteAnimationSpec", nullable = true, args = listOf(TypeRef("kotlin.Float")))
  private val spring = "spring(stiffness = Spring.StiffnessMediumLow)"

  private fun decl(returns: String, owner: String?, vararg params: ParamInfo) =
    DeclInfo("x", "androidx.compose.foundation.lazy", "animateItem", owner, null, params.toList(), TypeRef(returns), isInline = false)

  @Test fun aScopedModifiersNullableSpecWithANonNullDefaultStaysAValue() {
    val p = ParamInfo("fadeInSpec", spec, hasDefault = true, defaultText = spring)
    val d = decl(MODIFIER, "LazyItemScope", p)
    assertTrue(TypeMap.modifierExplicitNull(d, p))
    assertEquals(ParamKind.VALUE, classify(d).single().kind)
  }

  @Test fun aSpecWhoseDefaultIsNullIsStillDropped() {
    val p = ParamInfo("fadeInSpec", spec, hasDefault = true, defaultText = "null")
    val d = decl(MODIFIER, "LazyItemScope", p)
    assertFalse(TypeMap.modifierExplicitNull(d, p))
    assertEquals(ParamKind.DROP, classify(d).single().kind)
  }

  @Test fun otherNullableModifierParametersAreStillDropped() {
    // `clickable`'s `onClickLabel: String? = null` and a nullable `String?` with a non-null default: no marker for a String.
    for (default in listOf("null", "\"label\"")) {
      val p = ParamInfo("onClickLabel", TypeRef("kotlin.String", nullable = true), hasDefault = true, defaultText = default)
      val d = decl(MODIFIER, null, p)
      assertFalse(TypeMap.modifierExplicitNull(d, p), default)
      assertEquals(ParamKind.DROP, classify(d).single().kind, default)
    }
  }

  @Test fun aWidgetsParameterIsUnchanged() {
    val p = ParamInfo("fadeInSpec", spec, hasDefault = true, defaultText = spring)
    val d = decl("kotlin.Unit", null, p)
    assertFalse(TypeMap.modifierExplicitNull(d, p))
    assertEquals(ParamKind.DROP, classify(d).single().kind)
  }
}
