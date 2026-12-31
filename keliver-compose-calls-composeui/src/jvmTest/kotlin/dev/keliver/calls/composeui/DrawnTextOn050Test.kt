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
@file:OptIn(ExperimentalTestApi::class, InternalCallApi::class, KeliverExperimentalApi::class)

package dev.keliver.calls.composeui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope as HostDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle as HostTextStyle
import androidx.compose.ui.text.font.FontFamily as HostFontFamily
import androidx.compose.ui.text.font.FontWeight as HostFontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle as HostLineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp as hostSp
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingDrawScope
import dev.keliver.calls.runtime.CommandStack
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.material3.Typography
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.drawText
import dev.keliver.compose.ui.text.font.FontFamily
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.style.LineHeightStyle
import dev.keliver.compose.ui.unit.sp
import java.io.File
import java.net.URLClassLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * A text with a font, recorded by this checkout's guest and replayed by Keliver 0.5.0's own published classes (not a copy of them): the
 * text is drawn, in the default font, with its size, weight and the rest. So such a bundle needs no newer host.
 */
class DrawnTextOn050Test {
  /** The published jar's classes first; everything they use (Compose, JSON) is this test's. */
  private class Released(jar: File) : URLClassLoader(arrayOf(jar.toURI().toURL()), DrawnTextOn050Test::class.java.classLoader) {
    override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(getClassLoadingLock(name)) {
      findLoadedClass(name) ?: if (findResource(name.replace('.', '/') + ".class") != null) findClass(name) else super.loadClass(name, resolve)
    }
  }

  private val released = Released(File(System.getProperty("keliver.released050")))

  private fun on050(record: JsonElement): Any? {
    val replay = released.loadClass(GeneratedReplay::class.java.name)
    assertNotSame<Any>(GeneratedReplay::class.java, replay)
    return replay.getMethod("replay", JsonElement::class.java).invoke(replay.getField("INSTANCE").get(null), record)
  }

  private fun HostDrawScope.replayOn050(commands: JsonArray, measurer: TextMeasurer) {
    released.loadClass("dev.keliver.calls.composeui.GeneratedScopeReplayKt")
      .getMethod("replayDrawScope", HostDrawScope::class.java, JsonArray::class.java, TextMeasurer::class.java)
      .invoke(null, this, commands, measurer)
  }

  private fun record(style: TextStyle): JsonArray {
    val recorder = RecordingDrawScope(CommandStack(Size(100f, 100f)))
    recorder.drawText("Jul", style = style)
    return Json.parseToJsonElement(recorder.recorded.toString()).jsonArray
  }

  private fun styleOf(commands: JsonArray): JsonElement = commands.single().jsonObject.getValue("a").jsonObject.getValue("style")

  @Test fun aNamedFontIsTheDefaultFontAndTheRestOfTheStyleIsKept() {
    val style = styleOf(record(TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.named("Brand"))))
    assertTrue("Brand" in style.toString(), "the name is sent: $style")
    assertEquals(HostTextStyle(fontSize = 11.hostSp, fontWeight = HostFontWeight.Bold, fontFamily = HostFontFamily.Default), on050(style))
  }

  @Test fun aGenericFontCrosses() {
    assertEquals(HostTextStyle(fontFamily = HostFontFamily.Serif), on050(styleOf(record(TextStyle(fontFamily = FontFamily.Serif)))))
  }

  @Test fun aLineHeightStyleIsTheDefaultOne() {
    val sent = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    assertEquals(HostTextStyle(lineHeightStyle = HostLineHeightStyle.Default), on050(styleOf(record(TextStyle(lineHeightStyle = sent)))))
  }

  @Test fun aThemeStyleIsDrawnWithTheFieldsTheGuestSets() {
    val style = styleOf(record(TextStyle.reference("typography.labelSmall").copy(fontSize = 13.sp)))
    assertTrue("labelSmall" in style.toString(), "the theme style's name is sent: $style")
    assertEquals(13.hostSp, (on050(style) as HostTextStyle).fontSize)
  }

  /** The numbers the guest only knows are drawn there, though `known` names them. */
  @Test fun whatTheGuestKnowsOfAThemeStyleIsDrawn() {
    val style = styleOf(record(Typography().labelSmall))
    assertTrue("\"known\":[" in style.toString(), "$style")
    assertEquals(HostTextStyle(fontSize = 11.hostSp, fontWeight = HostFontWeight.Medium, letterSpacing = 0.5.hostSp, lineHeight = 16.hostSp), on050(style))
  }

  /** All the host's `LocalTextStyle` has is lost there, the size too: only what the screen sets is drawn. */
  @Test fun theLocalTextStyleIsOnlyWhatTheScreenSets() {
    assertEquals(HostTextStyle(), on050(styleOf(record(TextStyle.reference("LocalTextStyle")))))
    assertEquals(HostTextStyle(fontSize = 13.hostSp), on050(styleOf(record(TextStyle.reference("LocalTextStyle").copy(fontSize = 13.sp)))))
  }

  /** The whole path: 0.5.0 draws the labels with a font exactly as those without. */
  @Test fun theTextIsDrawn() {
    fun pixels(style: TextStyle): List<Int> {
      val commands = record(style)
      var pixels = emptyList<Int>()
      runComposeUiTest {
        setContent {
          val measurer = rememberTextMeasurer()
          Canvas(Modifier.size(100.dp).testTag("canvas")) { replayOn050(commands, measurer) }
        }
        pixels = onNodeWithTag("canvas").captureToImage().toPixelMap().buffer.toList()
      }
      return pixels
    }
    val plain = pixels(TextStyle(fontSize = 30.sp))
    assertTrue(plain.toSet().size > 1, "something is drawn")
    assertEquals(plain, pixels(TextStyle(fontSize = 30.sp, fontFamily = FontFamily.named("Brand"))))
    assertNotEquals(plain, pixels(TextStyle(fontSize = 40.sp, fontFamily = FontFamily.named("Brand"))), "a difference would be seen")
  }
}
