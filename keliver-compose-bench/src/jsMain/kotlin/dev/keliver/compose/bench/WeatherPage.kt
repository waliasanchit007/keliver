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
package dev.keliver.compose.bench

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.animation.core.RepeatMode
import dev.keliver.compose.animation.core.animateFloat
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.animation.core.infiniteRepeatable
import dev.keliver.compose.animation.core.rememberInfiniteTransition
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.foundation.Canvas
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.border
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.draggable
import dev.keliver.compose.foundation.gestures.rememberDraggableState
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.Spacer
import dev.keliver.compose.foundation.layout.fillMaxHeight
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.shape.CircleShape
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Icon
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.clip
import dev.keliver.compose.ui.draw.shadow
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.Path
import dev.keliver.compose.ui.graphics.PathEffect
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.graphics.vector.addPathNodes
import dev.keliver.compose.ui.layout.onSizeChanged
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.font.FontFamily
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.style.LineHeightStyle
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.ui.text.style.TextOverflow
import dev.keliver.compose.ui.unit.IntSize
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/*
 * An ordinary page, as an app author writes it (docs/GUEST_PROFILE.md, "Opening an ordinary page"): a header, a floating bottom
 * bar with five icons, a skeleton that pulses, then the data (a chart card and four cards), each block coming in once. Nothing
 * here is written for Keliver or for speed: it is Compose with its imports changed.
 */

/** What the page animates: [pulse] the skeleton, [comeIn] the blocks of the data. */
internal class PageMotion(val pulse: Boolean, val comeIn: Boolean)

internal object Palette {
  val page = Color(0xFFF4F6FA)
  val card = Color(0xFFFFFFFF)
  val ink = Color(0xFF16202E)
  val faint = Color(0xFF6B7789)
  val line = Color(0xFFDDE3EC)
  val accent = Color(0xFF1F6FEB)
  val accentSoft = Color(0xFFE3EDFD)
  val warm = Color(0xFFE4572E)
  val warmSoft = Color(0xFFFCE8E2)
  val block = Color(0xFFDDE1E8)
}

private val body = FontFamily.named("inter")
private val evenLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
  TextStyle(fontFamily = body, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, lineHeightStyle = evenLines)

internal object Type {
  val title = style(20, 28, FontWeight.Bold)
  val heading = style(16, 24, FontWeight.SemiBold)
  val cardTitle = style(14, 20, FontWeight.Medium)
  val caption = style(12, 16)
  val label = style(10, 14, FontWeight.Medium)
}

private fun icon(name: String, vararg paths: String): ImageVector =
  ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
    paths.forEach { addPath(addPathNodes(it), fill = SolidColor(Color.Black)) }
  }.build()

internal object PageIcons {
  val back by lazy { icon("back", "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z") }
  val today by lazy {
    icon(
      "today",
      "M12 7c-2.76 0-5 2.24-5 5s2.24 5 5 5 5-2.24 5-5-2.24-5-5-5z",
      "M2 13h2c.55 0 1-.45 1-1s-.45-1-1-1H2c-.55 0-1 .45-1 1s.45 1 1 1z",
      "M20 13h2c.55 0 1-.45 1-1s-.45-1-1-1h-2c-.55 0-1 .45-1 1s.45 1 1 1z",
    )
  }
  val week by lazy {
    icon(
      "week",
      "M19 4h-1V2h-2v2H8V2H6v2H5c-1.11 0-1.99.9-1.99 2L3 20c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zm0 16H5V9h14v11z",
      "M7 11h5v5H7z",
    )
  }
  val map by lazy {
    icon(
      "map",
      "M20.5 3l-.16.03L15 5.1 9 3 3.36 4.9c-.21.07-.36.25-.36.48V20.5c0 .28.22.5.5.5l.16-.03L9 18.9l6 2.1 5.64-1.9" +
        "c.21-.07.36-.25.36-.48V3.5c0-.28-.22-.5-.5-.5zM15 19l-6-2.11V5l6 2.11V19z",
    )
  }
  val places by lazy {
    icon(
      "places",
      "M12 2C8.13 2 5 5.13 5 9c0 5.25 7 13 7 13s7-7.75 7-13c0-3.87-3.13-7-7-7zm0 9.5c-1.38 0-2.5-1.12-2.5-2.5" +
        "s1.12-2.5 2.5-2.5 2.5 1.12 2.5 2.5-1.12 2.5-2.5 2.5z",
    )
  }
  val more by lazy { icon("more", "M3 18h18v-2H3v2zm0-5h18v-2H3v2zm0-7v2h18V6H3z") }
}

internal class Hour(val label: String, val degrees: Int)

internal class DayPart(val title: String, val caption: String, val pill: String, val isWarm: Boolean, val share: Float)

internal class Forecast(val hours: List<Hour>, val parts: List<DayPart>)

internal fun forecast() = Forecast(
  hours = listOf(Hour("6:00", 11), Hour("9:00", 14), Hour("12:00", 19), Hour("15:00", 21), Hour("18:00", 17), Hour("21:00", 13)),
  parts = listOf(
    DayPart("Morning", "Light wind from the west", "Cool", false, 0.35f),
    DayPart("Afternoon", "Sun with a few high clouds", "Warm", true, 0.8f),
    DayPart("Evening", "Clear until ten, then clouds", "Mild", false, 0.55f),
    DayPart("Night", "A shower is possible at four", "Cool", false, 0.2f),
  ),
)

@Composable
internal fun WeatherPage(data: Forecast?, motion: PageMotion, onBack: () -> Unit) {
  var tab by remember { mutableStateOf(0) }
  Box(Modifier.fillMaxSize().background(Palette.page)) {
    Column(
      Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Header("Harbour Town", "Today, hour by hour", onBack)
      if (data == null) Skeleton(motion.pulse) else Content(data, motion.comeIn)
      Spacer(Modifier.height(96.dp))
    }
    BottomBar(tab, { tab = it }, Modifier.align(Alignment.BottomCenter))
  }
}

@Composable
private fun Header(title: String, subtitle: String, onBack: () -> Unit) {
  Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(
      Modifier.size(40.dp).clip(CircleShape).background(Palette.card).clickable(onClick = onBack),
      contentAlignment = Alignment.Center,
    ) {
      Icon(PageIcons.back, "Back", Modifier.size(20.dp), tint = Palette.ink)
    }
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
      Text(title, color = Palette.ink, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text(subtitle, color = Palette.faint, style = Type.caption)
    }
  }
}

private class Tab(val label: String, val icon: ImageVector)

private val tabs by lazy {
  listOf(
    Tab("Today", PageIcons.today),
    Tab("Week", PageIcons.week),
    Tab("Map", PageIcons.map),
    Tab("Places", PageIcons.places),
    Tab("More", PageIcons.more),
  )
}

@Composable
private fun BottomBar(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
  Box(
    modifier.padding(16.dp).fillMaxWidth().shadow(12.dp, RoundedCornerShape(28.dp)).background(Palette.card, RoundedCornerShape(28.dp))
      .border(1.dp, Palette.line, RoundedCornerShape(28.dp)),
  ) {
    Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
      tabs.forEachIndexed { index, tab ->
        val isSelected = index == selected
        Column(
          Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(if (isSelected) Palette.accentSoft else Color.Transparent)
            .clickable { onSelect(index) }.padding(vertical = 8.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Icon(tab.icon, null, Modifier.size(22.dp), tint = if (isSelected) Palette.accent else Palette.faint)
          Text(tab.label, color = if (isSelected) Palette.accent else Palette.faint, style = Type.label, maxLines = 1)
        }
      }
    }
  }
}

@Composable
private fun Skeleton(isPulsing: Boolean) {
  if (isPulsing) {
    val shade = rememberInfiniteTransition().animateFloat(1f, 0.45f, infiniteRepeatable(tween(700), RepeatMode.Reverse))
    SkeletonBlocks { height -> Block(height, Modifier.graphicsLayer { alpha = shade.value }) }
  } else {
    SkeletonBlocks { height -> Block(height) }
  }
}

@Composable
private fun SkeletonBlocks(block: @Composable (height: Int) -> Unit) {
  block(260)
  block(24)
  block(88)
  block(88)
  block(88)
}

@Composable
private fun Block(height: Int, modifier: Modifier = Modifier) {
  Box(modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(16.dp)).background(Palette.block))
}

/** A block that comes in once, [order] steps after the first. */
@Composable
private fun ComeIn(order: Int, isAnimated: Boolean, content: @Composable () -> Unit) {
  if (!isAnimated) {
    Box { content() }
    return
  }
  var isIn by remember { mutableStateOf(false) }
  LaunchedEffect(Unit) { isIn = true }
  val way: State<Float> = animateFloatAsState(if (isIn) 1f else 0f, tween(450, delayMillis = 80 * order))
  Box(
    Modifier.graphicsLayer {
      alpha = way.value
      translationY = (1f - way.value) * 48f
    },
  ) { content() }
}

@Composable
private fun Content(data: Forecast, isAnimated: Boolean) {
  ComeIn(0, isAnimated) { ChartCard(data.hours) }
  ComeIn(1, isAnimated) { Text("Through the day", Modifier.padding(top = 8.dp), color = Palette.ink, style = Type.heading) }
  data.parts.forEachIndexed { index, part -> ComeIn(index + 2, isAnimated) { PartCard(part) } }
}

@Composable
private fun Pill(text: String, isWarm: Boolean) {
  Box(
    Modifier.clip(RoundedCornerShape(50)).background(if (isWarm) Palette.warmSoft else Palette.accentSoft)
      .padding(horizontal = 10.dp, vertical = 4.dp),
  ) {
    Text(text, color = if (isWarm) Palette.warm else Palette.accent, style = Type.label)
  }
}

@Composable
private fun PartCard(part: DayPart) {
  Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.card).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text(part.title, Modifier.weight(1f), color = Palette.ink, style = Type.cardTitle)
      Pill(part.pill, part.isWarm)
    }
    Text(part.caption, color = Palette.faint, style = Type.caption)
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Palette.line)) {
      Box(Modifier.fillMaxWidth(part.share).fillMaxHeight().clip(CircleShape).background(if (part.isWarm) Palette.warm else Palette.accent))
    }
  }
}

@Composable
private fun ChartCard(hours: List<Hour>) {
  var chosen by remember { mutableStateOf(3) }
  var size by remember { mutableStateOf(IntSize.Zero) }
  var dragged by remember { mutableStateOf(0f) }
  Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.card).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text("Temperature", Modifier.weight(1f), color = Palette.ink, style = Type.cardTitle)
      Pill("${hours[chosen].degrees}° at ${hours[chosen].label}", isWarm = true)
    }
    Box(
      Modifier.fillMaxWidth().height(180.dp).onSizeChanged { size = it }.draggable(
        rememberDraggableState { delta ->
          dragged += delta
          val step = size.width / hours.size
          if (step > 0 && dragged >= step && chosen < hours.lastIndex) {
            chosen++
            dragged = 0f
          } else if (step > 0 && dragged <= -step && chosen > 0) {
            chosen--
            dragged = 0f
          }
        },
        Orientation.Horizontal,
      ),
    ) {
      Line(hours, chosen, Modifier.fillMaxWidth().height(140.dp).align(Alignment.Center))
      hours.forEachIndexed { index, hour ->
        val x = 8 + index * 52
        Text("${hour.degrees}°", Modifier.offset(x.dp, (110 - hour.degrees * 4).dp), color = Palette.ink, style = Type.label)
        Text(hour.label, Modifier.offset(x.dp, 164.dp), color = Palette.faint, style = Type.label, textAlign = TextAlign.Center)
      }
      Row(Modifier.fillMaxSize()) {
        hours.forEachIndexed { index, _ -> Column(Modifier.weight(1f).fillMaxHeight().clickable { chosen = index }) {} }
      }
    }
  }
}

@Composable
private fun Line(hours: List<Hour>, chosen: Int, modifier: Modifier = Modifier) {
  Canvas(modifier) {
    val low = hours.minOf { it.degrees }
    val high = hours.maxOf { it.degrees }
    val step = size.width / (hours.size - 1)
    val points = hours.mapIndexed { i, hour -> Offset(i * step, size.height * (1f - (hour.degrees - low).toFloat() / (high - low))) }
    val line = Path().apply {
      moveTo(points[0].x, points[0].y)
      for (p in points.drop(1)) lineTo(p.x, p.y)
    }
    val area = Path().apply {
      moveTo(points[0].x, points[0].y)
      for (p in points.drop(1)) lineTo(p.x, p.y)
      lineTo(size.width, size.height)
      lineTo(0f, size.height)
      close()
    }
    drawPath(area, Brush.verticalGradient(listOf(Palette.accent.copy(alpha = 0.3f), Color.Transparent)))
    drawPath(line, Palette.accent, style = Stroke(4f))
    drawLine(
      Palette.faint,
      Offset(points[chosen].x, 0f),
      Offset(points[chosen].x, size.height),
      strokeWidth = 2f,
      pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
    )
    points.forEachIndexed { i, p ->
      drawCircle(Palette.card, radius = if (i == chosen) 10f else 7f, center = p)
      drawCircle(Palette.accent, radius = if (i == chosen) 7f else 4f, center = p)
    }
  }
}
