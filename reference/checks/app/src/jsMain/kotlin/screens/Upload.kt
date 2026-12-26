package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import checks.logic.Progress
import checks.logic.TransferResult
import checks.logic.downloadProgressCheck
import checks.logic.uploadProgressCheck
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.LinearProgressIndicator
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The size of each transfer. */
const val TRANSFER_MIB = 8

/** A determinate progress bar over one large request each way, told by `withRequestProgress`. */
@Composable
fun UploadScreen() {
  val state = LocalChecks.current
  val scope = rememberCoroutineScope()
  var up by remember { mutableStateOf(Progress()) }
  var down by remember { mutableStateOf(Progress()) }
  var running by remember { mutableStateOf(false) }
  var result by remember { mutableStateOf<TransferResult?>(null) }
  Screen("Upload with progress") {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
      Button(
        enabled = !running,
        onClick = {
          running = true
          up = Progress()
          result = null
          scope.launch {
            result = uploadProgressCheck(state.env.web, TRANSFER_MIB) { done, total -> up = up.told(done, total) }
            running = false
          }
        },
      ) { Text("Upload $TRANSFER_MIB MiB") }
      LinearProgressIndicator(progress = { up.fraction }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
      Text("Up: ${up.line}")
      Button(
        enabled = !running,
        onClick = {
          running = true
          down = Progress()
          result = null
          scope.launch {
            result = downloadProgressCheck(state.env.web, TRANSFER_MIB) { done, total -> down = down.told(done, total) }
            running = false
          }
        },
      ) { Text("Download $TRANSFER_MIB MiB") }
      LinearProgressIndicator(progress = { down.fraction }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
      Text("Down: ${down.line}")
      result?.let { Text("${it.verdict.name}: ${it.text}") }
      Text("Look: as with Ktor's onUpload and onDownload, each bar ends full, after a few calls on a local server; Back still answers.")
    }
  }
}
