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

import dev.keliver.compose.foundation.shape.CutCornerShape
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.ColorScheme
import dev.keliver.compose.material3.ColorSchemeCodec
import dev.keliver.compose.material3.Shapes
import dev.keliver.compose.material3.ShapesCodec
import dev.keliver.compose.material3.Typography
import dev.keliver.compose.material3.TypographyCodec
import dev.keliver.compose.material3.contentColorFor
import dev.keliver.compose.material3.darkColorScheme
import dev.keliver.compose.material3.lightColorScheme
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** The theme scope's values (docs/COMPOSE_GENERATOR_DESIGN.md §51): their wire, what an older host does with a newer one, and the reads. */
class ThemeScopeCodecTest {
  private val reported = mutableListOf<String>()
  private val sink = WireMismatches.sink

  @BeforeTest fun listen() {
    WireMismatches.reset()
    WireMismatches.sink = { reported += it }
  }

  @AfterTest fun restore() {
    WireMismatches.sink = sink
    WireMismatches.reset()
  }

  private fun <T> roundTrip(serializer: KSerializer<T>, value: T, json: String) {
    assertEquals(json, Json.encodeToString(serializer, value))
    assertEquals(value, Json.decodeFromString(serializer, json))
    assertEquals(emptyList(), reported)
  }

  @Test fun onlyWhatIsNotTheHostsOwnIsSent() {
    roundTrip(ColorSchemeCodec, ColorScheme.Host, "{}")
    roundTrip(ColorSchemeCodec, ColorScheme.Host.copy(primary = Color.Red), """{"primary":4294901760}""")
    // A role set to ANOTHER of the host's is a reference, not its number.
    roundTrip(ColorSchemeCodec, ColorScheme.Host.copy(surface = ColorScheme.Host.primary), """{"surface":{"ref":"colorScheme.primary"}}""")
    roundTrip(TypographyCodec, Typography.Host, "{}")
    roundTrip(TypographyCodec, Typography.Host.copy(bodyLarge = TextStyle(fontSize = 18.sp)), """{"bodyLarge":{"set":{"fontSize":"18sp"}}}""")
    roundTrip(ShapesCodec, Shapes.Host, "{}")
    roundTrip(ShapesCodec, Shapes.Host.copy(medium = CutCornerShape(4.dp)), """{"medium":{"cut":[4,4,4,4]}}""")
  }

  @Test fun aWholeSchemeAndAWholeTypographyKeepEveryValue() {
    for (scheme in listOf(lightColorScheme(), darkColorScheme(), darkColorScheme(primary = Color.Red))) {
      assertEquals(scheme, ColorSchemeCodec.fromJson(ColorSchemeCodec.toJson(scheme)))
    }
    assertEquals(48, ColorScheme.Host.roles.toSet().size, "48 different references")
    assertNotEquals(lightColorScheme(), darkColorScheme())
    assertEquals(Color.Red, darkColorScheme(primary = Color.Red).surfaceTint, "the surface tint follows the primary, as in Compose")
    // Material 3's own styles cross by name: the host has them with the text settings a guest does not mirror.
    val material = Typography(titleLarge = TextStyle(fontWeight = FontWeight.Bold))
    val json = TypographyCodec.toJson(material)
    assertTrue(""""bodyLarge":{"ref":"baselineTypography.bodyLarge"}""" in json.toString(), "$json")
    assertEquals(material, TypographyCodec.fromJson(json))
    assertEquals(Shapes(), ShapesCodec.fromJson(ShapesCodec.toJson(Shapes())))
  }

  /** A newer guest's role, style or shape, or a value this host cannot read: the host's own, reported, and the rest stands. */
  @Test fun anUnknownNameOrAnUnreadableValueIsReportedAndTheRestStands() {
    val scheme = Json.decodeFromString(ColorSchemeCodec, """{"primary":4294901760,"zzRole":1,"secondary":{"zz":1},"tertiary":{"ref":"colorScheme.zz"},"error":[1]}""")
    assertEquals(ColorScheme.Host.copy(primary = Color.Red), scheme)
    assertEquals(4, reported.size, "$reported")
    assertTrue("zzRole" in reported[0] && "secondary" in reported[1] && "tertiary" in reported[2] && "error" in reported[3], "$reported")
    reported.clear()
    val typography = Json.decodeFromString(TypographyCodec, """{"zzStyle":{},"bodyLarge":7,"bodySmall":{"set":{"fontSize":"9sp"}}}""")
    assertEquals(Typography.Host.copy(bodySmall = TextStyle(fontSize = 9.sp)), typography)
    assertEquals(2, reported.size, "$reported")
    reported.clear()
    val shapes = Json.decodeFromString(ShapesCodec, """{"zzShape":"rect","small":"rect","large":{"zz":[1]},"medium":{"rr":[1,1,1,1]}}""")
    assertEquals(Shapes.Host.copy(medium = RoundedCornerShape(1.dp)), shapes)
    assertEquals(3, reported.size, "$reported")
    // The whole value unreadable: the host's own theme.
    assertEquals(ColorScheme.Host, Json.decodeFromString(ColorSchemeCodec, "[1]"))
    assertEquals(Typography.Host, Json.decodeFromString(TypographyCodec, "\"zz\""))
    assertEquals(Shapes.Host, Json.decodeFromString(ShapesCodec, "3"))
    assertEquals(6, reported.size, "$reported")
  }

  @Test fun contentColorForMatchesByNameWithoutAHostsThemeAndByValueOnTheGuests() {
    val host = ColorScheme.Host
    assertEquals(host.onPrimary, host.contentColorFor(host.primary))
    assertEquals(host.onSurface, host.contentColorFor(host.surfaceContainerHigh))
    assertEquals(host.onPrimaryFixed, host.contentColorFor(host.primaryFixedDim))
    assertEquals(Color.Unspecified, host.contentColorFor(host.primary.copy(alpha = 0.5f)))
    assertEquals(Color.Unspecified, host.contentColorFor(host.onPrimary))
    assertEquals(Color.Unspecified, host.contentColorFor(Color(0xFF6750A4)), "no host sent a theme here, so a literal is not matched with it")
    val dark = darkColorScheme()
    assertEquals(dark.onPrimary, dark.contentColorFor(Color(0xFFD0BCFF)), "a literal is, in a scheme the guest made")
    assertEquals(host.onError, host.copy(primary = Color.Red).contentColorFor(host.error))
  }
}
