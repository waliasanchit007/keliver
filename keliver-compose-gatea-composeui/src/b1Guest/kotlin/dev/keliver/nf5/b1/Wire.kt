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
package dev.keliver.nf5.b1

/*
 * NF5 B1, a SPIKE (docs/nf5-b1/README.md; docs/SHOW_BEFORE_COMPUTE.md 3.2, 3.4, 3.7). Test and bench
 * code only: compiled into keliver-compose-gatea-composeui's jvmTest and copied into the guest
 * profile; never published.
 *
 * The spike's wire is IN-BAND, in the properties gate A's container already has, so the spike changes
 * no schema: B0 and B4 give these their own properties (the entry's state and epoch, ContentEpoch, the
 * reveal's events and answers) under the schema lock.
 *
 * - An entry of the container ([ExtraRetainedEntry]) carries `id|state|epoch|kind` in its key.
 * - Its content root is a nested entry keyed `@epoch=N`: the epoch of the route its content was
 *   composed for (ContentEpoch, I14), emitted by whichever composition composes that content.
 * - The container's last child may be a control entry keyed `@ctl;a=…;k=…`: the guest's answers
 *   (one per token, the last [MAX_ANSWERS]) and its newest cancel ack with an `e_ack` per entry.
 * - A row whose click reveals a kind is wrapped in an entry keyed `@reveals=<kind>`
 *   (`Modifier.revealsPrepared(kind)` in the design).
 * - Host → guest events travel in the container's `onBack(String)`: `back:<id>` (NF1's host back),
 *   `reveal:<t>:<id>`, `cancel:<t>`, `live:<t>`.
 */

/** An entry's guest-declared state (3.5): `Shown`, `Retained` or `Prepared` (a prepared or parked entry). */
public enum class EntryState(public val code: Char) {
  Shown('S'),
  Retained('R'),
  Prepared('P'),
  ;

  public companion object {
    public fun of(code: Char): EntryState? = entries.firstOrNull { it.code == code }
  }
}

/** One answer per reveal token (3.2): `Bind(entryId)` or `Decline(reason)`. */
public data class RevealAnswer(val token: Int, val bind: Boolean, val arg: String) {
  public companion object {
    public fun bind(token: Int, entryId: String): RevealAnswer = RevealAnswer(token, true, entryId)
    public fun decline(token: Int, reason: String): RevealAnswer = RevealAnswer(token, false, reason)
    public const val NO_NAVIGATION: String = "noNavigation"
    public const val OTHER_KIND: String = "otherKind"
    public const val CANCELLED: String = "cancelled"
  }
}

/** The guest's control entry: its answers and its newest cancel ack, with an `e_ack` per entry it left. */
public data class RevealControl(
  val answers: List<RevealAnswer>,
  val ackToken: Int,
  val eAck: Map<String, Int>,
)

public object B1Wire {
  public const val MAX_ANSWERS: Int = 4
  public const val EPOCH_PREFIX: String = "@epoch="
  public const val CONTROL_PREFIX: String = "@ctl"
  public const val REVEALS_PREFIX: String = "@reveals="

  public data class EntryKey(val id: String, val state: EntryState, val epoch: Int, val kind: String?)

  public fun entryKey(id: String, state: EntryState, epoch: Int, kind: String?): String =
    "$id|${state.code}|$epoch|${kind.orEmpty()}"

  /** Null for a key that is not an entry's (a marker, or a plain NF1 key). */
  public fun parseEntryKey(key: String?): EntryKey? {
    if (key == null || key.startsWith("@")) return null
    val parts = key.split('|')
    if (parts.size != 4) return null
    val state = parts[1].singleOrNull()?.let(EntryState::of) ?: return null
    val epoch = parts[2].toIntOrNull() ?: return null
    return EntryKey(parts[0], state, epoch, parts[3].ifEmpty { null })
  }

  public fun contentEpochKey(epoch: Int): String = "$EPOCH_PREFIX$epoch"

  public fun parseContentEpoch(key: String?): Int? =
    if (key != null && key.startsWith(EPOCH_PREFIX)) key.substring(EPOCH_PREFIX.length).toIntOrNull() else null

  public fun controlKey(control: RevealControl): String = buildString {
    append(CONTROL_PREFIX)
    append(";a=")
    control.answers.joinTo(this, ",") { "${it.token}:${if (it.bind) "B" else "D"}:${it.arg}" }
    append(";k=")
    append(control.ackToken)
    for ((id, epoch) in control.eAck) append(":").append(id).append("=").append(epoch)
  }

  public fun parseControl(key: String?): RevealControl? {
    if (key == null || !key.startsWith("$CONTROL_PREFIX;")) return null
    var answers = emptyList<RevealAnswer>()
    var ack = 0
    val eAck = LinkedHashMap<String, Int>()
    for (field in key.removePrefix("$CONTROL_PREFIX;").split(';')) {
      when {
        field.startsWith("a=") -> answers = field.removePrefix("a=").split(',').filter { it.isNotEmpty() }.map {
          val (t, o, arg) = it.split(':', limit = 3)
          RevealAnswer(t.toInt(), o == "B", arg)
        }
        field.startsWith("k=") -> {
          val parts = field.removePrefix("k=").split(':')
          ack = parts[0].toInt()
          for (p in parts.drop(1)) {
            val (id, e) = p.split('=')
            eAck[id] = e.toInt()
          }
        }
      }
    }
    return RevealControl(answers, ack, eAck)
  }

  public fun revealsKey(kind: String): String = "$REVEALS_PREFIX$kind"

  public fun parseReveals(key: String?): String? =
    if (key != null && key.startsWith(REVEALS_PREFIX)) key.removePrefix(REVEALS_PREFIX) else null

  // Host → guest, through the container's onBack(String).
  public fun backEvent(id: String): String = "back:$id"

  /** `reveal(t)`, with the revealed entry and its kind (the guest checks the bind against the kind even if the entry is gone, M2). */
  public fun revealEvent(token: Int, id: String, kind: String): String = "reveal:$token:$id:$kind"
  public fun cancelEvent(token: Int): String = "cancel:$token"
  public fun liveEvent(token: Int): String = "live:$token"
}
