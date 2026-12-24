package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import checks.logic.FrameStats
import checks.logic.TransferResult
import checks.logic.Verdict
import checks.logic.getCheck
import checks.logic.helloCheck
import checks.logic.postCheck
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.CircularProgressIndicator
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import kotlinx.coroutines.launch

/** The longest frame gap the sheet allows during a transfer. */
private const val GAP_LIMIT_MILLIS = 700L

/** Get and post through the host's HostHttp, each with its size and CRC-32, and the error kinds. */
@Composable
fun HttpScreen() {
  val state = LocalChecks.current
  val scope = rememberCoroutineScope()
  val stats = remember { FrameStats() }
  val results = remember { mutableStateListOf<String>() }
  var running by remember { mutableStateOf("") }

  fun run(what: String, check: suspend () -> TransferResult) {
    if (running.isNotEmpty()) return
    running = what
    scope.launch {
      withFrameNanos { }
      stats.reset()
      val result = check()
      // The frame after the transfer holds the gap the transfer made.
      withFrameNanos { }
      withFrameNanos { }
      val gap = stats.longestMillis
      val gapVerdict = if (gap <= GAP_LIMIT_MILLIS) Verdict.PASS else Verdict.FAIL
      results.add(0, "${result.verdict.name}: ${result.text}; longest frame gap $gap ms (${gapVerdict.name}, at most $GAP_LIMIT_MILLIS)")
      running = ""
    }
  }

  Screen("Http", stats) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
      for (mib in listOf(1, 5, 10)) {
        Row {
          Button(onClick = { run("get $mib") { getCheck(state.env.web, mib) } }) { Text("Get $mib MiB") }
          Button(onClick = { run("post $mib") { postCheck(state.env.web, mib) } }) { Text("Post $mib MiB") }
        }
      }
      Row {
        Button(onClick = { run("hello") { helloCheck(state.env.web, "hello") } }) { Text("Request") }
        Button(onClick = { run("slow") { helloCheck(state.env.web, "slow") } }) { Text("Request that times out") }
      }
      if (running.isNotEmpty()) {
        CircularProgressIndicator()
        Text("Running: $running (Back now to close the screen during it)")
      }
      results.forEach { Text(it) }
    }
  }
}
