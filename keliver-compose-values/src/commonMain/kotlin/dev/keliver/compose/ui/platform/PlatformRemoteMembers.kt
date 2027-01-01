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
package dev.keliver.compose.ui.platform

/**
 * The platform locals' wire numbers (docs/COMPOSE_GENERATOR_DESIGN.md §45.8), shared by the guest's proxy and the host's
 * dispatcher: the members of the one `PlatformCommands` remote object. A member number is never reused.
 *
 * - [OpenUri]: `{"uri": String}`, on the host's `LocalUriHandler`.
 * - [SetClipboardText]: `{"text": String}`, on the host's clipboard (plain text).
 * - [ShowKeyboard] and [HideKeyboard]: no arguments, on the host's `LocalSoftwareKeyboardController`.
 * - [PerformHapticFeedback]: `{"type": Int}`, one of [HapticCodes].
 * - [SetSystemBarIcons]: `{"status": Boolean|null, "navigation": Boolean|null}`, whether each bar's icons are dark; null: the
 *   host's own choice. Sent only to a host that declares `keliver.systemBars@1`, so it is in no lock.
 */
@Suppress("ktlint:standard:property-naming")
@dev.keliver.compose.wire.KeliverGeneratedApi
public object PlatformRemoteMembers {
  public const val OpenUri: Int = 1
  public const val SetClipboardText: Int = 2
  public const val ShowKeyboard: Int = 3
  public const val HideKeyboard: Int = 4
  public const val PerformHapticFeedback: Int = 5
  public const val SetSystemBarIcons: Int = 6
}

/**
 * `HapticFeedbackType`'s entries as the wire carries them. A code this host does not know (a newer guest's) is a failed
 * command, never a different effect. Codes are never reused.
 */
@Suppress("ktlint:standard:property-naming")
@dev.keliver.compose.wire.KeliverGeneratedApi
public object HapticCodes {
  public const val LongPress: Int = 0
  public const val TextHandleMove: Int = 1
  public const val Confirm: Int = 2
  public const val ContextClick: Int = 3
  public const val GestureEnd: Int = 4
  public const val GestureThresholdActivate: Int = 5
  public const val Reject: Int = 6
  public const val SegmentFrequentTick: Int = 7
  public const val SegmentTick: Int = 8
  public const val ToggleOff: Int = 9
  public const val ToggleOn: Int = 10
  public const val VirtualKey: Int = 11
  public const val KeyboardTap: Int = 12
}
