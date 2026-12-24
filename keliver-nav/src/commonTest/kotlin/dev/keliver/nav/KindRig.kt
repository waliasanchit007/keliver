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
package dev.keliver.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.test.TestScope

/**
 * A host with one profile kind (and, optionally, a second kind for orders) on the test frame, ready for a test. The
 * kind's content is the test's; the screen's inline path is the kind's `Destination`.
 */
@OptIn(ExperimentalKeliverNavApi::class)
internal class KindRig(
  scope: TestScope,
  features: Set<String> = Container2,
  retentionDepth: Int = 2,
  declareKinds: Boolean = true,
  extraKinds: List<KeliverNavKind<KRoute, *>> = emptyList(),
  isolated: Boolean = false,
  /** The host's signal hub (B3b): provided as `LocalHostSignals`; null: the host sends none. */
  signals: Any? = null,
  /** `KeliverNavPrepare` is composed by the Home screen itself (the idle policy's "the calling screen is in front"), not next to the host. */
  prepareInHome: Boolean = false,
  /** The content of the ordinary `Plain` route (not a kind's). */
  plain: @Composable () -> Unit = { Leaf("other") },
  paneTitle: (() -> String)? = null,
  /** What the host is given as its frame: a test's own to watch what keliver-nav asks of it. */
  frame: KeliverNavKindFrame = KFrame,
  /** What the app composes around the host: a test's composition locals. */
  around: @Composable (@Composable () -> Unit) -> Unit = { it() },
  content: @Composable (KRoute.Profile?) -> Unit,
) {
  val probe = Probe()

  /** What the controller reported, as lines (see [RecordingListener]). */
  val recorded = RecordingListener()
  val kind: KeliverNavKind<KRoute, KRoute.Profile> =
    KeliverNavKind.simple("profile", { it as? KRoute.Profile }, paneTitle = paneTitle, content = content)
  val h = KHarness(scope, isolated)
  val nav = KeliverNavController<KRoute>(KRoute.Home)
  private var prepareComposed by mutableStateOf(false)

  /** False: the host leaves the composition (a test's way to end it). */
  var hostShown by mutableStateOf(true)

  /** Composed next to the host, in the same frames: a test's reader of what a container would read. */
  var frameProbe: (@Composable () -> Unit)? by mutableStateOf(null)

  init {
    nav.listener = recorded
    // A clock that stands still, so that no test depends on how fast the machine runs: with the real one a call takes 3 ms on
    // a slow CI browser, and a stall of 200 ms would mark the kind too slow. A test about time sets its own.
    nav.kindController.timeSource = FakeTime()
    val kinds = KeliverNavKinds(kind, *extraKinds.toTypedArray())
    h.setContent {
      FeaturesProvided(features, signals) {
        val screen: @Composable (KRoute) -> Unit = { route ->
          when (route) {
            KRoute.Home -> {
              Leaf("home")
              if (prepareInHome) {
                KeliverNavPrepare(nav, kind)
                extraKinds.forEach { KeliverNavPrepare(nav, it) }
              }
            }
            is KRoute.Profile -> kind.Destination(route)
            KRoute.Plain -> plain()
            else -> Leaf("other")
          }
        }
        if (hostShown) {
          around {
            if (declareKinds) {
              KeliverNavHost(nav, KeliverNavRetention(frame, retentionDepth), { KeliverNavEntryRetention.Retain }, kinds, screen)
            } else {
              KeliverNavHost(nav, KeliverNavRetention(frame, retentionDepth), { KeliverNavEntryRetention.Retain }, screen)
            }
          }
        }
        if (prepareComposed) KeliverNavPrepare(nav, kind)
        frameProbe?.invoke()
      }
    }
  }

  /** `KeliverNavPrepare` is composed (the list screen, its data there). */
  fun prepare() {
    prepareComposed = true
    h.settle()
  }

  val dump: String get() = h.root.dump()

  /** The container's entry node with [key], by the entry's id. */
  val kindEntry get() = nav.kindController.prepared.firstOrNull() ?: nav.entries.firstNotNullOfOrNull { it.kindEntry }

  fun close() {
    h.close()
  }
}
