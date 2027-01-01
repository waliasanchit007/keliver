/*
 * Copyright (C) 2027 Keliver contributors.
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
package dev.keliver.widget.compose

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.RedwoodCodegenApi

/**
 * The files a guest's bundle carries (docs/COMPOSE_GENERATOR_DESIGN.md §61), for the widget that draws one: the widget is sent a
 * file's sha256 and asks here for its bytes. What comes back is the guest's word only: whoever asks checks it against the hash.
 */
@RedwoodCodegenApi
public fun interface BundledFiles {
  /** The file with this sha256 (64 lower-case hex digits) in base64, or null when the bundle has none. Waits for a guest that is still starting. */
  public suspend fun read(sha256: String): String?
}

/** The [BundledFiles] of the guest whose widgets are drawn here (`TreehouseContent` provides them); null in a saved first frame and in a preview. */
@RedwoodCodegenApi
public val LocalBundledFiles: ProvidableCompositionLocal<BundledFiles?> = staticCompositionLocalOf { null }
