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
 * `keliver.backGesture@1`: this host declares it (HostFeatures.kt), because Keliver's `TreehouseContent` forwards a back
 * gesture's progress to a guest that registers for it. A guest registers only on a host that declares it; none does in 0.5.0.
 */
class BackGestureFeatureTest {
  @Test
  fun thisLineDeclaresTheBackGesture() {
    assertTrue("keliver.backGesture@1" in HostFeatures.implemented, "${HostFeatures.implemented}")
  }
}
