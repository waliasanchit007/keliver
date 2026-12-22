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

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * NF5 B4a, I8: what an app WITHOUT reveals sends is byte for byte what it sent before the reveal's wire existed. The goldens
 * (`src/jvmTest/resources/reveal-wire`) were recorded from the commit before B4a's change, and are compared as files, so a
 * change that moves this wire (a default property now sent on every container, say) fails here and not only against itself.
 * To re-record on purpose, delete the file and run the test once (it writes the file and fails, so a recording is never a pass).
 */
@OptIn(ExperimentalTestApi::class)
class RevealWireGoldenTest {
  private fun golden(name: String, actual: String) {
    val resource = javaClass.getResource("/reveal-wire/$name")
    if (resource == null) {
      val file = File("src/jvmTest/resources/reveal-wire/$name")
      file.parentFile.mkdirs()
      file.writeText(actual)
      error("recorded ${file.absolutePath}: run again")
    }
    assertEquals(resource.readText(), actual, "the wire of $name changed")
  }

  private fun run(rig: RevealRig): String {
    var text = ""
    runComposeUiTest {
      try {
        rig.start(this)
        rig.nav.navigate(RevealRoute.Detail(7))
        rig.sync(this)
        rig.nav.pop()
        rig.sync(this)
        text = rig.wireText()
      } finally {
        rig.host.close()
      }
    }
    return text
  }

  @Test
  fun anAppWithNoKindsSendsTheWireItAlwaysDid() {
    golden("no-kinds-container2.golden", run(RevealRig(kinds = false)))
  }

  @Test
  fun anAppWithKindsOnAHostWithoutTheRevealFeatureSendsTheWireItAlwaysDid() {
    golden("kinds-container2.golden", run(RevealRig(kinds = true)))
  }
}
