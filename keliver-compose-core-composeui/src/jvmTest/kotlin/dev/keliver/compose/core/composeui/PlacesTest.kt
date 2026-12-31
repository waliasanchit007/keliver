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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keliver.compose.foundation.background as guestBackground
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.material3.Button as GuestButton
import dev.keliver.compose.material3.Card as GuestCard
import dev.keliver.compose.material3.CardDefaults as GuestCardDefaults
import dev.keliver.compose.material3.DividerDefaults as GuestDividerDefaults
import dev.keliver.compose.material3.HorizontalDivider as GuestHorizontalDivider
import dev.keliver.compose.material3.ListItem as GuestListItem
import dev.keliver.compose.material3.LocalContentColor as GuestLocalContentColor
import dev.keliver.compose.material3.LocalTextStyle as GuestLocalTextStyle
import dev.keliver.compose.material3.MaterialTheme as GuestTheme
import dev.keliver.compose.material3.ProvideTextStyle as GuestProvideTextStyle
import dev.keliver.compose.material3.Surface as GuestSurface
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.graphics.Color as GuestColor
import dev.keliver.compose.ui.text.TextStyle as GuestTextStyle
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.compose.ui.unit.sp as guestSp
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** What a value read in one place and used in another puts on the wire, and what the host does with one it cannot place (§51, "Places"). */
@OptIn(ExperimentalTestApi::class)
class PlacesTest {
  private val reported = mutableListOf<String>()
  private val sink = GeneratedMismatches.sink
  private val hosts = mutableListOf<GuestOnHost>()

  @BeforeTest fun collectReports() {
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reported += it }
  }

  @AfterTest fun restore() {
    GeneratedMismatches.sink = sink
    GeneratedMismatches.reset()
    hosts.forEach { it.close() }
  }

  /** Every value is used where it was read: the wire is the one it always was. */
  @Test fun anOrdinaryScreenSendsNoPlaces() {
    val host = guestOnHost {
      GuestSurface {
        GuestColumn {
          GuestText("a", color = GuestLocalContentColor.current)
          GuestButton(onClick = {}) {
            GuestText("b", color = GuestLocalContentColor.current.copy(alpha = 0.5f), style = GuestLocalTextStyle.current.copy(letterSpacing = 2.guestSp))
          }
          GuestCard(colors = GuestCardDefaults.cardColors(contentColor = GuestLocalContentColor.current)) {
            GuestText("c", color = GuestTheme.colorScheme.primary, style = GuestTheme.typography.titleLarge)
            GuestHorizontalDivider(color = GuestDividerDefaults.color)
          }
        }
      }
    }.also { hosts += it }
    val wire = host.wire.single()
    // What is the parameter's default is not sent at all, so each one here is changed.
    assertTrue("""{"ref":"LocalContentColor"""" in wire && """{"ref":"LocalTextStyle"""" in wire && """{"f":""" in wire, wire)
    assertFalse("\"up\"" in wire, wire)
  }

  /** `style = LocalTextStyle.current`, written out, is what a `Text` without a style has: wherever it is, neither is sent. */
  @Test fun theStyleOfHereIsNotSentWhetherItIsNamedOrNot() {
    fun wire(text: @Composable () -> Unit): String = guestOnHost {
      text()
      GuestButton(onClick = {}) { text() }
      GuestProvideTextStyle(GuestTextStyle(letterSpacing = 2.guestSp)) { text() }
      GuestProvideTextStyle(GuestTheme.typography.titleLarge) { GuestCard { text() } }
    }.also { hosts += it }.wire.single()
    val unnamed = wire { GuestText("a") }
    assertEquals(unnamed, wire { GuestText("a", style = GuestLocalTextStyle.current) })
    assertFalse("LocalTextStyle" in unnamed, unnamed)
  }

  /** The number of slots and scopes between the read and the use, and nothing else. */
  @Test fun aCapturedValueSaysHowFarOutItWasRead() {
    val host = guestOnHost {
      val screen = GuestLocalTextStyle.current
      GuestCard {
        val card = GuestLocalContentColor.current
        GuestButton(onClick = {}) { GuestText("a", color = card, style = screen) }
      }
    }.also { hosts += it }
    val wire = host.wire.single()
    assertTrue("""{"ref":"LocalContentColor","up":1}""" in wire, wire)
    assertTrue("""{"ref":"LocalTextStyle","up":2}""" in wire, wire)
  }

  /** A slot's lambda is kept for the content it was made for (`placeSlot`): another content is drawn at once, and none is none. */
  @Test fun theContentOfASlotMayChangeAndGo() = runComposeUiTest {
    val contents = listOf<(@Composable () -> Unit)?>({ GuestText("first") }, { GuestText("second") }, null, { GuestText("first") })
    var shown by mutableStateOf(0)
    val host = guestOnHost {
      GuestListItem(headlineContent = { GuestText("row") }, supportingContent = contents[shown])
      GuestCard { contents[shown]?.invoke() }
    }.also { hosts += it }
    setContent { MaterialTheme { Column { host.root.Render(null) } } }
    for (i in contents.indices) {
      shown = i
      repeat(2) {
        waitForIdle()
        host.pump()
      }
      waitForIdle()
      onAllNodesWithText("first").assertCountEquals(if (i == 0 || i == 3) 2 else 0)
      onAllNodesWithText("second").assertCountEquals(if (i == 1) 2 else 0)
    }
  }

  /** A colour kept in an object and used in a part of the screen that is not in the one that read it: Compose would have a number. */
  @Test fun aColourOfAnotherPartOfTheScreenIsTheOneOfHereAndIsReportedOnce() = runComposeUiTest {
    var held by mutableStateOf<GuestColor?>(null)
    val host = guestOnHost {
      GuestColumn {
        GuestCard {
          val card = GuestLocalContentColor.current
          SideEffect { held = card }
        }
        held?.let { other ->
          GuestSurface(contentColor = GuestColor.Green) {
            GuestColumn {
              GuestBox(GuestModifier.guestSize(30.guestDp).guestBackground(other))
              GuestBox(GuestModifier.guestSize(30.guestDp).guestBackground(other))
            }
          }
        }
      }
    }.also { hosts += it }
    setContent { MaterialTheme { Box(Modifier.size(60.dp).testTag("slot")) { host.root.Render(null) } } }
    repeat(4) {
      host.pump()
      waitForIdle()
    }
    assertTrue(host.wire.any { """"up":-1""" in it }, host.wire.joinToString())
    val pixels = onNodeWithTag("slot").captureToImage().toPixelMap()
    assertEquals(listOf(Color.Green, Color.Green), listOf(pixels[10, 10], pixels[10, 40]))
    assertEquals(1, reported.size, reported.joinToString())
    assertTrue("LocalContentColor.current was read in a place that is not around the widget" in reported.single(), reported.single())
  }

  /** `up` is a bundle's number, and a drawing walks it for each frame: two thousand million costs no more than the places there are. */
  @Test fun aPlaceFurtherOutThanTheScreenIsNoneAndIsFoundAtOnce() {
    val screen = HostPlace(null, null)
    val slot = HostPlace(HostPlace(screen, null), null)
    assertEquals(screen, slot.out(2))
    assertEquals(null, slot.out(3))
    val start = TimeSource.Monotonic.markNow()
    repeat(1000) { assertEquals(null, slot.out(Int.MAX_VALUE)) }
    assertTrue(start.elapsedNow() < 5.seconds, "${start.elapsedNow()}")
  }

  /**
   * The guest sends a `*Defaults` colour or shape with the distance to the nearest THEME, not to the nearest slot (`defaultsColorHere`), as
   * none of Material's depends on the content colour or the text style around it.
   */
  @Test fun noDefaultsColourOrShapeDependsOnTheSlot() = runComposeUiTest {
    val names = Regex("""^ {2}"(\w+Defaults\.\w+)" -> androidx""", RegexOption.MULTILINE)
      .findAll(File("src/commonMain/kotlin/dev/keliver/compose/core/composeui/Generated.kt").readText()).map { it.groupValues[1] }.distinct().toList()
    assertTrue(names.size > 40, "${names.size} names")
    val seen = mutableMapOf<String, MutableSet<Any?>>()
    setContent {
      MaterialTheme {
        for ((color, size) in listOf(Color.Red to 10, Color.Green to 40)) {
          CompositionLocalProvider(LocalContentColor provides color, LocalTextStyle provides TextStyle(fontSize = size.sp)) {
            for (name in names) seen.getOrPut(name) { mutableSetOf() } += defaultsColor(name) ?: defaultsShape(name)
          }
        }
      }
    }
    waitForIdle()
    assertEquals(emptyList(), names.filter { seen[it]!!.size != 1 || null in seen[it]!! })
  }
}
