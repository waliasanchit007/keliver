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
@file:OptIn(KeliverGeneratedApi::class, ExperimentalTestApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.ownicons.guest.CheckCircle
import dev.keliver.compose.material3.Icon as GuestIcon
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.graphics.vector.ImageVector as GuestVector
import dev.keliver.compose.ui.graphics.vector.ImageVectorCodec
import dev.keliver.compose.ui.graphics.vector.addPathNodes as guestPathNodes
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireMismatches
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/** An app's own icon on the host: built once, kept in bounds, and never a throw in a frame, whatever the wire says. */
class OwnIconsHostTest {
  private val reports = mutableListOf<String>()
  private val oldSink = GeneratedMismatches.sink
  private val oldWireSink = WireMismatches.sink

  @BeforeTest fun before() {
    OwnIcons.reset()
    GeneratedMismatches.reset()
    WireMismatches.reset()
    GeneratedMismatches.sink = { reports += it }
    WireMismatches.sink = { reports += it }
  }

  @AfterTest fun after() {
    OwnIcons.reset()
    GeneratedMismatches.sink = oldSink
    WireMismatches.sink = oldWireSink
    GeneratedMismatches.reset()
    WireMismatches.reset()
  }

  private fun read(text: String) = Json.decodeFromString(ImageVector.serializer(), text)

  private fun icon(name: String, path: String = "M1 2h3z") = read("""{"s":[24],"n":"$name","p":["$path"]}""")

  private val black = listOf(SolidColor(Color.Black))

  @Test fun oneIconIsBuiltOnceHoweverManyRowsDrawIt() {
    val first = OwnIcons.get(icon("A"), black, Color.Unspecified)
    repeat(200) { assertSame(first, OwnIcons.get(icon("A"), black, Color.Unspecified), "another row's decoded copy") }
    assertEquals(1, OwnIcons.size)
    assertNotSame(first, OwnIcons.get(icon("A", "M1 2h4z"), black, Color.Unspecified), "one name, another path")
    assertNotSame(first, OwnIcons.get(icon("A"), listOf(SolidColor(Color.Red)), Color.Unspecified), "the theme's colour changed")
    assertNotSame(first, OwnIcons.get(icon("A"), black, Color.Red))
    assertEquals(4, OwnIcons.size)
  }

  @Test fun theNewestIconsAreKept() {
    val first = OwnIcons.get(icon("0"), black, Color.Unspecified)
    for (i in 1..OwnIcons.MAX_ICONS + 20) OwnIcons.get(icon("$i"), black, Color.Unspecified)
    assertEquals(OwnIcons.MAX_ICONS, OwnIcons.size)
    assertNotSame(first, OwnIcons.get(icon("0"), black, Color.Unspecified), "the oldest left")
    assertEquals(emptyList(), reports)
  }

  @Test fun theirPathsAreBoundedToo() {
    val long = "M1 2" + "h1".repeat(40_000)
    repeat(20) { OwnIcons.get(icon("$it", long), black, Color.Unspecified) }
    assertEquals(OwnIcons.MAX_PATH_TEXT / long.length, OwnIcons.size)
  }

  @Test fun aPathThatIsNoPathIsThePlaceholderAndOneReport() {
    repeat(3) { assertSame(Icons.Filled.Info, OwnIcons.get(icon("Bad", "M1 2 then 3"), black, Color.Unspecified)) }
    assertEquals(listOf("the app's own icon 'Bad' has a path that could not be read; a placeholder instead"), reports)
  }

  @Test fun anIconWithNoNameIsReportedByWhatItSays() {
    OwnIcons.get(read("""{"s":[24],"p":["M1 2 then 3"]}"""), black, Color.Unspecified)
    assertTrue("with no name" in reports.single() && "M1 2 then 3" in reports.single(), "$reports")
  }

  @Test fun anIconTheDecoderRefusedIsReportedOnceAndNotAgainWhenDrawn() {
    val refused = read("""{"s":[24],"n":"Big"}""")
    repeat(3) { assertSame(Icons.Filled.Info, namedIcon(refused.name)) }
    assertEquals(1, reports.size, "$reports")
    assertEquals(ImageVectorCodec.UNREADABLE, refused.name)
  }

  /** What passes the decoder is drawn: numbers at the edge of what a float holds, empty icons and gradients of no colour. */
  @Test fun nothingAnIconSaysThrowsInAFrame() {
    val icons = listOf(
      """{"s":[24],"p":[]}""",
      """{"s":[0],"p":[]}""",
      """{"s":[0,0,24,24],"p":["M0 0h9v9z"]}""",
      """{"s":[0.1,4096,24,24],"p":["M0 0h9v9z"]}""",
      """{"s":[4096,0.1,24,24],"p":["M0 0h9v9z"]}""",
      """{"s":[24,24,1e-30,1e-30],"p":["M0 0h9v9z"]}""",
      """{"s":[24,24,3e38,3e38],"p":["M0 0h9v9z"]}""",
      """{"s":[24],"p":[""]}""",
      """{"s":[24],"p":["h9v9z","zzz","M3e38 3e38l3e38 3e38z","M1e99 1"]}""",
      """{"s":[24],"p":[{"d":"M0 0a0 0 0 1 1 0 0a1 1 3e38 1 1 9 9","s":4278190080,"w":3e38,"mi":-1}]}""",
      """{"s":[24],"p":[{"d":"M0 0h9v9z","s":4278190080,"w":-2,"sa":-3,"fa":77,"f":4278190080,"t0":-5,"t1":9,"to":3e38}]}""",
      """{"s":[24],"b":0,"t":4294901760,"p":["M0 0h9v9z"]}""",
      """{"s":[24],"p":[{"g":["M0 0h9v9z"],"r":3e38,"sx":0,"sy":3e38,"px":-3e38,"tx":3e38,"clip":"M0 0h9v9z"}]}""",
      """{"s":[24],"p":[{"g":["M0 0h9v9z"],"clip":"nonsense"}]}""",
      """{"s":[24],"p":[{"d":"M0 0h9v9z","f":["l",[],null,[0,0],[1,1],0]}]}""",
      """{"s":[24],"p":[{"d":"M0 0h9v9z","f":["l",[4278190080],null,[0,0],[1,1],0]}]}""",
      """{"s":[24],"p":[{"d":"M0 0h9v9z","f":["l",[4278190080,1],[0.5],[0,0],[1,1],0]}]}""",
      """{"s":[24],"p":[{"d":"M0 0h9v9z","f":["l",[4278190080,1],[9,-9],[0,0],[0,0],3]}]}""",
      """{"s":[24],"p":[{"d":"M0 0h9v9z","f":["r",[4278190080,1],null,[4,4],0,0]}]}""",
      """{"s":[24],"p":[{"d":"M0 0h9v9z","f":["r",[4278190080,1],null,null,-3,0]}]}""",
      """{"s":[24],"p":[{"d":"M0 0h9v9z","f":["w",[4278190080,1],[0,0,0],[4,4]]}]}""",
      """{"s":[24],"p":[{"d":"M0 0h9v9z","f":["z"]}]}""",
      """{"s":[24],"p":[{"d":"M0 0h9v9z","f":{"ref":"noSuchColour"}}]}""",
    )
    val thrown = mutableListOf<String>()
    for (text in icons) {
      try {
        runComposeUiTest {
          setContent { Image(read(text).toCompose(), contentDescription = null, modifier = Modifier.size(24.dp)) }
          onRoot().captureToImage()
        }
      } catch (e: Throwable) {
        thrown += "$text: $e"
      }
    }
    assertTrue(thrown.isEmpty(), thrown.joinToString("\n"))
  }

  /** An icon built again in a recomposition (an icon file whose getter keeps nothing) is the same value, so nothing is sent. */
  @Test fun anIconIsSentOnceNotAtEveryRecomposition() {
    val count = mutableIntStateOf(0)
    var composed = 0
    val host = guestOnHost {
      count.intValue
      composed++
      val fresh = GuestVector.Builder("Fresh", 24.guestDp, 24.guestDp, 24f, 24f).addPath(guestPathNodes("M1 2h3z")).build()
      GuestIcon(fresh, contentDescription = null)
    }
    try {
      assertEquals(1, host.wire.sumOf { it.split("Fresh").size - 1 })
      val sent = host.wire.size
      repeat(3) {
        count.intValue++
        Snapshot.sendApplyNotifications()
        host.pump()
      }
      assertEquals(4, composed, "it did compose again")
      assertEquals(sent, host.wire.size, "messages: ${host.wire.drop(sent)}")
    } finally {
      host.close()
    }
  }

  @Test fun aGuestsIconIsBuiltFromItsWire() {
    val built = OwnIcons.get(read(Json.encodeToString(ImageVector.serializer(), CheckCircle)), OwnIcons.brushes(CheckCircle).map { SolidColor(Color.Green) }, Color.Unspecified)
    assertEquals("CheckCircle", built.name)
    assertEquals(2, built.root.size)
    assertEquals(emptyList(), reports)
  }
}
