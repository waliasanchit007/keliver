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

// A stand-in for a generated group's guest constants (keliver-compose-generator writes these).
public object ComposeApi {
  public const val KEY: String = "10"
  public const val LEVEL: Int = 19
  public const val MANIFEST_ITEM: String = "keliver.compose[10@19]"
}

// The values lock's, as keliver-compose-calls carries it.
public object ValuesComposeApi {
  public const val MANIFEST_ITEM: String = "keliver.compose[values@1]"
}
