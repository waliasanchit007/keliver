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
package dev.keliver.compose.wire

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The state of an image that the host loads, as an event of `AsyncImage` carries it to the guest
 * (docs/COMPOSE_GENERATOR_DESIGN.md §50): what a guest can use of Coil's `AsyncImagePainter.State`. It crosses only when the
 * screen passes `onState`, `onLoading`, `onSuccess` or `onError`.
 *
 * Wire: `{"s":"loading","r":1}`, `{"s":"success","w":60,"h":40,"r":1}` (the image's own size in pixels),
 * `{"s":"error","m":"not found","r":1}`, `{"s":"empty","r":1}`. `r` is the number the guest sent with the model (`modelRequest`): the
 * guest drops a state of an earlier request, and takes one without a number, which an older host sends.
 * A key this side does not know is ignored; a state it does not know is [UNKNOWN], reported, and calls no handler.
 */
@Immutable
@Serializable(with = ImageStateWire.Codec::class)
public class ImageStateWire(
  /** One of the constants below. */
  public val state: String,
  public val width: Int = 0,
  public val height: Int = 0,
  /**
   * Why an image failed: from a 0.5 host one fixed text of its kind, `refused`, `not found`, `too large`, `network` or `not an image`,
   * never the exception's message (docs/DEVICE_HOST.md, "Images").
   */
  public val message: String? = null,
  /** Which of the guest's requests this is a state of; null when the guest gave it no number. */
  public val request: Int? = null,
) {
  override fun equals(other: Any?): Boolean =
    other is ImageStateWire &&
      other.state == state &&
      other.width == width &&
      other.height == height &&
      other.message == message &&
      other.request == request

  override fun hashCode(): Int = 31 * (31 * (31 * (31 * state.hashCode() + width) + height) + message.hashCode()) + request.hashCode()
  override fun toString(): String = "ImageStateWire(${Codec.toJson(this)})"

  public companion object {
    public const val EMPTY: String = "empty"
    public const val LOADING: String = "loading"
    public const val SUCCESS: String = "success"
    public const val ERROR: String = "error"

    /** A state from a newer host. */
    public const val UNKNOWN: String = "?"
    private val known = setOf(EMPTY, LOADING, SUCCESS, ERROR)
  }

  @KeliverGeneratedApi
  public object Codec : JsonCodec<ImageStateWire>("dev.keliver.compose.wire.ImageStateWire") {
    override fun harmless(): ImageStateWire = ImageStateWire(UNKNOWN)

    override fun toJson(value: ImageStateWire): JsonElement = buildJsonObject {
      put("s", JsonPrimitive(value.state))
      if (value.state == SUCCESS) {
        put("w", JsonPrimitive(value.width))
        put("h", JsonPrimitive(value.height))
      }
      value.message?.let { put("m", JsonPrimitive(it)) }
      value.request?.let { put("r", JsonPrimitive(it)) }
    }

    override fun fromJson(json: JsonElement): ImageStateWire {
      val o = json.jsonObject
      val state = o.getValue("s").jsonPrimitive.content
      require(state in known) { "an image state this guest does not know: $state" }
      return ImageStateWire(
        state = state,
        width = o["w"]?.jsonPrimitive?.int ?: 0,
        height = o["h"]?.jsonPrimitive?.int ?: 0,
        message = o["m"]?.jsonPrimitive?.contentOrNull,
        request = o["r"]?.jsonPrimitive?.int,
      )
    }
  }
}
