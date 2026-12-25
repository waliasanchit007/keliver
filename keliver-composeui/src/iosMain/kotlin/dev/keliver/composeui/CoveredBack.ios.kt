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
package dev.keliver.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidedValue
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner

/** The navigation event dispatcher, which [CoveredBack] covers, is the only one here. */
@Composable
internal actual fun coveredPlatformBack(covered: Boolean): ProvidedValue<*>? = null

/** The scene provides its own to every window, so [owner] takes its place in all of them. */
@Composable
internal actual fun provideInThisWindow(owner: ChildOwner): ProvidedValue<*> = LocalNavigationEventDispatcherOwner provides owner
