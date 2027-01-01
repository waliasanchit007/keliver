/*
 * Copyright (C) 2022 Square, Inc.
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
@file:OptIn(
  KeliverFrameFoldApi::class,
  KeliverFrameWidgetApi::class,
  ExperimentalKeliverHostFeaturesApi::class,
  KeliverGuestStateApi::class,
  RedwoodCodegenApi::class,
)

package dev.keliver.treehouse.composeui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.LayoutDirection
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.composeui.CoveredBack
import dev.keliver.composeui.LocalBackCovered
import dev.keliver.composeui.deviceSettings
import dev.keliver.composeui.safeAreaInsets
import dev.keliver.treehouse.AppService
import dev.keliver.treehouse.DynamicContentWidgetFactory
import dev.keliver.treehouse.FrameObserver
import dev.keliver.treehouse.FrameTap
import dev.keliver.treehouse.GuestStateKeeper
import dev.keliver.treehouse.HostSignals
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.treehouse.KeliverGuestStateApi
import dev.keliver.treehouse.StateSnapshot
import dev.keliver.treehouse.TreehouseApp
import dev.keliver.treehouse.TreehouseContentSource
import dev.keliver.treehouse.TreehouseView
import dev.keliver.treehouse.TreehouseView.ReadyForContentChangeListener
import dev.keliver.treehouse.bindWhenReady
import dev.keliver.ui.Density
import dev.keliver.ui.LayoutDirection as RedwoodLayoutDirection
import dev.keliver.ui.Margin
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.Size
import dev.keliver.ui.UiConfiguration
import dev.keliver.ui.dp as redwoodDp
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.SavedStateRegistry
import dev.keliver.widget.WidgetSystem
import dev.keliver.widget.compose.BundledFiles
import dev.keliver.widget.compose.ComposeWidgetChildren
import dev.keliver.widget.compose.FrameListening
import dev.keliver.widget.compose.LocalBundledFiles
import dev.keliver.widget.compose.LocalContentShown
import dev.keliver.widget.compose.LocalFrameListening
import dev.keliver.widget.compose.ProvideHostInput
import dev.keliver.widget.compose.observeHostInput
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Shows [contentSource]'s content of [treehouseApp]. What its guest's screens save (`rememberSaveable`) is kept in the platform's own
 * saved state: on Android it survives a rotation and a process death. A host with sign-in provides [LocalGuestStateOwner].
 */
@Composable
public fun <A : AppService> TreehouseContent(
  treehouseApp: TreehouseApp<A>,
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  contentSource: TreehouseContentSource<A>,
  modifier: Modifier = Modifier,
  dynamicContentWidgetFactory: DynamicContentWidgetFactory<@Composable (Modifier) -> Unit> =
    EmptyDynamicContentWidgetFactory,
) {
  GatedTreehouseContent(
    treehouseApp = treehouseApp,
    widgetSystem = widgetSystem,
    contentSource = contentSource,
    backEnabled = true,
    modifier = modifier,
    dynamicContentWidgetFactory = dynamicContentWidgetFactory,
  )
}

/**
 * [TreehouseContent], with its guest's back handlers behind a gate. While [backEnabled] is false
 * every back callback this content's guest registers (a `BackHandler`, keliver-nav's) is registered
 * with the platform DISABLED: a back press goes past this content, to the content shown on top of
 * it or to the activity, and reaches no guest. When it turns true, each callback is enabled again
 * exactly when the guest has it enabled, in the order the guest registered them.
 *
 * Pass false for content composed hidden, beneath the content on show: an app loaded in the
 * background that replaces the one on show only once its first changes arrive (the host templates'
 * update swap), or, from NF5's (A), the live content beneath a cached first frame. Composed with
 * true it behaves exactly as the overload without [backEnabled].
 *
 * On iOS a guest's back is a swipe from the leading edge, and the gate holds for it in the same way:
 * while [backEnabled] is false the swipe is not this content's.
 */
@ExperimentalKeliverBackApi
@Composable
public fun <A : AppService> TreehouseContent(
  treehouseApp: TreehouseApp<A>,
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  contentSource: TreehouseContentSource<A>,
  backEnabled: Boolean,
  modifier: Modifier = Modifier,
  dynamicContentWidgetFactory: DynamicContentWidgetFactory<@Composable (Modifier) -> Unit> =
    EmptyDynamicContentWidgetFactory,
) {
  GatedTreehouseContent(
    treehouseApp = treehouseApp,
    widgetSystem = widgetSystem,
    contentSource = contentSource,
    backEnabled = backEnabled,
    modifier = modifier,
    dynamicContentWidgetFactory = dynamicContentWidgetFactory,
  )
}

/**
 * [TreehouseContent] with [backEnabled], and a [frameObserver] (NF5, `FrameRecorder` is one) fed from
 * this content's root while it may still be recorded as a cached first frame: the first touch, key or
 * focus calls `inputSeen()` (it consumes nothing), and, after the layout that follows a batch it saw
 * ready, `laidOut()`. A separate overload so that a host that records nothing never has to opt in to
 * the recorder's API (`KeliverFrameFoldApi`) to call [TreehouseContent].
 *
 * While the observer has not finished, the content's texts hook their layout for it (a
 * [LocalFrameListening] is provided); once it has, they let it go.
 */
@ExperimentalKeliverBackApi
@KeliverFrameFoldApi
@Composable
public fun <A : AppService> TreehouseContent(
  treehouseApp: TreehouseApp<A>,
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  contentSource: TreehouseContentSource<A>,
  backEnabled: Boolean,
  frameObserver: FrameObserver,
  modifier: Modifier = Modifier,
  dynamicContentWidgetFactory: DynamicContentWidgetFactory<@Composable (Modifier) -> Unit> =
    EmptyDynamicContentWidgetFactory,
) {
  GatedTreehouseContent(
    treehouseApp = treehouseApp,
    widgetSystem = widgetSystem,
    contentSource = contentSource,
    backEnabled = backEnabled,
    modifier = modifier,
    dynamicContentWidgetFactory = dynamicContentWidgetFactory,
    frameObserver = frameObserver,
  )
}

/**
 * The overload above with a [frameTap] as well (NF5 A4b): the content's binding calls it with every
 * batch the guest sends (before and after the host applies it) and passes the content's event sink
 * through it ([FrameTap.eventSink]), so a recorder's `RecordingFrameTap` sees every event a widget
 * sends, from a dialog or popup window and from an accessibility action too, and a [FrameHandOff]
 * sees the marker's `ready`. Either may be null. [frameObserver] is the recorder (it is also what
 * `RecordingFrameTap` wraps) and [frameTap] its tap, so a host wires both.
 */
@ExperimentalKeliverBackApi
@KeliverFrameFoldApi
@Composable
public fun <A : AppService> TreehouseContent(
  treehouseApp: TreehouseApp<A>,
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  contentSource: TreehouseContentSource<A>,
  backEnabled: Boolean,
  frameObserver: FrameObserver?,
  frameTap: FrameTap?,
  modifier: Modifier = Modifier,
  dynamicContentWidgetFactory: DynamicContentWidgetFactory<@Composable (Modifier) -> Unit> =
    EmptyDynamicContentWidgetFactory,
) {
  GatedTreehouseContent(
    treehouseApp = treehouseApp,
    widgetSystem = widgetSystem,
    contentSource = contentSource,
    backEnabled = backEnabled,
    modifier = modifier,
    dynamicContentWidgetFactory = dynamicContentWidgetFactory,
    frameObserver = frameObserver,
    frameTap = frameTap,
  )
}

/** Every overload: the content, its guest's back handlers registered through a [BackGate]. */
@Composable
private fun <A : AppService> GatedTreehouseContent(
  treehouseApp: TreehouseApp<A>,
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  contentSource: TreehouseContentSource<A>,
  backEnabled: Boolean,
  dynamicContentWidgetFactory: DynamicContentWidgetFactory<@Composable (Modifier) -> Unit>,
  modifier: Modifier = Modifier,
  frameObserver: FrameObserver? = null,
  frameTap: FrameTap? = null,
) {
  if (frameObserver != null) FrameLayoutWatch(frameObserver)
  // Texts hook their layout only while a recorder listens, and let it go when the recorder is done.
  // Snapshot state, so a text composed while listening recomposes without its hook when listening ends.
  val listeningOpen = remember(frameObserver) { mutableStateOf(true) }
  val listening = remember(frameObserver) {
    frameObserver?.let { observer ->
      // Before the content composes: the recorder refuses a frame with a text in it unless it was told.
      observer.listeningProvided()
      FrameListening { listeningOpen.value && !observer.finished }
    }
  }
  if (frameObserver != null && listening != null) {
    DisposableEffect(frameObserver, listening) {
      frameObserver.onFinished = {
        listeningOpen.value = false
        listening.releaseAll()
      }
      onDispose {
        frameObserver.onFinished = null
        listening.releaseAll()
      }
    }
  }
  val platformBackDispatcher = platformOnBackPressedDispatcher()
  // Not in covered content either: iOS has one back swipe for all apps in a window, so an app inside a covered screen shares it with
  // the screen on show.
  val takesBack = backEnabled && !LocalBackCovered.current
  // Created with the view below (one per widget system), so the view's guest always registers
  // through the gate this composition opens and closes.
  val onBackPressedDispatcher = remember(widgetSystem) { BackGate(platformBackDispatcher, open = takesBack) }
  SideEffect { onBackPressedDispatcher.open = takesBack }
  // Another one when content around this is covered or shown again (Android): the gate stays, so the guest does not start again.
  // Not in the SideEffect, and before the content: a widget's own handler (an open drawer's) is added again after it, above the guest's.
  DisposableEffect(onBackPressedDispatcher, platformBackDispatcher) {
    onBackPressedDispatcher.moveTo(platformBackDispatcher)
    onDispose {}
  }

  var measuredSize: Size? by remember { mutableStateOf(null) }
  val density = LocalDensity.current
  val settings = deviceSettings()
  val viewportSize = measuredSize ?: unmeasuredViewportSize()
  val uiConfiguration = UiConfiguration(
    darkMode = isSystemInDarkTheme(),
    safeAreaInsets = safeAreaInsets(),
    viewInsets = Margin.Zero,
    viewportSize = viewportSize,
    density = density.density.toDouble(),
    layoutDirection = when (LocalLayoutDirection.current) {
      LayoutDirection.Ltr -> RedwoodLayoutDirection.Ltr
      LayoutDirection.Rtl -> RedwoodLayoutDirection.Rtl
    },
    theme = LocalThemeSnapshot.current,
    fontScale = density.fontScale.toDouble(),
    languageTags = settings.languageTags,
    is24Hour = settings.is24Hour,
    motionDurationScale = settings.motionDurationScale,
  )
  // What the guest's screens save goes with the platform's own saved state, and comes back with it. Taken before the binding below starts a guest.
  val guestStateSaver = rememberGuestStateSaver(shown = backEnabled)
  // Read through updated state, not a key: a host that builds its tap inline (a new object when its
  // `live` lambda recomposes at the swap) must not unbind and rebind the content, which would restart the guest.
  val currentTap by rememberUpdatedState(frameTap)
  val treehouseView = remember(widgetSystem, frameTap != null) {
    object : TreehouseView<@Composable (Modifier) -> Unit> {
      override val frameTap: FrameTap? get() = currentTap

      override val guestState: GuestStateKeeper get() = guestStateSaver

      override val children: ComposeWidgetChildren = ComposeWidgetChildren()

      override val value: @Composable (Modifier) -> Unit = {
        children.Render()
      }

      override val dynamicContentWidgetFactory = dynamicContentWidgetFactory
      override val onBackPressedDispatcher = onBackPressedDispatcher
      override val uiConfiguration = MutableStateFlow(uiConfiguration)

      // TODO TreehouseView is a weird type and shouldn't extend from RedwoodView. The concept
      //  of this registry shouldn't exist for Treehouse / should be auto-wired via RedwoodContent.
      override val savedStateRegistry: SavedStateRegistry? get() = null
      override val widgetSystem = widgetSystem
      override val readyForContent = true
      override var readyForContentChangeListener: ReadyForContentChangeListener<@Composable (Modifier) -> Unit>? = null
      override var saveCallback: TreehouseView.SaveCallback? = null
      override val stateSnapshotId = StateSnapshot.Id(null)
    }
  }
  LaunchedEffect(treehouseView, uiConfiguration) {
    treehouseView.uiConfiguration.value = uiConfiguration
  }
  DisposableEffect(treehouseView, contentSource) {
    val closeable = contentSource.bindWhenReady(treehouseView, treehouseApp)
    onDispose {
      closeable.close()
    }
  }

  // NF5 B3b: the one observer of every pointer in this content, and the answer "a touch is down or a fling runs" it gives the
  // guest (through `treehouseApp.hostSignals`, which sends only while the guest asked) and the retained container.
  val signals = treehouseApp.hostSignals
  val bundledFiles = remember(treehouseApp) { BundledFiles { treehouseApp.bundledFile(it) } }
  // One source per content: several contents of one app are "active" while ANY of them is, and a content that leaves while
  // active tells `false` (ProvideHostInput) before it goes.
  val source = remember { Any() }
  ProvideHostInput(
    onChange = { signals.userInputActive(source, it) },
    onStillActive = { signals.refreshInputActive() },
    refreshEveryMillis = HostSignals.INPUT_REFRESH_EVERY.inWholeMilliseconds,
  ) { hostInput ->
    Box(
      modifier = (if (frameObserver != null) modifier.observeFrameInput(frameObserver) else modifier)
        .observeHostInput(hostInput)
        .cancelledByBackSwipe(platformBackDispatcher)
        .onSizeChanged { size ->
          // A measure with no width or no height (the guest has drawn nothing yet) is not the content's size.
          if (size.width > 0 && size.height > 0) {
            measuredSize = with(Density(density.density.toDouble())) {
              Size(size.width.toDp().value.redwoodDp, size.height.toDp().value.redwoodDp)
            }
          }
        },
    ) {
      // The host's widgets put nothing of their own into the platform's saved state. It never came back (each widget is composed under
      // its own identity, `ComposeWidgetChildren`), so it only grew with every rotation and held what a person typed, whoever came next.
      // What a screen keeps, its guest saves.
      CompositionLocalProvider(
        LocalFrameListening provides listening,
        LocalSaveableStateRegistry provides null,
        // The guest's own pictures (§61): a renderer is sent a hash and asks this app's guest for the bytes.
        LocalBundledFiles provides bundledFiles,
      ) {
        // The gate above holds the guest's handlers back; this one the platform's own in the host's widgets (Material's drawer).
        CoveredBack(covered = !backEnabled || !LocalContentShown.current) { treehouseView.value(Modifier) }
      }
    }
  }
}

@Composable
internal expect fun platformOnBackPressedDispatcher(): OnBackPressedDispatcher

/**
 * The viewport until the content has been measured: the window's size, so that a guest that starts before the first measure
 * does not read a size of 0. Null only where the platform does not know a size yet.
 */
@Composable
private fun unmeasuredViewportSize(): Size? {
  val container = LocalWindowInfo.current.containerSize
  if (container.width <= 0 || container.height <= 0) return platformScreenSize()
  val density = LocalDensity.current
  return with(Density(density.density.toDouble())) {
    Size(container.width.toDp().value.redwoodDp, container.height.toDp().value.redwoodDp)
  }
}

/** The screen's size where the window has none yet (iOS, before its first layout); null elsewhere. */
internal expect fun platformScreenSize(): Size?
