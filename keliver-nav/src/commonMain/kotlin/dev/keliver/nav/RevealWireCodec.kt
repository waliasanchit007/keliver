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
@file:OptIn(ExperimentalKeliverNavKindApi::class)

package dev.keliver.nav

/**
 * The text of the container's `revealAnswers` and `revealAck` (the extras level 6 members of `ExtraRetained`), in the shapes
 * `core-extras.lock.json` locks:
 *
 * ```
 * revealAnswers  [{"t":token,"o":"bind"|"noNavigation"|"otherKind"|"cancelled","k":entryKey}]   ("" for none; "k" only for bind)
 * revealAck      {"t":token,"e":{entryKey:epoch}}                                                ("" for none)
 * ```
 *
 * Written by hand: keliver-nav takes no serialization library. The host reads it with its own (`RevealWireText` in
 * keliver-compose-core-composeui), and a test there reads what this writes through the real protocol.
 *
 * @form reveal-answers v1
 * @form reveal-ack v1
 */
internal object RevealWireCodec {
  fun answers(wire: RevealWire): String {
    if (wire.answers.isEmpty()) return ""
    return wire.answers.joinToString(separator = ",", prefix = "[", postfix = "]") { answer ->
      when (val outcome = answer.outcome) {
        is RevealOutcome.Bind -> "{\"t\":${answer.token},\"o\":\"bind\",\"k\":${quote(outcome.entryKey)}}"
        is RevealOutcome.Decline -> "{\"t\":${answer.token},\"o\":\"${outcome.reason.wireName()}\"}"
      }
    }
  }

  fun ack(wire: RevealWire): String {
    val ack = wire.ack ?: return ""
    val entries = ack.entries.entries.joinToString(separator = ",") { (key, epoch) -> "${quote(key)}:$epoch" }
    return "{\"t\":${ack.token},\"e\":{$entries}}"
  }

  fun text(wire: RevealWire): KeliverNavRevealWire = KeliverNavRevealWire(answers(wire), ack(wire))

  private fun RevealDeclineReason.wireName(): String = when (this) {
    RevealDeclineReason.NoNavigation -> "noNavigation"
    RevealDeclineReason.OtherKind -> "otherKind"
    RevealDeclineReason.Cancelled -> "cancelled"
  }

  private fun quote(text: String): String = buildString {
    append('"')
    for (c in text) {
      when {
        c == '"' -> append("\\\"")
        c == '\\' -> append("\\\\")
        c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
        else -> append(c)
      }
    }
    append('"')
  }
}

/** The container reads [KeliverNavReveal.wire] in its own composition; nothing is published on the side. */
internal object NoRevealChannel : RevealChannel {
  override fun publish(wire: RevealWire) = Unit
}
