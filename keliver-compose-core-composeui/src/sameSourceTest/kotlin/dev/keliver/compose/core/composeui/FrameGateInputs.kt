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

/**
 * The lines of a checked-in expected list of `ProductCorpusFrameGateTest` (`frame-gate.expected.txt`, `frame-gate-shell.expected.txt`).
 * The JVM reads [name] from the module directory (the test's working directory); the iOS simulator reads the same file from there
 * (the build passes the directory as `GATE_IOS_INPUTS`). The first simulator run (2026-12-19) matched the JVM's lists exactly, so
 * the two platforms share one list; a platform that diverges would need its own.
 */
internal expect fun expectedList(name: String): List<String>
