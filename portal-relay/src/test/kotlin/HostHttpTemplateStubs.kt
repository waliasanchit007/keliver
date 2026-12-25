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
package hosthttptemplate

/** What the Android host's OkHttpHostHttp.kt takes from the rest of the host (KeliverHost.kt) and from the Android build. */
internal const val TAG: String = "KeliverHost"

internal object BuildConfig {
  const val DEBUG: Boolean = true
}

/** What CallGates.kt and its tests take from StartPolicy.kt, which is compiled in its own package. */
internal typealias CallGate = hosttemplate.CallGate
internal typealias LoadFence = hosttemplate.LoadFence
