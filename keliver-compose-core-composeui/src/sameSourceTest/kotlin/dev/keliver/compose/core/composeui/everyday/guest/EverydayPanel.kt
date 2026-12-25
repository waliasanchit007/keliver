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
package dev.keliver.compose.core.composeui.everyday.guest

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.keliver.compose.foundation.Canvas
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.isSystemInDarkTheme
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.ExperimentalLayoutApi
import dev.keliver.compose.foundation.layout.FlowRow
import dev.keliver.compose.foundation.layout.absoluteOffset
import dev.keliver.compose.foundation.layout.absolutePadding
import dev.keliver.compose.foundation.layout.requiredSize
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.contentColorFor
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.platform.LocalLayoutDirection
import dev.keliver.compose.ui.platform.LocalWindowInfo
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.drawText
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.rememberTextMeasurer
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.ui.text.style.TextOverflow
import dev.keliver.compose.ui.tooling.preview.PreviewLightDark
import dev.keliver.compose.ui.tooling.preview.PreviewParameter
import dev.keliver.compose.ui.tooling.preview.PreviewParameterProvider
import dev.keliver.compose.ui.unit.DpOffset
import dev.keliver.compose.ui.unit.DpSize
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.IntSize
import dev.keliver.compose.ui.unit.LayoutDirection
import dev.keliver.compose.ui.unit.center
import dev.keliver.compose.ui.unit.coerceIn
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.lerp
import dev.keliver.compose.ui.unit.round
import dev.keliver.compose.ui.unit.sp
import dev.keliver.compose.ui.unit.takeOrElse
import dev.keliver.compose.ui.unit.times
import dev.keliver.compose.ui.unit.toOffset
import dev.keliver.compose.ui.unit.toSize

/**
 * What an everyday screen reads of its surroundings, and Compose's modifiers and values that need nothing new from the host
 * (docs/COMPOSE_GENERATOR_DESIGN.md §53). The guest copy differs from the native one in its imports only (`EverydayApiTest`).
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun EverydayPanel() {
  Column {
    val dark = isSystemInDarkTheme()
    val direction = LocalLayoutDirection.current
    val window = LocalWindowInfo.current
    Text(if (dark) "dark" else "light", color = if (dark) Color.Blue else Color.Red)
    Text("$direction ${if (direction == LayoutDirection.Rtl) "right to left" else "left to right"}")
    Text("${window.containerSize} ${window.containerDpSize}")
    Text(if (window.containerDpSize.width < 600.dp) "phone" else "tablet")
    Box(Modifier.size(DpSize(120.dp, 40.dp)).background(Color.LightGray).absolutePadding(left = 30.dp, top = 4.dp, right = 6.dp, bottom = 2.dp)) {
      Box(Modifier.size(20.dp).background(Color.Red))
    }
    Box(Modifier.size(120.dp, 40.dp).background(Color.Yellow), contentAlignment = Alignment.Center) {
      Box(Modifier.absoluteOffset(x = 25.dp, y = 5.dp).requiredSize(DpSize(16.dp, 24.dp)).background(Color.Blue))
    }
    Colors()
    Units()
    Chart()
  }
}

/** The colour on a background, by the background's value: a theme colour, and literals that equal one or none. */
@Composable
private fun Colors() {
  Column {
    val scheme = MaterialTheme.colorScheme
    for (background in listOf(scheme.primary, scheme.surface, Color.White, Color(0xFF6750A4), Color(0xFF123456), scheme.error.copy(alpha = 0.5f))) {
      Text("on", Modifier.background(background), color = contentColorFor(background))
    }
  }
}

@Composable
private fun Units() {
  Column {
    val offset = IntOffset(7, 5) + IntOffset(1, 2) * 1.5f - IntOffset(3, 3)
    Text("$offset ${-offset} ${offset / 2f} ${offset % 2} ${offset.toOffset()} ${Offset(1.5f, 2.4f).round()}")
    Text("${IntSize(9, 4) * 2} ${IntSize(9, 4).center} ${IntSize(9, 4).toSize()}")
    Text("${DpSize(9.dp, 4.dp) * 2} ${DpSize(9.dp, 4.dp).center} ${DpOffset(1.dp, 2.dp) + DpOffset(3.dp, 4.dp)}")
    Text("${DpSize.Unspecified} ${DpOffset.Unspecified} ${DpSize.Unspecified.takeOrElse { DpSize.Zero }}")
    Text("${lerp(0.dp, 10.dp, 0.25f)} ${lerp(10.sp, 20.sp, 0.5f)} ${lerp(IntOffset.Zero, IntOffset(10, 5), 0.5f)}")
    Text("${50.dp.coerceIn(0.dp, 24.dp)}")
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chart() {
  val measurer = rememberTextMeasurer()
  FlowRow {
    Canvas(Modifier.size(200.dp, 90.dp).background(Color.White)) {
      drawText(measurer, "Mon", topLeft = Offset(4f, 4f))
      drawText(measurer, "Tuesday is a long label", topLeft = Offset(60f, 4f), style = TextStyle(color = Color.Red, fontSize = 14.sp), overflow = TextOverflow.Ellipsis, maxLines = 1, size = Size(80f, 30f))
      drawText(
        textMeasurer = measurer,
        text = AnnotatedString("42 %"),
        topLeft = Offset(0f, 40f),
        style = TextStyle(fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, fontSize = 18.sp),
        size = Size(size.width, 40f),
      )
    }
  }
}

/** A screen file's previews as Android Studio's users write them: they only have to compile (no test runs a preview). */
private class PreviewNames : PreviewParameterProvider<String> {
  override val values: Sequence<String> = sequenceOf("Ada", "Grace")

  override fun getDisplayName(index: Int): String? = "name $index"
}

@Suppress("ktlint:compose:modifier-missing-check")
@PreviewLightDark
@Composable
private fun NamePreview(
  @PreviewParameter(PreviewNames::class, limit = 1) name: String,
) {
  Text(name)
}
