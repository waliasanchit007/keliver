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
package dev.keliver.compose.animation.core

/**
 * Opt-in (at ERROR, MS4-21) for animation that runs on the GUEST's clock: `Animatable` and its
 * factories. Each frame's value is a new property or modifier value, so one change crosses the
 * bridge per frame while it runs, and a guest on a mid-range phone cannot sustain a frame rate that
 * looks like an animation. The host-clocked alternatives are `animateFloatAsState`,
 * `animateDpAsState` and `animateColorAsState`: the host runs the animation where the value is
 * used and nothing crosses the bridge while it runs.
 *
 * Opt in where the guest clock is really what the screen needs (a value the guest must read every
 * frame, a measurement bench): `@OptIn(KeliverGuestClockedAnimation::class)`.
 */
@RequiresOptIn(
  level = RequiresOptIn.Level.ERROR,
  message = "Keliver: Animatable runs on the guest's clock and sends one change over the bridge per frame. " +
    "Use animateFloatAsState, animateDpAsState or animateColorAsState, which the host animates on its own frame clock, " +
    "or opt in with @OptIn(KeliverGuestClockedAnimation::class) if the guest must own every frame.",
)
@Retention(AnnotationRetention.BINARY)
@Target(
  AnnotationTarget.CLASS,
  AnnotationTarget.FUNCTION,
  AnnotationTarget.PROPERTY,
  AnnotationTarget.CONSTRUCTOR,
)
public annotation class KeliverGuestClockedAnimation
