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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.ExperimentalKeliverNavRetentionApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavEntryRetention
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.KeliverNavKinds
import dev.keliver.nav.KeliverNavPrepare
import dev.keliver.nav.KeliverNavRetention
import dev.keliver.nav.KeliverNavTestingApi
import dev.keliver.nav.LocalKeliverNavEntryLoopContext
import dev.keliver.nav.core.CoreKeliverNavFrame
import dev.keliver.nav.rememberKeliverNavController
import dev.keliver.protocol.Change
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** The routes of [RevealRig]'s guest. */
internal sealed interface RevealRoute {
  data object List : RevealRoute
  data object Login : RevealRoute
  data class Detail(val id: Int) : RevealRoute
}

/**
 * NF5 B4a: a guest on keliver-nav and the core container (the real guest runtime and protocol, JSON on the wire, the
 * generated host renderers), whose host declares [features] and whose app declares a kind unless [kinds] is false.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverNavKindApi::class, ExperimentalKeliverNavRetentionApi::class, ExperimentalKeliverHostFeaturesApi::class, KeliverNavTestingApi::class)
internal class RevealRig(
  val features: Set<String> = setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2),
  val kinds: Boolean = true,
  /** The list screen (B4c's rows); the default is the one text the earlier slices' tests read. */
  val list: @Composable (RevealRig) -> Unit = { GuestText("list") },
  /** The kind's screen (B4d's back button); the default is the one text the earlier slices' tests read. */
  val detail: @Composable (RevealRig, RevealRoute.Detail?) -> Unit = { _, route -> GuestText("detail ${route?.id}") },
  /** The host's back dispatcher (B4d); the default takes nothing. */
  val back: HostBackDispatcher = NoBack,
) {
  val host = KindGuestHost()
  val kind = KeliverNavKind.simple<RevealRoute, RevealRoute.Detail>("detail", { it as? RevealRoute.Detail }) { route ->
    detail(this@RevealRig, route)
  }
  lateinit var nav: KeliverNavController<RevealRoute>

  /** Whether the host draws the guest's content at all: false is the guest's death or a code swap (B4d), true again a new view. */
  var present by androidx.compose.runtime.mutableStateOf(true)

  fun start(test: ComposeUiTest) {
    host.setContent {
      nav = rememberKeliverNavController(RevealRoute.List)
      CompositionLocalProvider(
        LocalHostFeatures provides features,
        LocalKeliverNavEntryLoopContext provides host::entryContext,
      ) {
        val screen: @Composable (RevealRoute) -> Unit = { route ->
          when (route) {
            RevealRoute.List -> list(this@RevealRig)
            RevealRoute.Login -> GuestText("login")
            is RevealRoute.Detail -> kind.Destination(route)
          }
        }
        val retention = KeliverNavRetention(CoreKeliverNavFrame, 2)
        if (kinds) {
          KeliverNavHost(nav, retention, { KeliverNavEntryRetention.Retain }, KeliverNavKinds(kind), screen)
          KeliverNavPrepare(nav, kind)
        } else {
          KeliverNavHost(nav, retention, { KeliverNavEntryRetention.Retain }, screen)
        }
      }
    }
    test.setContent {
      CompositionLocalProvider(LocalHostBackDispatcher provides back) { if (present) host.root.Render(null) }
    }
    sync(test)
  }

  /** Frames on every clock until the guest has nothing more, each applied, and the host's frame after each. */
  fun sync(test: ComposeUiTest) {
    repeat(8) {
      host.pump()
      test.waitForIdle()
      host.entryClocks.toList().forEach {
        host.pump(it)
        test.waitForIdle()
      }
    }
  }

  fun container(): ComposeUiExtraRetained = host.root.widgets.single() as ComposeUiExtraRetained

  /** What travelled, one batch per line, as JSON: the text the golden files hold. */
  fun wireText(): String = host.batches.joinToString("\n") { Json.encodeToString(ListSerializer(Change.serializer()), it) } + "\n"
}

internal object NoBack : HostBackDispatcher {
  override fun onBackPressed() = Unit

  override fun addCallback(onBackPressedCallback: dev.keliver.ui.OnBackPressedCallback): dev.keliver.ui.Cancellable = object : dev.keliver.ui.Cancellable {
    override fun cancel() = Unit
  }
}
