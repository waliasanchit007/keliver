package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import checks.logic.sliderVerdict
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.draggable
import dev.keliver.compose.foundation.gestures.rememberDraggableState
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Slider
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.platform.LocalDensity
import dev.keliver.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Out to at least this far, in dp, and back to within [BACK_WITHIN] of the start mark: one return. Counted, not judged:
 * whether the box stayed under the finger only the person sees.
 */
private const val OUT_AT_LEAST = 100f
private const val BACK_WITHIN = 8f
private const val RETURNS_WANTED = 5

@Composable
fun DragScreen() {
  Screen("Drag and slider") {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
      DragBox()
      Range()
      Pages()
    }
  }
}

@Composable
private fun DragBox() {
  val state = LocalChecks.current
  val density = LocalDensity.current.density
  var x by remember { mutableFloatStateOf(0f) }
  var farthest by remember { mutableFloatStateOf(0f) }
  var returns by remember { mutableIntStateOf(0) }
  val drag = rememberDraggableState { px ->
    state.work()
    x += px / density
    farthest = maxOf(farthest, abs(x))
  }
  Text("Drag the red box away and back under the grey mark")
  Box(Modifier.size(64.dp).background(Color.LightGray))
  Box(
    Modifier.offset(x = x.dp).size(64.dp).background(Color.Red).draggable(
      state = drag,
      orientation = Orientation.Horizontal,
      onDragStopped = {
        if (farthest >= OUT_AT_LEAST && abs(x) <= BACK_WITHIN) returns++
        farthest = 0f
      },
    ),
  )
  Text("Counter: ${x.roundToInt()} dp from the start")
  Text("Returns counted: $returns of $RETURNS_WANTED")
  Text("Look: the box must stay under your finger, and on the grey mark the counter must read 0 dp.")
}

@Composable
private fun Range() {
  val state = LocalChecks.current
  var value by remember { mutableFloatStateOf(50f) }
  var lowest by remember { mutableFloatStateOf(50f) }
  var highest by remember { mutableFloatStateOf(50f) }
  Slider(
    value = value,
    onValueChange = {
      state.work()
      value = it
      lowest = minOf(lowest, it)
      highest = maxOf(highest, it)
    },
    modifier = Modifier.fillMaxWidth(),
    valueRange = 0f..100f,
  )
  Text("Slider ${value.roundToInt()}, lowest ${lowest.roundToInt()}, highest ${highest.roundToInt()}")
  VerdictLine("The app got 0 and 100", sliderVerdict(lowest, highest))
  Text("Look: the thumb must follow your finger and reach both ends.")
}

/** For the iPhone's edge swipe: a swipe on the pager moves the pager, not back. */
@Composable
private fun Pages() {
  val pager = rememberPagerState { 3 }
  HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().height(120.dp)) { page ->
    Box(Modifier.fillMaxSize().background(if (page % 2 == 0) Color.Cyan else Color.Yellow)) {
      Text("Page ${page + 1} of 3")
    }
  }
  Text("Pager on page ${pager.currentPage + 1}")
  Text("Look: this must name the page on screen.")
}
