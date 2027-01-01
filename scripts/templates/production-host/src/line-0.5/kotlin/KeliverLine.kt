/*
 * What this host's Keliver line has that an older line's libraries do not: the 0.5 line. The
 * scaffolders (keliver-new-production-host.sh, keliver-new-ios-host.sh) copy the files of the app's
 * line (this one, HostFeatures.kt and the optional groups' groups/ files: pickers and overlays, in the
 * form their --pickers / --overlays flags choose; appRuntime.keliverVersion, keliver-runtime-line.sh), so every
 * other file of the host is the same Kotlin on every line. The Android and iOS hosts ship the same
 * file.
 */
@file:OptIn(
  ExperimentalKeliverBackApi::class,
  ExperimentalKeliverHostFeaturesApi::class,
  KeliverSchemaMismatchApi::class,
  KeliverFrameFoldApi::class,
  dev.keliver.widget.KeliverFrameWidgetApi::class, // LocalContentShown: the app beneath at an update swap is not shown
)

package @@PACKAGE@@

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.currentCompositeKeyHashCode
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.coil.composeui.ComposeUiKeliverComposeCoilWidgetFactory
import dev.keliver.compose.core.composeui.themeSnapshot
import dev.keliver.compose.root.composeui.keliverComposeWidgetSystem
import dev.keliver.compose.root.protocol.host.KeliverComposeFrameRules as Rules
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.treehouse.AppService
import dev.keliver.treehouse.CompositeFrameTap
import dev.keliver.treehouse.DynamicContentWidgetFactory
import dev.keliver.treehouse.EventListener
import dev.keliver.treehouse.KeliverSchemaMismatchApi
import dev.keliver.treehouse.FrameAccounts
import dev.keliver.treehouse.FrameKey
import dev.keliver.treehouse.FrameObserver
import dev.keliver.treehouse.FrameRead
import dev.keliver.treehouse.FrameRecorder
import dev.keliver.treehouse.FrameRecorderListener
import dev.keliver.treehouse.FrameRelease
import dev.keliver.treehouse.FrameStore
import dev.keliver.treehouse.FrameTap
import dev.keliver.treehouse.FrameWriteExecutor
import dev.keliver.treehouse.HiddenEntryPolicy
import dev.keliver.treehouse.HostSignals
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.treehouse.LateHostedWidgets
import dev.keliver.treehouse.RecordingFrameTap
import dev.keliver.treehouse.RecordingRules
import dev.keliver.treehouse.RetainedNavigation
import dev.keliver.treehouse.SchemaMismatch
import dev.keliver.treehouse.StateSnapshot
import dev.keliver.treehouse.StateStore
import dev.keliver.treehouse.StoredFrame
import dev.keliver.treehouse.TreehouseApp
import dev.keliver.treehouse.TreehouseContentSource
import dev.keliver.treehouse.composeui.CachedFrameContent
import dev.keliver.treehouse.composeui.FrameHandOff
import dev.keliver.treehouse.composeui.GuestStateOwner
import dev.keliver.treehouse.composeui.LocalGuestStateKey
import dev.keliver.treehouse.composeui.LocalGuestStateOwner
import dev.keliver.treehouse.composeui.LocalThemeSnapshot
import dev.keliver.treehouse.composeui.TreehouseContent
import dev.keliver.treehouse.composeui.readCachedFrameResult
import dev.keliver.treehouse.composeui.rememberBroughtBack
import dev.keliver.widget.WidgetSystem
import dev.keliver.widget.compose.LocalContentShown
import kotlin.concurrent.Volatile
import okio.ByteString.Companion.encodeUtf8
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The schemes a screen's link opens (`LocalUriHandler.current.openUri`, or a tapped link). The one list to edit: add your app's own
 * scheme here (or, on Android, teach ExternalLinkPolicy to open it). [KELIVER_REFUSED_SCHEMES] never open, listed here or not.
 */
internal val KELIVER_LINK_SCHEMES: Set<String> = setOf("https", "http", "tel", "mailto", "sms")

/** Never opened: they run code or read the app's own files. */
private val KELIVER_REFUSED_SCHEMES = setOf("javascript", "file", "content", "data")

private val SCHEME = Regex("[a-z][a-z0-9+.-]*")

/** Where a screen's link goes: opened, asked of the platform's ExternalLinkPolicy (Android; iOS has none), or refused. */
internal enum class KeliverLink { Open, AppPolicy, Refuse }

/** [url]'s scheme in lower case, or null when what stands before its first colon is not a scheme (then it may hold anything). */
internal fun keliverScheme(url: String): String? =
  url.trim().substringBefore(':', missingDelimiterValue = "").lowercase().takeIf { SCHEME.matches(it) }

internal fun keliverLink(url: String): KeliverLink {
  val scheme = keliverScheme(url)
  return when {
    scheme == null || scheme in KELIVER_REFUSED_SCHEMES -> KeliverLink.Refuse
    scheme in KELIVER_LINK_SCHEMES -> KeliverLink.Open
    // `intent:` and an app's own schemes: only through ExternalLinkPolicy, which refuses what it does not know.
    else -> KeliverLink.AppPolicy
  }
}

/** Whether a link that [handlers] (the packages that would open it) resolve to would open this app itself. */
internal fun keliverOpensThisApp(handlers: List<String?>, thisPackage: String): Boolean = thisPackage in handlers

/** Android: how a link of a listed scheme is opened: as a VIEW link, in the browser, or not at all. */
internal enum class KeliverLinkView { Resolve, Browser, Refuse }

/** A link that would open this app: an `https` or `http` one goes to the browser instead, any other is refused. */
internal fun keliverLinkView(scheme: String, handlers: List<String?>, thisPackage: String): KeliverLinkView = when {
  !keliverOpensThisApp(handlers, thisPackage) -> KeliverLinkView.Resolve
  scheme == "https" || scheme == "http" -> KeliverLinkView.Browser
  else -> KeliverLinkView.Refuse
}

/**
 * The `LocalUriHandler` around the guest: a link that is not opened throws `IllegalArgumentException` (the screen's command is
 * acknowledged as failed, and Compose's own link taps ignore it). This takes the place of ExternalLinkPolicy's "nothing else opens
 * links": a screen's links come through here. The message names the scheme only, never the link.
 *
 * [app] is the app's own `LocalUriHandler` around the Keliver content, or null when it has none (the platform's). It is asked
 * first and may only narrow: it sees the links of KELIVER_LINK_SCHEMES and no others (a refused scheme never reaches it), and
 * opens or refuses each one itself; with it, `intent:` and unlisted schemes are refused, as ExternalLinkPolicy would open them
 * past it.
 */
internal class KeliverUriHandler(
  private val app: UriHandler? = null,
  private val open: (url: String, route: KeliverLink) -> Boolean,
) : UriHandler {
  override fun openUri(uri: String) {
    val scheme = keliverScheme(uri)
    val route = keliverLink(uri)
    // The scheme in lower case: a platform's URL parser and a manifest's filter compare it as written.
    val url = if (scheme == null) uri else scheme + uri.trim().substring(scheme.length)
    val opened = when {
      route == KeliverLink.Refuse -> false
      app == null -> open(url, route)
      route == KeliverLink.Open -> try {
        true.also { app.openUri(url) }
      } catch (e: IllegalArgumentException) { // the app's own refusal, in its own words
        throw e
      } catch (_: Exception) { // whatever else it throws (no activity, an address too long) is a refusal, not a crash
        false
      }
      else -> false
    }
    if (!opened) {
      val reason = "keliver: link not opened: ${scheme?.let { "its $it: scheme is refused, or nothing opens it" } ?: "it has no scheme"}"
      println(reason)
      throw IllegalArgumentException(reason)
    }
  }
}

/** Whether this host owns the process's Coil singleton: true for the standalone host, false for an `--embed` host. */
private val OWNS_COIL_SINGLETON: Boolean = @@OWNS_COIL_SINGLETON@@

/** The Keliver line this host was scaffolded for. */
internal const val KELIVER_LINE = "0.5"

/**
 * The widget system the host renders with (MS4-32's seam): the generated root's (docs/MS4_PLAN.md,
 * MS4-32 slice 2): core's renderers, coil, and the optional groups the scaffolder shipped (pickers and
 * overlays: the groups/ files, each null without its flag), with the icons-core names. It carries no legacy
 * Keliver Material system (Q17 (iii)). The line's `dependencies` file names the libraries it comes
 * from; every other file of the host asks this function and [LINE_HOST_PROTOCOL_FACTORY], never a
 * widget library.
 *
 * The guest's images load through [imageLoader], the host's own from [lineImageLoader]; null is the process's
 * Coil singleton. The standalone host owns its process, so it also makes its one loader that singleton here
 * (the same instance on every call). An `--embed` host ([OWNS_COIL_SINGLETON] false, on Android and iOS)
 * never touches the singleton: it is the embedding app's (docs/DEVICE_HOST.md section 4, "Images"). Coil's
 * `setSafe` does not serve: it replaces a factory that was set before it and wins over the `Application`'s.
 */
internal fun lineWidgetSystem(imageLoader: ImageLoader?): WidgetSystem<@Composable (Modifier) -> Unit> {
  if (OWNS_COIL_SINGLETON && imageLoader != null) SingletonImageLoader.setUnsafe(imageLoader)
  return keliverComposeWidgetSystem(
    coil = ComposeUiKeliverComposeCoilWidgetFactory(imageLoader),
    material3Pickers = pickersFactory(),
    material3Overlays = overlaysFactory(),
  )
}

/**
 * The loader of the guest's images: the host's [own], without the embedding app's interceptors, headers and
 * cookies, and with Keliver's limits. Null, which is the app's Coil singleton, only in an `--embed` host
 * whose app set [shareAppImageLoader]; a standalone host has no app to share with, so the setting does
 * nothing there. [own] is told whether an app's loader lives beside it, for the size of its memory cache.
 */
internal fun lineImageLoader(shareAppImageLoader: Boolean, own: (besideAppLoader: Boolean) -> ImageLoader): ImageLoader? = when {
  OWNS_COIL_SINGLETON -> own(false)
  shareAppImageLoader -> null
  else -> own(true)
}

/**
 * The host's loader of the guest's images ([lineImageLoader]), which keeps the image origins [origins]
 * (GuestImageOrigins.kt; null: any address) whether it is the process's only loader or one beside an
 * app's. An `--embed` app that shares its own loader ([shareAppImageLoader]) gets no list: the guest's
 * images then go through the app's loader, its interceptors and its cache, and the host says so once in
 * [log]. The host's HostHttp keeps its request policy either way.
 */
internal fun lineGuestImageLoader(
  context: PlatformContext,
  shareAppImageLoader: Boolean,
  origins: Set<String>?,
  debug: Boolean,
  log: (String) -> Unit,
): ImageLoader? {
  if (!OWNS_COIL_SINGLETON && shareAppImageLoader && origins != null) {
    log(
      "shareAppImageLoader is on: the guest's images go through the app's own image loader, so the guest image origins " +
        "($IMAGE_ORIGINS_SETTING) do not hold for them; the request policy still holds for HostHttp",
    )
  }
  return lineImageLoader(shareAppImageLoader) { beside -> guestImageLoaderFor(context, beside, origins, debug, log) }
}

/**
 * Keliver's guest image loader with [origins] as its `allowedImageOrigins`, which writes the host's
 * line ([ImageOriginRefusals]) the first time an image is refused for its origin and, with [debug], one for each
 * address that fails otherwise ([ImageFailures]). Coil has no `onError` for a cancelled request. [additional] is for tests.
 */
internal fun guestImageLoaderFor(
  context: PlatformContext,
  besideAppLoader: Boolean,
  origins: Set<String>?,
  debug: Boolean,
  log: (String) -> Unit,
  additional: ImageLoader.Builder.() -> Unit = {},
): ImageLoader = dev.keliver.image.KeliverImage.guestImageLoader(context, besideAppLoader = besideAppLoader, allowedImageOrigins = origins) {
  eventListener(
    object : coil3.EventListener() {
      override fun onError(request: ImageRequest, result: ErrorResult) {
        val address = request.data.toString()
        val line = if (isOutsideImageOrigins(result.throwable.message)) {
          ImageOriginRefusals.line(address, debug)
        } else {
          ImageFailures.line(address, result.throwable, debug)
        }
        line?.let(log)
      }
    },
  )
  additional()
}

/**
 * The iOS host's guest image loader (Keliver.imageLoader): [make] runs when the first screen asks for [loader], so the loader reads
 * the settings (requestPolicy, imageOrigins, shareAppImageLoader) as they are at that screen, whatever was called before it. A wipe
 * ([clear]) never makes it. Before it exists, [clear] empties the disk cache through a loader from [makeForClearing], then shuts that
 * loader down. Coil 3 gives every loader built this way the same disk cache of the process: Coil's singleton, or the library's one
 * beside an app's loader. So no second cache opens on the directory, and shutdown() leaves that cache open. No memory cache holds a
 * guest's image before the loader exists. (An Android host's loader reads a config fixed when the host is made: it has no such order.)
 */
internal class GuestImageLoaderSlot(private val make: () -> ImageLoader?, private val makeForClearing: () -> ImageLoader?) {
  @kotlin.concurrent.Volatile
  var made: Boolean = false
    private set

  val loader: ImageLoader? by lazy {
    made = true
    make()
  }

  /** Deletes the guests' images, memory and disk; an app's shared loader (a null one) is the app's to clear. */
  fun clear() {
    if (made) {
      loader?.run {
        memoryCache?.clear()
        diskCache?.clear()
      }
    } else {
      makeForClearing()?.run {
        diskCache?.clear()
        shutdown()
      }
      // The first screen may have made the loader meanwhile and read an old image before the disk was cleared.
      if (made) loader?.memoryCache?.clear()
    }
  }
}

/** The protocol the host speaks to the guest's widgets: the generated root's, every group's. */
internal val LINE_HOST_PROTOCOL_FACTORY = KeliverComposeHostProtocol.Factory

/** What a guest hands over to the next code of the same start (an update in place), in memory; `wipeGuestData()` clears it. */
internal class GuestStates : StateStore {
  private val turn = Mutex()
  private val states = HashMap<String, StateSnapshot>()

  override suspend fun put(id: String, value: StateSnapshot): Unit = turn.withLock { states[id] = value }

  override suspend fun get(id: String): StateSnapshot? = turn.withLock { states[id] }

  suspend fun clear(): Unit = turn.withLock { states.clear() }
}

/**
 * The host's Treehouse spec: it hands the guest the host features this host implements (this line's HostFeatures.kt), the HTTP
 * service's only when [httpBound] says that `bindServices` binds it.
 */
internal abstract class KeliverSpec<A : AppService>(private val httpBound: Boolean) : TreehouseApp.Spec<A>() {
  override val hostFeatures: Set<String>
    get() = HostFeatures.declaredWith(httpBound)
}

/**
 * The base of the host's code-load listener (KeliverHost.kt, MainViewController.kt). Treehouse
 * names each schema mismatch of the bundle a load runs once (an unknown widget, modifier, property,
 * children or event tag: `EventListener.schemaMismatch`, MS4-04), and this hands it to
 * [onSchemaMismatch] while this line's HostFeatures.kt declares schema-mismatch reports
 * (`KeliverHostFeatures.SCHEMA_MISMATCH_REPORTS_1`). Without the declaration, an unknown tag is
 * ignored silently, as on the 0.4 line.
 */
internal abstract class KeliverEventListener : EventListener() {
  /** One schema mismatch, once per tag for this load: [detail] names it by kind and tags only (`unknown widget 12`). */
  open fun onSchemaMismatch(detail: String) {}

  final override fun schemaMismatch(mismatch: SchemaMismatch) {
    if (KeliverHostFeatures.SCHEMA_MISMATCH_REPORTS_1 in HostFeatures.implemented) onSchemaMismatch(mismatch.toString())
  }
}

/**
 * Treehouse's content. [backEnabled] false: no back press reaches this content's guest (NF5 H0);
 * its back handlers are registered with the platform disabled, so a press goes to the content on
 * top of it, or to the activity. For content composed hidden, beneath the content on show.
 *
 * NF5 A5: with [HostFeatures.cachedFrames] on and the app's [KeliverCachedFrames] installed, the content on
 * show (not a hidden one) is drawn under a cached first frame and records the next start's ([CachedFirstFrame]).
 * Off (as shipped) it is the live content alone, as before.
 */
@Composable
internal fun <A : AppService> KeliverTreehouseContent(
  treehouseApp: TreehouseApp<A>,
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  contentSource: TreehouseContentSource<A>,
  modifier: Modifier,
  dynamicContentWidgetFactory: DynamicContentWidgetFactory<@Composable (Modifier) -> Unit>,
  backEnabled: Boolean,
  /** The screen's encoded `KeliverRoute` (its first frame is its own, 5.1); the 0.5 line's screen passes it. */
  route: String? = null,
  /** Which of the activity's screens this is, for its saved state ([screenStateKey]); null: by their order. */
  stateKey: String? = null,
) {
  val frames = if (HostFeatures.cachedFrames && backEnabled) KeliverCachedFrames.installed else null
  // NF5 B3b: the content on show tells its guest the app is in front or not and when the system warns about memory (a touch is
  // observed by TreehouseContent itself). Content composed hidden beneath does not: it is not the one the user sees.
  if (backEnabled) KeliverHostSignals(treehouseApp.hostSignals)
  // Whose state the content saves with the activity (rememberSaveable, the back stack): this person's, on this route.
  val stateOwner = remember(route) { { KeliverCachedFrames.stateOwner(route) } }
  // MS4-14b: the Material 3 theme is around both the live content and the cached first frame, so each draws, and the guest
  // reads, the same light or dark scheme. KeliverTheme's page Surface DOES take part in layout: it fills the space it is given
  // (whatever the content's own modifier), paints the scheme's background and takes the pointer input that reaches it (as a
  // Material 3 Surface does). Intended: every caller gives this content the whole screen (a fillMaxSize Box), and a hidden app's
  // Surface lies beneath the front app's. The cached-frame hand-off inside is as it was.
  KeliverTheme {
    CompositionLocalProvider(LocalGuestStateOwner provides stateOwner, LocalGuestStateKey provides stateKey) {
      KeliverLinks {
        if (frames == null) {
          LiveTreehouseContent(treehouseApp, widgetSystem, contentSource, modifier, dynamicContentWidgetFactory, backEnabled, null, null)
        } else {
          CachedFirstFrame(frames, widgetSystem, modifier, route) { gate, observer, tap ->
            LiveTreehouseContent(treehouseApp, widgetSystem, contentSource, modifier, dynamicContentWidgetFactory, gate, observer, tap)
          }
        }
      }
    }
  }
}

/**
 * A screen's content across an update swap, for a person who uses a screen reader. [front] is the app on show; [back], when
 * there is one, is composed beneath it, hidden, until its first changes arrive and the screen makes it the front
 * (KeliverScreen.kt, MainViewController.kt). At that swap every node the reader knew is gone, so once the screen has shown
 * another app, the new content is announced and the reader's position goes to it: on Android by a pane title on it
 * ([platformSwapPaneTitle]), on iOS by `.screenChanged` ([platformScreenChanged], while the screen is shown). The first app
 * of a screen is not announced: opening the screen already was.
 *
 * The app beneath reads [LocalContentShown] as false, as a tree under a saved frame does: it refuses focus, so the focus
 * and keyboard commands it sends wait for the swap instead of being lost.
 */
@Composable
internal fun <A : Any> KeliverSwapContent(front: A, back: A?, content: @Composable (app: A, hidden: Boolean) -> Unit) {
  // Counts the fronts this screen has had, and keeps no reference to an app that went.
  val fronts = remember { intArrayOf(0) }
  val replaced = remember(front) { ++fronts[0] > 1 }
  val title = if (replaced) platformSwapPaneTitle() else null
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  LaunchedEffect(front) {
    if (replaced) {
      withFrameNanos { } // posted once the new content is in the tree
      if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) platformScreenChanged()
    }
  }
  // Drawn in this order: the new app (when there is one) beneath, the front one on top.
  for (app in listOfNotNull(back, front)) {
    key(app) {
      val pane = if (app === front && title != null) {
        Modifier.semantics {
          paneTitle = title
          isTraversalGroup = true
        }
      } else {
        Modifier
      }
      Box(Modifier.fillMaxSize().then(pane)) {
        // Always provided (a wrapper that came and went would rebuild the content); "not shown" from outside stays.
        CompositionLocalProvider(LocalContentShown provides (LocalContentShown.current && app !== back)) {
          content(app, app === back)
        }
      }
    }
  }
}

/**
 * The caller's place in the app's own composition, the same in every process (it is what `rememberSaveable` finds its values by). Read it
 * above any `key(…)` of an object. An app that shows two screens in one activity gets each its own state back, in whatever order it
 * composes them.
 */
@Composable
internal fun screenStateKey(): String = currentCompositeKeyHashCode.toString(36)

/**
 * The guest's links (design §45.8) around [content], the live content and a cached frame alike: KELIVER_LINK_SCHEMES open,
 * everything else is refused. A `LocalUriHandler` the app set around this is asked first; the platform's own is not one.
 * Keliver puts this handler back in every window.
 */
@Composable
private fun KeliverLinks(content: @Composable () -> Unit) {
  val openLink = rememberPlatformLinkOpener()
  val ambient = LocalUriHandler.current
  val links = remember(openLink, ambient) { KeliverUriHandler(ambient.takeUnless(::isPlatformUriHandler), openLink) }
  CompositionLocalProvider(LocalUriHandler provides links, content = content)
}

/**
 * NF5 B3b (docs/nf5-b2/DESIGN.md 3.4): what this host tells the guest, with the touch that `TreehouseContent` observes. Front and
 * background come from the lifecycle this host already observes (the activity's or the view controller's: STARTED is in front,
 * STOPPED is not); memory comes from the platform ([PlatformMemorySignals]). [signals] sends only while the guest asked for them
 * (HostFeatures.kt declares `keliver.hostSignals@1` because all three are fed here), and only on a change.
 */
@Composable
private fun KeliverHostSignals(signals: HostSignals) {
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  DisposableEffect(signals, lifecycle) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_START) {
        signals.appInFront(true)
      } else if (event == Lifecycle.Event.ON_STOP) {
        signals.appInFront(false)
      }
    }
    lifecycle.addObserver(observer)
    onDispose { lifecycle.removeObserver(observer) }
  }
  // iOS: UIKit's own enter-background and enter-foreground too (once per transition; appInFront sends only a change), so the guest
  // learns of the background whichever lifecycle the hosted view controller reports. Nothing on Android.
  PlatformAppBackground(onBackground = { signals.appInFront(false) }, onForeground = { signals.appInFront(true) })
  PlatformMemorySignals(signals)
}

/**
 * Dynamic colour (the palette Android 12+ derives from the wallpaper): OFF by default. The one-line switch: set this
 * to true. It has no effect on iOS or before Android 12 (the light or dark scheme below applies there).
 */
private const val DYNAMIC_COLOR: Boolean = false

/**
 * What the host draws of its own: the loading and unavailable screens, and the page behind a guest until (and unless) the guest paints
 * it. `system` (the default) follows the phone's light or dark setting; `light` and `dark` do not; a colour (`#RRGGBB`) is the page's
 * background, with the scheme that is readable on it. It is the host's setting alone: a guest's `isSystemInDarkTheme()` stays the phone's.
 */
internal class KeliverLook private constructor(
  /** Null: as the phone's setting. */
  val dark: Boolean?,
  /** Null: the scheme's own. */
  val background: Color?,
) {
  companion object {
    val System: KeliverLook = KeliverLook(null, null)
    private val COLOUR = Regex("#[0-9a-fA-F]{6}")

    /** [name] as the host's settings write it; empty is `system`. */
    fun of(name: String): KeliverLook = when {
      name.isEmpty() || name == "system" -> System
      name == "light" -> KeliverLook(dark = false, background = null)
      name == "dark" -> KeliverLook(dark = true, background = null)
      COLOUR.matches(name) -> Color(0xFF000000 or name.drop(1).toLong(16)).let { KeliverLook(dark = it.luminance() <= LIGHT, background = it) }
      else -> throw IllegalArgumentException("the host's look must be system, light, dark or a colour as #RRGGBB (got '$name')")
    }
  }
}

internal val LocalKeliverLook = staticCompositionLocalOf { KeliverLook.System }

@Composable
internal fun KeliverLook.isDark(): Boolean = dark ?: isSystemInDarkTheme()

/** The colours of this look: Material 3's light or dark scheme, or the platform's dynamic one when [DYNAMIC_COLOR] is on. */
@Composable
internal fun KeliverLook.colorScheme(): ColorScheme {
  val dark = isDark()
  val scheme = (if (DYNAMIC_COLOR) platformDynamicColorScheme(dark) else null)
    ?: if (dark) darkColorScheme() else lightColorScheme()
  return if (background == null) scheme else scheme.copy(background = background, surface = background)
}

/**
 * What the guest on show says about the system bars ([WithGuestBars], GuestBarsGroup.kt): whether their icons are to be dark, and its
 * page's background. Null where it says nothing.
 */
internal class GuestBars(val darkStatusIcons: Boolean?, val darkNavigationIcons: Boolean?, val background: Color?)

/** Which system bars a Keliver screen lies under: an embedded one below the app's own toolbar has no say in the status bar's icons. */
internal data class BarsUnder(val status: Boolean, val navigation: Boolean)

/**
 * The bars [page] lies under, in a window of [width] by [height] whose status bar is [statusTop] high: those it has more than half of. Of
 * [navigation] the left, right and bottom are how far the navigation bar reaches in from that side.
 */
internal fun barsUnder(page: Rect, width: Int, height: Int, statusTop: Int, navigation: Rect): BarsUnder {
  val across = minOf(page.right, width.toFloat()) - maxOf(page.left, 0f) > width / 2f
  val down = minOf(page.bottom, height.toFloat()) - maxOf(page.top, 0f) > height / 2f
  return BarsUnder(
    status = across && page.top < statusTop && page.bottom > 0f,
    navigation = (across && navigation.bottom > 0f && page.bottom > height - navigation.bottom && page.top < height) ||
      (down && navigation.right > 0f && page.right > width - navigation.right) ||
      (down && navigation.left > 0f && page.left < navigation.left),
  )
}

/**
 * One Keliver screen, whatever it shows (loading, unavailable, a cached frame, a guest): its [look], and the system bars' icons. Those
 * are what the guest on show asks for (`SystemBarIcons`), else dark on its own theme's light background and light on a dark one, else
 * (no guest yet, or one without a theme) what suits [look]. [barIcons] false: the app sets the icons, and Keliver leaves them alone.
 */
@Composable
internal fun KeliverPage(look: KeliverLook, barIcons: Boolean = true, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
  WithGuestBars { guest ->
    val whereItLies = platformBarsUnder()
    var place by remember { mutableStateOf<Rect?>(null) }
    val under by remember(whereItLies) { derivedStateOf { whereItLies(place) } }
    val scheme = look.colorScheme()
    val background = guest.background ?: scheme.background
    val text = if (background == scheme.background) scheme.onBackground else readableOn(background)
    PlatformSystemBars(
      darkStatusIcons = (guest.darkStatusIcons ?: !look.isDark()).takeIf { barIcons && under.status },
      darkNavigationIcons = (guest.darkNavigationIcons ?: !look.isDark()).takeIf { barIcons && under.navigation },
      background = background,
    )
    Box(
      modifier.background(background).onGloballyPositioned { place = Rect(it.positionInWindow(), it.size.toSize()) },
      propagateMinConstraints = true,
    ) {
      CompositionLocalProvider(LocalKeliverLook provides look, LocalPageColors provides PageColors(background, text), content = content)
    }
  }
}

/** What a [KeliverPage] shows behind everything, and the colour of plain text on it. */
internal data class PageColors(val background: Color, val text: Color)

/** Null: not in a [KeliverPage]. */
internal val LocalPageColors = compositionLocalOf<PageColors?> { null }

/** Where black and white text have the same contrast on a background (WCAG): a background above it is a light one. */
private const val LIGHT = 0.179f

private fun readableOn(background: Color): Color =
  (if (background.luminance() > LIGHT) lightColorScheme() else darkColorScheme()).onBackground

/**
 * Whose icons a window's system bar shows: the app's until a Keliver screen lies under the bar, then the newest such screen's, and the
 * app's again once the last one left. What the app itself sets meanwhile stays only when it differs from what Keliver set: the same value
 * cannot be told apart, and then the value from before comes back. So does one from before a change of the phone's light or dark setting
 * that did not make the activity anew. An app that sets the icons itself while a Keliver screen is on show turns Keliver's off
 * (`systemBarIcons = false`). One object for each bar; main thread only. [W] is the platform's window (a test has its own).
 */
internal class BarIconsLoan<W : Any>(private val isDark: (W) -> Boolean, private val setDark: (W, Boolean) -> Unit) {
  private class Loan(val before: Boolean, var set: Boolean) {
    val asked = LinkedHashMap<Any, Boolean>()
  }

  private val loans = LinkedHashMap<W, Loan>()

  /** [screen] in [window] wants [dark] icons; null: it has no say now (it left, or does not lie under the bar). */
  fun say(window: W, screen: Any, dark: Boolean?) {
    val loan = loans[window] ?: if (dark == null) return else isDark(window).let { Loan(it, it) }.also { loans[window] = it }
    if (dark == null) loan.asked.remove(screen) else loan.asked[screen] = dark
    val wanted = loan.asked.values.lastOrNull()
    if (wanted == null) {
      loans.remove(window)
      if (isDark(window) == loan.set) setDark(window, loan.before)
    } else if (wanted != loan.set) {
      loan.set = wanted
      setDark(window, wanted)
    }
  }
}

/**
 * The host's Material 3 theme (MS4-14b): the [KeliverLook]'s light or dark colour scheme (the phone's setting, unless the host's
 * settings say otherwise). [themeSnapshot] (MS4-14) reads this theme, so a guest's theme reads and every rendered reference follow the
 * switch together. An app that wants its own colours edits [colorScheme] above, and its own typography or shapes here.
 */
@Composable
internal fun KeliverTheme(content: @Composable () -> Unit) {
  // Content shown outside a KeliverPage (the development host's) is a page of its own.
  val page = LocalPageColors.current
  if (page == null) return KeliverPage(LocalKeliverLook.current) { KeliverTheme(content) }
  MaterialTheme(colorScheme = LocalKeliverLook.current.colorScheme()) {
    // The page: the background of the guest's own theme, or this scheme's when the guest has none, and text that is readable on it. It
    // fills what the content is given, and is opaque: during an update swap the new app is beneath it.
    Surface(modifier = Modifier.fillMaxSize(), color = page.background, contentColor = page.text, content = content)
  }
}

@Composable
private fun <A : AppService> LiveTreehouseContent(
  treehouseApp: TreehouseApp<A>,
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  contentSource: TreehouseContentSource<A>,
  modifier: Modifier,
  dynamicContentWidgetFactory: DynamicContentWidgetFactory<@Composable (Modifier) -> Unit>,
  backEnabled: Boolean,
  frameObserver: FrameObserver?,
  frameTap: FrameTap?,
) {
  // MS4-14: the host's theme as numbers for a guest that reads a theme value; the content sends it in its UiConfiguration.
  CompositionLocalProvider(LocalThemeSnapshot provides themeSnapshot()) {
    // NF5 B4f: the reveal's host half (KeliverReveal.kt): the container's counts, the platform's back for a reveal, and the
    // screen reader told once a revealed screen is drawn. Nothing reveals until an app marks a row.
    KeliverRevealHost(backEnabled) {
      TreehouseContent(
        treehouseApp = treehouseApp,
        widgetSystem = widgetSystem,
        contentSource = contentSource,
        modifier = modifier,
        dynamicContentWidgetFactory = dynamicContentWidgetFactory,
        backEnabled = backEnabled,
        frameObserver = frameObserver,
        frameTap = frameTap,
      )
    }
  }
}

/** This start's mode (`StartChoice.mode`, StartPolicy.kt), as the cached first frame's start table reads it (docs/SHOW_BEFORE_COMPUTE.md 2.8). */
internal enum class FrameStartMode { CacheFirst, Parallel, NetworkFirst }

/**
 * `StartChoice.mode`'s [wireName][String] (StartPolicy.kt's `KeliverStartPolicy.wireName`) as the start table reads it; null for a name
 * this table does not know, which is no frame (never a guess).
 */
internal fun frameStartModeOf(wireName: String): FrameStartMode? = when (wireName) {
  "cache-first" -> FrameStartMode.CacheFirst
  "parallel" -> FrameStartMode.Parallel
  "network-first" -> FrameStartMode.NetworkFirst
  else -> null
}

/** What the start's lookup has said (2.8): nothing yet, the cached release confirmed (`SHOW_CACHED`), another release named (`LOAD_NAMED`), or failed. */
internal sealed interface FrameLookup {
  data object Pending : FrameLookup

  /** `SHOW_CACHED`: the cached release is the newest. */
  data object Confirmed : FrameLookup

  /** The lookup failed: the cached release shows (the host's `lookup failed` start). */
  data object Failed : FrameLookup

  /** `LOAD_NAMED`: the lookup named another release, with this manifest sha256. */
  data class Named(val manifestSha256: String) : FrameLookup
}

/**
 * The start table (2.8, decision 8's option (c)): whether the frame recorded for [frame] may be drawn now.
 *
 * - `cache-first`: at once, if its identity equals the cached release's recorded identity ([cached]).
 * - `parallel`: option (c), since A-2b missed on the A12: at once, with the same identity check, and the frame goes the moment
 *   the lookup names another release ([FrameLookup.Named]; the caller ends the hand-off), so nothing of that release is
 *   drawn while the frame is up.
 * - `network-first` (configured, or chosen after a crash rollback, a newer release seen, or no lookup yet): only once the
 *   lookup has named a manifest whose sha256 is the frame's; never otherwise.
 *
 * No recorded identity ([cached] null) is no frame.
 */
internal fun frameMayShow(mode: FrameStartMode, lookup: FrameLookup, frame: FrameRelease, cached: FrameRelease?): Boolean = when (mode) {
  FrameStartMode.CacheFirst -> cached != null && cached == frame
  FrameStartMode.Parallel -> cached != null && cached == frame && lookup !is FrameLookup.Named
  FrameStartMode.NetworkFirst -> lookup is FrameLookup.Named && lookup.manifestSha256 == frame.manifestSha256
}

/**
 * Whether the start table (2.8) can still allow the frame recorded for [cached] in this start: false once it has ruled the frame out
 * for good, so no hand-off (which hides the live content) is begun for a frame that will never show. `cache-first` and `parallel` can
 * (until `parallel`'s lookup names another release); `network-first` only while the lookup is pending or names the frame's own manifest.
 */
internal fun frameCanShow(mode: FrameStartMode, lookup: FrameLookup, cached: FrameRelease?): Boolean = cached != null && when (mode) {
  FrameStartMode.CacheFirst -> true
  FrameStartMode.Parallel -> lookup !is FrameLookup.Named
  FrameStartMode.NetworkFirst -> lookup is FrameLookup.Pending || (lookup is FrameLookup.Named && lookup.manifestSha256 == cached.manifestSha256)
}

/** The app's own components' names by wire tag (key 100): empty here; the app-components scaffolder replaces this line with the app's. */
internal fun appComponentNames(): Map<Int, String> = emptyMap()

/**
 * The recorder's rules from the generated root's `KeliverComposeFrameRules` (docs/SHOW_BEFORE_COMPUTE.md, "The product
 * groups' rules"): core, coil, the values lock and icons-core, and the pickers and overlays groups the root includes.
 * A host that did not ship a group (the scaffolder's --pickers / --overlays) never receives its tags: it declares no level
 * for it, so a bundle that needs the group is refused, and a frame that somehow named one is discarded by
 * `CachedFrameContent` (an unknown tag), never drawn.
 */
internal fun lineRecordingRules(): RecordingRules = RecordingRules(
  replayableWidgets = Rules.replayableWidgets,
  replayableModifiers = Rules.replayableModifiers,
  atOriginWidgets = Rules.atOriginWidgets,
  atOriginModifiers = Rules.atOriginModifiers,
  blockingWidgetProperties = Rules.blockingWidgetProperties,
  blockingModifierProperties = Rules.blockingModifierProperties,
  textWidgetProperties = Rules.textWidgetProperties,
  textModifierProperties = Rules.textModifierProperties,
  neverCachedWidgetProperties = Rules.neverCachedWidgetProperties,
  neverCachedModifierProperties = Rules.neverCachedModifierProperties,
  urlWidgetProperties = Rules.urlWidgetProperties,
  urlModifierProperties = Rules.urlModifierProperties,
  positionKeyWidgetProperties = Rules.positionKeyWidgetProperties,
  positionKeyModifierProperties = Rules.positionKeyModifierProperties,
  knownWidgetProperties = Rules.knownWidgetProperties,
  knownModifierProperties = Rules.knownModifierProperties,
  textPathWidgetProperties = Rules.textPathWidgetProperties,
  textPathModifierProperties = Rules.textPathModifierProperties,
  reportEvents = Rules.reportEvents,
  reportModifierHandles = Rules.reportModifierHandles,
  widgetLayers = Rules.widgetLayers,
  modifierLayers = Rules.modifierLayers,
  // The app's own components are not in the root's rules (their tags are the app's: key 100): `appComponentNames()`, which
  // keliver-app-components.py fills from the app's lock files, names them in a debug skip line. Words only; nothing decides on them.
  notReplayableWidgetNames = Rules.notReplayableWidgetNames + appComponentNames(),
  notReplayableModifierNames = Rules.notReplayableModifierNames,
)

/**
 * What the cached first frame needs from the app's host, installed once per process ([KeliverCachedFrames.install]).
 * Everything here is supplied by the platform half of the host (it creates the store, knows the release and this start's
 * mode); the common code in this file only combines them.
 */
internal class CachedFrameWiring(
  /** `androidFrameStore(context)` or `iosFrameStore(…)`, already opened with the app's accounts ([FrameAccounts]). */
  val store: FrameStore,
  /** One name per Keliver host (the bundle channel's cache name); frames of other names are never read. */
  val cacheName: String,
  /** The frame's key for a release: the engine, the guest's widget version, the schema's tag-lock hash, the route, configuration and variant (5.1). */
  val keyFor: (FrameRelease) -> FrameKey,
  /** The release the cached bundle was last loaded as (the last good record, H0), or null when none is recorded (no frame). */
  val cachedRelease: () -> FrameRelease?,
  /** Whether the content is on screen to the user (2.3), from the activity's or scene's lifecycle. */
  val contentVisible: () -> Boolean = { true },
  /** The telemetry hook: a fixed word per event (`hit`, `miss:<reason>`, `handOff:<reason>`, `written:<bytes>`, `skipped:<reason>`), never content. */
  val report: (String) -> Unit = {},
  val rules: RecordingRules = lineRecordingRules(),
  /** Where the encode and the store write run: off the main thread (a tests' host passes `FrameWriteExecutor.Inline`). */
  val writer: FrameWriteExecutor = BackgroundWriter,
  /** The clock of the hand-off's limits (monotonic milliseconds); a test injects its own. */
  val nowMillis: () -> Long = frameMonotonicMillis(),
) {
  /**
   * The session counter: raised by [KeliverCachedFrames.session] BEFORE anything else it does (the store's deletion, the mode's clearing) whenever
   * the account is first told or changes. A recorder captures it when it is made; it records and writes only while it is unchanged
   * (the ready edge, the frame's capture, the writer, the store's own write), and a frame read under one value is not drawn under another.
   * Any thread.
   */
  @Volatile var sessionEpoch: Long = 0
    private set

  /** The account is about to be told or changed: everything captured under the old value is another user's from here on. */
  fun sessionChanging() {
    sessionEpoch += 1
  }

  /**
   * The one question the recorder, the store's write and the read of a frame ask: may something captured when the counter was [epoch]
   * still be saved or shown? No once the user changed under a running guest ([KeliverCachedFrames.savedFramesOff]: until the guest starts
   * again), and, as a second line, not if the counter moved since. Any thread.
   */
  fun frameAllowed(epoch: Long): Boolean = !KeliverCachedFrames.savedFramesOff && sessionEpoch == epoch

  /** This start's mode and what its lookup said; set by the host as they happen (main thread). */
  var startMode: FrameStartMode? by mutableStateOf(null)
  var lookup: FrameLookup by mutableStateOf(FrameLookup.Pending)

  /** What `codeLoadSuccess` loaded (the manifest it verified, not preferences): the recorder's key, and the frame's last check (2.8). */
  var loadedRelease: FrameRelease? by mutableStateOf(null)

  /** The code of this start failed to load or crashed ([KeliverCachedFrames.loadFailed]): a frame goes, and today's unavailable shows (2.7). */
  var stopped: Boolean by mutableStateOf(false)

  /** The frame left the loading screen by its own limit or a mismatch: the screen of the running app draws no frame either (one frame per start). */
  var endedWhileLoading: Boolean by mutableStateOf(false)

  /** The platform brought this start's screen back (after a process death), as its loading screen saw: the running app's screen draws and records no frame. */
  var broughtBackWhileLoading: Boolean = false

  /**
   * When the frame was first drawn in this start (monotonic milliseconds; null: not yet), so its limit (2.7) runs once from there across
   * the loading screen and the running screen, never twice. Main thread.
   */
  var frameShownMillis: Long? = null
    private set

  /**
   * The frame's composition is committed (the loading screen's or the running screen's; called from a `SideEffect`, after the change is
   * applied and before the draw): the first call of a start stamps the time and reports `shown`.
   */
  fun frameShown() = guarded("shown", Unit) {
    if (frameShownMillis == null) {
      frameShownMillis = nowMillis()
      report("shown")
    }
  }

  /** What is left of the one frame limit, from the frame's first draw (all of it before any frame was drawn). */
  fun frameLimitLeftMillis(): Long {
    val shown = frameShownMillis ?: return LINE_FRAME_LIMIT_MILLIS
    return (LINE_FRAME_LIMIT_MILLIS - (nowMillis() - shown)).coerceAtLeast(0)
  }

  // Replaced, never changed in place: the host's start (any thread) clears it while a composition (main) fills it.
  @Volatile private var storedFrames: Map<String, StoredFrame?> = emptyMap()

  /**
   * The stored frame of [route] for the cached release, read once per start (the loading screen and the running app's screen share it).
   * A read that fails is no frame. Main thread.
   */
  fun storedFor(route: String?): StoredFrame? {
    val name = route ?: ""
    val epoch = sessionEpoch
    if (!frameAllowed(epoch)) return null
    if (storedFrames.containsKey(name)) return storedFrames[name]
    val frame = guarded("read", null) {
      val release = cachedRelease() ?: return@guarded null.also { report("miss:NoRelease") }
      val key = keyFor(release).let { if (route == null) it else it.copy(route = route) }
      when (val read = readCachedFrameResult(store, cacheName, key, StateSnapshot.Id(null))) {
        is FrameRead.Hit -> read.frame.also { report("hit") }
        is FrameRead.Miss -> null.also { report("miss:${read.reason}") }
        null -> null
      }
    }
    // The account changed while the store was read: that frame is the previous user's, and it is neither kept nor drawn.
    if (!frameAllowed(epoch)) return null
    storedFrames = storedFrames + (name to frame)
    return frame
  }

  // The host's calls (KeliverCachedFrames forwards them; main thread). Each is guarded: a failure of any of them is today's start, never a
  // frame that cannot be trusted: the start's mode is cleared, so no frame is drawn, and the live content records nothing it should not.

  /** [cachedRelease], where the app's lookup of it failing is no frame (and today's start), never a crash in a composition. */
  fun cachedReleaseOrNull(): FrameRelease? = guarded("release", null) { cachedRelease() }

  /** The start's frame is over (shown and gone, or never to be): no frame for a screen opened later in the process (one frame per start). */
  fun startOver() = guarded("over", Unit) { startMode = null }

  /**
   * The signed-in account changed (or the store failed to follow it): the frames already read into memory are another user's, this start's
   * mode is cleared (no frame is drawn for the rest of it) and a frame on screen goes at once (its screen sees the mode go).
   */
  fun userChanged() = guarded("user", Unit) {
    // Again, after the store followed: what was made while it did (under the counter [sessionChanging] left) is the old account's too.
    sessionChanging()
    startMode = null
    storedFrames = emptyMap()
    report("userChanged")
  }

  /** A start begins (`KeliverHost.start`): nothing of an earlier start's mode, lookup, release or frame carries over. */
  fun beginStart() = guarded("begin", Unit) {
    startMode = null
    lookup = FrameLookup.Pending
    loadedRelease = null
    stopped = false
    endedWhileLoading = false
    broughtBackWhileLoading = false
    frameShownMillis = null
    storedFrames = emptyMap()
  }

  /**
   * `StartChoice.mode` ([modeWire] is its `wireName`), and whether crash rollback has a say in this start ([crashRollback]):
   * a start that crash rollback decides never shows a frame, whatever its mode (the bundle it runs may be the one just set aside).
   * [belowFloor]: the cached release is older than the rollback floor ([cachedBelowFloor]); the host refuses it (`codeLoadFailed`)
   * moments later, but a frame of a rolled-back release is not shown even for that long.
   */
  fun startChosen(modeWire: String, crashRollback: Boolean, belowFloor: Boolean = false) = guarded("mode", Unit) {
    startMode = if (crashRollback || belowFloor) null else frameStartModeOf(modeWire)
  }

  /** The lookup named the cached release (`SHOW_CACHED`), or `parallel`'s lookup failed (the cached release shows). */
  fun lookupConfirmed() = guarded("lookup", Unit) { lookup = FrameLookup.Confirmed }

  /** The lookup failed (and the cached release will show). */
  fun lookupFailed() = guarded("lookup", Unit) { lookup = FrameLookup.Failed }

  /** The lookup named a release ([manifestSha256]; null or empty: one that can match no frame). */
  fun lookupNamed(manifestSha256: String?) = guarded("lookup", Unit) { lookup = FrameLookup.Named(manifestSha256 ?: "") }

  /** `codeLoadSuccess`, for the app that shows: what it loaded, from the manifest it verified; null sha256 (none served): no identity, no frame. */
  fun codeLoaded(sequence: Long?, manifestSha256: String?, moduleDigest: String) = guarded("loaded", Unit) {
    loadedRelease = if (manifestSha256.isNullOrEmpty()) null else FrameRelease(sequence ?: 0, manifestSha256, moduleDigest)
  }

  /**
   * `codeLoadSuccess` of a load from Zipline's cache, which reports no manifest URL and so records no sha256: the identity is the record's
   * sha256 (what the cached bundle was filed under) with this manifest's own [sequence] and [moduleDigest]. A record that does not match what
   * the cache really loaded therefore differs from the cached release, and the frame goes (2.8); no record is no identity.
   */
  fun codeLoadedFromCache(sequence: Long?, moduleDigest: String) = guarded("loaded", Unit) {
    loadedRelease = cachedRelease()?.let { FrameRelease(sequence ?: 0, it.manifestSha256, moduleDigest) }
  }

  /** `codeLoadFailed` or a crash: the frame goes at once. */
  fun loadFailed() = guarded("failed", Unit) { stopped = true }

  private inline fun <T> guarded(what: String, fallback: T, body: () -> T): T = try {
    body()
  } catch (failure: Throwable) {
    startMode = null
    runCatching { report("failed:$what") }
    fallback
  }

  private companion object {
    val io = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val BackgroundWriter = FrameWriteExecutor { task -> io.launch { task() } }
  }
}

/**
 * The cached first frame's one object in a host, installed once per process by the host itself when [HostFeatures.cachedFrames] is
 * on (`KeliverHost.create`, `Keliver.shared`): the app author writes none of it. [session] is the app's login state, reached through
 * `KeliverHost.session(id)` (Android) and `Keliver.shared.session(id:)` (iOS), which replace `discardPrefetched()` (decision 3): call
 * it at every start and on every login or logout. Until one of [install]'s `accounts` modes has opened the store, it refuses every read
 * and write (fail closed, 2.9). The hooks below are the host's own calls (`KeliverHost.start`, `codeLoadSuccess`, ...); every one is a
 * no-op while nothing is installed, and a failure inside one is today's start (no frame), never a wrong screen.
 */
internal object KeliverCachedFrames {
  @Volatile var installed: CachedFrameWiring? = null
    private set

  fun install(wiring: CachedFrameWiring, accounts: FrameAccounts, open: (FrameStore, FrameAccounts) -> Unit = { store, mode -> store.open(mode) }) {
    open(wiring.store, accounts)
    installed = wiring
  }

  /** Forgets the installed wiring: for tests that install one per case (a host installs once per process). */
  fun uninstall() {
    installed = null
    account = Account()
    guestStarted = false
    savedFramesOff = false
    wipes = { 0 }
  }

  /** The account the host was last told of ([seen]: at all; [id] null: signed out), and how many times one may have been replaced under a guest. */
  private class Account(val seen: Boolean = false, val id: String? = null, val replaced: Int = 0)

  // One value, so a reader on another thread never sees one account's id with another's count (hosts call [session] under their own lock).
  @Volatile private var account = Account()

  // THE RULE: once the user changes under a guest this process started, nothing is recorded or shown from a saved frame until the guest
  // starts again ([beginStart]: the next process start, or a start() that makes a new guest). The guest's memory may hold the old user's
  // data, and no window is small enough to close one by one.
  @Volatile private var guestStarted = false

  /** True from such a change until the next [beginStart] ([CachedFrameWiring.frameAllowed]). */
  @Volatile var savedFramesOff = false
    private set

  /**
   * The host's `session(id)` (the signed-in account; null: signed out; [store]: the host's store when no wiring is installed yet, null while
   * the switch is off, when nothing is touched). Frames of any other session are deleted before this returns; a CHANGE of account also
   * clears the frames already read into memory and this start's mode, and a frame on screen goes at once. A failure of the store
   * does the same (fail closed) and is reported, never thrown. Returns whether the host must drop its prefetched responses: on the
   * first call of the process too (a response fetched before the host knew who was signed in may be another user's), and on every change.
   */
  fun session(id: String?, store: FrameStore? = null, follow: (FrameStore, String?) -> Unit = { target, account -> target.session(account) }): Boolean {
    val before = account
    val seen = before.seen
    val changed = seen && before.id != id
    val wiring = installed
    // A change under a running guest, and also a first call after the guest started (whose it was is not known): the flag first,
    // before the store is asked to follow or does any file work, then the counter. A first call before the guest starts changes nothing.
    val underGuest = guestStarted && (changed || !seen)
    if (underGuest) savedFramesOff = true
    if (!seen || changed) wiring?.sessionChanging()
    // The guest that runs may hold another person's state: one who was signed in is replaced, or this is the first call and nobody said
    // whose the guest is. From signed out to signed in replaces nobody: what was typed before it is the same person's.
    val replaces = if (seen) changed && before.id != null else guestStarted
    account = Account(seen = true, id = id, replaced = if (replaces) before.replaced + 1 else before.replaced)
    // Before the store's file work, so a frame on screen goes at once ([CachedFrameWiring.userChanged] again after it).
    if (changed || underGuest) wiring?.startMode = null
    try {
      (wiring?.store ?: store)?.let { follow(it, id) }
      if (changed || underGuest) wiring?.userChanged()
    } catch (failure: Throwable) {
      runCatching { wiring?.userChanged() }
      runCatching { wiring?.report("failed:session") }
    }
    return !seen || changed
  }

  /**
   * Whose state a screen saves with the activity (`LocalGuestStateOwner`; docs/DEVICE_HOST.md, "What a screen saves"): it comes back only to
   * the same person on the same [route], and a guest that ran while a signed-in person was replaced, or at the first [session] of the process,
   * saves nothing. An app that never calls [session] has one owner. The library keeps a hash of each, no id.
   */
  fun stateOwner(route: String?): GuestStateOwner {
    val now = account
    val session = when {
      !now.seen -> null
      now.id == null -> "signed out"
      else -> "id:${now.id}"
    }
    // What was saved before a wipe has another number, so it is not given back. An app that never wipes has the owner it always had.
    val wipe = wipes().takeIf { it > 0 }?.let { mapOf("wipe" to "$it") }.orEmpty()
    return GuestStateOwner(mapOf("session" to session, "route" to route) + wipe, now.replaced)
  }

  /** How often this phone's guests were wiped (the host's own record of it, which outlives the process). */
  @Volatile var wipes: () -> Int = { 0 }

  /**
   * The host's `wipeGuestData()`: every stored frame goes, whoever's it is, and those in memory; the guest that runs records nothing and
   * saves nothing with its screens any more, until [beginStart]. [store] as in [session], and called under the same lock. Never throws:
   * false when the store could not delete them.
   */
  fun wipe(store: FrameStore?): Boolean {
    savedFramesOff = true
    val wiring = installed
    val before = account
    account = Account(before.seen, before.id, before.replaced + 1)
    wiring?.sessionChanging()
    wiring?.startMode = null
    val deleted = runCatching { (wiring?.store ?: store)?.clearAll() }.isSuccess
    runCatching { wiring?.userChanged() }
    if (!deleted) runCatching { wiring?.report("failed:wipe") }
    return deleted
  }

  /** The app changed data on a native screen (D12): the frames of [route] go. */
  fun clear(route: String) {
    val wiring = installed ?: return
    wiring.store.clearRoute(wiring.cacheName, route)
  }

  /** `KeliverHost.start()` begins a start: a new guest, so what the last one's user change switched off is on again. */
  fun beginStart() {
    guestStarted = true
    savedFramesOff = false
    installed?.beginStart()
  }

  /** The start table's decision (`StartChoice.mode.wireName`; [crashRollback]: crash rollback has a say in this start). */
  fun startChosen(modeWire: String, crashRollback: Boolean, belowFloor: Boolean = false) {
    installed?.startChosen(modeWire, crashRollback, belowFloor)
  }

  fun lookupConfirmed() {
    installed?.lookupConfirmed()
  }

  fun lookupFailed() {
    installed?.lookupFailed()
  }

  fun lookupNamed(manifestSha256: String?) {
    installed?.lookupNamed(manifestSha256)
  }

  /** The release the app that SHOWS loaded (`codeLoadSuccess`, with the sha256 of the manifest bytes Zipline verified). */
  fun codeLoaded(sequence: Long?, manifestSha256: String?, moduleDigest: String) {
    installed?.codeLoaded(sequence, manifestSha256, moduleDigest)
  }

  fun codeLoadedFromCache(sequence: Long?, moduleDigest: String) {
    installed?.codeLoadedFromCache(sequence, moduleDigest)
  }

  /** The code failed to load, or crashed. */
  fun loadFailed() {
    installed?.loadFailed()
  }
}

/**
 * Who knows the signed-in account (`FrameAccounts`): `HOST`, the safe default. The store refuses every read and write until the app's code
 * calls `KeliverHost.session(id)` (Android) or `Keliver.shared.session(id:)` (iOS), so an app that never does gets no frames. An app with no
 * accounts changes this to `FrameAccounts.NONE` (one line, here); then nothing is called.
 */
internal val LINE_FRAME_ACCOUNTS: FrameAccounts = FrameAccounts.HOST

/**
 * The cached release's identity as the host's last-good record names it (written at a network load, H0): null when it records no manifest
 * sha256 or module digest (no identity, no frame); a manifest with no sequence is 0, as [CachedFrameWiring.codeLoaded] files it.
 */
internal fun recordedFrameRelease(manifestSha256: String?, sequence: Long?, moduleDigest: String?): FrameRelease? =
  if (manifestSha256.isNullOrEmpty() || moduleDigest.isNullOrEmpty()) null else FrameRelease(sequence ?: 0, manifestSha256, moduleDigest)

/**
 * The host's one call to install the cached first frame (once per process; Android: `KeliverHost.run`, iOS: the start's setup). A no-op
 * when [HostFeatures.cachedFrames] is off, when no [store] could be made, or when one is already installed; a failure inside is no
 * frame (reported as `failed:install`), never a failed start. The key's route part is the screen's ([CachedFirstFrame]); its
 * variant is empty (an app with a guest-held theme or language names it in the guest, 5.1: not wired here).
 */
internal fun installCachedFrames(
  store: FrameStore?,
  cacheName: String,
  engine: String,
  configuration: () -> String,
  cachedRelease: () -> FrameRelease?,
  contentVisible: () -> Boolean,
  report: (String) -> Unit,
  /** The off switch ([HostFeatures.cachedFrames]); a test passes its own. */
  enabled: Boolean = HostFeatures.cachedFrames,
  /** [LINE_FRAME_ACCOUNTS]; a test passes its own. */
  accounts: FrameAccounts = LINE_FRAME_ACCOUNTS,
  /** Opens the store; a test passes one that fails. */
  open: (FrameStore, FrameAccounts) -> Unit = { target, mode -> target.open(mode) },
) {
  if (!enabled || store == null || KeliverCachedFrames.installed != null) return
  try {
    KeliverCachedFrames.install(
      CachedFrameWiring(
        store = store,
        cacheName = cacheName,
        keyFor = { FrameKey(it, engine, LINE_WIDGET_VERSION, LINE_SCHEMA_HASH, "", configuration(), "") },
        cachedRelease = cachedRelease,
        contentVisible = contentVisible,
        report = report,
      ),
      accounts,
      open,
    )
  } catch (failure: Throwable) {
    runCatching { report("failed:install") }
  }
}

/** The frame's one limit after its first draw (2.7); equal to the hand-off's own default, which the library keeps internal (a test pins the two together). */
internal const val LINE_FRAME_LIMIT_MILLIS: Long = 5_000

/** The key's widget version: the line's widget system. */
internal const val LINE_WIDGET_VERSION = "0.5.0"

/**
 * The key's schema part (5.1): a digest of the generated root's frame rules, which derive from the schemas' tag locks, so a release
 * whose widgets or properties changed in any way a frame could show never reads a frame an older host wrote.
 */
internal val LINE_SCHEMA_HASH: String by lazy {
  listOf(
    Rules.replayableWidgets, Rules.replayableModifiers, Rules.atOriginWidgets, Rules.atOriginModifiers,
    Rules.blockingWidgetProperties, Rules.blockingModifierProperties, Rules.textWidgetProperties, Rules.textModifierProperties,
    Rules.neverCachedWidgetProperties, Rules.neverCachedModifierProperties, Rules.urlWidgetProperties, Rules.urlModifierProperties,
    Rules.positionKeyWidgetProperties, Rules.positionKeyModifierProperties, Rules.knownWidgetProperties, Rules.knownModifierProperties,
    Rules.textPathWidgetProperties, Rules.textPathModifierProperties, Rules.reportEvents, Rules.reportModifierHandles,
  ).joinToString("|").encodeUtf8().sha256().hex()
}

/**
 * Whether the cached release (its recorded [sequence]; none recorded is 0, as the frame's identity files it) is below the rollback [floor],
 * so the host will refuse it. An unreadable floor is `Long.MAX_VALUE` (refuse all): below.
 */
internal fun cachedBelowFloor(sequence: Long?, floor: Long): Boolean = (sequence ?: 0) < floor

/**
 * The key's locale part from the configuration's locales and the process default: one when they agree, both when they differ (a per-app
 * language that only one of them carries is another key, never the old language's frame).
 */
internal fun frameLocaleKey(configured: String, process: String): String = if (configured == process) configured else "$configured|$process"

/**
 * The key's part for the accessibility settings that change a frame's colours or type and nothing else in the configuration (Android):
 * the contrast level (-1 to 1; 0 the default) and bold text's weight adjustment (0: none; `Int.MAX_VALUE`, Android's "undefined", is none).
 */
internal fun frameAccessibilityKey(contrast: Float, weightAdjustment: Int): String =
  "contrast=$contrast;bold=${if (weightAdjustment == Int.MAX_VALUE) 0 else weightAdjustment}"

/** A monotonic clock in milliseconds from now: the wiring's default [CachedFrameWiring.nowMillis] (a test passes its own). */
internal fun frameMonotonicMillis(): () -> Long {
  val origin = TimeSource.Monotonic.markNow()
  return { origin.elapsedNow().inWholeMilliseconds }
}

/**
 * The cached first frame on the host's loading screen (NF5 A5; the host calls this where it shows `Loading`): drawn alone, before the
 * host's state is `Running`, when the start table allows it ([frameMayShow]: `parallel` shows it at once, while the lookup runs;
 * `cache-first` and a named lookup under `network-first` are `Running` already, and draw it in [CachedFirstFrame]). It is dead: no
 * touch, no focus, no semantics (the hand-off's own cover), so no input goes to a frame whose widgets have no code behind them. It
 * leaves for [fallback] (today's loading screen) at its limit, when the lookup names another release, when the code failed, and
 * whenever a step failed ([CachedFrameWiring.startMode] cleared). With no frame, [fallback] is all there is.
 */
@Composable
internal fun KeliverLoadingFrame(
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  route: String?,
  fallback: @Composable () -> Unit,
) = LoadingFrameOf(if (HostFeatures.cachedFrames) KeliverCachedFrames.installed else null, widgetSystem, route, fallback)

/** [KeliverLoadingFrame] over a given wiring (null: none installed, or the switch is off): the host tests' seam. */
@Composable
internal fun LoadingFrameOf(
  wiring: CachedFrameWiring?,
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  route: String?,
  fallback: @Composable () -> Unit,
) {
  if (wiring == null) return fallback()
  // After a process death: the guest restores the screen the person left, which is not the one the frame was recorded from (2.10).
  if (rememberBroughtBack()) {
    SideEffect { wiring.broughtBackWhileLoading = true }
    return fallback()
  }
  val mode = wiring.startMode
  val lookup = wiring.lookup
  val stopped = wiring.stopped
  val ended = wiring.endedWhileLoading
  val epoch = remember(wiring, mode) { wiring.sessionEpoch }
  val cached = remember(wiring, mode) { if (mode == null) null else wiring.cachedReleaseOrNull() }
  val stored = remember(wiring, mode, route) { if (mode == null || cached == null) null else wiring.storedFor(route) }
  if (mode == null || cached == null || stored == null || stopped || ended || !wiring.frameAllowed(epoch) || !frameMayShow(mode, lookup, cached, cached)) return fallback()
  val state = remember(wiring) {
    FrameHandOff(
      nowMillis = wiring.nowMillis,
      frameLimitMillis = wiring.frameLimitLeftMillis(),
      onHandOff = {
        wiring.report("loadingHandOff:${it.name}")
        wiring.endedWhileLoading = true
      },
    )
  }
  FrameHandOff(
    state = state,
    frame = {
      SideEffect { wiring.frameShown() }
      // The frame's one node for a screen reader (it is dead and silent otherwise, for up to 5 s), in the app's language.
      KeliverLinks {
        CachedFrameContent(
          frame = stored,
          widgetSystem = widgetSystem,
          hostProtocolFactory = LINE_HOST_PROTOCOL_FACTORY,
          guestVersion = RedwoodVersion(LINE_WIDGET_VERSION),
          modifier = Modifier.drawnWhileAllowed(wiring, epoch),
          handOff = state,
          loadingLabel = platformLoadingLabel(),
        )
      }
    },
    live = { fallback() },
    modifier = Modifier.fillMaxSize(),
  )
}

/**
 * The saved frame, filling its place, and drawn only while [CachedFrameWiring.frameAllowed]: asked again in the draw pass, so a user
 * change between the composition that put the frame up and its draw (from any thread) shows nothing of it.
 */
private fun Modifier.drawnWhileAllowed(wiring: CachedFrameWiring, epoch: Long): Modifier =
  fillMaxSize().drawWithContent { if (wiring.frameAllowed(epoch)) drawContent() }

/**
 * The content on show under a cached frame (NF5 A5): the A6 arm's wiring, as the template builds it. The stored frame is read
 * once; [FrameHandOff] draws it with [CachedFrameContent] over the live content, composed beneath, hidden; the live content's
 * [FrameRecorder] (the generated rules) stores the next start's frame at its `ready` edge. A launch with no stored frame composes
 * the live content alone (A4b's 2c), still recording; so does a start whose [CachedFrameWiring.startMode] is not set or whose table has ruled the
 * frame out ([frameCanShow]), and nothing is recorded until [CachedFrameWiring.loadedRelease] is set. The frame goes at `ready`, at a limit, on a crash, when the lookup names
 * another release under `parallel` (option (c)), when `codeLoadSuccess` loaded another release than the frame's and when the code failed.
 * [route] is the screen's encoded `KeliverRoute` (its frame is its own: the key's route part); null: the key as [CachedFrameWiring.keyFor] gives it.
 * A frame the loading screen ([KeliverLoadingFrame]) already showed counts its time there against the same limit, and one that already left it is not drawn again.
 */
@Composable
internal fun CachedFirstFrame(
  wiring: CachedFrameWiring,
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  modifier: Modifier,
  route: String? = null,
  live: @Composable (backEnabled: Boolean, observer: FrameObserver, tap: FrameTap) -> Unit,
) {
  // A rotation or a process death: the guest restores the screen the person left, so no frame is drawn over it, and none is recorded
  // from it: a launch's first screen is another (2.10).
  val broughtBack = rememberBroughtBack() || wiring.broughtBackWhileLoading
  // The recorder follows the route (a re-delivered deep link changes it): a frame is filed under the route of the screen that drew it.
  val late = remember(wiring, route) { LateHostedWidgets() }
  // The account this screen's recorder and frame belong to: captured with them, before anything is read or recorded.
  val epoch = remember(wiring, route) { wiring.sessionEpoch }
  val recorder = remember(wiring, route, broughtBack) {
    FrameRecorder(
      sessionCurrent = { wiring.frameAllowed(epoch) },
      rules = wiring.rules,
      store = wiring.store,
      cacheName = wiring.cacheName,
      // The release of the code that drew the frame (2.8): what `codeLoadSuccess` loaded. Never the cached one's (a newer release's
      // frame filed under the older identity): until `loadedRelease` is set nothing is recorded (the gate below), so the fallback is unreachable.
      key = { wiring.keyFor(wiring.loadedRelease ?: FrameRelease(0, "", "")).let { if (route == null) it else it.copy(route = route) } },
      widgets = late,
      entryPolicy = HiddenEntryPolicy.NothingHidden,
      navigation = RetainedNavigation.NeverNavigated,
      contentVisible = { !broughtBack && wiring.loadedRelease != null && !wiring.stopped && wiring.contentVisible() },
      writer = wiring.writer,
      listener = object : FrameRecorderListener {
        override fun written(bytes: Int) = wiring.report("written:$bytes")

        // The skip line is a Debug host's log line (the host's `report` is `Log.d` under `BuildConfig.DEBUG`): the widget in words, after the fixed word.
        override fun writeSkipped(reason: String) = wiring.report("skipped:${wiring.rules.describeSkip(reason)}")
      },
    )
  }
  val recordingTap = remember(recorder) { RecordingFrameTap(recorder, late) }
  // The frame, read once per start: the release the cached bundle was recorded as names its key (2.8, "No identity recorded means no frame").
  val stored = remember(wiring, route) { if (broughtBack) null else wiring.storedFor(route) }
  // Decided once per start (a hand-off that began later would recompose the live content): no frame, or the start table cannot allow
  // the frame (no mode yet: every start until the host sets `startMode`; or a table that has already ruled it out), or the loading screen
  // already ended it, is no hand-off.
  val handOff = remember(wiring, stored) {
    stored != null && !wiring.stopped && !wiring.endedWhileLoading && wiring.startMode != null &&
      frameCanShow(wiring.startMode!!, wiring.lookup, wiring.cachedReleaseOrNull())
  }
  if (!handOff || stored == null) {
    // One frame per start: this screen was the start's, and it has none (or the table ruled it out): a screen opened later gets none.
    SideEffect { wiring.startOver() }
    // The live content alone (A4b's 2c), recording: nothing is hidden and every tap reaches it.
    live(true, recorder, recordingTap)
    return
  }
  val state = remember(wiring) {
    FrameHandOff(
      nowMillis = wiring.nowMillis,
      frameLimitMillis = wiring.frameLimitLeftMillis(),
      onHandOff = {
        wiring.report("handOff:${it.name}")
        wiring.startOver() // one frame per start
      },
    )
  }
  val tap = remember(state, recordingTap) { CompositeFrameTap(recordingTap, state) }
  val mode = wiring.startMode
  val lookup = wiring.lookup
  val cached = wiring.cachedReleaseOrNull()
  val frameRelease = remember(wiring) { cached }
  // Option (c): a lookup that names another release drops the frame in the frame it arrives (nothing of that release is drawn while it is up).
  LaunchedEffect(lookup, mode) {
    if (mode == FrameStartMode.Parallel && lookup is FrameLookup.Named) state.releaseMismatch()
  }
  // The mode went (the account changed, or a step failed): no frame may stay up, a frame on screen goes at once.
  LaunchedEffect(mode) {
    if (mode == null) state.discarded()
  }
  // codeLoadSuccess: the loaded release is not the frame's (a lost record, a pinned manifest): the frame goes (2.8).
  val loaded = wiring.loadedRelease
  LaunchedEffect(loaded) {
    if (loaded != null && frameRelease != null && loaded != frameRelease) state.releaseMismatch()
  }
  // The code failed to load or crashed: the frame goes, and today's unavailable shows (2.7).
  val stopped = wiring.stopped
  LaunchedEffect(stopped) {
    if (stopped) state.guestStopped()
  }
  FrameHandOff(
    state = state,
    frame = {
      if (wiring.frameAllowed(epoch) && mode != null && frameRelease != null && frameMayShow(mode, lookup, frameRelease, cached)) {
        SideEffect { wiring.frameShown() }
        CachedFrameContent(
          frame = stored,
          widgetSystem = widgetSystem,
          hostProtocolFactory = LINE_HOST_PROTOCOL_FACTORY,
          guestVersion = RedwoodVersion(LINE_WIDGET_VERSION),
          modifier = Modifier.drawnWhileAllowed(wiring, epoch),
          handOff = state,
          loadingLabel = platformLoadingLabel(),
        )
      }
    },
    live = { gate -> live(gate, recorder, tap) },
    modifier = modifier,
  )
}
