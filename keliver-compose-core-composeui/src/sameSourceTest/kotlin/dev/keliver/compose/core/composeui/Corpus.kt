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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable

/**
 * One sample of the generated same-source corpus (MS4-05a, keliver-compose-generator's CorpusEmit.kt):
 * its [id] (the declaration and the mode, the same in the guest and the native copy) and its content.
 * Both generated copies (`samples/guest/GeneratedCorpus.kt`, `samples/native/GeneratedCorpus.kt`) list
 * theirs in the same order; [CorpusTest] renders each pair and counts the differing pixels.
 */
internal class CorpusEntry(val id: String, val content: @Composable () -> Unit)

/** Whether [CorpusTest] runs on this platform: always on the JVM; on the iOS simulator only in the nightly (Q6). */
internal expect fun corpusEnabled(): Boolean
