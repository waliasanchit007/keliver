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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.addPathNodes
import dev.keliver.compose.core.composeui.ownicons.guest.Bookmark as GuestBookmark
import dev.keliver.compose.core.composeui.ownicons.guest.CheckCircle as GuestCheckCircle
import dev.keliver.compose.core.composeui.ownicons.guest.SendArrow as GuestSendArrow
import dev.keliver.compose.core.composeui.ownicons.guest.Ticket as GuestTicket
import dev.keliver.compose.core.composeui.ownicons.guest.Wallet as GuestWallet
import dev.keliver.compose.core.composeui.ownicons.native.Bookmark
import dev.keliver.compose.core.composeui.ownicons.native.CheckCircle
import dev.keliver.compose.core.composeui.ownicons.native.SendArrow
import dev.keliver.compose.core.composeui.ownicons.native.Ticket
import dev.keliver.compose.core.composeui.ownicons.native.Wallet
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.graphics.vector.ImageVectorCodec
import dev.keliver.compose.ui.graphics.vector.VectorGroup as GuestGroup
import dev.keliver.compose.ui.graphics.vector.VectorPath as GuestPath
import dev.keliver.compose.ui.graphics.vector.addPathNodes as guestPathNodes
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/**
 * A guest's path parser and builder give the nodes Compose's give, and the text a path crosses in is read by Compose's parser to
 * the same nodes (docs/COMPOSE_GENERATOR_DESIGN.md §47). The nodes are data classes with one name and order, so their printed
 * forms are compared.
 */
class OwnIconParityTest {
  /** The nodes, or that the parser refused the text (its message is Compose's own business). */
  private fun composes(text: String): String = try {
    addPathNodes(text).joinToString { print(it) }
  } catch (e: IllegalArgumentException) {
    "refused"
  }

  private fun guests(text: String): String = try {
    guestPathNodes(text).joinToString { print(it) }
  } catch (e: IllegalArgumentException) {
    "refused"
  }

  /** `Close` is an object without a printed form of its own. */
  private fun print(node: Any): String = if (node::class.simpleName == "Close") "Close" else node.toString()

  @Test fun theParserReadsWhatComposesReads() {
    val texts = listOf(
      "",
      " ",
      "M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z",
      "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,20c-4.41,0 -8,-3.59 -8,-8z",
      "M120-160v-640l760,320L120-160Zm80-120l474-200-474-200v140l240 60-240 60v140Zm0 0v-400Z",
      "m1 1 2 2 3 3M1 1 2 2 3 3",
      "M.5.5.25-.5l1.5.5",
      "M1e1 2E-1L1e+2 3e0",
      "M1 1a2 2 0 0 1 3 4a2,2,0,1,0,3,4",
      "M1 1a2 2 0 013 4",
      "M1 1A2 2 45 1 1 3 4 5 5 0 0 0 1 1",
      "M1 1q1 2 3 4t1 1T2 2Q1 2 3 4",
      "M1 1s1 2 3 4S1 2 3 4",
      "  M 1 , 2 L 3 , 4 Z  ",
      "\n\tM1\n2\tL3\r\n4z",
      "M1 2L3",
      "M1 2L3 4 5",
      "M1 2C1 2 3 4 5",
      "M1 2 3L4 5",
      "L1 2",
      "1 2 3",
      "M1 2 z 3 4 z",
      "zzz",
      "ZM1 1zz",
      "M1--2",
      "M1-",
      "M-.5-.5",
      "M1..2",
      "M1.2.3.4",
      "M+1 2",
      "M1 2,,3 4",
      "M1, ,2",
      "M1 2 e3",
      "M1e 2",
      "M0x10 2",
      "MNaN 1",
      "M1 , , 2",
      "M,1 2",
      "M1 1a2 2 0 2 1 3 4",
      "M1 1a2 2 0 21 3 4",
      "M1 1a2 2 0 2.5 1 3 4",
      "M1 1a2 2 0 -1 1 3 4",
      "M1 1a2 2 0 , 0 , 1 , 3 4",
      "M1 1a2 2 0 1",
      "H",
      "M1 2B3 4",
      "hello",
      "M1 2#3",
      "M1 2\u00a03 4",
      "M1234567890 .000000001",
      "M16777217 3.4028235e38",
    )
    val different = texts.filter { composes(it) != guests(it) }
      .map { "'$it'\n  Compose: ${composes(it)}\n  guest:   ${guests(it)}" }
    assertTrue(different.isEmpty(), different.joinToString("\n"))
  }

  @Test fun theParserReadsRandomTextAsComposesDoes() {
    val random = Random(20261224)
    val parts = listOf(
      "M", "m", "L", "l", "H", "h", "V", "v", "C", "c", "S", "s", "Q", "q", "T", "t", "A", "a", "Z", "z",
      " ", " ", " ", ",", "-", ".", "0", "1", "2.5", "-3", ".75", "12", "1e1", "0 1", "1 0 ",
    )
    val different = mutableListOf<String>()
    repeat(20_000) {
      val text = "M1 2" + List(random.nextInt(1, 16)) { parts[random.nextInt(parts.size)] }.joinToString("")
      if (composes(text) != guests(text)) different += "'$text'\n  Compose: ${composes(text)}\n  guest:   ${guests(text)}"
    }
    assertTrue(different.isEmpty(), "${different.size} differ, among them\n" + different.sortedBy { it.length }.take(5).joinToString("\n"))
  }

  @Test fun composeReadsThePathTextTheWireCarriesToTheSameNodes() {
    val random = Random(20261225)
    fun number(): String = when (random.nextInt(5)) {
      0 -> "${random.nextInt(-20, 960)}"
      1 -> "${random.nextInt(-2400, 2400) / 100f}"
      2 -> "${random.nextFloat()}"
      3 -> "-${random.nextFloat() * 1000}"
      else -> "0"
    }
    val sizes = mapOf('M' to 2, 'L' to 2, 'H' to 1, 'V' to 1, 'C' to 6, 'S' to 4, 'Q' to 4, 'T' to 2, 'Z' to 0)
    repeat(5_000) {
      val text = "M1 1" + List(random.nextInt(1, 12)) {
        val upper = (sizes.keys + 'A').random(random)
        val command = if (random.nextBoolean()) upper else upper.lowercaseChar()
        val args = if (upper == 'A') {
          listOf(number(), number(), number(), "${random.nextInt(2)}", "${random.nextInt(2)}", number(), number())
        } else {
          List(sizes.getValue(upper) * random.nextInt(1, 3)) { number() }
        }
        "$command${args.joinToString(" ")}"
      }.joinToString("")
      val sent = ImageVectorCodec.pathText(guestPathNodes(text))
      assertEquals(composes(text).replace("-0.0", "0.0"), composes(sent).replace("-0.0", "0.0"), "$text was sent as $sent")
      assertTrue(sent.length <= text.length + 2, "$text became longer: $sent")
    }
  }

  private val icons = listOf(
    GuestBookmark to Bookmark,
    GuestCheckCircle to CheckCircle,
    GuestWallet to Wallet,
    GuestTicket to Ticket,
    GuestSendArrow to SendArrow,
  )

  @Test fun anExportedIconHasComposesTreeInTheGuest() {
    for ((guest, native) in icons) {
      assertEquals(describe(native.root), describe(guest.root), native.name)
      assertEquals(native.name, guest.name)
      assertEquals(
        listOf(native.defaultWidth.value, native.defaultHeight.value, native.viewportWidth, native.viewportHeight, native.autoMirror),
        listOf(guest.defaultWidth.value, guest.defaultHeight.value, guest.viewportWidth, guest.viewportHeight, guest.autoMirror),
      )
    }
  }

  private fun describe(group: VectorGroup): String = group.joinToString("\n", "{", "}") { node ->
    when (node) {
      is VectorGroup -> node.run { "$name $rotation $pivotX $pivotY $scaleX $scaleY $translationX $translationY ${clipPathData.map(::print)} " } + describe(node)
      is VectorPath -> node.run {
        "$name $pathFillType $fillAlpha $strokeAlpha $strokeLineWidth $strokeLineCap $strokeLineJoin $strokeLineMiter " +
          "$trimPathStart $trimPathEnd $trimPathOffset ${fill != null} ${stroke != null} ${pathData.map(::print)}"
      }
    }
  }

  private fun describe(group: GuestGroup): String = group.joinToString("\n", "{", "}") { node ->
    when (node) {
      is GuestGroup -> node.run { "$name $rotation $pivotX $pivotY $scaleX $scaleY $translationX $translationY ${clipPathData.map(::print)} " } + describe(node)
      is GuestPath -> node.run {
        val cap = listOf("Butt", "Round", "Square")[strokeLineCap.value]
        val join = listOf("Miter", "Round", "Bevel")[strokeLineJoin.value]
        "$name $pathFillType $fillAlpha $strokeAlpha $strokeLineWidth $cap $join $strokeLineMiter " +
          "$trimPathStart $trimPathEnd $trimPathOffset ${fill != null} ${stroke != null} ${pathData.map(::print)}"
      }
    }
  }

  /** What an icon costs on the wire, in a list too: an icon crosses with each element that draws it. The document's numbers. */
  @Test fun anIconsSizeOnTheWire() {
    val sizes = icons.map { (guest, _) -> Json.encodeToString(ImageVector.serializer(), guest).length }
    println("own icons on the wire, characters: ${icons.map { it.first.name }.zip(sizes)}; 200 rows of ${icons[0].first.name}: ${sizes[0] * 200}")
    assertTrue(sizes[0] in 80..160, "a plain icon: $sizes")
    assertTrue(sizes.all { it < 500 }, "$sizes")
  }
}
