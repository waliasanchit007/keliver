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

import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation.Companion.MAIN_COMPILATION_NAME
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilerPluginSupportPlugin
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.SubpluginArtifact
import org.jetbrains.kotlin.gradle.plugin.SubpluginOption
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion

/**
 * Compiles a guest's JS code with keliver-saved-enums-compiler, so that `rememberSaveable` keeps an enum across a process death with no
 * `Saver` (applied by [KeliverComposeManifestPlugin]; nothing for an app to write).
 */
internal class SavedEnumsCompilerPlugin : KotlinCompilerPluginSupportPlugin {
  override fun apply(target: Project) {
    // A compiler plugin links against the compiler: with another Kotlin it could break the app's build, and a lost tab is the lesser harm.
    if (!supports(target.getKotlinPluginVersion())) {
      target.logger.warn(
        "keliver: this Keliver is built for Kotlin $KOTLIN_VERSION and ${target.path} uses ${target.getKotlinPluginVersion()}: " +
          "a rememberSaveable that holds an enum needs a Saver to survive a process death.",
      )
    }
  }

  override fun isApplicable(kotlinCompilation: KotlinCompilation<*>): Boolean =
    kotlinCompilation.platformType == KotlinPlatformType.js && kotlinCompilation.name == MAIN_COMPILATION_NAME &&
      supports(kotlinCompilation.target.project.getKotlinPluginVersion())

  override fun applyToCompilation(kotlinCompilation: KotlinCompilation<*>): Provider<List<SubpluginOption>> =
    kotlinCompilation.target.project.provider { emptyList() }

  override fun getCompilerPluginId(): String = "dev.keliver.saved-enums"

  override fun getPluginArtifact(): SubpluginArtifact = SubpluginArtifact("dev.keliver", "keliver-saved-enums-compiler", redwoodVersion)

  /** The same language release (2.4.x). */
  private fun supports(version: String): Boolean = version.substringBeforeLast('.') == KOTLIN_VERSION.substringBeforeLast('.')
}
