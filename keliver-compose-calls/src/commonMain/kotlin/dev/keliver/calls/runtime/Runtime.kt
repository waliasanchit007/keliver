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
@file:OptIn(InternalCallApi::class)

package dev.keliver.calls.runtime

import androidx.compose.runtime.Immutable
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Called by generated code only. A guest cannot make, or implement, a Compose value type by hand: it
 * is the call that built it (use the type's constructor, factory or constant), and a guest subclass
 * of an open type is an error stub (docs/COMPOSE_GENERATOR_DESIGN.md §5).
 */
@RequiresOptIn("Keliver: a guest cannot implement or construct this Compose type; call its constructor, factory or constant instead.", level = RequiresOptIn.Level.ERROR)
public annotation class InternalCallApi

/**
 * A recorded call (docs/COMPOSE_GENERIC_MECHANISMS.md §1.1): which public constructor, factory,
 * constant or member made the value ([tag], from the shared `values` lock), the arguments the guest
 * passed, each in its type's wire form, and the call it was made on ([on], for a member call on a
 * recorded value). An argument left out is Compose's default, evaluated by the host.
 *
 * Wire: `{"call":12,"args":{"size":8}}`, and `{"call":40,"on":{"call":7},"args":{…}}` with a receiver.
 */
@KeliverGeneratedApi
@Immutable
public class CallRecord(
  public val tag: Int,
  public val args: JsonObject = JsonObject(emptyMap()),
  public val on: CallRecord? = null,
) {
  public fun toJson(): JsonElement = buildJsonObject {
    put("call", JsonPrimitive(tag))
    on?.let { put("on", it.toJson()) }
    if (args.isNotEmpty()) put("args", args)
  }

  override fun equals(other: Any?): Boolean = other is CallRecord && other.tag == tag && other.args == args && other.on == on
  override fun hashCode(): Int = (tag * 31 + args.hashCode()) * 31 + (on?.hashCode() ?: 0)
  override fun toString(): String = toJson().toString()
}

/**
 * "Not passed" for a nullable `String` parameter whose default is not null (an explicit `null` is
 * different from leaving it out, M3). Compared by value: a string no guest writes.
 */
@InternalCallApi
public const val NOT_PASSED_STRING: String = "\u0000keliver:not-passed"

/** A primitive Float on the wire: JSON has no NaN or infinity, so those travel as the strings "NaN", "inf" and "-inf". */
@InternalCallApi
public fun floatWire(f: Float): JsonElement = when {
  f.isNaN() -> JsonPrimitive("NaN")
  f == Float.POSITIVE_INFINITY -> JsonPrimitive("inf")
  f == Float.NEGATIVE_INFINITY -> JsonPrimitive("-inf")
  else -> JsonPrimitive(f)
}

/** A primitive Double on the wire, as [floatWire]. */
@InternalCallApi
public fun doubleWire(d: Double): JsonElement = when {
  d.isNaN() -> JsonPrimitive("NaN")
  d == Double.POSITIVE_INFINITY -> JsonPrimitive("inf")
  d == Double.NEGATIVE_INFINITY -> JsonPrimitive("-inf")
  else -> JsonPrimitive(d)
}

/** A guest value that is a recorded call. */
@KeliverGeneratedApi
public interface CallRecorded {
  @InternalCallApi public val call: CallRecord

  /**
   * The arguments the guest built this value from, by parameter name, when a constructor call (or a
   * `copy` of one) built it; null for a value that came from a factory or a constant, where the guest
   * holds the call and not the fields. Reads of constructor-backed properties come from here.
   */
  @InternalCallApi public val fieldValues: Map<String, Any?>?
}

/** The fields of [this], or an error that says why a read is not possible (the value was not built by a constructor). */
@InternalCallApi
public fun CallRecorded.readValues(what: String): Map<String, Any?> = fieldValues
  ?: error("Keliver: $what is not readable: this value came from a factory, a constant or a merge, so the guest holds the call and not the fields.")

/**
 * The base of every concrete call-recorded mirror. Equality is the call's: the same producer with the
 * same arguments. `TextStyle()` and `TextStyle(color = Color.Unspecified)` are not equal here, though
 * they are in Compose (an explicit default is sent); see docs/COMPOSE_GENERIC_MECHANISMS.md §1.1.
 */
@KeliverGeneratedApi
@Immutable
public abstract class CallValue @InternalCallApi constructor(
  call: CallRecord,
  fieldValues: Map<String, Any?>? = null,
) : CallRecorded {
  @InternalCallApi override val call: CallRecord = call

  @InternalCallApi override val fieldValues: Map<String, Any?>? = fieldValues

  override fun equals(other: Any?): Boolean = other is CallValue && other::class == this::class && other.call == call
  override fun hashCode(): Int = call.hashCode()
  override fun toString(): String = "${this::class.simpleName}$call"
}

/**
 * A recorded scope (MS4-22, G3): the guest's `DrawScope`, `DrawTransform`, `GraphicsLayerScope` or
 * `Path`. Every call on it is a command `{"c":<lock tag>,"a":{args},"b":{block:[commands]}}`, kept in
 * order; the host replays them on its real scope. Called by generated code only.
 */
@InternalCallApi
public interface ScopeRecording {
  /**
   * The recorder every view of one recording shares (H1): the outer scope, a nested block's receiver
   * and `this@Canvas` all write to its top list, so a call through an outer scope inside a nested
   * block lands inside that block.
   */
  public val stack: CommandStack

  /** Appends one command: [tag] from the shared `values` lock, the passed [args], and the nested [blocks] (name → commands). */
  public fun recordCommand(tag: Int, args: JsonObject, blocks: JsonObject?): Unit = stack.record(tag, args, blocks)

  /**
   * Appends one command whose arguments are built by [args], which only CONVERTS values the screen passed (a brush to its record, a shape
   * to its corners): no app code runs in it. When a conversion throws (a value no call can carry: a custom shape, a theme shape on a host
   * without the snapshot, a colour only the host can evaluate), the stack's [CommandStack.conversionFailure] decides: none (a unit test, a
   * host replay) rethrows; the guest's recorded blocks set one that throws in a debug build and reports once in a release build, leaving
   * out this command only. An exception of the app's own is never here: it passes the way it always did.
   */
  public fun recordConverted(tag: Int, args: () -> JsonObject, blocks: JsonObject?): Unit = recordConverted(tag, "a draw or layer call", args, blocks)

  /** As the other `recordConverted`; [call] is the call's name (`DrawScope.drawText`), which a message about a refused value says. */
  public fun recordConverted(tag: Int, call: String, args: () -> JsonObject, blocks: JsonObject?) {
    val a = converted(stack, call, args) ?: return
    stack.record(tag, a, blocks)
  }

  /** The commands recorded so far, as the wire's array (a snapshot: later calls are not in it). */
  public val recorded: kotlinx.serialization.json.JsonArray get() = stack.root
}

/**
 * The one recorder behind every view of a recording (MS4-22, G3): a stack of command lists, and the
 * drawing size the guest sees. A nested block pushes a list, runs, and pops it into its command's `b`.
 * [size] is what `size` reads: it is the host's size, narrowed by `inset` while a block of it runs.
 * [sizeRead] says whether the guest read it at all, so a block that never does can be sent before the
 * host has reported a size.
 */
@InternalCallApi
public class CommandStack(size: androidx.compose.ui.geometry.Size = androidx.compose.ui.geometry.Size.Zero) {
  private val lists = arrayListOf<MutableList<JsonElement>>(mutableListOf())

  /** The current drawing size; generated code narrows it inside `inset` and restores it after. */
  public var size: androidx.compose.ui.geometry.Size = size

  /** True once the guest has read `size` (not when a nested recorder was given it). */
  public var sizeRead: Boolean = false
    private set

  /** A read of `size` by the guest. */
  public fun readSize(): androidx.compose.ui.geometry.Size {
    sizeRead = true
    return size
  }

  /**
   * What a failed conversion of a command's arguments does ([recordConverted]); null rethrows it. A debug recording throws
   * it again (the screen's composition fails where the value was passed); a release recording reports it once and returns,
   * so the command is left out and the rest of the block is recorded.
   */
  public var conversionFailure: ((Exception) -> Unit)? = null

  /**
   * What is done about a part of a value that cannot cross when the call is still worth replaying without it (a text style's localeList): it is
   * told the message, and the part is left out. Null refuses the whole value, as a debug recording does.
   */
  internal var partLeftOut: ((String) -> Unit)? = null

  /** Called by [recordConverted]. */
  public fun conversionFailed(e: Exception) {
    val handler = conversionFailure ?: throw e
    handler(e)
  }

  public fun record(tag: Int, args: JsonObject, blocks: JsonObject?) {
    lists[lists.lastIndex] += buildJsonObject {
      put("c", JsonPrimitive(tag))
      if (args.isNotEmpty()) put("a", args)
      if (blocks != null) put("b", blocks)
    }
  }

  /** A nested block starts: later commands go to a new list. */
  public fun beginBlock() {
    lists += mutableListOf<JsonElement>()
  }

  /** The nested block ended: its commands. */
  public fun endBlock(): kotlinx.serialization.json.JsonArray = kotlinx.serialization.json.JsonArray(lists.removeAt(lists.lastIndex))

  /** The outermost list: everything recorded at the top level (a snapshot). */
  public val root: kotlinx.serialization.json.JsonArray get() = kotlinx.serialization.json.JsonArray(lists.first().toList())

  /** Whether a nested block is being recorded. */
  internal val nested: Boolean get() = lists.size > 1

  /** How many commands [take] would give. */
  internal val waiting: Int get() = if (nested) 0 else lists.first().size

  /** Takes out what was recorded at the top level so far. */
  internal fun take(): kotlinx.serialization.json.JsonArray = root.also { lists.first().clear() }

  /**
   * A builder's `reset()` or `rewind()` (H3): what was recorded before cannot matter to the host, so
   * the list starts again, keeping only the last command whose tag is in [keep] (`fillType`, which a
   * reset does not clear). The caller records the reset itself after this.
   */
  public fun restart(keep: IntArray) {
    val list = lists[lists.lastIndex]
    val kept = list.lastOrNull { c -> (c as JsonObject)["c"].let { it is JsonPrimitive && it.content.toInt() in keep } }
    list.clear()
    if (kept != null) list += kept
  }
}
