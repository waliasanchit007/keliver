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
package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * `keliver.hostHttp@2` and `keliver.hostStorage@1`: this host declares them (HostFeatures.kt), because its HostHttp serves
 * bytes and repeated names, and because it binds HostStorage. A guest refuses such a request, with a message, on a host that
 * does not declare the first. `keliver.hostHttp@3`: it tells a guest that asks how far its request is. Both
 * only while the host has an API base, because it binds HostHttp only then. `keliver.hostSql@1`: it binds HostSqlDriver, always.
 */
class HostServicesFeatureTest {
  @Test
  fun thisLineDeclaresTheHttpServicesLevel() {
    assertTrue("keliver.hostHttp@2" in HostFeatures.implemented, "${HostFeatures.implemented}")
    assertTrue("keliver.hostHttp@3" in HostFeatures.implemented, "${HostFeatures.implemented}")
  }

  @Test
  fun withoutAnApiBaseTheHostDeclaresNoHttpAndAllTheRest() {
    assertEquals(HostFeatures.implemented, HostFeatures.declaredWith(httpBound = true))
    assertEquals(HostFeatures.implemented - setOf("keliver.hostHttp@2", "keliver.hostHttp@3"), HostFeatures.declaredWith(httpBound = false))
  }

  @Test
  fun thisLineDeclaresSql() {
    assertTrue("keliver.hostSql@1" in HostFeatures.implemented, "${HostFeatures.implemented}")
  }

  @Test
  fun thisLineDeclaresStorage() {
    assertTrue("keliver.hostStorage@1" in HostFeatures.implemented, "${HostFeatures.implemented}")
  }
}
