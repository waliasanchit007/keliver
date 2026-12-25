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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.wire

import dev.keliver.compose.material.icons.Icons
import dev.keliver.compose.material.icons.materialIcon
import dev.keliver.compose.material.icons.materialPath
import dev.keliver.compose.ui.graphics.vector.ImageVector
import kotlin.test.Test
import kotlin.test.assertEquals

// A copied Material icon file is an extension of one of these, whatever its style.
private val Icons.Sharp.Own: ImageVector get() = own("Sharp.Own")
private val Icons.TwoTone.Own: ImageVector get() = own("TwoTone.Own")
private val Icons.AutoMirrored.Rounded.Own: ImageVector get() = own("AutoMirrored.Rounded.Own")
private val Icons.AutoMirrored.Sharp.Own: ImageVector get() = own("AutoMirrored.Sharp.Own")
private val Icons.AutoMirrored.TwoTone.Own: ImageVector get() = own("AutoMirrored.TwoTone.Own")

private fun own(name: String): ImageVector = materialIcon(name) { materialPath { moveTo(1f, 2f) } }

class IconReceiversTest {
  @Test fun aCopiedMaterialFileFindsItsReceiver() {
    val icons = listOf(Icons.Sharp.Own, Icons.TwoTone.Own, Icons.AutoMirrored.Rounded.Own, Icons.AutoMirrored.Sharp.Own, Icons.AutoMirrored.TwoTone.Own)
    assertEquals(5, icons.map { it.name }.distinct().size)
    assertEquals(true, icons.all { it.isOwn })
  }
}
