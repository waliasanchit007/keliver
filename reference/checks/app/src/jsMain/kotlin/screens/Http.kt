package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import checks.logic.ErrorKinds
import checks.logic.FrameStats
import checks.logic.GAP_LIMIT_MILLIS
import checks.logic.SLOW_ANSWER_SECONDS
import checks.logic.TransferResult
import checks.logic.gapVerdict
import checks.logic.getCheck
import checks.logic.postCheck
import checks.logic.requestCheck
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

/**
 * Get and post through the host's HostHttp, each with its size and CRC-32, and the error kinds, each request with what
 * should happen to it.
 */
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
      results.add(
        0,
        "${result.verdict.name}: ${result.text}; longest guest frame gap $gap ms " +
          "(${gapVerdict(gap).name}, at most $GAP_LIMIT_MILLIS)",
      )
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
      Button(onClick = { run("hello") { requestCheck(state.env.web, "hello", expect = null) } }) { Text("Request") }
      Button(onClick = { run("offline") { requestCheck(state.env.web, "hello", ErrorKinds.OFFLINE) } }) {
        Text("Offline: stop the server, then tap")
      }
      Button(
        onClick = {
          run("timeout") {
            requestCheck(state.env.web, "slow", ErrorKinds.TIMEOUT, mapOf("seconds" to SLOW_ANSWER_SECONDS.toString()))
          }
        },
      ) { Text("Timeout: the server waits $SLOW_ANSWER_SECONDS s") }
      Button(onClick = { run("bad certificate") { requestCheck(state.env.web, "hello", ErrorKinds.BAD_CERTIFICATE) } }) {
        Text("Bad certificate (Android): serve --bad-cert, then tap")
      }
      if (running.isNotEmpty()) {
        CircularProgressIndicator()
        Text("Running: $running (Back now to close the screen during it)")
      }
      results.forEach { Text(it) }
    }
  }
}
