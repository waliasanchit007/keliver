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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class, dev.keliver.compose.ExperimentalKeliverBackApi::class)

package dev.keliver.compose.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.KeliverScreenPresence
import dev.keliver.compose.LocalKeliverScreenPresence
import dev.keliver.compose.foundation.text.input.HandWrittenRemoteTypes
import dev.keliver.compose.internal.channelId
import dev.keliver.compose.internal.gateNow
import dev.keliver.compose.remote.CommandGate
import dev.keliver.compose.remote.RemoteCommandException
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.focus.CHANNEL_QUEUE_LIMIT
import dev.keliver.compose.ui.focus.FocusReports
import dev.keliver.compose.ui.hapticfeedback.HapticFeedback
import dev.keliver.compose.ui.hapticfeedback.HapticFeedbackType
import dev.keliver.compose.ui.text.AnnotatedString
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * The platform locals (docs/COMPOSE_GENERATOR_DESIGN.md §45.8): `LocalSoftwareKeyboardController`, `LocalUriHandler`,
 * `LocalClipboardManager`, `LocalClipboard` (setting text) and `LocalHapticFeedback`, with Compose's types. One remote
 * object per guest composition, built like the focus manager's: its commands are sent, never awaited (the host answers a
 * message later, K13), and run on the host's OWN locals, so an app that provides its own `LocalUriHandler` around the
 * content decides which links open. Reading (`ClipboardManager.getText`, `Clipboard.getClipEntry`) is refused at compile
 * time, with the reason.
 */

/** Compose's `SoftwareKeyboardController`: shows or hides the host's software keyboard. */
public interface SoftwareKeyboardController {
  public fun show()
  public fun hide()
}

/** Compose's `UriHandler`: the host opens the link, through its own `LocalUriHandler`. */
public interface UriHandler {
  public fun openUri(uri: String)
}

/** Compose's `ClipboardManager`, for setting text. Reading is refused: the host's answer comes a message later. */
public interface ClipboardManager {
  /** Sets the clipboard's plain text; the styles of [annotatedString] are not copied. Sent, not awaited. */
  public fun setText(annotatedString: AnnotatedString)

  @Deprecated(
    "Keliver: reading the clipboard is not available in a guest: the host's answer would come a message after the call. Set text with setText; to read, use a bridge (docs/COMPOSE_GENERATOR_DESIGN.md §45.8).",
    level = DeprecationLevel.ERROR,
  )
  public fun getText(): Nothing = error("not available")

  @Deprecated(
    "Keliver: reading the clipboard is not available in a guest: the host's answer would come a message after the call. Set text with setText; to read, use a bridge (docs/COMPOSE_GENERATOR_DESIGN.md §45.8).",
    level = DeprecationLevel.ERROR,
  )
  public fun hasText(): Nothing = error("not available")
}

/** Compose's `Clipboard`, for setting text with `ClipEntry.withPlainText`. Reading is refused. */
public interface Clipboard {
  /** Sets the clipboard (null clears it). Sent, not awaited: it returns before the host has done it. */
  public suspend fun setClipEntry(clipEntry: ClipEntry?)

  @Deprecated(
    "Keliver: reading the clipboard is not available in a guest: the host's answer would come a message after the call. Set text with setClipEntry(ClipEntry.withPlainText(text)); to read, use a bridge (docs/COMPOSE_GENERATOR_DESIGN.md §45.8).",
    level = DeprecationLevel.ERROR,
  )
  public suspend fun getClipEntry(): Nothing = error("not available")
}

/**
 * Compose's `ClipEntry`, for plain text only: make one with [withPlainText].
 */
public class ClipEntry internal constructor(internal val text: String) {
  public companion object {
    /**
     * A clip of plain text. **Keliver's own on Android:** real Compose has `ClipEntry.withPlainText` on iOS and the web
     * (experimental), not on Android or the desktop, so code that uses it is not common Compose code (design §45.8).
     * `LocalClipboardManager.current.setText(AnnotatedString(text))` compiles everywhere.
     */
    @KeliverExperimentalApi
    public fun withPlainText(text: String): ClipEntry = ClipEntry(text)
  }
}

/** `LocalSoftwareKeyboardController.current`: Compose's is nullable (a host with no keyboard controller); the guest's never is, and a command to such a host fails and is said once. */
public object LocalSoftwareKeyboardController {
  public val current: SoftwareKeyboardController?
    @Composable get() = rememberPlatformApi()
}

/** `LocalUriHandler.current`. */
public object LocalUriHandler {
  public val current: UriHandler
    @Composable get() = rememberPlatformApi()
}

/** `LocalClipboardManager.current`. */
public object LocalClipboardManager {
  public val current: ClipboardManager
    @Composable get() = rememberPlatformApi()
}

/** `LocalClipboard.current`. */
public object LocalClipboard {
  public val current: Clipboard
    @Composable get() = rememberPlatformApi()
}

/** `LocalHapticFeedback.current`. */
public object LocalHapticFeedback {
  public val current: HapticFeedback
    @Composable get() = rememberPlatformApi()
}

/**
 * The five locals' one implementation: each member is one command of the composition's `PlatformCommands`. [presence] is the
 * screen whose code asked for the local: on a screen that is not seen its commands wait (design §45.8).
 */
internal class PlatformApi(private val proxy: PlatformCommandsProxy, private val presence: KeliverScreenPresence? = null) :
  SoftwareKeyboardController,
  UriHandler,
  ClipboardManager,
  Clipboard,
  HapticFeedback {
  override fun show() = send(PlatformRemoteMembers.ShowKeyboard)
  override fun hide() = send(PlatformRemoteMembers.HideKeyboard)
  override fun openUri(uri: String) = send(PlatformRemoteMembers.OpenUri, buildJsonObject { put("uri", uri) })
  override fun setText(annotatedString: AnnotatedString) = send(PlatformRemoteMembers.SetClipboardText, buildJsonObject { put("text", annotatedString.text) })
  override suspend fun setClipEntry(clipEntry: ClipEntry?) = send(
    PlatformRemoteMembers.SetClipboardText,
    buildJsonObject { put("text", if (clipEntry == null) JsonNull else JsonPrimitive(clipEntry.text)) },
  )

  override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) =
    send(PlatformRemoteMembers.PerformHapticFeedback, buildJsonObject { put("type", hapticFeedbackType.code) })

  private fun send(member: Int, args: JsonObject = JsonObject(emptyMap())) = proxy.send(member, args, presence.gateNow())
}

/** The guest's proxy of the host's platform commands: one `RemoteObject`, its commands sent and not awaited. */
internal class PlatformCommandsProxy {
  val remote: RemoteObject = RemoteObject(channelId(RemoteObject.nextId()), HandWrittenRemoteTypes.PlatformCommands, "PlatformCommands")
    .also {
      it.queueLimit = CHANNEL_QUEUE_LIMIT
      it.memberNames = ::commandName
    }
  val reports = FocusReports("platform commands")
  val api = PlatformApi(this)

  /** Waits for a widget to carry it (bounded); a command beyond the bound is said once, never thrown into a click handler. */
  fun send(member: Int, args: JsonObject, gate: CommandGate?) {
    try {
      remote.send(member, args, gate)
    } catch (e: RemoteCommandException) {
      reports.say("the command `${commandName(member)}` was not sent: ${e.message}")
    }
  }
}

private fun commandName(member: Int): String = when (member) {
  PlatformRemoteMembers.OpenUri -> "openUri"
  PlatformRemoteMembers.SetClipboardText -> "setText"
  PlatformRemoteMembers.ShowKeyboard -> "show"
  PlatformRemoteMembers.HideKeyboard -> "hide"
  PlatformRemoteMembers.PerformHapticFeedback -> "performHapticFeedback"
  else -> "command $member"
}

/**
 * A guest composition's platform commands (one per composition, keyed by its composer), and the widget that carries their
 * wire ([PlatformScope.carrier], chosen by `rememberModifierEvents` as the focus manager's is). Reset between tests with [reset].
 */
internal object PlatformHolder {
  // A plain map on purpose, as FocusManagerHolder's: every composition of one guest runs on the guest's single dispatcher.
  private val scopes = HashMap<Any, PlatformScope>()

  /** The scopes some screen has asked a platform local of (set once composed): the stubs of that composition read this. */
  val published = mutableStateMapOf<Any, PlatformScope>()

  fun scope(key: Any): PlatformScope = scopes.getOrPut(key) { PlatformScope(key) }

  fun publish(scope: PlatformScope) {
    scopes[scope.key] = scope
    published[scope.key] = scope
  }

  fun drop(scope: PlatformScope) {
    scopes.remove(scope.key)
    published.remove(scope.key)
  }

  fun reset() {
    scopes.clear()
    published.clear()
  }

  /** A widget's claim to carry its composition's platform commands. */
  class Claim(private val scope: PlatformScope) : RememberObserver {
    override fun onRemembered() {}
    override fun onForgotten() = leave()
    override fun onAbandoned() = leave()
    private fun leave() {
      if (scope.carrier === this) {
        scope.carrier = null
        scope.epoch++
      }
    }
  }
}

internal class PlatformScope(val key: Any) {
  val proxy = PlatformCommandsProxy()

  /** The claim of the widget carrying the commands now (plain: set in composition, cleared when it leaves). */
  var carrier: PlatformHolder.Claim? = null
  var epoch: Int by mutableIntStateOf(0)
  var users = 0
}

/** The platform API of this composition, published once composed (and withdrawn when the last screen asking leaves). */
@Composable
internal fun rememberPlatformApi(): PlatformApi {
  val composer = currentComposer
  val scope = remember(composer) { PlatformHolder.scope(composer) }
  remember(scope) { PlatformPublication(scope) }
  val presence = LocalKeliverScreenPresence.current ?: return scope.proxy.api
  return remember(scope, presence) { PlatformApi(scope.proxy, presence) }
}

private class PlatformPublication(private val scope: PlatformScope) : RememberObserver {
  private var remembered = false

  override fun onRemembered() {
    remembered = true
    scope.users++
    PlatformHolder.publish(scope)
  }

  override fun onForgotten() = release()
  override fun onAbandoned() = release()

  private fun release() {
    if (remembered) {
      remembered = false
      scope.users--
    }
    // A scope with commands still to send stays published, so a widget keeps carrying them (design §45.8).
    if (scope.users <= 0 && !scope.proxy.remote.hasPending) PlatformHolder.drop(scope)
  }
}
