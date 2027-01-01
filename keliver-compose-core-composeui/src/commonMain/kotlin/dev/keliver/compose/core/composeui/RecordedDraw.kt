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
package dev.keliver.compose.core.composeui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import dev.keliver.calls.composeui.ReplayContentColor
import dev.keliver.calls.composeui.ReplayTextResources
import dev.keliver.calls.composeui.ReplayTextStyles
import dev.keliver.calls.composeui.ScopeReplayMismatches
import dev.keliver.calls.composeui.replayContentDrawScope
import dev.keliver.calls.composeui.replayDrawScope
import dev.keliver.calls.composeui.replayGraphicsLayerScope
import dev.keliver.compose.core.modifier.ExtraDrawBehind
import dev.keliver.compose.core.modifier.ExtraDrawWithContent
import dev.keliver.compose.core.modifier.ExtraGraphicsLayer
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameLayerForm
import dev.keliver.compose.wire.WireDepth
import dev.keliver.compose.wire.wireName
import dev.keliver.widget.EventReportMerge
import kotlinx.serialization.json.JsonArray

/*
 * MS4-22 (G3): the host's half of the recorded draw scopes. The guest's block arrives as JSON text, is
 * parsed once per change, and is replayed on Compose's own scope on every draw (so a draw costs no round
 * trip). The host reports the laid-out size back, once per layout change and only when it changed, and
 * the guest records again at that size. What is drawn before the first recording at the real size is
 * each modifier's own rule (see the schema): `drawBehind` draws nothing, `drawWithContent` draws the
 * content alone, `graphicsLayer` applies the recording made at the last known size.
 */

/** The block as commands, or null when the guest has not recorded one (the empty string). */
@OptIn(KeliverGeneratedApi::class)
internal fun parseBlock(text: String, onLeftOut: () -> Unit = {}): JsonArray? {
  if (text.isEmpty()) return null
  // Runs in composition: text that is not a JSON array (a faulty guest) is reported once and read as "no recording", never thrown.
  return try {
    WireDepth.parseCommands(text) {
      onLeftOut()
      reportMismatchOnce(
        "a recorded command nested deeper than ${WireDepth.MAX} levels, or past ${WireDepth.MAX_COMMANDS} commands or " +
          "${WireDepth.MAX_COMMAND_VALUES} values in a block, is left out; the rest of its block is replayed",
      )
    } as JsonArray
  } catch (e: Exception) {
    reportMismatchOnce("a recorded block that is not a JSON array (${e::class.simpleName}); ignored")
    null
  }
}

/**
 * Tells the guest this element's size when it changes: the width and height as two payload words
 * (`-1 - px`, never a handle) and then [handle], on the owner's modifier event path.
 */
@Composable
private fun Modifier.reportSize(handle: Int, owner: GeneratedWidget?): Modifier {
  val currentHandle by rememberUpdatedState(handle)
  var last by remember { mutableStateOf<IntSize?>(null) }
  return onSizeChanged { size ->
    if (size != last) {
      last = size
      owner?.modifierEventSink?.report(intArrayOf(size.width, size.height), currentHandle, EventReportMerge.Newest)
    }
  }
}

/**
 * A command a replay does not know (a newer guest's) is skipped, and reported once through the same
 * channel as the other mismatches the host's converters report (M1). A drawn text's font families are given to the replay here too.
 */
@Composable
internal fun ReportUnknownCommandsToTheHost() {
  remember {
    ScopeReplayMismatches.sink = { reportMismatchOnce(it) }
    ReplayTextResources.fontFamily = HostResources::fontFamily
  }
}

/**
 * The host's text styles for the texts of one drawing, as its modifier's place in the composition has them. They are states read in the
 * draw phase, and only by a drawing that names a style: it is drawn again when the theme or the `LocalTextStyle` changes.
 */
private class DrawnTextStyles(typography: State<Typography>, local: State<TextStyle>, place: State<HostPlace?>) : ReplayTextStyles {
  private val typography by typography
  private val local by local
  private val place by place

  override fun textStyle(reference: String, up: Int): TextStyle? {
    if (reference == "LocalTextStyle") {
      if (up == 0) return local
      return place?.out(up)?.locals?.get(LocalTextStyle) ?: local.also { reportMismatchOnce("a LocalTextStyle.current $PLACE_UNKNOWN") }
    }
    val styles = if (reference.startsWith(BASELINE_PREFIX)) BaselineTypography else typography
    val style = styles.styleNamed(reference.removePrefix(BASELINE_PREFIX).removePrefix("typography."))
    if (style == null) reportMismatchOnce("text style ${wireName(reference)} is not known to this host (a newer guest's); drawn with the size and weight the guest sent")
    return style
  }

  private companion object {
    const val BASELINE_PREFIX = "baselineTypography."
  }
}

@Composable
private fun rememberDrawnTextStyles(): ReplayTextStyles {
  val typography = rememberUpdatedState(hostTypography())
  val local = rememberUpdatedState(LocalTextStyle.current)
  val place = rememberUpdatedState(LocalHostPlace.current)
  return remember { DrawnTextStyles(typography, local, place) }
}

@Composable
internal fun Modifier.applyExtraDrawBehind(draw: ExtraDrawBehind, owner: GeneratedWidget?): Modifier {
  ReportUnknownCommandsToTheHost()
  val commands by rememberUpdatedState(rememberHostDrawing(draw.block))
  val measurer: TextMeasurer = rememberTextMeasurer()
  val content by rememberUpdatedState(LocalContentColor.current)
  val place = LocalHostPlace.current
  val styles = rememberDrawnTextStyles()
  // The commands are read in the draw phase: a new recording, or a frame of an animation it follows, redraws and does not recompose.
  return reportSize(draw.onSize, owner).drawBehind {
    commands?.invoke()?.let { c -> ReplayContentColor.provide(content, place) { ReplayTextResources.provide(styles) { replayDrawScope(c, measurer) } } }
  }
}

@Composable
internal fun Modifier.applyExtraDrawWithContent(draw: ExtraDrawWithContent, owner: GeneratedWidget?): Modifier {
  ReportUnknownCommandsToTheHost()
  val commands by rememberUpdatedState(rememberHostDrawing(draw.block))
  val measurer: TextMeasurer = rememberTextMeasurer()
  val content by rememberUpdatedState(LocalContentColor.current)
  val place = LocalHostPlace.current
  val styles = rememberDrawnTextStyles()
  return reportSize(draw.onSize, owner).drawWithContent {
    val recorded = commands?.invoke()
    if (recorded == null) {
      drawContent()
    } else {
      ReplayContentColor.provide(content, place) { ReplayTextResources.provide(styles) { replayContentDrawScope(recorded, measurer) } }
    }
  }
}

@Composable
internal fun Modifier.applyExtraGraphicsLayer(layer: ExtraGraphicsLayer, owner: GeneratedWidget?): Modifier {
  ReportUnknownCommandsToTheHost()
  // MS4-51b slice 2b (design §37.2): the block's array may end with the per-frame form's command (PerFrameLayerForm); it is
  // taken out before the replay (which would report it as unknown) and drives its setters from the layer block, after the
  // recorded commands, so the input is read in the layer phase.
  val parsed = remember(layer.block) { parseBlock(layer.block)?.let(::splitLayerForm) }
  val commands by rememberUpdatedState(parsed?.first)
  val perFrame by rememberUpdatedState(rememberHostPerFrameLayer(parsed?.second))
  val measurer: TextMeasurer = rememberTextMeasurer()
  val content by rememberUpdatedState(LocalContentColor.current)
  val place = LocalHostPlace.current
  return reportSize(layer.onSize, owner).graphicsLayer {
    commands?.let { c -> ReplayContentColor.provide(content, place) { replayGraphicsLayerScope(c, measurer) } }
    perFrame?.invoke(this)
  }
}

/** A graphicsLayer block's commands without the per-frame form's command, and that form. */
private fun splitLayerForm(all: JsonArray): Pair<JsonArray, PerFrameForm?> {
  var form: PerFrameForm? = null
  val rest = all.filter { c -> PerFrameLayerForm.formOf(c)?.also { form = it } == null }
  return JsonArray(rest) to form
}
