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

import dev.keliver.compose.animation.core.AnimationSpecWire
import dev.keliver.compose.animation.core.DecodedSpec
import dev.keliver.compose.animation.core.decode
import dev.keliver.compose.foundation.layout.InsetsSpec
import dev.keliver.compose.foundation.layout.IntrinsicSize
import dev.keliver.compose.foundation.layout.IntrinsicSizeCodec
import dev.keliver.compose.foundation.layout.WindowInsetsCodec
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.GridCellsCodec
import dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCellsCodec
import dev.keliver.compose.foundation.pager.PageSize
import dev.keliver.compose.foundation.pager.PageSizeCodec
import dev.keliver.compose.foundation.text.input.TextFieldLineLimits
import dev.keliver.compose.foundation.text.input.TextFieldLineLimitsCodec
import dev.keliver.compose.ui.graphics.BrushCodec
import dev.keliver.compose.ui.graphics.drawscope.DrawStyleCodec
import dev.keliver.compose.ui.graphics.drawscope.Fill
import dev.keliver.compose.ui.state.ToggleableState
import dev.keliver.compose.ui.state.ToggleableStateCodec
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * A name inside a value that this side does not know is never thrown: a released host cannot be patched, and no lock level sees it.
 * The decoder gives a harmless value and reports it once.
 */
class UnknownFormTest {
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

  private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

  @Test fun unknownKindsAndNamesGiveADefaultAndAreReportedOnce() {
    repeat(2) {
      assertEquals(GridCells.Fixed(1), GridCellsCodec.fromJson(json("""["z",3]""")))
      assertEquals(StaggeredGridCells.Fixed(1), StaggeredGridCellsCodec.fromJson(json("""["z",3]""")))
      assertEquals(PageSize.Fill, PageSizeCodec.fromJson(json("""["z"]""")))
      assertEquals(TextFieldLineLimits.Default, TextFieldLineLimitsCodec.fromJson(json("""["z"]""")))
      assertEquals(ToggleableState.Off, ToggleableStateCodec.fromJson(json(""""Half"""")))
      assertEquals(IntrinsicSize.Min, IntrinsicSizeCodec.fromJson(json(""""Median"""")))
      assertEquals(Fill, DrawStyleCodec.fromJson(json("""["z"]""")))
      BrushCodec.fromJson(json("""["z",1]"""))
      assertTrue(AnimationSpecWire(json("""{"bounce":[1]}""")).decode() is DecodedSpec.Spring)
    }
    assertEquals(9, reported.size, reported.joinToString("\n"))
  }

  /** An image's state: a key a newer host adds is ignored; a state it adds is UNKNOWN, reported, and calls no handler (§50). */
  @Test fun aStateOfAnImageFromANewerHost() {
    fun state(text: String) = Json.decodeFromString(ImageStateWire.Codec, text)
    for (known in listOf(ImageStateWire("loading"), ImageStateWire("success", 60, 40), ImageStateWire("error", message = "HTTP 404"))) {
      assertEquals(known, state(Json.encodeToString(ImageStateWire.Codec, known)))
    }
    assertEquals("""{"s":"success","w":60,"h":40}""", Json.encodeToString(ImageStateWire.Codec, ImageStateWire("success", 60, 40)))
    assertEquals(ImageStateWire("success", 60, 40), state("""{"s":"success","w":60,"h":40,"from":"disk"}"""))
    // The number of its request, which a host built before the number leaves out.
    val numbered = ImageStateWire("error", message = "HTTP 404", request = 3)
    assertEquals("""{"s":"error","m":"HTTP 404","r":3}""", Json.encodeToString(ImageStateWire.Codec, numbered))
    assertEquals(numbered, state("""{"s":"error","m":"HTTP 404","r":3}"""))
    assertEquals(null, state("""{"s":"loading"}""").request)
    assertEquals(emptyList(), reported)
    assertEquals(ImageStateWire.UNKNOWN, state("""{"s":"warming"}""").state)
    assertEquals(ImageStateWire.UNKNOWN, state("""[1]""").state)
    assertEquals(1, reported.count { "ImageStateWire" in it }, reported.joinToString("\n"))
  }

  /** An inset form this side cannot read is a name no host knows; the host reports it and draws zero insets. */
  @Test fun anUnreadableInsetIsAnUnknownNameAndItsSiblingsSurvive() {
    fun spec(text: String) = WindowInsetsCodec.fromJson(json(text)).spec
    assertEquals(InsetsSpec.Named("?grow"), spec("""{"grow":[1]}"""))
    assertEquals(InsetsSpec.Named("?only"), spec("""{"only":["ime"]}"""))
    assertEquals(InsetsSpec.Named("?"), spec("""[1,2]"""))
    assertEquals(
      InsetsSpec.Union(InsetsSpec.Named("?grow"), InsetsSpec.Named("ime")),
      spec("""{"union":[{"grow":[1]},"ime"]}"""),
    )
  }
}
