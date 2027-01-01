/*
 * Copyright (C) 2027 Keliver contributors.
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
package dev.keliver.org.jetbrains.compose.resources

import dev.keliver.compose.wire.KeliverGeneratedApi

class DrawableResource(private val text: String) {
  override fun toString() = text

  companion object {
    @KeliverGeneratedApi
    fun of(name: String, sha256: String, widthDp: Float, heightDp: Float) = DrawableResource("$name $sha256 $widthDp x $heightDp")
  }
}
