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
package dev.keliver.portaldevice.host

import java.io.IOException
import java.net.ConnectException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the screen says for each way a bundle does not run, from the template's own refusals. */
class HostProblemTest {
  @Test
  fun anAppOfThe04LineIsToldWhichHostItNeeds() {
    val refusal = assertNotNull(manifestComposeProblem(null, HOST_COMPOSE_LEVELS))
    // Zipline hands a failed load over wrapped.
    val problem = loadProblem(IllegalStateException("load failed", IOException(refusal)))
    assertEquals("The app did not load", problem.title)
    assertEquals(refusal, problem.detail)
    val hint = assertNotNull(problem.hint)
    assertTrue("tools 0.3.18" in hint, hint)
    assertTrue("dev.keliver.compose-manifest" in hint, hint)
  }

  @Test
  fun newerWidgetsAnotherEngineAndABridgeEachHaveAHint() {
    val newer = assertNotNull(composeProblem(mapOf("10" to 9_999), HOST_COMPOSE_LEVELS))
    assertTrue("newer Keliver widgets" in loadProblem(IOException(newer)).hint.orEmpty())

    val engine = assertNotNull(engineProblem("quickjs-2021", "quickjs-2026"))
    assertTrue("another JavaScript engine" in loadProblem(IOException(engine)).hint.orEmpty())

    val bridge = assertNotNull(bridgeProblem(mapOf("Biometrics" to NeededBridge(1, null)), emptyMap()))
    val shown = loadProblem(IOException(bridge))
    assertTrue("your app's own native code" in shown.hint.orEmpty())
    assertTrue("Biometrics" in shown.detail, "the bridge is named: ${shown.detail}")
  }

  @Test
  fun aServerThatDoesNotAnswerIsToldApartFromAnyOtherFailure() {
    val silent = loadProblem(IOException("failed", ConnectException("Connection refused")))
    assertTrue("serveDevelopmentZipline" in silent.hint.orEmpty())

    val other = loadProblem(IOException("failed to fetch: HTTP 404"))
    assertNull(other.hint)
    assertEquals("failed to fetch: HTTP 404", other.detail)
  }

  @Test
  fun anErrorWithoutAMessageStillSaysWhatItIs() {
    assertTrue("IllegalStateException" in loadProblem(IllegalStateException()).detail)
    assertTrue("IllegalStateException" in crashProblem(IllegalStateException()).detail)
    assertTrue("IOException" in lookupProblem(IOException(), PORTAL_SERVER).detail)
  }
}
