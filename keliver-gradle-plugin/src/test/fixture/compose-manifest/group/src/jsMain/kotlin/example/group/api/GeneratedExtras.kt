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
package example.group.api

// A stand-in for core's hand-written extras' constants (MS4-23, design §33.2), which core's guest module carries
// beside its ComposeApi. In a file of its own so FixtureTest can leave it out (-PnoExtrasMarker: a core from before it).
public object ExtrasApi {
  public const val KEY: String = "extras"
  public const val LEVEL: Int = 1
  public const val MANIFEST_ITEM: String = "keliver.compose[extras@1]"
}
