package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import checks.logic.TransferResult
import checks.logic.uploadCheck
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.LinearProgressIndicator
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The upload's parts, 1 MiB each. */
const val UPLOAD_PARTS = 8

/**
 * A determinate progress bar over an upload. HostHttp reports no bytes of one request, so the upload is sent in parts and
 * the bar moves when the server has answered for each.
 */
@Composable
fun UploadScreen() {
  val state = LocalChecks.current
  val scope = rememberCoroutineScope()
  var sent by remember { mutableIntStateOf(0) }
  var running by remember { mutableStateOf(false) }
  var result by remember { mutableStateOf<TransferResult?>(null) }
  Screen("Upload with progress") {
    Column(Modifier.fillMaxSize()) {
      Button(
        enabled = !running,
        onClick = {
          running = true
          sent = 0
          result = null
          scope.launch {
            result = uploadCheck(state.env.web, UPLOAD_PARTS) { sent = it }
            running = false
          }
        },
      ) { Text("Upload $UPLOAD_PARTS MiB") }
      LinearProgressIndicator(progress = { sent / UPLOAD_PARTS.toFloat() }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
      Text("$sent of $UPLOAD_PARTS parts sent")
      result?.let { Text("${it.verdict.name}: ${it.text}") }
      Text("Look: the bar fills in $UPLOAD_PARTS steps, not at once, and Back still answers while it runs.")
    }
  }
}
