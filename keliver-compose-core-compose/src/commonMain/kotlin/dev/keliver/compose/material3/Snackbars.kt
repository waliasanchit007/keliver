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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.material3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.key
import dev.keliver.compose.core.compose.ExtraSnackbar
import dev.keliver.compose.core.compose.ExtraSnackbarHost
import dev.keliver.compose.internal.rememberModifierEvents
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.Shape
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.atThisPlace
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

/*
 * An app's own look of a snackbar (docs/COMPOSE_GENERATOR_DESIGN.md §58). The queue, the time a message stays and the fade are the host's
 * `SnackbarHostState` and `SnackbarHost`; the guest is told which message shows and composes it.
 */

/** As `androidx.compose.material3.SnackbarVisuals`: what a snackbar says. An app may have a class of its own with more in it. */
@Stable
public interface SnackbarVisuals {
  public val message: String
  public val actionLabel: String?
  public val withDismissAction: Boolean
  public val duration: SnackbarDuration
}

/** As `androidx.compose.material3.SnackbarData`: the snackbar on show, with its two answers. */
@Stable
public interface SnackbarData {
  public val visuals: SnackbarVisuals

  /** The caller of `showSnackbar` gets [SnackbarResult.ActionPerformed]. */
  public fun performAction()

  /** The caller of `showSnackbar` gets [SnackbarResult.Dismissed]. */
  public fun dismiss()
}

/**
 * As `androidx.compose.material3.SnackbarHost` with a [snackbar] of the app's own: `{ data -> Snackbar(data, containerColor = …) }`, or
 * any content. The host shows, times and fades each message; [snackbar] is composed here once the host says which one shows, and what it
 * composed stays as it is while the message fades out.
 */
@Composable
public fun SnackbarHost(
  hostState: SnackbarHostState,
  modifier: Modifier = Modifier,
  snackbar: @Composable (SnackbarData) -> Unit,
) {
  val split = rememberModifierEvents(modifier)
  val data = hostState.currentSnackbarData
  val hostStateWire = hostState.remote.bind()
  val key = (data as ShownSnackbarData?)?.key
  ExtraSnackbarHost(
    hostState = hostStateWire,
    hostStateReport = hostState::onHostReport,
    key = key,
    modifierEvent = split.events,
    modifier = split.modifier,
  ) {
    // Each message is content of its own, as in Compose, whose host keys each by its data.
    if (data != null) key(key) { snackbar(data) }
  }
}

/** As `androidx.compose.material3.Snackbar` of a [snackbarData]: Material's look, with the app's colours and shape. */
@Composable
public fun Snackbar(
  snackbarData: SnackbarData,
  modifier: Modifier = Modifier,
  actionOnNewLine: Boolean = false,
  shape: Shape = SnackbarDefaults.shape,
  containerColor: Color = SnackbarDefaults.color,
  contentColor: Color = SnackbarDefaults.contentColor,
  actionColor: Color = SnackbarDefaults.actionColor,
  actionContentColor: Color = SnackbarDefaults.actionContentColor,
  dismissActionContentColor: Color = SnackbarDefaults.dismissActionContentColor,
) {
  val split = rememberModifierEvents(modifier)
  val here = currentComposer
  val defaultShape = SnackbarDefaults.shape

  @Composable
  fun Color.unlessDefault(default: Color): Color? = if (this == default) null else atThisPlace(here)
  val visuals = snackbarData.visuals
  ExtraSnackbar(
    message = visuals.message,
    actionLabel = visuals.actionLabel,
    withDismissAction = visuals.withDismissAction,
    actionOnNewLine = actionOnNewLine,
    shape = if (shape == defaultShape) null else shape.atThisPlace(here),
    containerColor = containerColor.unlessDefault(SnackbarDefaults.color),
    contentColor = contentColor.unlessDefault(SnackbarDefaults.contentColor),
    actionColor = actionColor.unlessDefault(SnackbarDefaults.actionColor),
    actionContentColor = actionContentColor.unlessDefault(SnackbarDefaults.actionContentColor),
    dismissActionContentColor = dismissActionContentColor.unlessDefault(SnackbarDefaults.dismissActionContentColor),
    onAction = snackbarData::performAction,
    onDismiss = snackbarData::dismiss,
    modifierEvent = split.events,
    modifier = split.modifier,
  )
}

/** A message given as text (`showSnackbar("Saved")`), or what the host said of one this guest did not send. */
private data class PlainSnackbarVisuals(
  override val message: String,
  override val actionLabel: String?,
  override val withDismissAction: Boolean,
  override val duration: SnackbarDuration,
) : SnackbarVisuals

/** The message [key] of [host]'s: the same one in every report that names it. */
private class ShownSnackbarData(
  val key: String,
  override val visuals: SnackbarVisuals,
  private val host: ShownSnackbars,
) : SnackbarData {
  override fun performAction() = host.answer(key, host.performAction)

  override fun dismiss() = host.answer(key, host.dismiss)

  override fun equals(other: Any?) = other is ShownSnackbarData && other.key == key && other.host === host

  override fun hashCode() = key.hashCode()
}

/**
 * The guest's half of a `SnackbarHostState`'s `currentSnackbarData`, and of both `showSnackbar`s. A message's [SnackbarVisuals] stays
 * here under a number, which crosses with its four values; the host names the message on show, and by that number the app's object is
 * found again. [field], [performAction] and [dismiss] are the lock's tags.
 */
internal class ShownSnackbars(
  private val remote: RemoteObject,
  private val field: Int,
  val performAction: Int,
  val dismiss: Int,
) {
  private class Decoded(val data: ShownSnackbarData?)

  private val own = HashMap<String, SnackbarVisuals>()
  private val finished = HashSet<String>()
  private var last = 0

  val current: SnackbarData? get() = remote.decode(this.field) { json, _ -> decode(json) }.data

  private fun decode(json: JsonElement?): Decoded {
    val o = json as? JsonObject ?: return Decoded(null)
    fun value(name: String) = o[name] as? JsonPrimitive
    val key = value("k")?.contentOrNull ?: return Decoded(null)
    val visuals = own[key] ?: PlainSnackbarVisuals(
      message = value("m")?.contentOrNull.orEmpty(),
      actionLabel = value("a")?.contentOrNull,
      withDismissAction = value("w")?.booleanOrNull ?: false,
      duration = SnackbarDuration.entries.firstOrNull { it.name == value("d")?.contentOrNull } ?: SnackbarDuration.Short,
    )
    return Decoded(ShownSnackbarData(key, visuals, this))
  }

  /** The host acts only when [key] is still the message on show. */
  fun answer(key: String, member: Int) {
    remote.send(member, buildJsonObject { put("k", JsonPrimitive(key)) })
  }

  /** A message given as text: it has a name of its own too, so that two that say the same are two. */
  suspend fun show(member: Int, message: String, actionLabel: String?, withDismissAction: Boolean, duration: SnackbarDuration): SnackbarResult =
    show(member, PlainSnackbarVisuals(message, actionLabel, withDismissAction, duration))

  suspend fun show(member: Int, visuals: SnackbarVisuals): SnackbarResult {
    // The last message may still be read while it leaves: its object goes when the next one comes.
    val shown = ((remote.peek(field) as? JsonObject)?.get("k") as? JsonPrimitive)?.contentOrNull
    finished.filter { it != shown }.forEach {
      own -= it
      finished -= it
    }
    val key = "$OWN${++last}"
    own[key] = visuals
    val result = try {
      remote.call(
        member,
        buildJsonObject {
          put("k", JsonPrimitive(key))
          put("m", JsonPrimitive(visuals.message))
          put("a", visuals.actionLabel?.let(::JsonPrimitive) ?: JsonNull)
          put("w", JsonPrimitive(visuals.withDismissAction))
          put("d", JsonPrimitive(visuals.duration.name))
        },
      )
    } finally {
      finished += key
    }
    return SnackbarResult.entries.firstOrNull { it.name == (result as? JsonPrimitive)?.contentOrNull } ?: SnackbarResult.Dismissed
  }
}

/** The start of the name of a message this guest sent; the host's name of any other message starts otherwise. */
private const val OWN = "g:"
