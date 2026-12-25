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
package dev.keliver.compose.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.LocalHostDarkMode

/**
 * As `androidx.compose.foundation.isSystemInDarkTheme`: the host's answer (the system's setting, not the app's theme), as
 * `UiConfiguration.darkMode` carries it. The caller is composed again when the user changes the setting, and for no other
 * change of the configuration.
 */
@OptIn(RedwoodCodegenApi::class)
@Composable
@ReadOnlyComposable
public fun isSystemInDarkTheme(): Boolean = LocalHostDarkMode.current
