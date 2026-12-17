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
 * The test-side twin of core-composeui's `CorpusEntry` (`Corpus.kt`, without its `expect`): the generated
 * guest corpus files (`samples/guest/GeneratedCorpus*.kt`, compiled here from core's same-source folder)
 * list their samples as these. Same package, so the generated files compile unchanged.
 */
internal class CorpusEntry(val id: String, val content: @Composable () -> Unit)
