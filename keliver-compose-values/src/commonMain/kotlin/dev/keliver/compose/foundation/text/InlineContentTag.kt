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
package dev.keliver.compose.foundation.text

/**
 * The annotation tag Compose's text layout reads an inline content id from. Declared here, beside the guest's one `AnnotatedString`
 * (which names it), and re-exported by Compose's name: a screen's `import androidx.compose.foundation.text.INLINE_CONTENT_TAG` is unchanged.
 */
public const val INLINE_CONTENT_TAG: String = "androidx.compose.foundation.text.inlineContent"
