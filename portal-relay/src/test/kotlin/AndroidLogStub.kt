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
package android.util

/** The Android host's OkHttpHostHttp.kt, compiled into these tests, logs through this. */
internal object Log {
  fun w(tag: String, message: String): Int = println("$tag W $message").let { 0 }

  fun e(tag: String, message: String): Int = println("$tag E $message").let { 0 }
}
