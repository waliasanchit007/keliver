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
package dev.keliver.bridge.fixture

import dev.keliver.bridge.BridgeCall
import dev.keliver.bridge.BridgeCallFailed
import dev.keliver.bridge.BridgeGuard
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

// The recipe "Hide the content of some screens only" (docs/BRIDGES_HOWTO.md): the guest's half
// against the generated host halves of both platforms.
@OptIn(ExperimentalCoroutinesApi::class)
class ScreenPrivacyTest {
  /** Stands for the scaffolded hosts' own setting: `keliver.hideContent`, `Keliver.shared.hideContent`. */
  private class Host {
    val said = mutableListOf<Boolean>()
    var hideContent = false
      set(value) {
        field = value
        said += value
      }
  }

  /** The host's half of the recipe, one for each guest that is loaded; [set] is the host's setting. */
  private class AppScreenPrivacy(private val set: (Boolean) -> Unit) : ScreenPrivacy {
    override suspend fun hideContent(hide: Boolean) {
      if (hide) {
        last = this
      } else if (last !== this) {
        return
      }
      set(hide)
    }

    private companion object {
      var last: AppScreenPrivacy? = null
    }
  }

  /** The same half in Swift, which gets callbacks. */
  private class AppScreenPrivacyCallbacks(private val set: (Boolean) -> Unit) : ScreenPrivacyCallbacks {
    override fun hideContent(hide: Boolean, call: BridgeCall, done: () -> Unit, fail: (String) -> Unit) {
      if (hide) last = this
      if (last === this) set(hide)
      done()
    }

    private companion object {
      var last: AppScreenPrivacyCallbacks? = null
    }
  }

  private fun TestScope.guard() = BridgeGuard("ScreenPrivacy", StandardTestDispatcher(testScheduler))

  /** What the guest's side of the bridge does, without a Zipline between. */
  private fun ScreenPrivacyService.asTheGuestSeesIt(): ScreenPrivacy {
    val service = this
    return object : ScreenPrivacy {
      override suspend fun hideContent(hide: Boolean) = service.hideContent(hide)
    }
  }

  private fun TestScope.androidHost(host: Host): ScreenPrivacy {
    val app = AppScreenPrivacy { host.hideContent = it }
    return ScreenPrivacyGuardedService(app, guard()).asTheGuestSeesIt()
  }

  private fun TestScope.iosHost(host: Host): ScreenPrivacy {
    val app = AppScreenPrivacyCallbacks { host.hideContent = it }
    return ScreenPrivacyCallbackAdapter(app, guard()).asTheGuestSeesIt()
  }

  private suspend fun TestScope.theContentWaitsForTheHost(host: Host, privacy: ScreenPrivacy) {
    val screens = PrivateScreens(privacy)
    var hiddenWhenDrawn: Boolean? = null
    val screen = launch { screens.whileOpen { hiddenWhenDrawn = host.hideContent } }
    runCurrent()
    assertEquals(true, hiddenWhenDrawn)
    screen.cancel()
    runCurrent()
    assertEquals(listOf(true, false), host.said)
  }

  @Test fun onAndroidTheContentIsDrawnOnceHiddenAndShownAfterTheScreen() = runTest {
    val host = Host()
    theContentWaitsForTheHost(host, androidHost(host))
  }

  @Test fun onIosTheContentIsDrawnOnceHiddenAndShownAfterTheScreen() = runTest {
    val host = Host()
    theContentWaitsForTheHost(host, iosHost(host))
  }

  @Test fun onePrivateScreenReplacingAnotherNeverShowsTheContent() = runTest {
    val host = Host()
    val screens = PrivateScreens(androidHost(host))
    val first = launch { screens.whileOpen {} }
    runCurrent()
    val second = launch { screens.whileOpen {} }
    runCurrent()
    first.cancel()
    runCurrent()
    assertTrue(false !in host.said)
    second.cancel()
    runCurrent()
    assertFalse(host.hideContent)
  }

  /** An update replaces the guest of [old] with that of [new] while both have a private screen open. */
  private suspend fun TestScope.theNewGuestDecides(host: Host, old: ScreenPrivacy, new: ScreenPrivacy) {
    val before = launch { PrivateScreens(old).whileOpen {} }
    runCurrent()
    val after = launch { PrivateScreens(new).whileOpen {} }
    runCurrent()
    before.cancel()
    runCurrent()
    assertTrue(host.hideContent)
    after.cancel()
    runCurrent()
    assertFalse(host.hideContent)
  }

  @Test fun onAndroidAGuestThatAnUpdateReplacedDoesNotShowWhatTheNewOneHides() = runTest {
    val host = Host()
    theNewGuestDecides(host, androidHost(host), androidHost(host))
  }

  @Test fun onIosAGuestThatAnUpdateReplacedDoesNotShowWhatTheNewOneHides() = runTest {
    val host = Host()
    theNewGuestDecides(host, iosHost(host), iosHost(host))
  }

  @Test fun aScreenLeftBeforeTheHostAnsweredIsNotDrawn() = runTest {
    val host = Host()
    val answer = CompletableDeferred<Unit>()
    val privacy = object : ScreenPrivacy {
      override suspend fun hideContent(hide: Boolean) {
        if (hide) answer.await()
        host.hideContent = hide
      }
    }
    var drawn = false
    val screen = launch { PrivateScreens(privacy).whileOpen { drawn = true } }
    runCurrent()
    screen.cancel()
    runCurrent()
    assertFalse(drawn)
    assertFalse(host.hideContent)
  }

  @Test fun aHostThatCannotHideItFailsTheScreen() = runTest {
    val privacy = object : ScreenPrivacy {
      override suspend fun hideContent(hide: Boolean): Unit =
        throw BridgeCallFailed("ScreenPrivacy", "hideContent", "no answer within 30 s")
    }
    var drawn = false
    assertFailsWith<BridgeCallFailed> { PrivateScreens(privacy).whileOpen { drawn = true } }
    assertFalse(drawn)
  }
}
