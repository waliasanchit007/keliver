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
package dev.keliver.treehouse

/**
 * The file of this bundle with this sha256, in base64, or null (docs/COMPOSE_GENERATOR_DESIGN.md §61). Each file is a module of the
 * bundle of its own, which the Gradle plugin writes: it puts its text into the global object `keliverFiles` under its sha256. The
 * modules run before `main`, so every file is there by now.
 */
internal expect fun fileInBundle(sha256: String): String?
