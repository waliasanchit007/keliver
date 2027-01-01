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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class, dev.keliver.compose.KeliverExperimentalApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.AnnotatedString
import dev.keliver.compose.core.modifier.ExtraPlatformCommands
import dev.keliver.compose.ui.platform.HapticCodes
import dev.keliver.compose.ui.platform.PlatformRemoteMembers
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/*
 * The platform locals, the host's half (design §45.8; the guest's proxy is keliver-compose-core-compose's `PlatformLocals.kt`).
 * The commands run on the host's OWN locals, read where the carrying widget is composed: an app that wants to restrict
 * links provides its own `LocalUriHandler` around the content (a handler that throws for a link it refuses). Whatever a
 * command throws is the command's failure, told to the guest as failed and said there once; nothing reaches the host's
 * own code (RemoteHost catches it).
 */

/** The host's locals a guest's platform commands run on. Equal when the locals are the same objects. */
internal class HostPlatform(
  val keyboard: SoftwareKeyboardController?,
  val uriHandler: UriHandler,
  val clipboard: ClipboardManager,
  val haptics: HapticFeedback,
  /** What this host asks its guests about the system bars, and the channel that answers; null: it does not follow them. */
  val bars: GuestSystemBars? = null,
  val channel: String = "",
)

// Waits for shown content as focus does: `keyboard.show()` run under a saved frame would run before the focus command it follows.
internal object PlatformCommandsRemote : RemoteDispatcher<HostPlatform>, OncePerChannel, WaitsForShownContent {
  override fun read(state: HostPlatform, member: Int): JsonElement? = null

  override suspend fun invoke(state: HostPlatform, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement? = when (member) {
    PlatformRemoteMembers.OpenUri -> {
      state.uriHandler.openUri(args.getValue("uri").jsonPrimitive.content)
      JsonNull
    }
    PlatformRemoteMembers.SetClipboardText -> {
      val text = args["text"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.content
      // `ClipboardManager` is the one clipboard API every target has in common code; null clears the clipboard.
      if (text == null) state.clipboard.setClip(null) else state.clipboard.setText(AnnotatedString(text))
      JsonNull
    }
    PlatformRemoteMembers.ShowKeyboard -> {
      (state.keyboard ?: throw IllegalStateException("this host has no software keyboard controller")).show()
      JsonNull
    }
    PlatformRemoteMembers.HideKeyboard -> {
      (state.keyboard ?: throw IllegalStateException("this host has no software keyboard controller")).hide()
      JsonNull
    }
    PlatformRemoteMembers.PerformHapticFeedback -> {
      val code = args.getValue("type").jsonPrimitive.int
      val type = hapticType(code)
      if (type == null) {
        reportFailure("unknown haptic feedback type $code: this host does not have it (a newer guest?)")
        null
      } else {
        state.haptics.performHapticFeedback(type)
        JsonNull
      }
    }
    PlatformRemoteMembers.SetSystemBarIcons -> {
      state.bars?.ask(state.channel, args["status"]?.jsonPrimitive?.booleanOrNull, args["navigation"]?.jsonPrimitive?.booleanOrNull)
      JsonNull
    }
    else -> null
  }
}

private fun hapticType(code: Int): HapticFeedbackType? = when (code) {
  HapticCodes.LongPress -> HapticFeedbackType.LongPress
  HapticCodes.TextHandleMove -> HapticFeedbackType.TextHandleMove
  HapticCodes.Confirm -> HapticFeedbackType.Confirm
  HapticCodes.ContextClick -> HapticFeedbackType.ContextClick
  HapticCodes.GestureEnd -> HapticFeedbackType.GestureEnd
  HapticCodes.GestureThresholdActivate -> HapticFeedbackType.GestureThresholdActivate
  HapticCodes.Reject -> HapticFeedbackType.Reject
  HapticCodes.SegmentFrequentTick -> HapticFeedbackType.SegmentFrequentTick
  HapticCodes.SegmentTick -> HapticFeedbackType.SegmentTick
  HapticCodes.ToggleOff -> HapticFeedbackType.ToggleOff
  HapticCodes.ToggleOn -> HapticFeedbackType.ToggleOn
  HapticCodes.VirtualKey -> HapticFeedbackType.VirtualKey
  HapticCodes.KeyboardTap -> HapticFeedbackType.KeyboardTap
  else -> null
}

@Composable
internal fun Modifier.applyExtraPlatformCommands(e: ExtraPlatformCommands, owner: GeneratedWidget?): Modifier {
  val keyboard = LocalSoftwareKeyboardController.current
  val uriHandler = LocalUriHandler.current

  @Suppress("DEPRECATION")
  val clipboard = LocalClipboardManager.current
  val haptics = LocalHapticFeedback.current
  val bars = LocalGuestSystemBars.current
  val channel = e.commands.id
  val state = remember(keyboard, uriHandler, clipboard, haptics, bars, channel) { HostPlatform(keyboard, uriHandler, clipboard, haptics, bars, channel) }
  if (bars != null) CarrySystemBars(bars, channel)
  key(e.commands.id) { RemoteHost(e.commands, state, PlatformCommandsRemote, acknowledge(e.onReport, owner)) }
  return this
}
