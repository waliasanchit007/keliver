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
package dev.keliver.portal.migrate

import dev.keliver.portal.ingest.PsiEnv
import org.jetbrains.kotlin.com.intellij.psi.PsiComment
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtImportList
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtValueArgument

/** What the tool did, or would not do, at one place. */
data class Finding(val line: Int, val subject: String, val converted: Boolean, val message: String) {
  override fun toString(): String = "${if (converted) "converted" else "REPORTED "} line $line $subject: $message"
}

/** The converted source, and every finding. [reported] is what a person must still do by hand. */
data class Outcome(val source: String, val findings: List<Finding>) {
  val reported: List<Finding> get() = findings.filter { !it.converted }
  val convertedCount: Int get() = findings.count { it.converted }
}

/**
 * The migration tool's core (MS4-31, Q13): a legacy screen's source in, the same source with the calls the table covers
 * rewritten to the generated Compose API, and a report of what it left.
 *
 * Method (CLAUDE.md: "prefer offset-based string surgery from one parse"): ONE PSI parse
 * (portal-ingest's [PsiEnv]); the output is the parse tree's own text with a converted call or modifier chain
 * substituted for its node, so everything the tool does not touch (comments, blank lines, other code) survives
 * byte for byte, and a legacy call nested in a converted call's lambda is converted by the same pass. It never guesses:
 * a call whose property it cannot convert is left as written and REPORTED, and so is every call of the same name in
 * the file (the legacy and generated functions share their names, so one import cannot serve both).
 */
class Migrator(
  private val table: MappingTable = MappingTable.load(),
  /** The package the adopter copied the recipes into (their guest stubs are `dev.keliver.<this>`); the table's default when null. */
  recipesPackage: String? = null,
  /** Convert a refreshable lazy list (the recipe) although the portal reads the result as RawCode (off: it is reported). */
  private val allowRawCode: Boolean = false,
) {
  private val recipesPackage: String = recipesPackage ?: table.recipesPackage

  fun convert(fileName: String, source: String): Outcome {
    val file = PsiEnv.parse(fileName, source)
    val failedNames = mutableSetOf<String>()
    val reports = linkedSetOf<Finding>()
    reports += unsupportedLegacyUse(file, source)
    // A name that fails anywhere fails everywhere (one import cannot serve a legacy and a generated function of
    // the same name): re-run with it excluded until no new name fails. The reasons of earlier runs are kept: the
    // final run skips the names that failed, so it cannot say why.
    repeat(20) {
      val run = Run(file, source, table, recipesPackage, allowRawCode, failedNames.toSet())
      val text = run.execute()
      reports += run.findings.filter { !it.converted }
      if (run.newlyFailed.isEmpty()) {
        val all = reports + run.findings.filter { it.converted }
        return Outcome(text, all.sortedWith(compareBy({ it.line }, { it.subject })))
      }
      failedNames += run.newlyFailed
    }
    error("the migration did not settle for $fileName")
  }

  /**
   * Legacy use the tool cannot resolve by name: a star import of a legacy package, an aliased import, a fully qualified
   * call. Such a call stays as written; saying so is better than exiting 0 as if the file had nothing to convert.
   */
  private fun unsupportedLegacyUse(file: KtFile, source: String): List<Finding> {
    val out = mutableListOf<Finding>()
    fun lineOf(offset: Int) = source.substring(0, offset).count { it == '\n' } + 1
    for (import in file.importDirectives) {
      val fq = import.importedFqName?.asString() ?: continue
      val legacy = LEGACY_PACKAGES.keys.any { "$fq.".startsWith(it) }
      if (legacy && import.isAllUnder) {
        out += Finding(lineOf(import.textRange.startOffset), "import $fq.*", false, "a star import of a legacy package: the tool resolves legacy calls by explicit imports; list the imports and run it again")
      } else if (legacy && import.aliasName != null) {
        out += Finding(lineOf(import.textRange.startOffset), "import $fq as ${import.aliasName}", false, "an aliased legacy import is not resolved: rename the alias away and run it again")
      }
    }
    var offset = 0
    for (text in source.lines()) {
      if (!text.trim().startsWith("import ") && LEGACY_PACKAGES.keys.any { text.contains(it) }) {
        out += Finding(lineOf(offset), "fully qualified legacy name", false, "a fully qualified legacy reference is not converted: import it by name and run the tool again")
      }
      offset += text.length + 1
    }
    // A Compose screen is not this tool's input: saying nothing would read as "all is well" for a file that
    // does not compile in a guest.
    val compose = file.importDirectives.filter { import ->
      // The dot: a star import's name is the package alone.
      val fq = "${import.importedFqName?.asString().orEmpty()}."
      COMPOSE_SCREEN_PACKAGES.any { fq.startsWith(it) } && !fq.startsWith("androidx.compose.runtime.")
    }
    if (compose.isNotEmpty()) {
      val count = if (compose.size == 1) "1 Compose import" else "${compose.size} Compose imports"
      out += Finding(
        lineOf(compose.first().textRange.startOffset),
        "Compose imports",
        false,
        "$count: this tool converts only legacy keliver screens. For a Compose screen change androidx.compose. to " +
          "dev.keliver.compose. in the imports (androidx.compose.runtime.* stays), and replace activity, navigation, " +
          "lifecycle and coil imports as docs/MOVING_A_COMPOSE_SCREEN.md says",
      )
    }
    return out
  }
}

private val LEGACY_PACKAGES = mapOf(
  "dev.keliver.material.compose." to "KeliverMaterial",
  "dev.keliver.layout.compose." to "RedwoodLayout",
  "dev.keliver.lazylayout.compose." to "RedwoodLazyLayout",
)

/** What a Jetpack Compose screen imports and a guest cannot compile (the Compose runtime excepted). */
private val COMPOSE_SCREEN_PACKAGES = listOf("androidx.compose.", "androidx.activity.", "androidx.navigation.", "androidx.lifecycle.", "coil3.")

/** The legacy OutlinedTextField's `keyboardType` ints and the generated `KeyboardType` names (0 = text: nothing written). */
private val KEYBOARD_TYPES = mapOf(1 to "Number", 2 to "Decimal", 3 to "Email", 4 to "Phone")

/** Legacy `Modifier.x(..)` elements that are members of the layout scopes (no import), by name. */
private val LAYOUT_MODIFIERS = setOf("margin", "width", "height", "size", "flex", "grow", "shrink", "horizontalAlignment", "verticalAlignment")

/** Legacy imports whose generated counterpart is the same name in another package. */
private val IMPORT_SWAPS = mapOf(
  "dev.keliver.lazylayout.compose.items" to "dev.keliver.compose.foundation.lazy.items",
  "dev.keliver.lazylayout.compose.itemsIndexed" to "dev.keliver.compose.foundation.lazy.itemsIndexed",
)

internal class Unconvertible(message: String) : Exception(message)

/** The note on a `Column(height = Fill, overflow = Scroll)` (the picture comparison's `scroll-fill-centres`; see docs/MIGRATION_TOOL.md). */
internal const val SCROLL_FILL_REVIEW =
  "review: a scrolling Column(height = Fill) whose content is shorter than the column was drawn in the vertical middle by the legacy host (an empty state or a short list); the converted verticalScroll column draws it at the top. Check the screen, and centre it by hand if it relied on that"

/** The arguments inside the parentheses: a trailing lambda is not one of them. */
private fun KtCallExpression.plainArguments(): List<KtValueArgument> = valueArgumentList?.arguments.orEmpty()

private class Run(
  val file: KtFile,
  val source: String,
  val table: MappingTable,
  val recipesPackage: String,
  val allowRawCode: Boolean,
  val failed: Set<String>,
) {
  val findings = mutableListOf<Finding>()
  val newlyFailed = mutableSetOf<String>()
  private val needed = sortedSetOf<String>()
  private val imports = file.importDirectives.filter { !it.isAllUnder && it.aliasName == null }

  /** A `Modifier` chain is legacy only in a file that imports the legacy `dev.keliver.Modifier` (a second run, or a plain Compose file, has none). */
  private val legacyModifier = imports.any { it.importedFqName?.asString() == "dev.keliver.Modifier" }
  private val legacyByName: Map<String, String> = imports.mapNotNull { it.importedFqName?.asString() }
    .filter { fq -> LEGACY_PACKAGES.keys.any(fq::startsWith) }.associateBy { it.substringAfterLast('.') }
  private val converted = mutableSetOf<String>()
  private var textNoted = false

  fun execute(): String {
    val body = buildString {
      for (child in generateSequence(file.firstChild) { it.nextSibling }) {
        if (child is KtImportList) append(IMPORT_MARK) else append(render(child))
      }
    }
    return body.replace(IMPORT_MARK, importBlock(body))
  }

  // ---- rendering: the parse tree's text with convertible nodes replaced ------------------------------------------

  fun render(el: PsiElement): String {
    if (el is KtDotQualifiedExpression) convertChain(el)?.let { return it }
    if (el is KtCallExpression) convertWidget(el)?.let { return it }
    if (el.firstChild == null) return el.text
    return generateSequence(el.firstChild) { it.nextSibling }.joinToString("") { render(it) }
  }

  private fun line(el: PsiElement): Int = source.substring(0, el.textRange.startOffset).count { it == '\n' } + 1

  private fun report(el: PsiElement, name: String, message: String) {
    newlyFailed += name
    findings += Finding(line(el), name, false, message)
  }

  private fun done(el: PsiElement, subject: String, message: String) {
    findings += Finding(line(el), subject, true, message)
  }

  // ---- widgets ----------------------------------------------------------------------------------------------------

  private fun legacyWidget(call: KtCallExpression): Pair<String, Entry>? {
    val name = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: return null
    val fq = legacyByName[name] ?: return null
    val schema = LEGACY_PACKAGES.entries.first { fq.startsWith(it.key) }.value
    val member = if (schema == "RedwoodLazyLayout" && (name == "LazyColumn" || name == "LazyRow")) "LazyList" else name
    return table[schema, member]?.let { name to it }
  }

  private fun convertWidget(call: KtCallExpression): String? {
    val (name, entry) = legacyWidget(call) ?: return null
    if (name in failed) return null
    val convert = entry.convert
    if (convert == null) {
      report(call, name, entry.reported ?: "no conversion rule yet (${entry.route.key} route): ${entry.rule.take(160)}")
      return null
    }
    // Never rewrite the call of a member another run already refused.
    if (convert.recipe != null) return recipeCall(call, name, entry, convert)
    return try {
      val text = when {
        convert.special != null -> specialWidget(call, name, entry, convert)
        convert.layout == null -> plainWidget(call, name, entry, convert)
        else -> layoutWidget(call, name, entry, convert)
      }
      convert.imports.forEach(needed::add)
      converted += name
      done(call, name, "-> ${convert.fn}")
      convert.note?.let { done(call, name, it) }
      // M6: said once per file, where the first legacy Text was.
      if (entry.key == "KeliverMaterial.Text" && !textNoted) {
        textNoted = true
        done(call, name, "Material 2 to 3: the legacy Text drew Material 2's body1 (the font's own line height, about 19sp at 16sp) in `onBackground`; Material 3's Text draws bodyLarge (24sp line height) in the surrounding content colour. The tool writes the plain Material 3 Text, which follows the theme (a pinned colour would stop following dark mode): compare the screenshot (MS4-32)")
      }
      text
    } catch (e: Unconvertible) {
      report(call, name, e.message ?: "cannot convert")
      null
    }
  }

  /** A recipe keeps its call; only the import moves to the recipe's guest package (and recipes with list properties are checked). */
  private fun recipeCall(call: KtCallExpression, name: String, entry: Entry, convert: Convert): String? {
    val listProps = setOf("gradientColorsArgb", "gradientStops", "colorsArgb", "spans")
    val used = call.plainArguments().mapNotNull { it.getArgumentName()?.asName?.asString() }
    val listed = used.filter { it in listProps }
    if (listed.isNotEmpty()) {
      report(call, name, "uses ${listed.joinToString()}: the recipe takes these as encoded Strings, which the tool does not write yet; convert by hand (${entry.recipe})")
      return null
    }
    if (call.plainArguments().any { it.getArgumentName() == null }) {
      report(call, name, "positional arguments: name them (the legacy property order is not guessed)")
      return null
    }
    converted += name
    recipeImports += "recipe:${convert.recipe}"
    done(call, name, "kept; imported from the recipes package (${convert.recipe})")
    return null // the call's own text is kept; nested legacy calls inside it are still rendered by the caller
  }

  private val recipeImports = mutableSetOf<String>()

  /**
   * Named arguments and their expressions. A positional argument means the legacy constructor parameter of its place
   * (M7: the order is the schema's, `legacy-params.json`, checked against the sources by `MappingTest`); the generated
   * composable puts `modifier` right after the last property, so one more positional argument is the modifier.
   */
  private fun named(call: KtCallExpression, entry: Entry): Map<String, KtExpression> {
    val out = LinkedHashMap<String, KtExpression>()
    call.plainArguments().forEachIndexed { i, arg ->
      val n = arg.getArgumentName()?.asName?.asString()
        ?: entry.params.let { it.getOrNull(i) ?: "modifier".takeIf { _ -> i == it.size } }
        ?: throw Unconvertible("a positional argument `${arg.text.take(40)}` is past the end of ${entry.member}'s properties: name the arguments")
      out[n] = arg.getArgumentExpression() ?: throw Unconvertible("argument $n has no value")
    }
    return out
  }

  private fun trailing(call: KtCallExpression): KtExpression? = call.lambdaArguments.firstOrNull()?.getLambdaExpression()

  private fun plainWidget(call: KtCallExpression, name: String, entry: Entry, convert: Convert): String {
    val args = named(call, entry)
    val rules = convert.args.associateBy { it.from }
    val parts = mutableListOf<String>()
    var labelText: String? = null
    val style = if (convert.flag("buttonStyle")) mutableMapOf<String, KtExpression>() else null
    for ((prop, expr) in args) {
      when {
        style != null && prop in setOf("containerArgb", "contentArgb", "cornerRadiusDp") -> style[prop] = expr
        prop == "modifier" -> parts += "modifier = ${render(expr)}"
        prop == convert.label -> labelText = render(expr)
        prop in convert.unconverted -> throw Unconvertible("property `$prop` is not converted by the tool yet (see the table's rule for $name)")
        prop == "children" -> throw Unconvertible("`children =` as an argument: use the trailing lambda")
        prop in rules -> {
          val r = rules.getValue(prop)
          val value = render(expr)
          val v = if (r.default != null && value.trim() == "null") r.default else ValueRules.apply(r.rule, value) ?: throw Unconvertible("no rule '${r.rule}'")
          parts += "${r.to ?: prop} = $v"
        }
        else -> throw Unconvertible("property `$prop` has no conversion rule for $name")
      }
    }
    if (style != null) parts += buttonStyle(style)
    // A nullable legacy handler Compose needs non-null: add the default when the call omitted it.
    for (r in convert.args) if (r.default != null && r.from !in args) parts += "${r.to ?: r.from} = ${r.default}"
    val lambda = trailing(call)?.let { render(it) }
    return when {
      convert.label != null -> {
        if (labelText == null) throw Unconvertible("no `${convert.label}`: nothing to put in the content slot")
        needed += "dev.keliver.compose.material3.Text"
        // H1: Tab's `text = { Text(..) }` slot overload (48dp tab, tab text style), not the content overload.
        if (convert.labelSlot != null) {
          emit(call, convert.fn!!, parts + "${convert.labelSlot} = { Text($labelText) }", null)
        } else {
          emit(call, convert.fn!!, parts, "{ Text($labelText) }")
        }
      }
      convert.trailing == "children" -> emit(call, convert.fn!!, parts, lambda ?: "{ }")
      else -> emit(call, convert.fn!!, parts, null)
    }
  }

  // ---- widgets that need code (several slots, literal rules) -------------------------------------------------------

  private fun textSlot(e: KtExpression): String {
    needed += "dev.keliver.compose.material3.Text"
    return "{ Text(${render(e)}) }"
  }

  private fun isEmptyString(e: KtExpression?): Boolean = e == null || e.text.trim() == "\"\""

  private fun isNull(e: KtExpression?): Boolean = e == null || e.text.trim() == "null"

  /** A legacy property that must be a literal Int (it decides what is emitted; a variable cannot be decided here). */
  private fun intLiteral(e: KtExpression, prop: String): Int = render(e).trim().toIntOrNull()
    ?: throw Unconvertible("`$prop` is `${e.text.take(30)}`: a value only known at run time cannot be decided at conversion time (the legacy host's 0 means unset); write it by hand")

  /** A legacy property that must be a literal Boolean (it decides what is emitted). */
  private fun boolLiteral(e: KtExpression, prop: String): Boolean = when (render(e).trim()) {
    "true" -> true
    "false" -> false
    else -> throw Unconvertible("`$prop` is `${e.text.take(30)}`: a value only known at run time cannot be decided at conversion time; write it by hand")
  }

  /** A handler: a lambda or any expression as written, `{}` when absent or `null` (Compose wants it non-null). */
  private fun handler(e: KtExpression?): String = if (isNull(e)) "{}" else render(e!!)

  /** `colors = ButtonDefaults.buttonColors(..)` and `shape = RoundedCornerShape(..)` from the legacy colour and radius properties (0 means unset). */
  private fun buttonStyle(style: Map<String, KtExpression>): List<String> {
    val out = mutableListOf<String>()
    val colours = listOf("containerArgb" to "containerColor", "contentArgb" to "contentColor").mapNotNull { (prop, to) ->
      val e = style[prop] ?: return@mapNotNull null
      val argb = ValueRules.literalArgb(render(e))
        ?: throw Unconvertible("`$prop` is `${e.text.take(30)}`: a colour that is a variable or an expression cannot be decided at conversion time (0 means the theme's); write colors = ButtonDefaults.buttonColors(..) by hand")
      if (argb == 0) null else "$to = ${ValueRules.colorHex(argb)}"
    }
    if (colours.isNotEmpty()) {
      out += "colors = ButtonDefaults.buttonColors(${colours.joinToString(", ")})"
      needed += "dev.keliver.compose.material3.ButtonDefaults"
      needed += "dev.keliver.compose.ui.graphics.Color"
    }
    style["cornerRadiusDp"]?.let { e ->
      val radius = intLiteral(e, "cornerRadiusDp")
      if (radius > 0) {
        out += "shape = RoundedCornerShape($radius.dp)"
        needed += setOf("dev.keliver.compose.foundation.shape.RoundedCornerShape", "dev.keliver.compose.ui.unit.dp")
      }
    }
    return out
  }

  /**
   * M4: `align` other than the literal 0 is REPORTED. `TextStyle(textAlign = ..)` would reset the font size to the
   * default 14sp (the legacy host wrote `LocalTextStyle.current.copy(textAlign = ..)`) and lose the placeholder's
   * alignment; the editor's value table cannot express `.copy(..)` yet (MS4-29).
   */
  private fun rejectAlign(e: KtExpression?) {
    if (e == null || render(e).trim() == "0") return
    throw Unconvertible("`align` is `${e.text.take(30)}`: converting needs LocalTextStyle.current.copy(textAlign = ..), which the editor's value table cannot express yet (MS4-29); TextStyle(textAlign = ..) alone would reset the font size to 14sp and lose the placeholder's alignment; write it by hand")
  }

  /** A text slot of a legacy property whose empty string hid the slot: a non-literal may be empty at run time, so the call carries a note (M2). */
  private fun optionalSlot(call: KtCallExpression, name: String, prop: String, e: KtExpression): String {
    val t = e.text.trim()
    if (!(t.startsWith("\"") && t.endsWith("\"") && !t.contains('$'))) {
      done(call, name, "`$prop` is not a literal: the legacy host left the slot out when the string was empty at run time; the converted code always shows it (an empty string leaves an empty line, row or button)")
    }
    return textSlot(e)
  }

  /** L2: a property the converter does not handle is reported, never silently dropped. */
  private fun checkHandled(args: Map<String, KtExpression>, entry: Entry, handled: Set<String>) {
    val unknown = args.keys.filter { it !in handled }
    if (unknown.isNotEmpty()) throw Unconvertible("`${unknown.joinToString()}` has no conversion rule for ${entry.member} (its properties: ${entry.params.joinToString()})")
  }

  /** `Icons.Filled.X` (or `Icons.AutoMirrored.Filled.X`) for a legacy icon NAME literal the icons-core group has. */
  private fun iconVector(e: KtExpression): Pair<String, String> {
    val literal = Regex("^\"([A-Za-z0-9]+)\"$").matchEntire(e.text.trim())?.groupValues?.get(1)
      ?: throw Unconvertible("an icon name `${e.text.take(30)}` that is not a string literal: the generated icons are `Icons.Filled.<Name>` properties, so the name must be known when converting")
    val mirrored = literal in IconNames.AUTO_MIRRORED
    if (!mirrored && literal !in IconNames.FILLED) {
      throw Unconvertible("the icon \"$literal\" is not in the icons-core group: it needs icons-extended with the app's allowlist (MS4-19), or another icon; an unknown name drew a placeholder in the legacy host")
    }
    needed += "dev.keliver.compose.material.icons.Icons"
    needed += if (mirrored) "dev.keliver.compose.material.icons.automirrored.filled.$literal" else "dev.keliver.compose.material.icons.filled.$literal"
    return (if (mirrored) "Icons.AutoMirrored.Filled.$literal" else "Icons.Filled.$literal") to literal
  }

  private fun iconSlot(e: KtExpression): String {
    val (vector, name) = iconVector(e)
    needed += "dev.keliver.compose.material3.Icon"
    return "{ Icon(imageVector = $vector, contentDescription = \"$name\") }"
  }

  private fun specialWidget(call: KtCallExpression, name: String, entry: Entry, convert: Convert): String {
    val args = named(call, entry)
    val parts = mutableListOf<String>()
    val fn = convert.fn!!
    fun need(prop: String): KtExpression = args[prop] ?: throw Unconvertible("`$prop` is missing: ${entry.member} needs it")

    when (convert.special) {
      "textField", "outlinedTextField" -> {
        val outlined = convert.special == "outlinedTextField"
        checkHandled(args, entry, entry.params.toSet() + "modifier")
        rejectAlign(args["align"])
        parts += "value = ${render(need("text"))}"
        parts += "onValueChange = ${handler(args["onValueChange"])}"
        args["modifier"]?.let { parts += "modifier = ${render(it)}" }
        if (outlined) args["label"]?.takeUnless(::isEmptyString)?.let { parts += "label = ${optionalSlot(call, name, "label", it)}" }
        args["placeholder"]?.takeUnless(::isEmptyString)?.let { parts += "placeholder = ${if (outlined) optionalSlot(call, name, "placeholder", it) else textSlot(it)}" }
        if (outlined) {
          args["leadingText"]?.takeUnless(::isEmptyString)?.let { parts += "leadingIcon = ${optionalSlot(call, name, "leadingText", it)}" }
          args["supportingText"]?.takeUnless(::isEmptyString)?.let { parts += "supportingText = ${optionalSlot(call, name, "supportingText", it)}" }
          args["isError"]?.let { parts += "isError = ${render(it)}" }
          // MS4-29d: the portal reads KeyboardOptions(..) now. 1 number, 2 decimal, 3 email, 4 phone; 5 (password) also masks the text
          // (the legacy host used PasswordVisualTransformation), which the editor does not read yet: reported.
          args["keyboardType"]?.let { e ->
            val kind = KEYBOARD_TYPES[intLiteral(e, "keyboardType")]
            if (intLiteral(e, "keyboardType") == 5) throw Unconvertible("`keyboardType` 5 (password): the legacy host also masked the text with PasswordVisualTransformation, which the portal reads as RawCode; write it by hand")
            if (kind != null) {
              parts += "keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.$kind)"
              needed += setOf("dev.keliver.compose.foundation.text.KeyboardOptions", "dev.keliver.compose.ui.text.input.KeyboardType")
            } else if (intLiteral(e, "keyboardType") != 0) {
              throw Unconvertible("`keyboardType` is ${render(e)}: the legacy host knew 0 to 5")
            }
          }
          // The legacy host: the outline is this colour focused and unfocused (0 = the theme's).
          args["borderArgb"]?.let { e ->
            val argb = ValueRules.literalArgb(render(e))
              ?: throw Unconvertible("`borderArgb` is `${e.text.take(30)}`: a colour that is a variable cannot be decided at conversion time (0 means the theme's); write colors = OutlinedTextFieldDefaults.colors(..) by hand")
            if (argb != 0) {
              val c = ValueRules.colorHex(argb)
              parts += "colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = $c, focusedBorderColor = $c)"
              needed += setOf("dev.keliver.compose.material3.OutlinedTextFieldDefaults", "dev.keliver.compose.ui.graphics.Color")
            }
          }
          args["cornerRadiusDp"]?.let { e ->
            val radius = intLiteral(e, "cornerRadiusDp")
            if (radius > 0) {
              parts += "shape = RoundedCornerShape($radius.dp)"
              needed += setOf("dev.keliver.compose.foundation.shape.RoundedCornerShape", "dev.keliver.compose.ui.unit.dp")
            }
          }
          // Compose ignores maxLines while singleLine is true, as the legacy host did.
          val single = args["singleLine"]?.let { render(it).trim() } ?: "true"
          parts += "singleLine = $single"
          // M1: the legacy schema's maxLines default is 1; Compose's is unbounded.
          val max = args["maxLines"]?.let { render(it) } ?: if (single == "true") null else "1"
          max?.let { parts += "maxLines = $it" }
        } else {
          parts += "singleLine = true"
        }
      }
      "listItem" -> {
        checkHandled(args, entry, entry.params.toSet() + "modifier")
        parts += "headlineContent = ${textSlot(need("headline"))}"
        args["supporting"]?.takeUnless(::isEmptyString)?.let { parts += "supportingContent = ${optionalSlot(call, name, "supporting", it)}" }
        args["overline"]?.takeUnless(::isEmptyString)?.let { parts += "overlineContent = ${optionalSlot(call, name, "overline", it)}" }
        args["leadingIcon"]?.takeUnless(::isEmptyString)?.let { parts += "leadingContent = ${iconSlot(it)}" }
        args["trailingIcon"]?.takeUnless(::isEmptyString)?.let { parts += "trailingContent = ${iconSlot(it)}" }
        // The legacy host: the author's modifier, then the click, then fillMaxWidth (a list row spans its container).
        val chain = mutableListOf<String>()
        args["modifier"]?.let { chain += render(it).trim() }
        val click = args["onClick"]
        val clickText = when {
          isNull(click) -> null
          click is KtLambdaExpression -> ".clickable ${render(click)}"
          else -> ".clickable(onClick = ${render(click!!)})"
        }
        val base = chain.firstOrNull() ?: "Modifier"
        parts += "modifier = $base${clickText.orEmpty()}.fillMaxWidth()"
        needed += setOf("dev.keliver.compose.ui.Modifier", "dev.keliver.compose.foundation.layout.fillMaxWidth")
        if (clickText != null) needed += "dev.keliver.compose.foundation.clickable"
      }
      "icon" -> {
        checkHandled(args, entry, entry.params.toSet() + "modifier")
        val (vector, iconName) = iconVector(need("name"))
        parts += "imageVector = $vector"
        // The legacy host: an empty description is the icon's name.
        val description = args["contentDescription"]
        parts += "contentDescription = ${if (isEmptyString(description)) "\"$iconName\"" else render(description!!)}"
        val size = args["sizeDp"]?.let { intLiteral(it, "sizeDp") }?.takeIf { it != 24 }
        val chain = (args["modifier"]?.let { render(it).trim() } ?: "Modifier") + (size?.let { ".size($it.dp)" } ?: "")
        if (chain != "Modifier") {
          parts += "modifier = $chain"
          needed += "dev.keliver.compose.ui.Modifier"
        }
        if (size != null) needed += setOf("dev.keliver.compose.foundation.layout.size", "dev.keliver.compose.ui.unit.dp")
        args["tintArgb"]?.let { e ->
          val argb = ValueRules.literalArgb(render(e))
            ?: throw Unconvertible("`tintArgb` is `${e.text.take(30)}`: a tint that is a variable cannot be decided at conversion time (0 means the ambient colour)")
          if (argb != 0) {
            parts += "tint = ${ValueRules.colorHex(argb)}"
            needed += "dev.keliver.compose.ui.graphics.Color"
          }
        }
      }
      "chip" -> {
        checkHandled(args, entry, entry.params.toSet() + "modifier")
        parts += "onClick = ${handler(args["onClick"])}"
        args["modifier"]?.let { parts += "modifier = ${render(it)}" }
        parts += "label = ${textSlot(need("label"))}"
      }
      "asyncImage" -> {
        // MS4-29d. The legacy host: fillWidth (fillMaxWidth + ContentScale.FillWidth) overrides widthDp and contentScale; then
        // height, blur, a tint as a ColorFilter, and the click on the modifier. Blur has no generated counterpart: reported.
        checkHandled(args, entry, entry.params.toSet() + "modifier")
        args["blurDp"]?.let { if (intLiteral(it, "blurDp") != 0) throw Unconvertible("`blurDp`: Modifier.blur has no generated counterpart (the legacy host blurred the image); write it by hand") }
        val fill = args["fillWidth"]?.let { boolLiteral(it, "fillWidth") } ?: false
        val scale = args["contentScale"]?.let { intLiteral(it, "contentScale") } ?: 0
        val tint = args["tintArgb"]?.let { e ->
          ValueRules.literalArgb(render(e))
            ?: throw Unconvertible("`tintArgb` is `${e.text.take(30)}`: a tint that is a variable cannot be decided at conversion time (0 means none)")
        } ?: 0
        parts += "model = ${render(need("url"))}"
        parts += "contentDescription = null"
        val scaleName = when {
          fill -> "FillWidth"
          scale == 1 -> "Crop"
          scale == 2 -> "FillBounds"
          scale == 0 -> null
          else -> throw Unconvertible("`contentScale` is $scale: the legacy host knew 0 (fit), 1 (crop) and 2 (fill bounds) only")
        }
        scaleName?.let {
          parts += "contentScale = ContentScale.$it"
          needed += "dev.keliver.compose.ui.layout.ContentScale"
        }
        // `colorFilter = ColorFilter.tint(..)` compiles, but ColorFilter is a hand-written value the portal does not read (RawCode).
        if (tint != 0) throw Unconvertible("`tintArgb`: ColorFilter.tint(..) compiles, but the portal reads a ColorFilter value as RawCode (it is not in the editor's value table); write `colorFilter` by hand")
        val tail = mutableListOf<String>()
        val width = args["widthDp"]?.let { intLiteral(it, "widthDp") } ?: 0
        val height = args["heightDp"]?.let { intLiteral(it, "heightDp") } ?: 0
        if (fill) {
          tail += "fillMaxWidth()"
          needed += "dev.keliver.compose.foundation.layout.fillMaxWidth"
        } else if (width > 0) {
          tail += "width($width.dp)"
          needed += "dev.keliver.compose.foundation.layout.width"
        }
        if (height > 0) {
          tail += "height($height.dp)"
          needed += "dev.keliver.compose.foundation.layout.height"
        }
        // `dp` only where a `.dp` was written (fillWidth drops the width).
        if ((width > 0 && !fill) || height > 0) needed += "dev.keliver.compose.ui.unit.dp"
        val click = args["onClick"]
        if (!isNull(click)) {
          if (click is KtLambdaExpression) {
            tail += "clickable ${render(click)}"
          } else {
            tail += "clickable(onClick = ${render(click!!)})"
          }
          needed += "dev.keliver.compose.foundation.clickable"
        }
        composeModifier(tail, args["modifier"])?.let {
          parts += "modifier = $it"
          needed += "dev.keliver.compose.ui.Modifier"
        }
        return emit(call, fn, parts, null)
      }
      "iconButton" -> {
        // MS4-29d. The legacy host: an IconButton holding the URL image (no description).
        checkHandled(args, entry, entry.params.toSet() + "modifier")
        parts += "onClick = ${handler(args["onClick"])}"
        args["modifier"]?.let { parts += "modifier = ${render(it)}" }
        needed += "dev.keliver.coil3.compose.AsyncImage"
        return emit(call, fn, parts, "{ AsyncImage(model = ${render(need("imageUrl"))}, contentDescription = null) }")
      }
      "lazyGrid" -> {
        // MS4-29d. `columns` / `rows` (a literal count) becomes `GridCells.Fixed(n)`, and each child call of the legacy block an
        // `item { }`: a statement that is not a widget call (a loop, a condition) needs the author's `items(list)`, so it is reported.
        checkHandled(args, entry, entry.params.toSet() + "modifier")
        val axis = if (name == "LazyVerticalGrid") "columns" else "rows"
        val count = args[axis]?.let { intLiteral(it, axis) } ?: 2
        if (count < 1) throw Unconvertible("`$axis` is $count: GridCells.Fixed needs a positive count")
        parts += "$axis = GridCells.Fixed($count)"
        args["modifier"]?.let { parts += "modifier = ${render(it)}" }
        needed += "dev.keliver.compose.foundation.lazy.grid.GridCells"
        val body = (trailing(call) as? KtLambdaExpression)?.bodyExpression?.statements.orEmpty()
        // Each legacy child was its own cell. Only a call that is ONE legacy widget (or recipe) is one cell here: a loop (`forEach`,
        // `repeat`, `for`), a condition or an app component (which may emit several widgets) would land in a single `item { }`.
        val bad = body.firstOrNull { (it as? KtCallExpression)?.let(::legacyWidget) == null }
        if (bad != null) throw Unconvertible("the grid's block holds `${bad.text.take(30)}`, which is not a call of one legacy widget: each legacy child was its own cell, and a loop, a condition or a component call may emit several, so the tool would merge them into one `item { }`; write `items(list) { .. }` or one `item { }` per widget by hand")
        val indent = indentOfLineOf(call)
        val items = body.joinToString("\n") { "$indent  item { ${render(it)} }" }
        return emit(call, fn, parts, if (body.isEmpty()) "{ }" else "{\n$items\n$indent}")
      }
      "alertDialog" -> {
        // The legacy host: the dismiss request and the dismiss button both call onDismiss; the confirm button calls onConfirm.
        checkHandled(args, entry, entry.params.toSet() + "modifier")
        if ("modifier" in args) done(call, name, "`modifier` dropped: the legacy dialog host ignored it")
        parts += "onDismissRequest = ${handler(args["onDismiss"])}"
        val confirm = args["confirmText"]
        needed += "dev.keliver.compose.material3.Text"
        parts += "confirmButton = { TextButton(onClick = ${handler(args["onConfirm"])}) { Text(${confirm?.let { render(it) } ?: "\"OK\""}) } }"
        args["dismissText"]?.takeUnless(::isEmptyString)?.let {
          optionalSlot(call, name, "dismissText", it)
          parts += "dismissButton = { TextButton(onClick = ${handler(args["onDismiss"])}) { Text(${render(it)}) } }"
        }
        parts += "title = ${textSlot(need("title"))}"
        parts += "text = ${textSlot(need("text"))}"
        needed += "dev.keliver.compose.material3.TextButton"
      }
      "dialog" -> {
        checkHandled(args, entry, entry.params.toSet() + "modifier")
        if ("modifier" in args) done(call, name, "`modifier` dropped: the legacy dialog host ignored it (BasicAlertDialog would apply it)")
        parts += "onDismissRequest = ${handler(args["onDismiss"])}"
      }
      else -> throw Unconvertible("the table names a converter this tool does not have: ${convert.special}")
    }
    val lambda = trailing(call)?.let { render(it) }
    return emit(call, fn, parts, lambda)
  }

  // ---- layout widgets ---------------------------------------------------------------------------------------------

  private fun layoutWidget(call: KtCallExpression, name: String, entry: Entry, convert: Convert): String {
    val args = named(call, entry)
    val kind = convert.layout!!
    val refreshable = kind == "lazy" && args.keys.any { it in setOf("refreshing", "onRefresh", "pullRefreshContentColor") }
    // MS4-29c: the portal reads LazyColumn/LazyRow content (item / items) and a scroll state, so those convert; only the
    // refreshable list stays gated: its recipe is an app component, and a LazyListScope block cannot cross one.
    if (refreshable && !allowRawCode) {
      throw Unconvertible("a refreshable LazyList: the recipe RefreshableLazyColumn compiles, but the portal reads the call as RawCode (its LazyListScope content cannot cross an app component); convert by hand, or run with --accept-rawcode")
    }
    val mods = mutableListOf<String>()
    val extra = mutableListOf<String>()
    var userModifier: KtExpression? = null
    fun width(e: KtExpression, dim: String) {
      when (constantOf(e, "Constraint")) {
        "Fill" -> {
          mods += if (dim == "width") "fillMaxWidth()" else "fillMaxHeight()"
          needed += "dev.keliver.compose.foundation.layout.fillMax${if (dim == "width") "Width" else "Height"}"
        }
        "Wrap" -> Unit
        else -> throw Unconvertible("$dim = `${e.text.take(40)}` is not Constraint.Fill or Constraint.Wrap")
      }
    }
    // The legacy order (ComposeUiBox, the flex containers): the author's modifier, then fill, then scroll, then the
    // margin as padding, which is INSIDE the drawn area (a background or click area covers it). `mods` is that tail.
    args["width"]?.let { if (kind != "spacer") width(it, "width") }
    args["height"]?.let { if (kind != "spacer") width(it, "height") }
    var scroll = false
    for ((prop, e) in args) {
      when (prop) {
        "margin", "width", "height" -> Unit
        "modifier" -> userModifier = e
        "onScroll" -> throw Unconvertible("onScroll has no Compose counterpart on $name (use a scroll state)")
        "overflow" -> when (constantOf(e, "Overflow")) {
          "Clip" -> Unit
          // MS4-29c: the editor reads `verticalScroll(rememberScrollState())` (a state factory is a code reference).
          "Scroll" -> scroll = true
          else -> throw Unconvertible("overflow = `${e.text.take(40)}` is not Overflow.Clip or Overflow.Scroll")
        }
        "horizontalAlignment", "verticalAlignment" -> Unit
        "placeholder" -> done(call, name, "placeholder dropped (Compose's lazy lists measure on demand)")
        "refreshing", "onRefresh", "pullRefreshContentColor" -> if (kind != "lazy") throw Unconvertible("property `$prop` has no conversion rule for $name")
        "state", "itemsBefore", "itemsAfter", "onViewportChanged", "scrollItemIndex" ->
          throw Unconvertible("`$prop` belongs to the legacy lazy windowing: write it with rememberLazyListState by hand")
        else -> throw Unconvertible("property `$prop` has no conversion rule for $name")
      }
    }
    when (kind) {
      "column" -> {
        if (scroll) {
          mods += "verticalScroll(rememberScrollState())"
          needed += "dev.keliver.compose.foundation.verticalScroll"
          needed += "dev.keliver.compose.foundation.rememberScrollState"
          // MS4-31's picture comparison (`scroll-fill-centres`): a review item, not a refusal, since the conversion is right
          // whenever the content fills the column and no single Compose modifier reproduces the legacy placement.
          if (args["height"]?.let { constantOf(it, "Constraint") } == "Fill") {
            done(call, name, SCROLL_FILL_REVIEW)
          }
        }
        args["horizontalAlignment"]?.let { extra += "horizontalAlignment = ${LayoutRules.cross(it, vertical = false)}".also { needed += "dev.keliver.compose.ui.Alignment" } }
        args["verticalAlignment"]?.let { extra += "verticalArrangement = ${LayoutRules.main(it, vertical = true)}".also { needed += "dev.keliver.compose.foundation.layout.Arrangement" } }
      }
      "row" -> {
        if (scroll) {
          mods += "horizontalScroll(rememberScrollState())"
          needed += "dev.keliver.compose.foundation.horizontalScroll"
          needed += "dev.keliver.compose.foundation.rememberScrollState"
        }
        args["horizontalAlignment"]?.let { extra += "horizontalArrangement = ${LayoutRules.main(it, vertical = false)}".also { needed += "dev.keliver.compose.foundation.layout.Arrangement" } }
        args["verticalAlignment"]?.let { extra += "verticalAlignment = ${LayoutRules.cross(it, vertical = true)}".also { needed += "dev.keliver.compose.ui.Alignment" } }
      }
      "box" -> {
        if (scroll) throw Unconvertible("Overflow.Scroll on a Box has no counterpart")
        val h = args["horizontalAlignment"]?.let { constantOf(it, "CrossAxisAlignment") } ?: "Start"
        val v = args["verticalAlignment"]?.let { constantOf(it, "CrossAxisAlignment") } ?: "Start"
        val alignment = LayoutRules.boxAlignment(h, v)
        if (alignment != "TopStart") {
          extra += "contentAlignment = Alignment.$alignment"
          needed += "dev.keliver.compose.ui.Alignment"
        }
      }
      "spacer" -> {
        args["width"]?.let { mods += "width(${ValueRules.legacyDp(render(it))})".also { _ -> needed += "dev.keliver.compose.foundation.layout.width" } }
        args["height"]?.let { mods += "height(${ValueRules.legacyDp(render(it))})".also { _ -> needed += "dev.keliver.compose.foundation.layout.height" } }
        needed += "dev.keliver.compose.ui.unit.dp"
      }
      "lazy" -> {
        val isRow = (call.calleeExpression as KtNameReferenceExpression).getReferencedName() == "LazyRow"
        if (refreshable) {
          // The recipe RefreshableLazyColumn (guest code, compiled in migration-recipes-group): vertical only.
          if (isRow) throw Unconvertible("a refreshable LazyRow: the recipe RefreshableLazyColumn is vertical; write PullToRefreshBox around a LazyRow by hand")
          if ("horizontalAlignment" in args) throw Unconvertible("a refreshable list's `horizontalAlignment`: the recipe RefreshableLazyColumn does not take it; write it by hand")
          extra += "isRefreshing = ${render(args["refreshing"] ?: throw Unconvertible("onRefresh without `refreshing`"))}"
          extra += "onRefresh = ${handler(args["onRefresh"])}"
          args["pullRefreshContentColor"]?.let { e ->
            val argb = ValueRules.literalArgb(render(e))
              ?: throw Unconvertible("`pullRefreshContentColor` is `${e.text.take(30)}`: a colour that is a variable cannot be decided at conversion time; write it by hand")
            extra += "pullRefreshContentColor = ${ValueRules.colorHex(argb)}"
            needed += "dev.keliver.compose.ui.graphics.Color"
          }
          recipeImports += "recipe:RefreshableLazyColumn"
        } else if (isRow) {
          args["verticalAlignment"]?.let { extra += "verticalAlignment = ${LayoutRules.cross(it, vertical = true)}".also { needed += "dev.keliver.compose.ui.Alignment" } }
        } else {
          args["horizontalAlignment"]?.let { extra += "horizontalAlignment = ${LayoutRules.cross(it, vertical = false)}".also { needed += "dev.keliver.compose.ui.Alignment" } }
        }
      }
    }
    args["margin"]?.let { e ->
      LayoutRules.margin(e).let { (m, imp) ->
        if (m != null) mods += m
        needed += imp
      }
    }
    if (mods.any { it.contains(".dp") || it.contains("dp)") }) needed += "dev.keliver.compose.ui.unit.dp"
    val fn = when {
      kind == "lazy" && refreshable -> "RefreshableLazyColumn"
      kind == "lazy" -> if ((call.calleeExpression as KtNameReferenceExpression).getReferencedName() == "LazyRow") "LazyRow" else "LazyColumn"
      else -> convert.fn!!
    }
    val parts = mutableListOf<String>()
    val modifier = composeModifier(mods, userModifier)
    if (modifier != null) {
      parts += "modifier = $modifier"
      needed += "dev.keliver.compose.ui.Modifier"
    }
    parts += extra
    val lambda = trailing(call)?.let { render(it) }
    if (kind == "spacer") return emit(call, "Spacer", parts, null)
    if (kind == "lazy" && !refreshable) needed += "dev.keliver.compose.foundation.lazy.$fn"
    return emit(call, fn, parts, lambda ?: "{ }")
  }

  /**
   * `fn(parts) lambda`, with no empty parentheses when a lambda follows (applied to the call head only, never to the
   * lambda's text). A comment between the legacy call's arguments (L3) is kept: the call is then written one argument
   * per line, the comments first, in their order (the rewritten arguments are not the legacy ones, so a comment
   * cannot stay beside the argument it was written for).
   */
  private fun emit(call: KtCallExpression, fn: String, parts: List<String>, lambda: String?): String {
    val tail = lambda?.let { " $it" }.orEmpty()
    val comments = call.valueArgumentList?.let { list -> generateSequence(list.firstChild) { it.nextSibling }.filterIsInstance<PsiComment>().map { it.text }.toList() }.orEmpty()
    if (comments.isEmpty()) return if (parts.isEmpty() && lambda != null) "$fn$tail" else "$fn(${parts.joinToString(", ")})$tail"
    val indent = indentOfLineOf(call)
    val inner = "$indent  "
    val lines = comments.map { "$inner$it" } + parts.map { "$inner$it," }
    return "$fn(\n${lines.joinToString("\n")}\n$indent)$tail"
  }

  private fun indentOfLineOf(el: PsiElement): String {
    val start = el.textRange.startOffset
    val lineStart = source.lastIndexOf('\n', start - 1) + 1
    return source.substring(lineStart, start).takeWhile { it == ' ' }
  }

  /** The author's modifier first (a chain, or any expression), then the widget's own [tail] elements. */
  private fun composeModifier(tail: List<String>, user: KtExpression?): String? {
    if (user == null) return if (tail.isEmpty()) null else "Modifier." + tail.joinToString(".")
    val rendered = render(user)
    return if (tail.isEmpty()) rendered else rendered.trimEnd() + "." + tail.joinToString(".")
  }

  private fun constantOf(e: KtExpression, type: String): String? {
    val q = e as? KtDotQualifiedExpression ?: return null
    if ((q.receiverExpression as? KtNameReferenceExpression)?.getReferencedName() != type) return null
    return (q.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
  }

  // ---- modifier chains --------------------------------------------------------------------------------------------

  /** One element of a `Modifier.a().b()` chain. */
  private class Element(val name: String, val call: KtCallExpression, val entry: Entry?)

  private fun chainOf(el: KtDotQualifiedExpression): Pair<PsiElement, List<KtCallExpression>>? {
    // Only the outermost chain; its receiver spine is `Modifier` then `.call(..)`s.
    if ((el.parent as? KtDotQualifiedExpression)?.receiverExpression === el) return null
    val calls = ArrayDeque<KtCallExpression>()
    var cur: KtExpression = el
    while (cur is KtDotQualifiedExpression) {
      calls.addFirst(cur.selectorExpression as? KtCallExpression ?: return null)
      cur = cur.receiverExpression
    }
    val root = cur as? KtNameReferenceExpression ?: return null
    if (root.getReferencedName() != "Modifier") return null
    return root to calls
  }

  private fun elementEntry(call: KtCallExpression): Entry? {
    val name = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: return null
    val fq = legacyByName[name]
    if (fq != null && fq.startsWith("dev.keliver.material.compose.")) return table["KeliverMaterial", name.replaceFirstChar { it.uppercase() }]
    if (name in LAYOUT_MODIFIERS && fq == null) return table["RedwoodLayout", name.replaceFirstChar { it.uppercase() }]
    return null
  }

  private fun convertChain(el: KtDotQualifiedExpression): String? {
    if (!legacyModifier) return null
    val (_, calls) = chainOf(el) ?: return null
    val elements = calls.map { Element((it.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: "", it, elementEntry(it)) }
    if (elements.none { it.entry != null }) return null
    if ("Modifier" in failed) return null
    chainInBox = isChildOfLegacyBox(el)
    return try {
      val radius = elements.lastOrNull { it.entry?.member == "CornerRadius" }?.let { argByIndex(it.call, 0) }
      // Legacy applies the child layout modifiers (margin, width, height, size, flex, grow) as Yoga node properties,
      // whatever their place in the chain, and the material modifiers in the written order inside the node: so
      // padding, then sizes, then weight come FIRST, and the rest keeps its order.
      val front = Array(3) { mutableListOf<String>() }
      val rest = mutableListOf<String>()
      for (e in elements) {
        if (e.entry == null) {
          rest += render(e.call)
          continue
        }
        val (group, text) = convertElement(e, radius)
        converted += e.name
        when {
          text.isBlank() -> Unit
          group in 0..2 -> {
            if (group != 1 && front[group].isNotEmpty()) throw Unconvertible("two ${e.name}() modifiers in one chain (the legacy host applies the last one): remove one")
            front[group] += text
          }
          else -> rest += text
        }
      }
      val out = front.flatMap { it } + rest
      needed += "dev.keliver.compose.ui.Modifier"
      done(el, "Modifier chain", "${elements.count { it.entry != null }} legacy modifier(s) -> ${out.joinToString(".").take(80)}")
      // L3: a comment between the chain's elements is kept, in order, right after `Modifier`.
      val comments = chainComments(el)
      val multiLine = el.text.contains('\n') || comments.isNotEmpty()
      when {
        out.isEmpty() && comments.isEmpty() -> "Modifier"
        multiLine -> "Modifier\n" + (comments.map { "  $it" } + out.map { "  .$it" }).joinToString("\n").let { s -> indentChain(s, el) }
        else -> "Modifier." + out.joinToString(".")
      }
    } catch (e: Unconvertible) {
      report(el, "Modifier", e.message ?: "cannot convert")
      null
    }
  }

  /** The chain being converted is the modifier of a widget that is a direct child of a legacy `Box` (M2). */
  private var chainInBox = false

  /**
   * M2: `el` is an argument of a call `C` whose nearest enclosing lambda is a legacy `Box`'s trailing lambda. The
   * legacy Box host ignored a child's `Margin` and `Size` (a TODO in `ComposeUiBox`), so converting them would add
   * space that was never there.
   */
  private fun isChildOfLegacyBox(el: PsiElement): Boolean {
    val child = (el.parent as? KtValueArgument)?.parent?.parent as? KtCallExpression ?: return false
    val lambda = generateSequence(child.parent) { it.parent }.takeWhile { it !is KtFile }.firstOrNull { it is KtLambdaExpression } ?: return false
    val parentCall = (lambda.parent as? KtLambdaArgument)?.parent as? KtCallExpression ?: return false
    return legacyWidget(parentCall)?.second?.key == "RedwoodLayout.Box"
  }

  private fun chainComments(el: KtDotQualifiedExpression): List<String> {
    val found = mutableListOf<PsiComment>()
    var cur: KtExpression = el
    while (cur is KtDotQualifiedExpression) {
      found += generateSequence(cur.firstChild) { it.nextSibling }.filterIsInstance<PsiComment>()
      cur = cur.receiverExpression
    }
    return found.sortedBy { it.textRange.startOffset }.map { it.text }
  }

  private fun indentChain(s: String, el: KtDotQualifiedExpression): String {
    val indent = indentOfLineOf(el)
    return s.lines().joinToString("\n") { if (it.startsWith("  ")) indent + it else it }.removePrefix(indent)
  }

  private fun argByIndex(call: KtCallExpression, i: Int): KtExpression? = call.plainArguments().getOrNull(i)?.getArgumentExpression()

  private fun arg(call: KtCallExpression, name: String, index: Int): KtExpression? {
    val a: KtValueArgument? = call.plainArguments().firstOrNull { it.getArgumentName()?.asName?.asString() == name }
      ?: call.plainArguments().getOrNull(index)?.takeIf { it.getArgumentName() == null }
    return a?.getArgumentExpression()
  }

  /** One legacy modifier call as generated element text, `Unconvertible` when it cannot be converted. */
  private fun convertElement(e: Element, radius: KtExpression?): Pair<Int, String> {
    val group = when (e.entry!!.key) {
      "RedwoodLayout.Margin" -> 0
      "RedwoodLayout.Width", "RedwoodLayout.Height", "RedwoodLayout.Size" -> 1
      "RedwoodLayout.Flex", "RedwoodLayout.Grow" -> 2
      else -> 3
    }
    return group to convertElementText(e, radius)
  }

  private fun convertElementText(e: Element, radius: KtExpression?): String {
    val entry = e.entry!!
    val convert = entry.convert
    if (entry.route == Route.Dropped) {
      done(e.call, e.name, "dropped (${entry.member}: ${entry.rule.removePrefix("DROPPED: ").take(120)})")
      return ""
    }
    when (entry.key) {
      "RedwoodLayout.Shrink" -> {
        done(e.call, "shrink", "dropped (no counterpart: Compose children do not shrink below the space they are offered)")
        return "" // filtered below
      }
      "RedwoodLayout.Margin", "RedwoodLayout.Size" -> if (chainInBox) {
        throw Unconvertible("${entry.member.lowercase()}() on a child of a Box: the legacy Box host ignored a child's Margin and Size (a TODO in ComposeUiBox), so converting it would add space that was never there; delete it, or write the spacing you now want by hand")
      }
    }
    when (entry.key) {
      "RedwoodLayout.Margin" -> {
        val value = arg(e.call, "margin", 0) ?: throw Unconvertible("margin() without a value")
        val (m, imp) = LayoutRules.margin(value)
        needed += imp
        return m ?: "" // Margin.Zero: nothing to add
      }
      "RedwoodLayout.Width", "RedwoodLayout.Height" -> {
        val fn = entry.member.replaceFirstChar { it.lowercase() }
        val v = arg(e.call, fn, 0) ?: throw Unconvertible("$fn() without a value")
        needed += "dev.keliver.compose.foundation.layout.$fn"
        needed += "dev.keliver.compose.ui.unit.dp"
        return "$fn(${ValueRules.legacyDp(render(v))})"
      }
      "RedwoodLayout.Size" -> {
        val w = arg(e.call, "width", 0)
        val h = arg(e.call, "height", 1)
        if (w == null || h == null) throw Unconvertible("size() needs both a width and a height")
        needed += "dev.keliver.compose.foundation.layout.size"
        needed += "dev.keliver.compose.ui.unit.dp"
        return "size(${ValueRules.legacyDp(render(w))}, ${ValueRules.legacyDp(render(h))})"
      }
      "RedwoodLayout.Flex", "RedwoodLayout.Grow" -> {
        val v = arg(e.call, "value", 0) ?: throw Unconvertible("${entry.member}() without a value")
        val text = render(v).trim()
        val number = text.toDoubleOrNull()
        if (number != null && number <= 0.0) throw Unconvertible("${entry.member}($text): Compose's weight must be > 0")
        val f = if (number != null) (if (number == Math.floor(number)) "${number.toLong()}f" else "${text}f") else "($text).toFloat()"
        val note = if (entry.member == "Grow") "exact for a single grower; several growers of different content sizes share differently" else "grow v, shrink 1, basis 0 = weight(v)"
        done(e.call, entry.member.lowercase(), "-> weight($f): $note; check the screenshot")
        return "weight($f)"
      }
      "RedwoodLayout.HorizontalAlignment", "RedwoodLayout.VerticalAlignment" ->
        throw Unconvertible("${entry.member}: an `align` is scope-bound in the generated API; write Modifier.align(Alignment...) by hand")
      "KeliverMaterial.Size" -> {
        val w = arg(e.call, "widthDp", 0)
        val h = arg(e.call, "heightDp", 1)
        for (v in listOfNotNull(w, h)) {
          // The legacy host skipped a side that was 0; a value only known at run time cannot be decided here.
          if (!render(v).trim().matches(Regex("[0-9]+"))) throw Unconvertible("size(${v.text.take(30)}): a value that may be 0 at run time (the legacy host skipped a 0 side); write width()/height() by hand")
        }
        val parts = mutableListOf<String>()
        w?.takeIf { render(it).trim() != "0" }?.let {
          parts += "width(${ValueRules.dpInt(render(it))})"
          needed += "dev.keliver.compose.foundation.layout.width"
        }
        h?.takeIf { render(it).trim() != "0" }?.let {
          parts += "height(${ValueRules.dpInt(render(it))})"
          needed += "dev.keliver.compose.foundation.layout.height"
        }
        needed += "dev.keliver.compose.ui.unit.dp"
        return parts.joinToString(".")
      }
      "KeliverMaterial.CornerRadiusEach" -> {
        val vals = listOf("topStartDp", "topEndDp", "bottomEndDp", "bottomStartDp").mapIndexed { i, n ->
          ValueRules.dpInt(render(arg(e.call, n, i) ?: throw Unconvertible("cornerRadiusEach() needs all four corners")))
        }
        needed += setOf("dev.keliver.compose.foundation.shape.RoundedCornerShape", "dev.keliver.compose.ui.draw.clip", "dev.keliver.compose.ui.unit.dp")
        return "clip(RoundedCornerShape(topStart = ${vals[0]}, topEnd = ${vals[1]}, bottomEnd = ${vals[2]}, bottomStart = ${vals[3]}))"
      }
      "KeliverMaterial.Background", "KeliverMaterial.Border", "KeliverMaterial.Shadow", "KeliverMaterial.CornerRadius" -> Unit
      else -> if (convert == null || convert.modifier == null) {
        throw Unconvertible("${entry.key}: no conversion rule yet (${entry.route.key} route)")
      }
    }
    val c = convert ?: throw Unconvertible("${entry.key}: no conversion rule yet")
    val values = c.args.mapIndexed { i, r ->
      val expr = arg(e.call, r.from, i) ?: throw Unconvertible("${entry.member}: argument `${r.from}` is missing")
      r.to to (ValueRules.apply(r.rule, render(expr)) ?: throw Unconvertible("no rule '${r.rule}'"))
    }
    c.imports.forEach(needed::add)
    val shape = if (c.flag("shape") && radius != null) "RoundedCornerShape(${ValueRules.dpInt(render(radius))})" else null
    if (shape != null) needed += setOf("dev.keliver.compose.foundation.shape.RoundedCornerShape", "dev.keliver.compose.ui.unit.dp")
    val rendered = values.joinToString(", ") { (to, v) -> if (c.flag("named") && to != null) "$to = $v" else v }
    return when (entry.member) {
      "Shadow" -> "shadow($rendered${if (shape != null) ", $shape" else ""}, clip = false)"
      else -> "${c.modifier}($rendered${if (shape != null) ", $shape" else ""})"
    }
  }

  // ---- imports ----------------------------------------------------------------------------------------------------

  private fun importBlock(body: String): String {
    val keep = mutableListOf<String>()
    val allOriginal = file.importDirectives.map { it.text.removePrefix("import ").trim() }
    for (line in allOriginal) {
      val fq = line.substringBefore(" as ")
      val simple = fq.substringAfterLast('.')
      val legacy = LEGACY_PACKAGES.keys.any(fq::startsWith)
      val swapped = IMPORT_SWAPS[fq]
      when {
        swapped != null && simple !in failed -> needed += swapped
        legacy && simple in converted && simple !in failed -> Unit // replaced by `needed`, or by the recipe import
        legacy && simple in recipeNames() -> Unit
        fq == "dev.keliver.ui.dp" && needed.contains("dev.keliver.compose.ui.unit.dp") -> Unit // the generated `dp` replaces it
        fq == "dev.keliver.Modifier" && "Modifier" !in failed && needed.contains("dev.keliver.compose.ui.Modifier") -> Unit
        (fq.startsWith("dev.keliver.layout.api.") || fq == "dev.keliver.ui.Dp" || fq == "dev.keliver.ui.Margin") &&
          !Regex("""\b$simple\b""").containsMatchIn(stripImports(body)) -> Unit
        // A legacy import nothing uses any more (and no call of that name failed): drop it.
        legacy && simple !in failed && !Regex("""\b$simple\b""").containsMatchIn(stripImports(body)) -> Unit
        else -> keep += line
      }
    }
    val recipePackage = "dev.keliver.$recipesPackage"
    val recipeImports = recipeNames().map { "$recipePackage.$it" }
    val all = (keep + needed + recipeImports).filter { it.isNotBlank() }.distinct().sorted()
    return all.joinToString("\n") { "import $it" }
  }

  private fun recipeNames(): Set<String> = recipeImports.map { it.removePrefix("recipe:") }.toSet()

  /** The code a name can be used in: no import lines, and no comments (a KDoc that mentions `Constraint` is not a use). */
  private fun stripImports(body: String) = body.lines().filterNot { it.trim().startsWith("import ") || it.contains(IMPORT_MARK) }
    .joinToString("\n").replace(Regex("""/\*[\s\S]*?\*/"""), " ").replace(Regex("""//[^\n]*"""), " ")

  private companion object {
    const val IMPORT_MARK = "\u0000IMPORTS\u0000"
  }
}

/** The legacy layout value types (Constraint is handled by the caller), as the tool's rules. */
internal object LayoutRules {
  /** `Margin(all =, horizontal =, vertical =, start =, end =, top =, bottom =)` -> a padding element, and the imports it needs. */
  fun margin(e: KtExpression): Pair<String?, Set<String>> {
    val dp = "dev.keliver.compose.ui.unit.dp"
    val pad = "dev.keliver.compose.foundation.layout.padding"
    if (e.text.trim() == "Margin.Zero") return null to emptySet()
    val call = e as? KtCallExpression ?: throw Unconvertible("margin = `${e.text.take(40)}` is not a Margin(...) call")
    if ((call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() != "Margin") {
      throw Unconvertible("margin = `${e.text.take(40)}` is not a Margin(...) call")
    }
    val named = call.plainArguments().map {
      (it.getArgumentName()?.asName?.asString() ?: throw Unconvertible("Margin(...) with positional arguments: name them (all, horizontal, vertical, start, end, top, bottom)")) to
        (it.getArgumentExpression() ?: throw Unconvertible("empty Margin argument"))
    }.toMap()
    fun d(x: KtExpression) = ValueRules.legacyDp(x.text)
    val text = when {
      named.keys == setOf("all") -> "padding(${d(named.getValue("all"))})"
      named.keys.all { it in setOf("horizontal", "vertical") } && named.isNotEmpty() ->
        "padding(${named.entries.joinToString(", ") { "${it.key} = ${d(it.value)}" }})"
      named.keys.all { it in setOf("start", "end", "top", "bottom") } && named.isNotEmpty() ->
        "padding(${named.entries.joinToString(", ") { "${it.key} = ${d(it.value)}" }})"
      else -> throw Unconvertible("Margin(${named.keys.joinToString()}) mixes forms the tool does not convert")
    }
    return text to setOf(dp, pad)
  }

  fun cross(e: KtExpression, vertical: Boolean): String {
    val c = (e as? KtDotQualifiedExpression)?.takeIf { (it.receiverExpression as? KtNameReferenceExpression)?.getReferencedName() == "CrossAxisAlignment" }
      ?.let { (it.selectorExpression as? KtNameReferenceExpression)?.getReferencedName() }
      ?: throw Unconvertible("alignment = `${e.text.take(40)}` is not a CrossAxisAlignment constant")
    return when (c) {
      "Start" -> if (vertical) "Alignment.Top" else "Alignment.Start"
      "Center" -> if (vertical) "Alignment.CenterVertically" else "Alignment.CenterHorizontally"
      "End" -> if (vertical) "Alignment.Bottom" else "Alignment.End"
      else -> throw Unconvertible("CrossAxisAlignment.$c has no Compose counterpart (Compose has no stretch: size the children by hand)")
    }
  }

  fun main(e: KtExpression, vertical: Boolean): String {
    val c = (e as? KtDotQualifiedExpression)?.takeIf { (it.receiverExpression as? KtNameReferenceExpression)?.getReferencedName() == "MainAxisAlignment" }
      ?.let { (it.selectorExpression as? KtNameReferenceExpression)?.getReferencedName() }
      ?: throw Unconvertible("alignment = `${e.text.take(40)}` is not a MainAxisAlignment constant")
    return "Arrangement." + when (c) {
      "Start" -> if (vertical) "Top" else "Start"
      "Center" -> "Center"
      "End" -> if (vertical) "Bottom" else "End"
      "SpaceBetween", "SpaceAround", "SpaceEvenly" -> c
      else -> throw Unconvertible("MainAxisAlignment.$c is unknown")
    }
  }

  fun boxAlignment(h: String, v: String): String {
    val row = when (v) {
      "Start" -> "Top"
      "Center" -> "Center"
      "End" -> "Bottom"
      else -> throw Unconvertible("a Box's verticalAlignment CrossAxisAlignment.$v has no counterpart")
    }
    val col = when (h) {
      "Start" -> "Start"
      "Center" -> "Center"
      "End" -> "End"
      else -> throw Unconvertible("a Box's horizontalAlignment CrossAxisAlignment.$h has no counterpart")
    }
    return if (row == "Center" && col == "Center") "Center" else row + col
  }
}
