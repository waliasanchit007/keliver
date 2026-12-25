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
@file:OptIn(dev.keliver.RedwoodCodegenApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import dev.keliver.compose.foundation.layout.HorizontalArrangementCodec
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.graphics.ShapeCodec
import dev.keliver.compose.ui.layout.ContentScaleCodec
import dev.keliver.compose.ui.semantics.RoleCodec
import dev.keliver.compose.ui.text.TextStyleCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A default drawn in place of a name this host does not know is reported once; an unknown role is no role. */
class UnknownNamesAreReportedTest {
  private val reported = mutableListOf<String>()

  @Test fun unknownNamesAreReportedOnceEach() {
    val before = GeneratedMismatches.sink
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reported += it }
    try {
      repeat(2) {
        assertEquals(Arrangement.Start, HorizontalArrangementCodec.fromJson(JsonPrimitive("zzArrangement")).toCompose())
        assertEquals(ContentScale.Fit, ContentScaleCodec.fromJson(JsonPrimitive("zzScale")).toCompose())
      }
      assertNull(RoleCodec.fromJson(JsonPrimitive(-1)).toCompose())
    } finally {
      GeneratedMismatches.sink = before
      GeneratedMismatches.reset()
    }
    assertEquals(2, reported.size, reported.joinToString())
  }

  /** Theme names cross as text, so a newer guest's reach an older host: each is reported once, and a default is drawn. */
  @OptIn(ExperimentalTestApi::class)
  @Test
  fun unknownThemeNamesAreReportedOnceEach() {
    val before = GeneratedMismatches.sink
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reported += it }
    fun ref(name: String) = JsonObject(mapOf("ref" to JsonPrimitive(name)))
    // (An unknown `colorScheme` role does not get this far: its codec reports it while it decodes.)
    val colors = listOf("ZzDefaults.color", "ZzDefaults.otherColor").map { ColorCodec.fromJson(ref(it)) }
    val shapes = listOf("shapes.zzSize", "ZzDefaults.shape").map { ShapeCodec.fromJson(ref(it)) }
    val style = TextStyleCodec.fromJson(ref("typography.zzStyle"))
    val known = listOf("colorScheme.primary", "LocalContentColor").map { ColorCodec.fromJson(ref(it)) }
    try {
      runComposeUiTest {
        var round by mutableStateOf(0)
        setContent {
          check(round >= 0)
          for (color in colors) assertEquals(Color.Unspecified, color.toCompose())
          for (shape in shapes) assertEquals(RectangleShape, shape.toCompose())
          assertEquals(TextStyle.Default, style.toCompose())
          for (color in known) color.toCompose()
          ShapeCodec.fromJson(JsonPrimitive("rect")).toCompose()
          TextStyleCodec.fromJson(ref("LocalTextStyle")).toCompose()
        }
        round = 1
        waitForIdle()
      }
    } finally {
      GeneratedMismatches.sink = before
      GeneratedMismatches.reset()
    }
    val names = listOf("ZzDefaults.color ", "ZzDefaults.otherColor", "shapes.zzSize", "ZzDefaults.shape", "typography.zzStyle")
    assertEquals(names, names.filter { name -> reported.count { name in it } == 1 }, reported.joinToString())
    assertEquals(names.size, reported.size, reported.joinToString())
  }
}
