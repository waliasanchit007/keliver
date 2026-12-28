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
package dev.keliver.treehouse

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isTrue
import com.example.redwood.testapp.testing.TextInputValue
import kotlin.test.Test
import kotlinx.coroutines.test.runTest

/**
 * What a real guest (Kotlin/JS in QuickJS) gets of an exception that a host's service throws: docs/COMPATIBILITY_RULES.md, "The
 * protocol", tells a guest's author how to know a refusal by it. The hosts' own texts are HostRefusalTextsTest's (portal-relay).
 */
class HostRefusalInGuestTest {
  @Test
  fun theHostsClassNameStandsBeforeItsMessageInTheFirstLine() = runTest {
    val tester = TreehouseTester(this)
    tester.hostApi.onHttpCall = { throw IllegalArgumentException("HostSqlDriver refused: ATTACH is refused") }
    val app = tester.loadApp()
    val content = tester.content(app)
    val view = tester.view()
    content.bind(view)
    content.awaitContent(1)
    (view.views.single() as TextInputValue).onChange!!.invoke("HostRefusalTestLog")
    tester.sendFrame()

    val message = tester.hostApi.takeMessage().removePrefix("ZiplineException: ")
    assertThat(message.lineSequence().first())
      .isEqualTo("java.lang.IllegalArgumentException: HostSqlDriver refused: ATTACH is refused")
    assertThat(message.lines().size).isGreaterThan(1) // The host's stack frames.
    // The check that the page gives.
    assertThat("HostSqlDriver refused:" in message.lineSequence().first()).isTrue()

    app.stop()
    app.close()
  }
}
