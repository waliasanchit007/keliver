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
@file:OptIn(ExperimentalTestApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.coil.composeui.ComposeUiKeliverComposeCoilWidgetFactory
import dev.keliver.compose.material3overlays.composeui.ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory
import dev.keliver.compose.material3pickers.composeui.ComposeUiKeliverComposeMaterial3PickersWidgetFactory
import dev.keliver.compose.root.widget.KeliverComposeWidgetSystem
import dev.keliver.widget.Widget
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every generated widget of every host group, made by its group's generated factory and given no property at all (a guest that
 * creates a widget and sends nothing, or sends only what an older guest knew), composes without throwing. A widget whose
 * required properties were not sent draws nothing; one whose properties all have defaults draws with Compose's defaults, or
 * draws nothing and reports once when it cannot do without a state the guest owns.
 */
class NothingSentTest {
  private val reports = mutableListOf<String>()
  private val sink = GeneratedMismatches.sink

  @BeforeTest fun capture() {
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reports += it }
  }

  @AfterTest fun restore() {
    GeneratedMismatches.sink = sink
    GeneratedMismatches.reset()
  }

  @Test fun everyGeneratedWidgetComposesWithNothingSent() {
    val factories = listOf(
      ComposeUiKeliverComposeCoreWidgetFactory(),
      ComposeUiKeliverComposeMaterial3OverlaysWidgetFactory(),
      ComposeUiKeliverComposeMaterial3PickersWidgetFactory(),
      ComposeUiKeliverComposeCoilWidgetFactory(),
    )
    // The groups are the generated root's: each group its widget system takes, and that has widgets, needs its renderers' factory
    // above, so a new group fails here until it is listed. The widgets are each group's own factory interface's, `Extra*` included.
    val groups = KeliverComposeWidgetSystem::class.java.constructors.flatMap { it.parameterTypes.toList() }.distinct()
      .filter { it.isInterface && widgetMakers(it).isNotEmpty() }
    assertTrue(groups.size >= 4, "the root's groups: $groups")
    for (group in groups) assertTrue(factories.any { group.isInstance(it) }, "no renderers' factory listed for ${group.simpleName}")
    val failures = mutableListOf<String>()
    var composed = 0
    var extras = 0
    for (factory in factories) {
      val group = groups.single { it.isInstance(factory) }
      val makers = widgetMakers(group)
      extras += makers.count { it.name.startsWith("Extra") }
      for (maker in makers) {
        @Suppress("UNCHECKED_CAST")
        val widget = maker.invoke(factory) as Widget<@Composable (Modifier) -> Unit>
        try {
          runComposeUiTest {
            setContent { widget.value(Modifier) }
            waitForIdle()
          }
          composed++
        } catch (e: Throwable) {
          if (e is VirtualMachineError) throw e
          failures += "${factory.javaClass.simpleName}.${maker.name}: $e"
        }
      }
    }
    assertEquals(emptyList(), failures)
    assertTrue(composed > 150, "composed $composed widgets")
    assertTrue(extras >= 14, "composed $extras Extra widgets")
    // A state the widget cannot do without, never sent: reported, as a state of another class is.
    assertTrue(reports.any { "androidx.compose.material3.WideNavigationRail: the state for 'state' was not sent" in it }, reports.toString())
  }

  /** A group factory interface's widget makers: its methods that take nothing and make a widget, by name. */
  private fun widgetMakers(group: Class<*>) =
    group.methods.filter { it.parameterCount == 0 && Widget::class.java.isAssignableFrom(it.returnType) }.sortedBy { it.name }
}
