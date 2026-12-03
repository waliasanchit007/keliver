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
import kotlin.test.assertTrue

/**
 * `keliver.focus@1`: this host declares it (HostFeatures.kt), because it renders the focus modifiers
 * (tags 505 to 510) from Keliver's core composeui library. A guest sends them only to a host that declares it.
 */
class FocusFeatureTest {
  @Test
  fun thisLineDeclaresFocus() {
    assertTrue("keliver.focus@1" in HostFeatures.implemented, "${HostFeatures.implemented}")
  }
}
