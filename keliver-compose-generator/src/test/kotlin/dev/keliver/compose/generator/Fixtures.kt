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
package dev.keliver.compose.generator

import java.io.File

/**
 * The generator's frozen, test-only fixture config (MS4-40 S4): a copy of the prototype's config and locks as
 * they were when the prototype left the tests, under the group name `rich`. No product group reads it and
 * nothing generates from it; it is the one big config the emitter's tests run against, so a change to a product
 * group's config does not move a test that is about the emitter. Edit it only to follow the emitter, never to
 * follow a product group. The folder is a declared input of the `test` task (build.gradle).
 */
internal fun fixture(name: String): File = File("src/test/fixtures/$name")

/** A group's config or lock by file name (`core.json`, `rich.lock.json`): the fixture group's are in the fixtures folder. */
internal fun configFile(name: String): File = if (name.startsWith("rich.")) fixture(name) else File(name)
