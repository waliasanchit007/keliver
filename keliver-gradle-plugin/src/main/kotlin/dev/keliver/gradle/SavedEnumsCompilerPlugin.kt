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
 * `Saver` (applied by [KeliverComposeManifestPlugin]; nothing for an app to write). `keliver.savedEnums=false` builds the guest without it.
 */
internal class SavedEnumsCompilerPlugin : KotlinCompilerPluginSupportPlugin {
  override fun apply(target: Project) {
    if (isOn(target)) savedEnumsWarning(target.path, target.getKotlinPluginVersion())?.let(target.logger::warn)
  }

  override fun isApplicable(kotlinCompilation: KotlinCompilation<*>): Boolean =
    kotlinCompilation.platformType == KotlinPlatformType.js && kotlinCompilation.name == MAIN_COMPILATION_NAME &&
      isOn(kotlinCompilation.target.project) && isSupported(kotlinCompilation.target.project.getKotlinPluginVersion())

  override fun applyToCompilation(kotlinCompilation: KotlinCompilation<*>): Provider<List<SubpluginOption>> =
    kotlinCompilation.target.project.provider { emptyList() }

  override fun getCompilerPluginId(): String = "dev.keliver.saved-enums"

  override fun getPluginArtifact(): SubpluginArtifact = SubpluginArtifact("dev.keliver", "keliver-saved-enums-compiler", redwoodVersion)

  /** Through a provider, so that the configuration cache knows the property: a change of it configures the build again. */
  private fun isOn(project: Project): Boolean =
    !project.providers.gradleProperty(SWITCH).getOrElse("true").trim().equals("false", ignoreCase = true)
}

/** What the build says about a guest on Kotlin [version]; null for the one this Keliver was tested with, and older ones of its release. */
internal fun savedEnumsWarning(project: String, version: String): String? {
  val uses = "keliver: this Keliver is built for Kotlin $KOTLIN_VERSION and $project uses $version: "
  return when {
    !isSupported(version) ->
      uses + "a rememberSaveable that holds an enum needs a Saver to survive a process death. " +
        "To hide this warning, set $SWITCH=false in the build's gradle.properties."

    patch(version) > patch(KOTLIN_VERSION) ->
      uses + "keliver-saved-enums-compiler, by which a rememberSaveable keeps an enum, was not tested with it. If the guest does not " +
        "compile, set $SWITCH=false in the build's gradle.properties: an enum then needs a Saver. That hides this warning too."

    else -> null
  }
}

private const val SWITCH = "keliver.savedEnums"

/**
 * The same language release (2.4.x). A compiler plugin links against the compiler: with another Kotlin it could break the app's build, and
 * a lost tab is the lesser harm.
 */
private fun isSupported(version: String): Boolean = version.substringBeforeLast('.') == KOTLIN_VERSION.substringBeforeLast('.')

/** 30 of 2.4.30-RC2. */
private fun patch(version: String): Int = version.substringAfterLast('.').takeWhile(Char::isDigit).toIntOrNull() ?: 0
