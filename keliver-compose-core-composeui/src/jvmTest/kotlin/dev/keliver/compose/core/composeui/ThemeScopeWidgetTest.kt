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
package dev.keliver.compose.core.composeui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.ui.graphics.Color as GuestColor
import dev.keliver.compose.ui.unit.Dp as GuestDp
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.widget.Widget
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the host's scope does with a value no guest of this version sends: one it cannot read, or one Compose cannot lay out. */
@OptIn(ExperimentalTestApi::class)
class ThemeScopeWidgetTest {
  private val reported = mutableListOf<String>()
  private val sink = GeneratedMismatches.sink

  @BeforeTest fun collectReports() {
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reported += it }
  }

  @AfterTest fun restore() {
    GeneratedMismatches.sink = sink
    GeneratedMismatches.reset()
  }

  private class Probe(private val draw: @Composable () -> Unit) : Widget<@Composable (Modifier) -> Unit> {
    override val value: @Composable (Modifier) -> Unit = { draw() }
    override var modifier: KeliverModifier = KeliverModifier
  }

  private fun <T> inScope(set: ComposeUiExtraThemeScope.() -> Unit, read: @Composable () -> T): T {
    var seen: T? = null
    runComposeUiTest {
      val scope = ComposeUiExtraThemeScope().apply(set)
      scope.content.insert(0, Probe { seen = read() })
      setContent { CompositionLocalProvider(LocalContentColor provides Color.Red) { scope.value(Modifier) } }
      waitForIdle()
    }
    return seen!!
  }

  /** `Color.Unspecified` is what a converter answers for a colour it cannot read; provided, it would draw black text. */
  @Test fun anUnreadableContentColourProvidesNothing() {
    assertEquals(Color.Green, inScope({ contentColor(GuestColor.Green) }) { LocalContentColor.current })
    assertEquals(Color.Red, inScope({ contentColor(GuestColor.Unspecified) }) { LocalContentColor.current })
  }

  @Test fun aTapTargetNoScreenCanHoldIsTheLargestOne() {
    fun sizeOf(size: GuestDp): Dp = inScope({ minimumInteractiveComponentSize(size) }) { LocalMinimumInteractiveComponentSize.current }
    assertEquals(24.dp, sizeOf(24.guestDp))
    assertEquals(true, sizeOf(GuestDp.Unspecified).value.isNaN(), "no minimum, as Compose says it")
    assertEquals(emptyList(), reported)
    assertEquals(0.dp, sizeOf((-5).guestDp))
    assertEquals(1000.dp, sizeOf(3e8f.guestDp))
    assertEquals(1000.dp, sizeOf(Float.POSITIVE_INFINITY.guestDp))
    // The limit every length has (`limitedLength`) may say so of 3e8 first, once in a process.
    val ofTapTargets = reported.filterNot { it.startsWith("a length of more than") }
    assertTrue(ofTapTargets.isNotEmpty() && ofTapTargets.all { "minimum interactive component size" in it }, reported.joinToString())
  }
}
