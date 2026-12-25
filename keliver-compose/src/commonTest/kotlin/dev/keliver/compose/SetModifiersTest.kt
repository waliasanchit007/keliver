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
package dev.keliver.compose

import assertk.assertThat
import assertk.assertions.isEqualTo
import dev.keliver.Modifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.widget.Widget
import dev.keliver.widget.WidgetSystem
import kotlin.test.Test

/** Which widgets `SetModifiers` offers each unscoped element to: those that have a value to apply it to. */
@OptIn(RedwoodCodegenApi::class)
class SetModifiersTest {
  private object First : Modifier.UnscopedElement

  private object Second : Modifier.UnscopedElement

  private class CountingApplier<W : Any> : RedwoodApplier<W> {
    val applied = mutableListOf<Modifier.UnscopedElement>()
    override val widgetSystem = object : WidgetSystem<W> {
      override fun apply(value: W, element: Modifier.UnscopedElement) {
        applied += element
      }
    }

    override fun recordChanged(widget: Widget<W>) = Unit
  }

  private class ValueWidget<W : Any>(override val value: W) : Widget<W> {
    override var modifier: Modifier = Modifier
  }

  @Suppress("UNCHECKED_CAST")
  private fun <W : Any> set(applier: CountingApplier<W>, widget: ValueWidget<W>) {
    val node = WidgetNode(applier, widget) as WidgetNode<Widget<Any>, Any>
    WidgetNode.SetModifiers(node, First then Second)
  }

  /** A guest's widget has no value (`Unit`) and its generated `apply` does nothing: a walk over every schema modifier, for nothing. */
  @Test fun aGuestWidgetIsOfferedNothingAndKeepsItsModifiers() {
    val applier = CountingApplier<Unit>()
    val widget = ValueWidget(Unit)
    set(applier, widget)
    assertThat(applier.applied).isEqualTo(emptyList())
    assertThat(widget.modifier).isEqualTo(First then Second)
  }

  @Test fun aWidgetWithAValueIsOfferedEveryElement() {
    val applier = CountingApplier<String>()
    val widget = ValueWidget("a view")
    set(applier, widget)
    assertThat(applier.applied).isEqualTo(listOf(First, Second))
    assertThat(widget.modifier).isEqualTo(First then Second)
  }
}
