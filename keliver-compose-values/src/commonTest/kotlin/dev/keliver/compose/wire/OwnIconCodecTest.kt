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

package dev.keliver.compose.wire

import dev.keliver.compose.material.icons.materialIcon
import dev.keliver.compose.material.icons.materialPath
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.PathFillType
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin
import dev.keliver.compose.ui.graphics.painter.Painter
import dev.keliver.compose.ui.graphics.painter.VectorPainter
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.graphics.vector.ImageVectorCodec
import dev.keliver.compose.ui.graphics.vector.PathData
import dev.keliver.compose.ui.graphics.vector.PathNode
import dev.keliver.compose.ui.graphics.vector.VectorGroup
import dev.keliver.compose.ui.graphics.vector.VectorPath
import dev.keliver.compose.ui.graphics.vector.addPathNodes
import dev.keliver.compose.ui.graphics.vector.group
import dev.keliver.compose.ui.graphics.vector.path
import dev.keliver.compose.ui.graphics.vector.shortText
import dev.keliver.compose.ui.unit.dp
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/** An app's own icon on the wire (docs/COMPOSE_GENERATOR_DESIGN.md §54): what is written, what comes back, and what is refused. */
class OwnIconCodecTest {
  private val reported = mutableListOf<String>()
  private val before = WireMismatches.sink

  @BeforeTest fun listen() {
    WireMismatches.reset()
    WireMismatches.sink = { reported += it }
  }

  @AfterTest fun restore() {
    WireMismatches.sink = before
    WireMismatches.reset()
  }

  private fun write(icon: ImageVector) = Json.encodeToString(ImageVector.serializer(), icon)
  private fun read(text: String) = Json.decodeFromString(ImageVector.serializer(), text)

  private val home get() = ImageVector.Builder("Home", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = SolidColor(Color.Black)) {
      moveTo(10f, 20f)
      verticalLineToRelative(-6f)
      horizontalLineToRelative(4f)
      verticalLineToRelative(6f)
      lineToRelative(5.5f, -.25f)
      close()
    }
  }.build()

  @Test fun anIconOfAHostsGroupIsItsNameAsBefore() {
    // What `Icons.Filled.ChevronRight` is.
    val chevron = ImageVector("Filled.ChevronRight")
    assertEquals("\"Filled.ChevronRight\"", write(chevron))
    assertEquals("""{"vec":"Filled.ChevronRight"}""", Json.encodeToString(Painter.serializer(), VectorPainter.of(chevron)))
    val back = read("\"Filled.ChevronRight\"")
    assertEquals(chevron, back)
    assertFalse(back.isOwn)
    assertEquals(emptyList(), reported)
  }

  @Test fun aPlainIconIsItsNameItsSizeAndItsPath() {
    val text = """{"s":[24],"n":"Home","p":["M10 20v-6h4v6l5.5-.25z"]}"""
    assertEquals(text, write(home))
    val back = read(text)
    assertEquals(home, back)
    assertEquals(home.hashCode(), back.hashCode())
    assertEquals(home.root, back.root, "and node by node")
    assertEquals(text, write(back))
  }

  @Test fun aPainterCarriesTheIcon() {
    val painter = VectorPainter.of(home)
    val text = Json.encodeToString(Painter.serializer(), painter)
    assertEquals("""{"vec":${write(home)}}""", text)
    assertEquals<Painter>(painter, Json.decodeFromString(Painter.serializer(), text))
  }

  @Test fun everythingAnIconCanSayComesBack() {
    val icon = ImageVector.Builder(
      name = "All",
      defaultWidth = 24.dp,
      defaultHeight = 20.5.dp,
      viewportWidth = 960f,
      viewportHeight = 820f,
      tintColor = Color.Red,
      tintBlendMode = BlendMode.SrcAtop,
      autoMirror = true,
    ).apply {
      group("g", 45f, 1f, 2f, .5f, 2f, -3f, 4.25f, PathData { moveTo(0f, 0f).lineTo(5f, 5f).close() }) {
        path(
          name = "stroked",
          stroke = SolidColor(Color.Blue),
          strokeAlpha = .5f,
          strokeLineWidth = 2f,
          strokeLineCap = StrokeCap.Round,
          strokeLineJoin = StrokeJoin.Bevel,
          strokeLineMiter = 1f,
        ) { moveTo(1f, 1f).arcToRelative(2f, 2f, 0f, true, false, 3f, 4f) }
        group { }
      }
      addPath(
        pathData = addPathNodes("M0 0L9 9"),
        pathFillType = PathFillType.EvenOdd,
        fill = Brush.sweepGradient(listOf(Color.Red, Color.Blue)),
        fillAlpha = .25f,
        trimPathStart = .1f,
        trimPathEnd = .9f,
        trimPathOffset = .2f,
      )
      addPath(addPathNodes("M1 1H2"), fill = SolidColor(Color.Black), fillAlpha = .3f)
    }.build()
    val back = read(write(icon))
    assertEquals(emptyList(), reported)
    assertEquals(icon, back)
    assertEquals(icon.root, back.root)
    assertEquals(icon.toDescription(), back.toDescription())
    // The parts by name, so that a pair of keys that changed places in the writer and the reader cannot pass.
    val group = back.root[0] as VectorGroup
    assertEquals(listOf(45f, 1f, 2f, .5f, 2f, -3f, 4.25f), group.run { listOf(rotation, pivotX, pivotY, scaleX, scaleY, translationX, translationY) })
    assertEquals(listOf(PathNode.MoveTo(0f, 0f), PathNode.LineTo(5f, 5f), PathNode.Close), group.clipPathData.toList())
    val stroked = group[0] as VectorPath
    assertEquals(null, stroked.fill)
    assertEquals(listOf(.5f, 2f, 1f), stroked.run { listOf(strokeAlpha, strokeLineWidth, strokeLineMiter) })
    assertEquals(StrokeCap.Round, stroked.strokeLineCap)
    assertEquals(StrokeJoin.Bevel, stroked.strokeLineJoin)
    val even = back.root[1] as VectorPath
    assertEquals(PathFillType.EvenOdd, even.pathFillType)
    assertEquals(listOf(.25f, .1f, .9f, .2f), even.run { listOf(fillAlpha, trimPathStart, trimPathEnd, trimPathOffset) })
  }

  private fun ImageVector.toDescription() =
    listOf(name, defaultWidth, defaultHeight, viewportWidth, viewportHeight, tintColor, tintBlendMode, autoMirror)

  @Test fun materialsOwnIconFileIsAsShortAsAPlainOne() {
    // materialPath names a stroke of width 1 and no brush, which draws nothing.
    val icon = materialIcon("Filled.Mine") { materialPath { moveTo(1f, 2f).horizontalLineTo(3f).close() } }
    assertEquals("""{"s":[24],"n":"Filled.Mine","p":["M1 2H3z"]}""", write(icon))
  }

  @Test fun iconsWithOneContentAreEqualAndOthersAreNot() {
    assertEquals(home, home)
    assertNotEquals(home, ImageVector("Home"))
    assertNotEquals(home, materialIcon("Home") { materialPath { moveTo(1f, 2f) } })
  }

  @Test fun numbersAreAsShortAsTheyCanBe() {
    val written = listOf(0f, -0f, 1f, -1f, .5f, -.25f, 16.17f, 11.08f, 960f, -159.87f, 1234567f, .001f)
    assertEquals(
      listOf("0", "0", "1", "-1", ".5", "-.25", "16.17", "11.08", "960", "-159.87", "1234567", ".001"),
      written.map { it.shortText().removeSuffix(".0") },
    )
    for (v in listOf(1e-12f, 3.4e38f, 1.17549435e-38f, 8_388_609f, 123_456.79f, -9.999999e9f)) {
      assertEquals(v.toBits(), v.shortText().toFloat().toBits(), v.shortText())
    }
    assertEquals("NaN", Float.POSITIVE_INFINITY.shortText())
  }

  @Test fun aBrokenIconIsAPlaceholderAndOneReport() {
    val broken = listOf(
      """{}""",
      """{"s":[24]}""",
      """{"s":[],"p":[]}""",
      """{"s":24,"p":[]}""",
      """{"s":["a"],"p":[]}""",
      """{"s":[24],"p":{}}""",
      """{"s":[24],"p":[[]]}""",
      """{"s":[24],"p":[{}]}""",
      """{"s":[24],"p":[{"d":[]}]}""",
      """{"s":[24],"p":[{"d":"M0 0","w":"x","s":1}]}""",
      """{"s":[24],"p":[{"d":"M0 0","f":["l",[1],null,[1],[2],0]}]}""",
      """{"s":[24],"t":[],"p":[]}""",
      """{"s":[24],"n":{},"p":[]}""",
    )
    for (text in broken) {
      WireMismatches.reset()
      reported.clear()
      repeat(2) { assertEquals(ImageVectorCodec.UNREADABLE, read(text).name, text) }
      assertEquals(1, reported.size, "$text: $reported")
      assertTrue("placeholder" in reported.single() || "harmless" in reported.single(), reported.single())
    }
  }

  @Test fun anIconOverALimitIsRefusedWithTheReason() {
    fun nested(depth: Int): String = if (depth == 0) "\"M0 0\"" else """{"g":[${nested(depth - 1)}]}"""
    fun paths(count: Int) = """{"s":[24],"n":"Big","p":[${List(count) { "\"M0 0\"" }.joinToString(",")}]}"""
    fun long(characters: Int) = """{"s":[24],"n":"Big","p":["${"M0 0".padEnd(characters, 'z')}"]}"""
    val refused = mapOf(
      paths(ImageVectorCodec.MAX_NODES + 1) to "has more than 1000 paths and groups",
      long(ImageVectorCodec.MAX_PATH_TEXT + 1) to "has more than 100000 characters of paths",
      """{"s":[24],"n":"Big","p":[${nested(ImageVectorCodec.MAX_DEPTH)}]}""" to "has groups more than 32 deep",
      """{"s":[5000],"n":"Big","p":[]}""" to "has a size that is not drawn (0.1 to 4096 dp is)",
      """{"s":[-1],"n":"Big","p":[]}""" to "has a size that is not drawn (0.1 to 4096 dp is)",
      """{"s":[0,24,24,24],"n":"Big","p":[]}""" to "has a size that is not drawn (0.1 to 4096 dp is)",
      """{"s":[24,24,0,24],"n":"Big","p":[]}""" to "has a viewport of",
      """{"s":[24,24,1e400,24],"n":"Big","p":[]}""" to "has a size that is not a number",
      """{"s":[24],"n":"Big","p":[{"g":[],"r":"NaN"}]}""" to "has a value ('r') that is not a number",
    )
    for ((text, why) in refused) {
      WireMismatches.reset()
      reported.clear()
      assertEquals(ImageVectorCodec.UNREADABLE, read(text).name, why)
      assertEquals(1, reported.size, why)
      assertTrue("the app's own icon 'Big'" in reported.single() && why in reported.single(), reported.single())
    }
    reported.clear()
    for (text in listOf(paths(ImageVectorCodec.MAX_NODES), long(ImageVectorCodec.MAX_PATH_TEXT), """{"s":[24],"p":[${nested(ImageVectorCodec.MAX_DEPTH - 1)}]}""")) {
      assertTrue(read(text).isOwn, "at the limit")
    }
    assertEquals(emptyList(), reported)
  }

  @Test fun aPainterOfABrokenIconIsTheIconsPlaceholder() {
    val painter = Json.decodeFromString(Painter.serializer(), """{"vec":{"s":[24]}}""")
    assertEquals<Painter>(VectorPainter.of(ImageVector(ImageVectorCodec.UNREADABLE)), painter)
    assertEquals(1, reported.size)
  }

  @Test fun aGuestsBadNumberIsRefusedByTheHostAndNeverThrownInTheGuest() {
    val icon = ImageVector.Builder("Bad", 24.dp, 24.dp, 24f, 24f).addPath(emptyList(), strokeLineWidth = Float.NaN, stroke = SolidColor(Color.Red)).build()
    assertEquals(ImageVectorCodec.UNREADABLE, read(write(icon)).name)
    assertTrue("'Bad'" in reported.single(), reported.single())
  }

  @Test fun theBuilderIsUsedAsComposesIs() {
    val used = ImageVector.Builder("A", 24.dp, 24.dp, 24f, 24f)
    used.build()
    assertFailsWith<IllegalStateException> { used.build() }
    assertFailsWith<IllegalStateException> { used.addPath(emptyList()) }
    assertFailsWith<IllegalStateException> { ImageVector.Builder("A", 24.dp, 24.dp, 24f, 24f).clearGroup() }
    // Groups left open are closed by build.
    val open = ImageVector.Builder("A", 24.dp, 24.dp, 24f, 24f).addGroup("a").addGroup("b").addPath(emptyList()).build()
    assertEquals(1, ((open.root[0] as VectorGroup)[0] as VectorGroup).size)
  }

  /** [text] is the placeholder, with one report that says [why], however often it is read. */
  private fun refused(text: String, why: String) {
    WireMismatches.reset()
    reported.clear()
    repeat(2) { assertEquals(ImageVectorCodec.UNREADABLE, read(text).name, text) }
    assertEquals(1, reported.size, "$text: $reported")
    assertTrue(why in reported.single() && "placeholder" in reported.single(), "$text: ${reported.single()}")
  }

  /** A newer guest's icon must not be drawn wrong in silence: what this host does not know is refused. */
  @Test fun whatTheHostDoesNotKnowOnTheIconIsRefused() {
    refused("""{"s":[24],"p":[],"z":1}""", "has a key this host does not know ('z')")
    val values = mapOf(
      "s" to listOf("""{"s":[24,24,24],"p":[]}""", """{"s":[24,24,24,24,24],"p":[]}"""),
      "n" to listOf("""{"s":[24],"n":5,"p":[]}"""),
      "b" to listOf("""{"s":[24],"b":999,"p":[]}""", """{"s":[24],"b":-1,"p":[]}""", """{"s":[24],"b":"3","p":[]}"""),
      "m" to listOf("""{"s":[24],"m":2,"p":[]}""", """{"s":[24],"m":true,"p":[]}"""),
      "t" to listOf(
        """{"s":[24],"t":"x","p":[]}""",
        """{"s":[24],"t":9999999999,"p":[]}""",
        """{"s":[24],"t":-1,"p":[]}""",
        """{"s":[24],"t":{"ref":"colorScheme.primary","q":1},"p":[]}""",
        """{"s":[24],"t":{"ref":"colorScheme.primary","a":"1"},"p":[]}""",
      ),
    )
    for ((key, texts) in values) for (text in texts) refused(text, "has a value this host does not know ('$key')")
    refused("""{"s":["24"],"p":[]}""", "has a size that is not a number")
    assertTrue(read("""{"s":[24],"b":28,"m":0,"t":{"ref":"colorScheme.primary","a":0.5},"p":[]}""").isOwn)
    assertTrue(read("""{"s":[24],"t":"u","p":[]}""").isOwn)
  }

  @Test fun whatTheHostDoesNotKnowOnAGroupIsRefused() {
    fun group(inside: String) = """{"s":[24],"p":[{$inside}]}"""
    refused(group(""""g":[],"z":1"""), "has a key this host does not know ('z')")
    refused(group(""""g":[],"d":"M0 0""""), "has a key this host does not know ('d')")
    refused(group(""""g":[],"n":5"""), "has a value this host does not know ('n')")
    refused(group(""""g":[],"clip":5"""), "has a value this host does not know ('clip')")
    refused(group(""""g":[],"r":"3""""), "has a value ('r') that is not a number")
    refused("""{"s":[24],"p":[5]}""", "has a part that is neither a path nor a group")
    refused("""{"s":[24],"p":[null]}""", "has a part that is neither a path nor a group")
  }

  @Test fun whatTheHostDoesNotKnowOnAPathIsRefused() {
    fun path(more: String) = """{"s":[24],"p":[{"d":"M0 0","s":4278190080,$more}]}"""
    refused(path(""""z":1"""), "has a key this host does not know ('z')")
    val values = mapOf(
      "n" to """"n":5""",
      "e" to """"e":2""",
      "c" to """"c":99""",
      "j" to """"j":-4""",
    )
    for ((key, more) in values) refused(path(more), "has a value this host does not know ('$key')")
    refused("""{"s":[24],"p":[{"d":5}]}""", "has a value this host does not know ('d')")
    refused(path(""""w":"2""""), "has a value ('w') that is not a number")
    assertTrue(read(path(""""e":0,"c":2,"j":2,"w":-2,"fa":77,"mi":-1""")).isOwn, "a number is a number, whatever its size")
  }

  @Test fun whatTheHostDoesNotKnowOnABrushIsRefused() {
    val stops = "null,[0,0],[1,1]"
    val brushes = listOf(
      """["z"]""",
      """["l",[1,2],$stops,77]""",
      """["l",[1,2],$stops,0,1]""",
      """["l",[1,2],$stops]""",
      """["l",[1,2],null,[0,0,0],[1,1],0]""",
      """["r",[1,2],null,null,null,4]""",
      """["r",[1,2],null,null,null,0,0]""",
      """["w",[1,2],null,null,0]""",
      """["s",1,2]""",
      """["l",["x",2],$stops,0]""",
      """["l",[{"ref":"colorScheme.primary","q":1},2],$stops,0]""",
      "\"x\"",
      "9999999999",
      """{"ref":"colorScheme.primary","q":1}""",
    )
    for (brush in brushes) {
      for (key in listOf("f", "s")) refused("""{"s":[24],"p":[{"d":"M0 0","$key":$brush}]}""", "has a value this host does not know ('$key')")
    }
    for (brush in listOf("""["l",[1,2],$stops,3]""", """["r",[1,2],[0,1],[2,2],3,0]""", """["w",[1,2],null,null]""", """["s",1]""", "1", "\"u\"")) {
      assertTrue(read("""{"s":[24],"p":[{"d":"M0 0","f":$brush}]}""").isOwn, brush)
    }
  }

  @Test fun aGradientNumberThatIsNotFiniteIsRefused() {
    val brushes = listOf(
      """["l",[1,2],null,["NaN",0],[1,1],0]""",
      """["l",[1,2],null,[0,-1e400],[1,1],0]""",
      """["l",[1,2],null,[0,0],[1e39,1],0]""",
      """["l",[1,2],null,[0,0],[1,"Infinity"],0]""",
      """["l",[1,2],[0,"NaN"],[0,0],[1,1],0]""",
      """["l",[1,2],[0,1e400],[0,0],[1,1],0]""",
      """["l",[1,2],[0,null],[0,0],[1,1],0]""",
      """["r",[1,2],null,[1e400,0],4,0]""",
      """["r",[1,2],null,null,"NaN",0]""",
      """["r",[1,2],null,null,-1e400,0]""",
      """["w",[1,2],null,[0,"NaN"]]""",
      """["l",[{"ref":"colorScheme.primary","a":1e400},2],null,[0,0],[1,1],0]""",
    )
    for (brush in brushes) {
      refused("""{"s":[24],"p":[{"d":"M0 0","f":$brush}]}""", "has a gradient with a number that is not finite")
    }
    // Null stays infinity.
    assertTrue(read("""{"s":[24],"p":[{"d":"M0 0","f":["r",[1,2],null,[null,null],null,0]}]}""").isOwn)
    assertEquals(1, reported.size, "nothing new")
  }

  @Test fun theColoursOfAnIconsGradientsHaveALimit() {
    fun gradient(colors: Int) = """{"d":"M0 0","f":["l",[${List(colors) { "1" }.joinToString(",")}],null,[0,0],[1,1],0]}"""
    refused("""{"s":[24],"p":[${gradient(1001)}]}""", "has more than 1000 gradient colours")
    refused("""{"s":[24],"p":[${gradient(600)},${gradient(401)}]}""", "has more than 1000 gradient colours")
    assertTrue(read("""{"s":[24],"p":[${gradient(600)},${gradient(400)}]}""").isOwn, "at the limit")
  }

  @Test fun anIconWithoutANameIsReportedWithoutItsPath() {
    read("""{"s":[24],"p":["M10 20v-6"],"z":1}""")
    assertTrue("with no name" in reported.single() && "24" !in reported.single() && "M10" !in reported.single(), reported.single())
  }

  @Test fun theRootOfAHostsIconIsRefusedWithTheReason() {
    val e = assertFailsWith<UnsupportedOperationException> { ImageVector("Filled.Close").root }
    assertTrue("in the host" in e.message!!, e.message)
  }
}
