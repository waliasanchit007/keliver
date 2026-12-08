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
package dev.keliver.portal.ingest

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** MS4-17i: factories are keyed by the lock's tag; two groups may list one factory again, never two different ones under a tag. */
class ComposeCatalogFactoryTagTest {
  private fun group(name: String, factoryName: String, param: String = "containerColor") =
    """{"group":"$name","widgets":[],"modifiers":[],"factories":[{"owner":"a.Defaults","name":"$factoryName","tag":7,"returns":"a.Colors","params":[{"name":"$param","tag":1,"type":"a.Color"}]}]}"""

  @Test fun theSameFactoryListedByTwoGroupsMergesToOne() {
    val catalog = ComposeCatalog.parse(group("core", "colors"), group("gatea", "colors"))
    assertEquals(1, catalog.factories.size)
  }

  @Test fun twoDifferentFactoriesUnderOneTagAreRefused() {
    val e = assertFailsWith<IllegalStateException> { ComposeCatalog.parse(group("core", "colors"), group("pickers", "other")) }
    assertTrue("factory tag 7" in e.message.orEmpty(), e.message)
    assertFailsWith<IllegalStateException> { ComposeCatalog.parse(group("core", "colors"), group("pickers", "colors", param = "contentColor")) }
  }
}
