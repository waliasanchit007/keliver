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
package dev.keliver.compose.core.composeui.everyday.native

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.takeOrElse
import androidx.compose.ui.unit.times
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize

/**
 * What an everyday screen reads of its surroundings, and Compose's modifiers and values that need nothing new from the host
 * (docs/COMPOSE_GENERATOR_DESIGN.md §47). The guest copy differs from the native one in its imports only (`EverydayApiTest`).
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
