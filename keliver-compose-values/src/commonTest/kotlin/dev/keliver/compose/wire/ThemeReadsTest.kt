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
package dev.keliver.compose.wire

import dev.keliver.compose.material3.Shapes
import dev.keliver.compose.material3.Typography
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.Shape
import dev.keliver.compose.ui.graphics.ShapeCodec
import dev.keliver.compose.ui.graphics.ShapeReference
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.TextStyleCodec
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.TextUnit
import dev.keliver.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * MS4-14d (docs/COMPOSE_GENERATOR_DESIGN.md §44.1, KNOWN_BUGS U65): what a theme reference's fields do when no snapshot is
 * set (the case a values-module test can reach; the values a host sends are checked in core-composeui's ThemeSnapshotTest).
 * A read is never part of the style's value: not its wire, not its equality, not what `copy` carries over.
 */
class ThemeReadsTest {
  @Test fun aReferenceWithoutASnapshotReadsUnspecifiedAndSendsOnlyItsName() {
    val style = Typography.Host.titleMedium
    assertEquals(TextUnit.Unspecified, style.fontSize)
    assertEquals(null, style.fontWeight)
    assertEquals("""{"ref":"typography.titleMedium"}""", TextStyleCodec.toJson(style).toString())
  }

  // docs/GUEST_PROFILE.md, "Opening an ordinary page": a page's labels share a few styles.
  @Test fun aStyleIsWrittenOnceAndACopyIsWrittenAnew() {
    val style = TextStyle(fontSize = 20.sp, color = Color.Red)
    val first = TextStyleCodec.toJson(style)
    assertSame(first, TextStyleCodec.toJson(style))
    assertEquals(first, TextStyleCodec.toJson(TextStyle(fontSize = 20.sp, color = Color.Red)))
    assertEquals(TextStyleCodec.toJson(TextStyle(fontSize = 22.sp, color = Color.Red)), TextStyleCodec.toJson(style.copy(fontSize = 22.sp)))
    assertEquals(TextStyle(fontSize = 20.sp, color = Color.Red), style)
  }

  @Test fun copyOfAReferenceKeepsOnlyWhatTheGuestSet() {
    val copy = Typography.Host.titleMedium.copy(color = Color.Red)
    assertEquals("typography.titleMedium", copy.reference)
    val wire = TextStyleCodec.toJson(copy).toString()
    assertTrue("fontSize" !in wire && "fontWeight" !in wire && "lineHeight" !in wire && "letterSpacing" !in wire, wire)
    // An explicit field is an override and is sent.
    val sized = Typography.Host.titleMedium.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold)
    assertTrue(""""fontSize"""" in TextStyleCodec.toJson(sized).toString())
    assertEquals(20.sp, sized.fontSize)
    assertNotEquals(Typography.Host.titleMedium, sized)
  }

  @Test fun aMergeOverAReferenceKeepsTheReferenceAndTheStoredFields() {
    val merged = TextStyle.reference("typography.bodyLarge").merge(TextStyle(color = Color.Blue))
    assertEquals("typography.bodyLarge", merged.reference)
    assertEquals(Color.Blue, merged.color)
    assertEquals(TextUnit.Unspecified, merged.toSpanStyle().fontSize)
    assertEquals(TextStyle.reference("typography.bodyLarge").merge(TextStyle(color = Color.Blue)), merged)
  }

  @Test fun aShapeReferenceReadsZeroWithoutASnapshotAndStaysAReference() {
    val medium = Shapes.Host.medium
    assertEquals(0f, medium.topStart.dpOrNull()!!.value)
    assertEquals(ShapeReference.of("shapes.medium"), medium)
    assertNotEquals<Shape>(ShapeReference.of("shapes.small"), medium)
    assertEquals(buildJsonObject { put("ref", "shapes.medium") }, ShapeCodec.toJson(medium))
  }
}
