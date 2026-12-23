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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.ui.hapticfeedback

import dev.keliver.compose.ui.platform.HapticCodes
import kotlin.jvm.JvmInline

/** Compose's `HapticFeedback` (`LocalHapticFeedback.current`): the host performs it, through its own haptic feedback. */
public interface HapticFeedback {
  public fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType)
}

/**
 * Compose's `HapticFeedbackType`, the entries a host can perform on every platform (the wire carries a code, [HapticCodes];
 * what the device does for an entry is the host's: iOS has a coarser set, and Compose maps the rest).
 */
@JvmInline
public value class HapticFeedbackType internal constructor(internal val code: Int) {
  public companion object {
    public val LongPress: HapticFeedbackType = HapticFeedbackType(HapticCodes.LongPress)
    public val TextHandleMove: HapticFeedbackType = HapticFeedbackType(HapticCodes.TextHandleMove)
    public val Confirm: HapticFeedbackType = HapticFeedbackType(HapticCodes.Confirm)
    public val ContextClick: HapticFeedbackType = HapticFeedbackType(HapticCodes.ContextClick)
    public val GestureEnd: HapticFeedbackType = HapticFeedbackType(HapticCodes.GestureEnd)
    public val GestureThresholdActivate: HapticFeedbackType = HapticFeedbackType(HapticCodes.GestureThresholdActivate)
    public val Reject: HapticFeedbackType = HapticFeedbackType(HapticCodes.Reject)
    public val SegmentFrequentTick: HapticFeedbackType = HapticFeedbackType(HapticCodes.SegmentFrequentTick)
    public val SegmentTick: HapticFeedbackType = HapticFeedbackType(HapticCodes.SegmentTick)
    public val ToggleOff: HapticFeedbackType = HapticFeedbackType(HapticCodes.ToggleOff)
    public val ToggleOn: HapticFeedbackType = HapticFeedbackType(HapticCodes.ToggleOn)
    public val VirtualKey: HapticFeedbackType = HapticFeedbackType(HapticCodes.VirtualKey)
    public val KeyboardTap: HapticFeedbackType = HapticFeedbackType(HapticCodes.KeyboardTap)

    /** Every entry, as Compose's. */
    public fun values(): List<HapticFeedbackType> = listOf(
      Confirm, ContextClick, GestureEnd, GestureThresholdActivate, KeyboardTap, LongPress, Reject, SegmentFrequentTick,
      SegmentTick, TextHandleMove, ToggleOff, ToggleOn, VirtualKey,
    )
  }
}
