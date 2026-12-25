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
package dev.keliver.gradle

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import org.junit.Test

class SavedEnumsWarningTest {
  private val release = KOTLIN_VERSION.substringBeforeLast('.')

  @Test fun theTestedKotlinIsQuietAndAnOlderPatchToo() {
    assertThat(savedEnumsWarning(":guest", KOTLIN_VERSION)).isNull()
    assertThat(savedEnumsWarning(":guest", "$release.0")).isNull()
  }

  @Test fun aNewerPatchIsNamedAsUntestedWithTheSwitch() {
    for (version in listOf("$release.99", "$release.99-RC2")) {
      val warning = assertThat(savedEnumsWarning(":guest", version)).isNotNull()
      warning.contains(":guest uses $version")
      warning.contains("was not tested with it")
      warning.contains("keliver.savedEnums=false")
    }
  }

  @Test fun anotherReleaseNeedsASaverAndTheSwitchHidesThat() {
    for (version in listOf("2.99.0", "2.99.0-Beta1", "1.9.24")) {
      val warning = assertThat(savedEnumsWarning(":guest", version)).isNotNull()
      warning.contains("needs a Saver")
      warning.contains("keliver.savedEnums=false")
    }
  }
}
