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
package dev.keliver.portal.ingest

import java.security.MessageDigest
import org.jetbrains.kotlin.com.intellij.psi.PsiComment
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace
import org.jetbrains.kotlin.psi.KtFile

/**
 * U83: the identity of a component's definition file, for the editor's table of migration recipes (`RecipeExpansions`).
 *
 * The fingerprint is the SHA-256 (hex) of the file's tokens joined by one space, after removing comments (line, block and KDoc)
 * and whitespace, and NOTHING else: an edited default, a renamed parameter, a changed branch, a different import or package, or a
 * changed string literal (its characters are kept as written) all change it. The whole file is read, not the one function,
 * because a recipe's body reaches into its file's helpers (`colorForRole`).
 */
object ComponentFingerprint {
  fun of(file: KtFile): String {
    val tokens = ArrayList<String>()

    fun walk(e: PsiElement) {
      if (e is PsiComment || e is PsiWhiteSpace) return
      var c: PsiElement? = e.firstChild
      if (c == null) {
        if (e.textLength > 0) tokens += e.text
        return
      }
      while (c != null) {
        walk(c)
        c = c.nextSibling
      }
    }
    walk(file)
    val digest = MessageDigest.getInstance("SHA-256").digest(tokens.joinToString(" ").toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
  }

  /** [of] for a file's text (line endings do not matter: they are whitespace). */
  fun of(fileName: String, source: String): String = of(PsiEnv.parse(fileName, LineEndings.toLf(source)))
}
