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
package dev.keliver.compose.coil.composeui

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The image addresses a guest may not have the host read (the generated `refusedImageAddress`). */
class RefusedImageAddressTest {
  @Test fun theDevicesFilesAndContentProvidersAreRefused() {
    for (address in listOf(
      "file:///data/data/app/shared_prefs/a.xml",
      "FILE:///sdcard/a.png",
      "file:/sdcard/a.png",
      "content://media/external/images/1",
      "Content://contacts/people/1/photo",
      "jar:file:///sdcard/a.zip!/a.png",
      "/sdcard/a.png",
      "data/data/app/a.png",
      "//host/a.png",
      "file:///android_asset/../data/data/app/a.png",
      "file:///android_asset/%2E%2E/a.png",
    )) {
      assertTrue(refusedImageAddress(address), address)
    }
  }

  /** Coil percent-decodes a scheme before it uses it: `fi%6Ce:` is read from disk as `file:`. */
  @Test fun aPercentEncodedSchemeIsRefused() {
    for (address in listOf(
      "fi%6Ce:///data/data/app/shared_prefs/a.xml",
      "ja%72:file:///sdcard/a.zip!/a.png",
      "FI%4cE:///sdcard/a.png",
      " fi%6Ce:///sdcard/a.png",
    )) {
      assertTrue(refusedImageAddress(address), address)
    }
  }

  @Test fun networkDataAndAssetAddressesStay() {
    for (address in listOf(
      "https://example.com/a.png",
      "http://example.com/a.png",
      // A `%` after the scheme is an ordinary escape.
      "https://host/a%20b.png",
      "https://host/a:b%6C.png",
      "data:image/png;base64,AAAA",
      "android.resource://com.example/drawable/a",
      "file:///android_asset/images/a.png",
      "fake://image",
      "",
    )) {
      assertFalse(refusedImageAddress(address), address)
    }
  }
}
