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
@file:OptIn(
  dev.keliver.RedwoodCodegenApi::class,
  dev.keliver.compose.wire.KeliverGeneratedApi::class,
  androidx.compose.ui.test.ExperimentalTestApi::class,
)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.layout.HorizontalArrangementCodec
import dev.keliver.compose.foundation.layout.InsetsSpec
import dev.keliver.compose.foundation.layout.VerticalArrangementCodec
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.graphics.FilterQualityCodec
import dev.keliver.compose.ui.graphics.ShapeCodec
import dev.keliver.compose.ui.layout.ContentScaleCodec
import dev.keliver.compose.ui.text.TextStyleCodec
import dev.keliver.compose.ui.text.style.TextAlignCodec
import dev.keliver.compose.ui.text.style.TextOverflowCodec
import dev.keliver.compose.wire.AnnotatedStringWire
import dev.keliver.compose.wire.CallRecordWire
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.WireMismatches
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A host's reports go to the platform's log by default, in a release app too. Whatever a guest sends where the host expects a name or a
 * form of its own, the report says what is wrong and quotes nothing of it.
 */
class ReportsHoldNoValuesTest {
  private val reports = mutableListOf<String>()
  private val generated = GeneratedMismatches.sink
  private val wire = WireMismatches.sink

  @BeforeTest fun listen() {
    GeneratedMismatches.reset()
    WireMismatches.reset()
    GeneratedMismatches.sink = { reports += it }
    WireMismatches.sink = { reports += it }
  }

  @AfterTest fun restore() {
    GeneratedMismatches.sink = generated
    WireMismatches.sink = wire
    GeneratedMismatches.reset()
    WireMismatches.reset()
  }

  /** What [block] reports, one of which says [what], and none of which holds [SECRET] or a part of it. */
  private fun reported(what: String, block: @Composable () -> Unit) {
    reports.clear()
    runComposeUiTest {
      setContent { block() }
      waitForIdle()
    }
    assertTrue(reports.any { what in it }, "$what: $reports")
    assertTrue(reports.none { "4111" in it || "typed" in it }, "$what: $reports")
  }

  private fun ref(name: String) = JsonObject(mapOf("ref" to JsonPrimitive(name)))

  @Test fun namesThatAreNone() {
    reported("colour (not a name)") { ColorCodec.fromJson(ref("ZzDefaults.$SECRET")).toCompose() }
    reported("shape (not a name)") { ShapeCodec.fromJson(ref("shapes.$SECRET")).toCompose() }
    reported("text style (not a name)") { TextStyleCodec.fromJson(ref("typography.$SECRET")).toCompose() }
    reported("horizontal arrangement (not a name)") { HorizontalArrangementCodec.fromJson(JsonPrimitive(SECRET)).toCompose() }
    reported("vertical arrangement (not a name)") { VerticalArrangementCodec.fromJson(JsonPrimitive(SECRET)).toCompose() }
    reported("content scale (not a name)") { ContentScaleCodec.fromJson(JsonPrimitive(SECRET)).toCompose() }
    reported("icon (not a name)") { namedIcon(SECRET) }
    reported("font family (not a name)") { HostResources.fontFamily(SECRET) }
    reported("painter (not a name)") { HostResources.painter(SECRET) }
    reported("window inset `(not a name)`") { resolveInsets(InsetsSpec.Named(SECRET)) }
  }

  @Test fun formsThatCannotBeRead() {
    reported("an indication this host cannot read") { """{"call":"$SECRET"}""".toIndication() }
    reported("an indication this host cannot read") { SECRET.toIndication() }
    reported("call record 1 cannot be made") {
      CallRecordWire(Json.parseToJsonElement("""{"call":1,"args":"$SECRET"}""")).replayAs<TextStyle>()
    }
    reported("call record ? cannot be made") { CallRecordWire(Json.parseToJsonElement("""{"call":"$SECRET"}""")).replayAs<TextStyle>() }
    fun form(why: String, json: String) {
      GeneratedMismatches.reset() // two forms have the same reason, which is told once
      reported("a per-frame form this host cannot evaluate ($why)") { rememberHostPerFrameFloat(PerFrameForm(Json.parseToJsonElement(json))) }
    }
    form("it is malformed", """{"v":1,"out":["$SECRET"],"fb":[0.5]}""")
    form("it has a part that is not known to this host", """{"v":1,"$SECRET":1,"out":[{"k":1}],"fb":[0.5]}""")
    form("it has a part that is not known to this host", """{"v":2,"ctor":"Layer:$SECRET","out":[{"k":1}],"fb":[0.5]}""")
    form("its version is not known to this host", """{"v":4111,"out":[{"k":1}],"fb":[0.5]}""")
  }

  @Test fun aNameReadInAPlaceThisHostDoesNotKnow() {
    fun outer(name: String) = JsonObject(mapOf("ref" to JsonPrimitive(name), "up" to JsonPrimitive(1)))
    reported("the colour (not a name)") { ColorCodec.fromJson(outer("ZzDefaults.$SECRET")).toCompose() }
    reported("the colour ZzDefaults.color") { ColorCodec.fromJson(outer("ZzDefaults.color")).toCompose() }
    reported("the shape ZzDefaults.shape") { ShapeCodec.fromJson(outer("ZzDefaults.shape")).toCompose() }
  }

  @Test fun numbersThatStandForAConstant() {
    reported("text alignment ? ") { TextAlignCodec.fromJson(JsonPrimitive(41_110_000)).toCompose() }
    reported("text overflow ? ") { TextOverflowCodec.fromJson(JsonPrimitive(41_110_000)).toCompose() }
    reported("filter quality ? ") { FilterQualityCodec.fromJson(JsonPrimitive(41_110_000)).toCompose() }
    reported("text alignment 77 ") { TextAlignCodec.fromJson(JsonPrimitive(77)).toCompose() }
  }

  @Test fun anAnnotatedStringWithPartsOfANewerGuest() {
    fun draw(annotation: String): @Composable () -> Unit = {
      rememberHostAnnotatedString(AnnotatedStringWire(Json.parseToJsonElement("""["$SECRET",[$annotation]]"""))) {}
    }
    reported("an annotation of kind '(not a name)'", draw("""["$SECRET",0,2]"""))
    reported("a '(not a name)' annotation outside the text", draw("""["$SECRET",0,99]"""))
    reported("field '(not a name)'", draw("""["s",0,2,{"$SECRET":1}]"""))
  }

  @Test fun numbersOutsideTheHostsLimits() {
    reported("modifier padding") { harmlessModifier(Modifier, "padding") { Modifier.padding((-4111).dp) } }
    reported("a slider whose steps are not 0 to 100000") { limitedSteps(411_100_000) }
  }

  @Test fun thePaddingOfNoScaffold() {
    reported("Scaffold innerPadding") { resolveHostPadding(4111) }
    assertEquals(1, reports.size, "$reports")
  }

  private companion object {
    const val SECRET = "4111 1111 typed by a user"
  }
}
