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
import kotlin.test.Test
import kotlinx.coroutines.test.runTest

/** What a view shows when it is bound to a content whose guest crashed while no view was there. */
class PreloadedCrashTest {
  private fun FakeTreehouseView.shown() = views.single().toDebugString()

  @Test
  fun aGuestThatCrashedWhilePreloadedShowsThatItCrashedAndRestartLoadsAgain() = runTest {
    val tester = TreehouseTester(this)
    val app = tester.loadApp()
    val content = app.createContent(source = { error("boom") })
    val view = tester.view()
    content.preload(view.onBackPressedDispatcher, view.uiConfiguration)
    testScheduler.advanceUntilIdle()

    content.bind(view)
    assertThat(view.shown()).isEqualTo("Crashed(kotlin.IllegalStateException: boom)")

    // A view bound while the next load is under way waits for it.
    content.unbind()
    app.restart()
    content.bind(view)
    assertThat(view.shown()).isEqualTo("Loading")

    app.stop()
    app.close()
    testScheduler.advanceUntilIdle()
  }

  @Test
  fun aGuestThatIsStillLoadingShowsThat() = runTest {
    val tester = TreehouseTester(this)
    val app = tester.loadApp()
    val content = tester.content(app)
    val view = tester.view()
    content.preload(view.onBackPressedDispatcher, view.uiConfiguration)

    content.bind(view)
    assertThat(view.shown()).isEqualTo("Loading")

    app.stop()
    app.close()
    testScheduler.advanceUntilIdle()
  }
}
