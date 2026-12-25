/*
 * The Android half of the 0.5 line's reveal (KeliverReveal.kt's KeliverRevealHost; NF5 B4f, docs/nf5-b4/DESIGN.md): the back the
 * reveal takes. A reveal (a tap on a row an app marked `revealsPrepared(kind)`) holds a back callback of its own from the tap until
 * the guest has answered, so a back press during it shows the list again instead of reaching the activity; Keliver's container
 * adds that callback to [LocalRevealBackDispatcher], which this gives it, over the activity's own `OnBackPressedDispatcher` (the one
 * the guest's `BackHandler`s reach through TreehouseContent). The callback added last is called first, as on any Android
 * dispatcher, and a press the container cannot take is dispatched again through [HostBackDispatcher.onBackPressed].
 *
 * It gives the reveal a local of ITS OWN and leaves `LocalHostBackDispatcher` (NF1's host back for a retained stack) null, as it
 * was before the reveal: a stack goes back through the guest as it always did, and an app that marks no row has no callback of the
 * container's on the activity at all. Scaffolded by keliver-new-production-host.sh; the iOS host has its own file of this name
 * (no back dispatcher: the shell's back button).
 */
package @@PACKAGE@@

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.OnBackPressedCallback as AndroidOnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher as AndroidOnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.keliver.compose.core.composeui.HostBackDispatcher
import dev.keliver.compose.core.composeui.LocalRevealBackDispatcher
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback

/** Gives [content] the activity's back dispatcher as the REVEAL's (only `addRevealBackCallback` uses it); null while [enabled] is false (content composed hidden takes no back). */
@Composable
internal fun PlatformRevealBack(enabled: Boolean, content: @Composable () -> Unit) {
  val delegate = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
  val host = remember(delegate) { delegate?.let { ActivityHostBackDispatcher(it) } }
  CompositionLocalProvider(LocalRevealBackDispatcher provides (if (enabled) host else null), content = content)
}

/** The activity's dispatcher as the container's [HostBackDispatcher]: callbacks follow their enabled state; a press goes to the newest enabled one. */
internal class ActivityHostBackDispatcher(private val delegate: AndroidOnBackPressedDispatcher) : HostBackDispatcher {
  override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
    val android = object : AndroidOnBackPressedCallback(onBackPressedCallback.isEnabled) {
      override fun handleOnBackPressed() = onBackPressedCallback.handleOnBackPressed()
    }
    onBackPressedCallback.enabledChangedCallback = { android.isEnabled = onBackPressedCallback.isEnabled }
    delegate.addCallback(android)
    return object : Cancellable {
      override fun cancel() {
        onBackPressedCallback.enabledChangedCallback = null
        android.remove()
      }
    }
  }

  override fun onBackPressed() = delegate.onBackPressed()
}

/** Android tells a screen reader a screen changed by the pane title the container puts on the bound screen (B4e): nothing to post. */
internal fun platformScreenChanged() = Unit

/**
 * The pane title of content that replaced another at an update swap (KeliverLine.kt's KeliverSwapContent): the activity's own
 * title, the app's name in the user's language unless the activity names itself otherwise. TalkBack reads it as the pane appears.
 */
@Composable
internal fun platformSwapPaneTitle(): String? {
  val context = LocalContext.current
  var around: Context? = context
  while (around != null && around !is Activity) around = (around as? ContextWrapper)?.baseContext
  return (around as? Activity)?.title?.toString()?.takeIf { it.isNotBlank() }
    ?: context.applicationInfo.loadLabel(context.packageManager).toString()
}

/** The activity's lifecycle (KeliverReveal.kt's own observer) is the background signal on Android: nothing more is watched. */
@androidx.compose.runtime.Composable
@Suppress("UNUSED_PARAMETER")
internal fun PlatformAppBackground(onBackground: () -> Unit, onForeground: () -> Unit = {}) = Unit

// The timing mark of a report (PLATFORM_REVEAL_MARKS, platformRevealMark) is in src/timing (debug and benchmark) and src/notiming
// (every other build type): android-timing/ and android-notiming/KeliverRevealMarks.kt, so a release build builds no mark text.

/** The counts' one line, at the app's going to the background: logcat tag `KeliverReveal`, info level (a device row reads it). */
internal fun platformRevealLog(line: String) {
  android.util.Log.i("KeliverReveal", line)
}
