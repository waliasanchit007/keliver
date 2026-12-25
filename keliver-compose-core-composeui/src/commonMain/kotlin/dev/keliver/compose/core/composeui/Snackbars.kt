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
@file:OptIn(KeliverGeneratedApi::class, RedwoodCodegenApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.core.widget.ExtraSnackbar
import dev.keliver.compose.core.widget.ExtraSnackbarHost
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.ui.graphics.Color as K_Color
import dev.keliver.compose.ui.graphics.Shape as K_Shape
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

/*
 * The host half of an app's own look of a snackbar (docs/COMPOSE_GENERATOR_DESIGN.md §58). Compose's `SnackbarHostState` queues and
 * its `SnackbarHost` times, announces and fades; the guest hears which message shows and sends what to draw for it.
 */

/** A message that is an object of the app's own, which stays in the guest under the name [key]. */
private class GuestSnackbarVisuals(
  val key: String,
  override val message: String,
  override val actionLabel: String?,
  override val withDismissAction: Boolean,
  override val duration: SnackbarDuration,
) : SnackbarVisuals

/** The guest's name of [data]'s message: the app's own object's, else what the message says (two equal ones in a row share it). */
internal fun snackbarKey(data: SnackbarData): String = when (val v = data.visuals) {
  is GuestSnackbarVisuals -> v.key
  else -> "m:" + visualsToJson(v)
}

private fun visualsToJson(v: SnackbarVisuals): JsonObject = buildJsonObject {
  put("m", JsonPrimitive(v.message))
  put("a", v.actionLabel?.let(::JsonPrimitive) ?: JsonNull)
  put("w", JsonPrimitive(v.withDismissAction))
  put("d", JsonPrimitive(v.duration.name))
}

/** `currentSnackbarData` as the guest reads it: its name (`k`) and its four values, or null. */
internal fun snackbarDataToJson(data: SnackbarData?): JsonElement =
  if (data == null) JsonNull else JsonObject(visualsToJson(data.visuals) + ("k" to JsonPrimitive(snackbarKey(data))))

private fun JsonObject.value(name: String) = this[name] as? JsonPrimitive

/** `performAction()` or `dismiss()` of the message the guest means, if it is still the one on show. */
internal fun onShownSnackbar(state: SnackbarHostState, args: JsonObject, answer: SnackbarData.() -> Unit): JsonElement {
  state.currentSnackbarData?.takeIf { snackbarKey(it) == args.value("k")?.contentOrNull }?.answer()
  return JsonNull
}

/** `showSnackbar(visuals)` with an object of the app's own. A duration this host does not know is Compose's default for the message. */
internal suspend fun showGuestSnackbar(state: SnackbarHostState, args: JsonObject): JsonElement {
  val action = args.value("a")?.contentOrNull
  val result = state.showSnackbar(
    GuestSnackbarVisuals(
      key = args.value("k")?.contentOrNull.orEmpty(),
      message = args.value("m")?.contentOrNull.orEmpty(),
      actionLabel = action,
      withDismissAction = args.value("w")?.booleanOrNull ?: false,
      duration = SnackbarDuration.entries.firstOrNull { it.name == args.value("d")?.contentOrNull }
        ?: if (action == null) SnackbarDuration.Short else SnackbarDuration.Indefinite,
    ),
  )
  return JsonPrimitive(result.name)
}

/** `ExtraSnackbarHost`: Compose's `SnackbarHost`, which draws for each message what the guest sent for it. */
internal class ComposeUiExtraSnackbarHost :
  ExtraSnackbarHost<@Composable (Modifier) -> Unit>,
  GeneratedWidget,
  FrameReporting {
  override var modifier: KeliverModifier by mutableStateOf<KeliverModifier>(KeliverModifier)
  override var modifierEventSink: ((Int) -> Unit)? = null
  override var frameHooks: FrameHooks? = null

  private var hostState: RemoteObjectWire? by mutableStateOf(null)
  private var hostStateReport: ((RemoteReport) -> Unit)? = null
  private var key: String? by mutableStateOf(null)

  /** The host's state, for the recorder: a message on show is data, so the frame is not recorded. */
  private var shown: SnackbarHostState? = null

  override val atOrigin: Boolean get() = (frameHooks?.atOrigin ?: true) && shown?.atFrameOrigin(hostState) == true

  override val content: ScopedChildren = ScopedChildren()

  override fun hostState(hostState: RemoteObjectWire) {
    this.hostState = hostState
  }

  override fun hostStateReport(hostStateReport: ((RemoteReport) -> Unit)?) {
    this.hostStateReport = hostStateReport
  }

  override fun key(key: String?) {
    this.key = key
  }

  override fun modifierEvent(modifierEvent: ((Int) -> Unit)?) {
    modifierEventSink = modifierEvent
  }

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    hostState?.let { wire ->
      val state = GeneratedRemoteObjects.hostSnackbarHostState(wire) { r -> hostStateReport?.invoke(r) }
      shown = state
      if (state != null) {
        val kept = remember { KeptContent() }
        val current = key.orEmpty()
        kept.current = current
        if (current.isNotEmpty()) kept.widgets[current] = content.snapshot()
        val drawn = remember { HashSet<String>() }
        // A message can be gone from the host before the guest hears so: its content is dropped once the guest is past it too.
        SideEffect { kept.widgets.keys.retainAll { it == current || it in drawn } }
        SnackbarHost(hostState = state, modifier = incoming.applyGenerated(modifier, this)) { data ->
          val name = snackbarKey(data)
          DisposableEffect(name) {
            drawn += name
            onDispose { drawn -= name }
          }
          RenderKept(kept, content, current, name)
        }
      }
    }
  }
}

/** `ExtraSnackbar`: Compose's `Snackbar(snackbarData, …)`, whose two answers go to the guest's own data. */
internal class ComposeUiExtraSnackbar :
  ExtraSnackbar<@Composable (Modifier) -> Unit>,
  GeneratedWidget {
  override var modifier: KeliverModifier by mutableStateOf<KeliverModifier>(KeliverModifier)
  override var modifierEventSink: ((Int) -> Unit)? = null

  private var message: String by mutableStateOf("")
  private var actionLabel: String? by mutableStateOf(null)
  private var withDismissAction: Boolean by mutableStateOf(false)
  private var actionOnNewLine: Boolean by mutableStateOf(false)
  private var shape: K_Shape? by mutableStateOf(null)
  private var containerColor: K_Color? by mutableStateOf(null)
  private var contentColor: K_Color? by mutableStateOf(null)
  private var actionColor: K_Color? by mutableStateOf(null)
  private var actionContentColor: K_Color? by mutableStateOf(null)
  private var dismissActionContentColor: K_Color? by mutableStateOf(null)
  private var onAction: () -> Unit = {}
  private var onDismiss: () -> Unit = {}

  override fun message(message: String) {
    this.message = message
  }

  override fun actionLabel(actionLabel: String?) {
    this.actionLabel = actionLabel
  }

  override fun withDismissAction(withDismissAction: Boolean) {
    this.withDismissAction = withDismissAction
  }

  override fun actionOnNewLine(actionOnNewLine: Boolean) {
    this.actionOnNewLine = actionOnNewLine
  }

  override fun shape(shape: K_Shape?) {
    this.shape = shape
  }

  override fun containerColor(containerColor: K_Color?) {
    this.containerColor = containerColor
  }

  override fun contentColor(contentColor: K_Color?) {
    this.contentColor = contentColor
  }

  override fun actionColor(actionColor: K_Color?) {
    this.actionColor = actionColor
  }

  override fun actionContentColor(actionContentColor: K_Color?) {
    this.actionContentColor = actionContentColor
  }

  override fun dismissActionContentColor(dismissActionContentColor: K_Color?) {
    this.dismissActionContentColor = dismissActionContentColor
  }

  override fun onAction(onAction: () -> Unit) {
    this.onAction = onAction
  }

  override fun onDismiss(onDismiss: () -> Unit) {
    this.onDismiss = onDismiss
  }

  override fun modifierEvent(modifierEvent: ((Int) -> Unit)?) {
    modifierEventSink = modifierEvent
  }

  /** The message as Compose's own [Snackbar] takes it, read when it is drawn; its answers are the guest's to give. */
  private val data = object : SnackbarData {
    override val visuals = object : SnackbarVisuals {
      override val message get() = this@ComposeUiExtraSnackbar.message
      override val actionLabel get() = this@ComposeUiExtraSnackbar.actionLabel
      override val withDismissAction get() = this@ComposeUiExtraSnackbar.withDismissAction

      // Not drawn, and the host's own state times the message.
      override val duration get() = SnackbarDuration.Indefinite
    }

    override fun performAction() = onAction()

    override fun dismiss() = onDismiss()
  }

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    Snackbar(
      snackbarData = data,
      modifier = incoming.applyGenerated(modifier, this),
      actionOnNewLine = actionOnNewLine,
      shape = shape?.toCompose() ?: SnackbarDefaults.shape,
      containerColor = containerColor?.toCompose() ?: SnackbarDefaults.color,
      contentColor = contentColor?.toCompose() ?: SnackbarDefaults.contentColor,
      actionColor = actionColor?.toCompose() ?: SnackbarDefaults.actionColor,
      actionContentColor = actionContentColor?.toCompose() ?: SnackbarDefaults.actionContentColor,
      dismissActionContentColor = dismissActionContentColor?.toCompose() ?: SnackbarDefaults.dismissActionContentColor,
    )
  }
}
