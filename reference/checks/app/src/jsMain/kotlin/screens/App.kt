@file:OptIn(ExperimentalKeliverNavApi::class)

package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import checks.logic.BUILD_COMMIT
import checks.logic.BUNDLE_LABEL
import checks.logic.ChecksEnv
import checks.logic.FrameStats
import checks.logic.SLOW_MILLIS
import checks.logic.Verdict
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.safeDrawingPadding
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Surface
import dev.keliver.compose.material3.Switch
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextButton
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavDefaults
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.KeliverNavKinds
import dev.keliver.nav.LocalKeliverNavDefaults
import dev.keliver.nav.core.CoreKeliverNavFrame
import dev.keliver.nav.rememberKeliverNavController
import kotlinx.serialization.Serializable

/**
 * The screens: one per row of the phone sheet. Serializable, so that the screens opened survive what saved state survives:
 * a rotation and the system ending the process.
 */
@Serializable
sealed interface Route {
  @Serializable data object Menu : Route

  @Serializable data object Typing : Route

  @Serializable data object Values : Route

  @Serializable data object ScrollPlain : Route

  @Serializable data object ScrollReports : Route

  @Serializable data object ScrollSlow : Route

  @Serializable data class Row(val n: Int) : Route

  @Serializable data object Drag : Route

  @Serializable data object Items : Route

  @Serializable data class Item(val n: Int) : Route

  @Serializable data class SlowItem(val n: Int) : Route

  @Serializable data object Http : Route

  @Serializable data object Upload : Route

  @Serializable data object Swap : Route

  @Serializable data object Sheets : Route

  @Serializable data object Windows : Route

  @Serializable data class Back(val level: Int) : Route

  @Serializable data object Sections : Route

  @Serializable data object Themes : Route

  @Serializable data object Icons : Route

  @Serializable data object Close : Route

  @Serializable data object Links : Route

  @Serializable data object Platform : Route

  @Serializable data object Survives : Route

  @Serializable data object Masks : Route

  @Serializable data object SheetsMore : Route

  @Serializable data object BackHandlers : Route

  @Serializable data object Shared : Route

  @Serializable data object KeptScreens : Route

  @Serializable data class KeptNext(val part: KeptPart) : Route
}

/** The parts of "Back: kept screens" that open a second screen. */
@Serializable
enum class KeptPart { Drawer, Search }

/** The menu's entries, in the order the sheet walks them (README.md). The test opens each. */
val MENU: List<Pair<String, Route>> = listOf(
  "Scroll: Plain" to Route.ScrollPlain,
  "Scroll: Reports" to Route.ScrollReports,
  "Scroll: Reports, slow guest" to Route.ScrollSlow,
  "Drag and slider" to Route.Drag,
  "List" to Route.Items,
  "Http" to Route.Http,
  "Upload with progress" to Route.Upload,
  "Typing" to Route.Typing,
  "Typing: values" to Route.Values,
  "Masks" to Route.Masks,
  "Swap" to Route.Swap,
  "Sheets and tabs" to Route.Sheets,
  "Sheets: more" to Route.SheetsMore,
  "Windows" to Route.Windows,
  "Back" to Route.Back(1),
  "Back: handlers" to Route.BackHandlers,
  "Shared states" to Route.Shared,
  "Back: kept screens" to Route.KeptScreens,
  "Sections" to Route.Sections,
  "Themes" to Route.Themes,
  "Icons and pictures" to Route.Icons,
  "Links" to Route.Links,
  "Platform" to Route.Platform,
  "Survives a kill" to Route.Survives,
  "Close" to Route.Close,
)

/** What all the screens share: the "Slow" switch, what was tapped last, and the device's capabilities. */
@Stable
class ChecksState(val env: ChecksEnv) {
  var slow by mutableStateOf(false)
  var rowOpens by mutableIntStateOf(0)
  var lastRow by mutableIntStateOf(-1)
  var itemOpens by mutableIntStateOf(0)
  var listIndexAtOpen by mutableIntStateOf(-1)

  /** What the Back screens last saw. */
  var lastBack by mutableStateOf("nothing yet")

  /** The backs that did something on "Back: kept screens", one count per part. */
  var keptDrawerBacks by mutableIntStateOf(0)
  var keptSearchBacks by mutableIntStateOf(0)
  var keptDraftBacks by mutableIntStateOf(0)

  /** The "Slow" switch: call it where the app's own work would be. */
  fun work() {
    if (slow) env.stall(SLOW_MILLIS)
  }
}

val LocalChecks = staticCompositionLocalOf<ChecksState> { error("no ChecksState") }
val LocalNav = staticCompositionLocalOf<KeliverNavController<Route>> { error("no navigation") }

private val NavDefaults = KeliverNavDefaults(hostFrame = CoreKeliverNavFrame)

@Composable
fun ChecksApp(env: ChecksEnv, onNavigator: (KeliverNavController<Route>) -> Unit = {}) {
  val state = remember { ChecksState(env) }
  val nav = rememberKeliverNavController<Route>(Route.Menu)
  var slow by rememberSaveable { mutableStateOf(false) }
  onNavigator(nav)
  LaunchedEffect(Unit) {
    state.slow = slow
    snapshotFlow { state.slow }.collect { slow = it }
  }
  CompositionLocalProvider(
    LocalChecks provides state,
    LocalNav provides nav,
    LocalKeliverNavDefaults provides NavDefaults,
  ) {
    // The host pops on back by itself.
    KeliverNavHost(nav, kinds = KeliverNavKinds(SlowItemKind)) { route ->
      when (route) {
        Route.Menu -> MenuScreen()
        Route.Typing -> TypingScreen()
        Route.Values -> TextFieldValueScreen()
        Route.ScrollPlain -> ScrollPlainScreen()
        Route.ScrollReports -> ScrollReportsScreen(slow = false)
        Route.ScrollSlow -> ScrollReportsScreen(slow = true)
        is Route.Row -> RowScreen(route.n)
        Route.Drag -> DragScreen()
        Route.Items -> ItemsScreen()
        is Route.Item -> ItemScreen(route.n)
        is Route.SlowItem -> SlowItemKind.Destination(route)
        Route.Http -> HttpScreen()
        Route.Upload -> UploadScreen()
        Route.Swap -> SwapScreen()
        Route.Sheets -> SheetsScreen()
        Route.Windows -> WindowsScreen()
        is Route.Back -> BackScreen(route.level)
        Route.Sections -> SectionsScreen()
        Route.Themes -> ThemesScreen()
        Route.Icons -> IconsScreen()
        Route.Close -> CloseScreen()
        Route.Links -> LinksScreen()
        Route.Platform -> PlatformScreen()
        Route.Survives -> SurvivesScreen()
        Route.Masks -> MasksScreen()
        Route.SheetsMore -> SheetsMoreScreen()
        Route.BackHandlers -> BackHandlersScreen()
        Route.Shared -> SharedScreen()
        Route.KeptScreens -> KeptScreensScreen()
        is Route.KeptNext -> KeptNextScreen(route.part)
      }
    }
  }
}

@Composable
private fun MenuScreen() {
  val state = LocalChecks.current
  val nav = LocalNav.current
  Surface(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
      Text("Keliver checks", fontSize = 24.sp)
      Text("Bundle $BUNDLE_LABEL, built from commit $BUILD_COMMIT")
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Slow (300 ms) ")
        Switch(checked = state.slow, onCheckedChange = { state.slow = it })
      }
      MENU.forEach { (name, route) ->
        Button(onClick = { nav.navigate(route) }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) { Text(name) }
      }
    }
  }
}

/**
 * A screen: a back button, its title and the content. With [stats], the guest's frame counters too: only where they are
 * read, because they draw on the screen themselves.
 */
@Composable
fun Screen(
  title: String,
  stats: FrameStats? = null,
  content: @Composable () -> Unit,
) {
  val nav = LocalNav.current
  Surface(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { nav.pop() }) { Text("‹ Back") }
        Text(title, fontSize = 20.sp)
      }
      if (stats != null) FrameMeter(stats)
      content()
    }
  }
}

/** The guest's frame gaps, shown every half second or so (each update is itself a small change on screen). */
@Composable
private fun FrameMeter(stats: FrameStats) {
  var line by remember(stats) { mutableStateOf(stats.line()) }
  LaunchedEffect(stats) {
    while (true) {
      withFrameNanos { stats.frame(it) }
      if (stats.frames % 30 == 0) line = stats.line()
    }
  }
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text(line, fontSize = 12.sp)
    TextButton(
      onClick = {
        stats.reset()
        line = stats.line()
      },
    ) { Text("Reset frames") }
  }
}

/** "PASS", "FAIL", or "waiting" after a label: only where the app can know the truth. */
@Composable
fun VerdictLine(label: String, verdict: Verdict) {
  Text("$label: " + if (verdict == Verdict.WAITING) "waiting" else verdict.name)
}

/**
 * A row the app cannot pass, because it cannot see the screen: [look] is what the person compares. It says FAIL when what
 * reached the guest is already wrong.
 */
@Composable
fun LookLine(label: String, verdict: Verdict, look: String) {
  Text(if (verdict == Verdict.FAIL) "$label: FAIL. $look" else "$label: look, $look")
}
