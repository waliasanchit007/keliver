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
@file:OptIn(SymbolInternals::class)

package dev.keliver.tooling.schema

import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.declaredProperties
import org.jetbrains.kotlin.fir.declarations.getSealedClassInheritors
import org.jetbrains.kotlin.fir.declarations.primaryConstructorIfAny
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirCollectionLiteral
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.expressions.FirVarargArgumentsExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.resolve.fqName
import org.jetbrains.kotlin.fir.resolve.providers.symbolProvider
import org.jetbrains.kotlin.fir.resolve.toSymbol
import org.jetbrains.kotlin.fir.symbols.SymbolInternals
import org.jetbrains.kotlin.fir.symbols.impl.FirRegularClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirTypeAliasSymbol
import org.jetbrains.kotlin.fir.types.ConeClassLikeType
import org.jetbrains.kotlin.fir.types.ConeFlexibleType
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.ConeTypeParameterType
import org.jetbrains.kotlin.fir.types.coneType
import org.jetbrains.kotlin.fir.types.isMarkedNullable
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

// NF5's frame-rule annotations (dev.keliver.schema's frameRules.kt; docs/SHOW_BEFORE_COMPUTE.md 2.4).

private object FrameFqNames {
  val Replayable = FqName("dev.keliver.schema.Replayable")
  val AtOrigin = FqName("dev.keliver.schema.AtOrigin")
  val NeverCached = FqName("dev.keliver.schema.NeverCached")
  val BlocksFrameWhenTrue = FqName("dev.keliver.schema.BlocksFrameWhenTrue")
  val BlocksFrameWhenPresent = FqName("dev.keliver.schema.BlocksFrameWhenPresent")
  val StyleToken = FqName("dev.keliver.schema.StyleToken")
  val NotData = FqName("dev.keliver.schema.NotData")
  val Url = FqName("dev.keliver.schema.Url")
  val PositionKey = FqName("dev.keliver.schema.PositionKey")
  val TextPaths = FqName("dev.keliver.schema.TextPaths")
  val Report = FqName("dev.keliver.schema.Report")
}

/** `@Report`: an event the host widget sends about its own state (checked by the caller to be on an event). */
internal fun List<FirAnnotation>.hasReport(session: FirSession): Boolean =
  any { it.fqName(session) == FrameFqNames.Report }

internal fun List<FirAnnotation>.hasReplayable(session: FirSession): Boolean =
  any { it.fqName(session) == FrameFqNames.Replayable }

/** `@HostReport` (a modifier whose one `Int` property is the handle of a callback the host answers on its own). */
internal fun List<FirAnnotation>.hasHostReport(session: FirSession): Boolean =
  any { it.fqName(session) == FqName("dev.keliver.schema.HostReport") }

/** `@DrawingLayers(count)`'s count, 0 without it; a count outside 0..[MAX_DRAWING_LAYERS] is an error naming [where]. */
internal fun List<FirAnnotation>.drawingLayers(session: FirSession, where: String): Int {
  val annotation = firstOrNull { it.fqName(session) == FqName("dev.keliver.schema.DrawingLayers") } ?: return 0
  val count = (annotation.argumentMapping.mapping[Name.identifier("count")] as? FirLiteralExpression)?.value as? Number
    ?: error("@DrawingLayers $where: the count must be an Int literal")
  require(count.toLong() in 0..MAX_DRAWING_LAYERS.toLong()) {
    "@DrawingLayers $where: the count must be in 0..$MAX_DRAWING_LAYERS. Found: $count"
  }
  return count.toInt()
}

/** The most layers one member may declare: past it no path could hold the member at all. */
internal const val MAX_DRAWING_LAYERS = 16

internal fun List<FirAnnotation>.hasAtOrigin(session: FirSession): Boolean =
  any { it.fqName(session) == FrameFqNames.AtOrigin }

internal fun List<FirAnnotation>.hasFrameMarker(session: FirSession): Boolean =
  any { it.fqName(session) in setOf(FrameFqNames.Url, FrameFqNames.PositionKey, FrameFqNames.TextPaths) }

/** The one frame-rule annotation in [this], or null; more than one is an error naming [where]. */
internal fun List<FirAnnotation>.findFrameRule(session: FirSession, where: String): FramePropertyRule? {
  val names = map { it.fqName(session) }
  val rules = listOfNotNull(
    FramePropertyRule.NeverCached.takeIf { FrameFqNames.NeverCached in names },
    FramePropertyRule.BlocksFrameWhenTrue.takeIf { FrameFqNames.BlocksFrameWhenTrue in names },
    FramePropertyRule.BlocksFrameWhenPresent.takeIf { FrameFqNames.BlocksFrameWhenPresent in names },
    FramePropertyRule.StyleToken.takeIf { FrameFqNames.StyleToken in names },
    FramePropertyRule.NotData.takeIf { FrameFqNames.NotData in names },
  )
  require(rules.size <= 1) {
    "$where has ${rules.joinToString(" and ") { "@$it" }}: a property carries at most one of " +
      "@NeverCached, @BlocksFrameWhenTrue, @BlocksFrameWhenPresent, @StyleToken and @NotData"
  }
  return rules.singleOrNull()
}

/** The `@Url`, `@PositionKey` and `@TextPaths` markers of one property, checked against its type. */
internal class FrameMarkers(val isUrl: Boolean, val isPositionKey: Boolean, val textPaths: List<String>) {
  val any: Boolean get() = isUrl || isPositionKey || textPaths.isNotEmpty()
}

/**
 * Reads the markers in [this] and refuses the ones that do not fit: `@Url` on anything but a
 * nullable `String`, `@PositionKey` on anything but a String, Int or Long, `@TextPaths` on a type
 * with no String or with an empty or malformed path, and any marker beside another marker or a
 * frame-rule annotation ([rule]).
 */
internal fun List<FirAnnotation>.findFrameMarkers(
  session: FirSession,
  type: ConeKotlinType,
  typeName: String,
  containsString: Boolean,
  rule: FramePropertyRule?,
  where: String,
): FrameMarkers {
  val url = any { it.fqName(session) == FrameFqNames.Url }
  val key = any { it.fqName(session) == FrameFqNames.PositionKey }
  val paths = firstOrNull { it.fqName(session) == FrameFqNames.TextPaths }?.let { annotation ->
    val argument = annotation.argumentMapping.mapping[Name.identifier("paths")]
    val values = when (argument) {
      null -> emptyList()
      is FirVarargArgumentsExpression -> argument.arguments
      is FirCollectionLiteral -> argument.arguments
      else -> listOf(argument)
    }
    values.map { (it as? FirLiteralExpression)?.value as? String ?: error("@TextPaths $where: a path must be a string literal") }
  }
  val count = listOf(url, key, paths != null).count { it }
  if (count == 0) return FrameMarkers(false, false, emptyList())
  require(count == 1) { "$where has more than one of @Url, @PositionKey and @TextPaths" }
  require(rule == null) { "@$rule $where: @Url, @PositionKey and @TextPaths stand alone, with no other frame-rule annotation" }
  val classId = (type as? ConeClassLikeType)?.lookupTag?.classId
  if (url) {
    require(classId == STRING && type.isMarkedNullable) { "@Url $where must be a nullable String. Found: $typeName" }
  }
  if (key) {
    require(classId == STRING || classId == INT || classId == LONG) {
      "@PositionKey $where must be a String, Int or Long (nullable or not). Found: $typeName"
    }
  }
  if (paths != null) {
    require(paths.isNotEmpty()) { "@TextPaths $where lists no path" }
    require(containsString) { "@TextPaths $where: $typeName contains no String" }
    if (classId == STRING) {
      // A String that holds JSON (MS4-36 (8)): its paths are written inside the parsed text, each as `@scope`
      // (a recorded scope block) or `@json:<path>` (a path in the JSON, as below but not checked against a type).
      for (path in paths) {
        require(path == SCOPE_PATH || (path.startsWith(JSON_PATH_PREFIX) && isPathSyntax(path.removePrefix(JSON_PATH_PREFIX)))) {
          "@TextPaths $where: $typeName is itself a String, so it is text with no path to name, unless it holds JSON: " +
            "then each path is \"$SCOPE_PATH\" or \"$JSON_PATH_PREFIX<path of names joined by '.'>\". Found: \"$path\""
        }
      }
      return FrameMarkers(url, key, paths)
    }
    require(paths.none { it.startsWith("@") }) {
      "@TextPaths $where: a path starting with '@' is for a String that holds JSON, not for $typeName"
    }
    for (path in paths) {
      require(path.isNotEmpty() && path.split('.').none { it.isEmpty() }) {
        "@TextPaths $where: \"$path\" is not a path of names joined by '.' (with [] for every element)"
      }
      require(session.pathEndsAtString(type, path.split('.'))) {
        "@TextPaths $where: \"$path\" does not lead to a String in $typeName " +
          "(names are the serialized ones; [] goes into a list, array or a map's values)"
      }
    }
  }
  return FrameMarkers(url, key, paths.orEmpty())
}

/** `@TextPaths` on a String holding JSON: the recorded-scope block (every command's text arguments, at any depth). */
internal const val SCOPE_PATH = "@scope"

/** `@TextPaths` on a String holding JSON: the rest is a path inside the parsed JSON. */
internal const val JSON_PATH_PREFIX = "@json:"

private fun isPathSyntax(path: String): Boolean = path.isNotEmpty() && path.split('.').none { it.isEmpty() }

/**
 * Whether [segments] lead from a value of [type] to a String, as the JSON the fold reads is shaped:
 * a name is a property's serialized name (`@SerialName` or the property's), `[]` goes into every
 * element of a list, set or array, or every value of a map, and a value class is its underlying
 * value. A sealed type resolves when any of its subclasses does. Anything it cannot see into does
 * not resolve (a path that matches nothing would leave the text stored).
 */
internal fun FirSession.pathEndsAtString(type: ConeKotlinType, segments: List<String>): Boolean {
  val t = if (type is ConeFlexibleType) type.lowerBound else type
  val classType = t as? ConeClassLikeType ?: return false
  val classId = classType.lookupTag.classId
  if (segments.isEmpty() && classId == STRING) return true
  val first = segments.firstOrNull()
  if (classId in LIST_LIKE_TYPES && first == "[]") {
    val element = classType.typeArguments.singleOrNull()?.type ?: return false
    return pathEndsAtString(element, segments.drop(1))
  }
  if (classId in MAP_TYPES) {
    if (first != "[]") return false
    val value = classType.typeArguments.getOrNull(1)?.type ?: return false
    return pathEndsAtString(value, segments.drop(1))
  }
  if (classId in LIST_LIKE_TYPES || classId in STRING_TYPES || classId in NO_STRING_TYPES) return false
  return classPathEndsAtString(classId, segments)
}

private fun FirSession.classPathEndsAtString(classId: ClassId, segments: List<String>): Boolean {
  val symbol = symbolProvider.getClassLikeSymbolByClassId(classId)
  if (symbol is FirTypeAliasSymbol) return pathEndsAtString(symbol.resolvedExpandedTypeRef.coneType, segments)
  val klass = (symbol as? FirRegularClassSymbol)?.fir ?: return false
  if (klass.classKind == ClassKind.ENUM_CLASS || klass.classKind == ClassKind.OBJECT) return false
  // A custom serializer can write anything, so the declared properties say nothing about the JSON.
  if (klass.annotations.any { hasCustomSerializer(it) }) return false
  if (klass.status.modality == Modality.SEALED) {
    return klass.getSealedClassInheritors(this).any { classPathEndsAtString(it, segments) }
  }
  if (klass.status.isInline || klass.annotations.any { it.fqName(this) == JVM_INLINE }) {
    val underlying = klass.primaryConstructorIfAny(this)?.valueParameterSymbols?.singleOrNull() ?: return false
    return pathEndsAtString(underlying.resolvedReturnType, segments)
  }
  val first = segments.firstOrNull() ?: return false
  if (first == "[]") return false
  val property = serializedProperties(klass).firstOrNull { it.first == first } ?: return false
  return pathEndsAtString(property.second, segments.drop(1))
}

private fun FirSession.hasCustomSerializer(annotation: FirAnnotation): Boolean =
  annotation.fqName(this) == SERIALIZABLE && annotation.argumentMapping.mapping.containsKey(Name.identifier("with"))

/** [klass]'s serialized properties (its superclasses' too) as serialized name to type. */
private fun FirSession.serializedProperties(klass: FirRegularClass): List<Pair<String, ConeKotlinType>> {
  val own = klass.symbol.declaredProperties(this)
    .filter {
      it.fir.receiverParameter == null &&
        // @Contextual and a property's own serializer: its JSON is not its declared type's.
        it.annotations.none { a -> a.fqName(this) == SERIAL_TRANSIENT || a.fqName(this) == CONTEXTUAL || hasCustomSerializer(a) }
    }
    .map { property ->
      val serialName = property.annotations.firstOrNull { it.fqName(this) == SERIAL_NAME }
        ?.argumentMapping?.mapping?.get(Name.identifier("value"))
        ?.let { (it as? FirLiteralExpression)?.value as? String }
      (serialName ?: property.name.asString()) to property.resolvedReturnType
    }
  val inherited = klass.superTypeRefs.mapNotNull { (it.coneType.toSymbol(this) as? FirRegularClassSymbol)?.fir }
    .filter { it.classKind == ClassKind.CLASS && it.symbol.classId != ANY }
    .flatMap { serializedProperties(it) }
  return own + inherited
}

/**
 * Checks that [rule] fits the property's [type]: `@BlocksFrameWhenTrue` on a non-null Boolean,
 * `@StyleToken` only where the type carries a String, `@NotData` only where it does not. [typeName]
 * is the type as messages name it.
 */
internal fun checkFrameRule(
  rule: FramePropertyRule?,
  type: ConeKotlinType,
  typeName: String,
  containsString: Boolean,
  where: String,
  hasDefault: Boolean = false,
) {
  when (rule) {
    // A replayed widget leaves a left-out required parameter Unset and draws nothing (review of
    // #341, M1), so the value must be able to be absent: nullable, or a default the widget draws with.
    FramePropertyRule.NeverCached -> require(type.isMarkedNullable || hasDefault) {
      "@NeverCached $where must be nullable or have a default value: the stored frame leaves it out, " +
        "and a widget without a required value draws nothing. Found: $typeName"
    }
    FramePropertyRule.BlocksFrameWhenTrue -> require(
      (type as? ConeClassLikeType)?.lookupTag?.classId == BOOLEAN && !type.isMarkedNullable,
    ) {
      "@BlocksFrameWhenTrue $where must be a non-null Boolean. Found: $typeName"
    }
    FramePropertyRule.BlocksFrameWhenPresent -> require(type.isMarkedNullable) {
      "@BlocksFrameWhenPresent $where must be nullable: it blocks the frame while a value is present. Found: $typeName"
    }
    FramePropertyRule.StyleToken -> require(containsString) {
      "@StyleToken $where: $typeName contains no String. " +
        "Use @NotData for a layout or style value without strings."
    }
    FramePropertyRule.NotData -> require(!containsString) {
      "@NotData $where: $typeName is or may contain a String, so it is text " +
        "(replaced in Shell) or, if its strings are style or asset codes, @StyleToken."
    }
    null -> Unit
  }
}

/**
 * Whether a value of [type] may carry a String (text or a URL), as far as the compiler's view of the
 * type shows. It fails closed: what it cannot see into counts as carrying one.
 *
 * - `String`, `CharSequence` and `Char` do; numbers, booleans, `Unit` and primitive arrays do not;
 *   `kotlinx.serialization.json` values (any JSON) do.
 * - A type argument that does makes the type do (`List<String>`, `Map<String, Int>`); a star
 *   projection counts as one that does.
 * - An enum or an object does not: its values are a fixed set of names, not text.
 * - A final class does when any of its properties does (stored or computed), or a superclass's; a
 *   value class looks at its constructor's one property only (the others are computed from it). A
 *   sealed class or interface does when any of its subclasses does.
 * - Any other class or interface does: its subclasses cannot be known (an abstract `Painter` may be
 *   one that loads a URL).
 *
 * `@StyleToken` is checked against this, so on a type the parser cannot see into it always passes:
 * `Shell` keeps what that type's codec writes (the review of #331, L2).
 */
internal fun FirSession.containsString(type: ConeKotlinType): Boolean = containsString(type, mutableSetOf())

private fun FirSession.containsString(type: ConeKotlinType, seen: MutableSet<ClassId>): Boolean {
  val t = if (type is ConeFlexibleType) type.lowerBound else type
  // A type parameter inside a class's state: its argument was looked at where the class is used.
  if (t is ConeTypeParameterType) return false
  val classType = t as? ConeClassLikeType ?: return true
  val classId = classType.lookupTag.classId
  if (classId in STRING_TYPES) return true
  if (classId.packageFqName == JSON_PACKAGE) return true
  if (classId in NO_STRING_TYPES) return false
  for (argument in classType.typeArguments) {
    val argumentType = argument.type ?: return true // `*`
    if (containsString(argumentType, seen)) return true
  }
  if (classId in CONTAINER_TYPES) return false // only their arguments carry values
  return classContainsString(classId, seen)
}

private fun FirSession.classContainsString(classId: ClassId, seen: MutableSet<ClassId>): Boolean {
  if (!seen.add(classId)) return false // already being looked at, further up this walk
  val symbol = symbolProvider.getClassLikeSymbolByClassId(classId)
  if (symbol is FirTypeAliasSymbol) return containsString(symbol.resolvedExpandedTypeRef.coneType, seen)
  val klass = (symbol as? FirRegularClassSymbol)?.fir ?: return true
  return when {
    klass.classKind == ClassKind.ENUM_CLASS || klass.classKind == ClassKind.ENUM_ENTRY -> false
    klass.classKind == ClassKind.OBJECT -> false
    klass.status.modality == Modality.SEALED ->
      stateContainsString(klass, seen) ||
        klass.getSealedClassInheritors(this).any { classContainsString(it, seen) }
    klass.classKind == ClassKind.INTERFACE -> true
    klass.status.modality != Modality.FINAL -> true
    else -> stateContainsString(klass, seen)
  }
}

/** Whether [klass]'s own properties, or its superclasses', may carry a String. */
private fun FirSession.stateContainsString(klass: FirRegularClass, seen: MutableSet<ClassId>): Boolean {
  if (klass.status.isInline || klass.annotations.any { it.fqName(this) == JVM_INLINE }) {
    // A value class is its one constructor property; its other properties are computed from it.
    val underlying = klass.primaryConstructorIfAny(this)?.valueParameterSymbols?.singleOrNull() ?: return true
    return containsString(underlying.resolvedReturnType, seen)
  }
  val properties = klass.symbol.declaredProperties(this).filter { it.fir.receiverParameter == null }
  if (properties.any { containsString(it.resolvedReturnType, seen) }) return true
  for (superType in klass.superTypeRefs) {
    val superClass = (superType.coneType.toSymbol(this) as? FirRegularClassSymbol)?.fir ?: continue
    if (superClass.classKind != ClassKind.CLASS || superClass.symbol.classId == ANY) continue
    // `Derived : Base<String>()`: the superclass's own properties are of type `T`, its argument is here.
    for (argument in superType.coneType.typeArguments) {
      val argumentType = argument.type ?: return true // `*`
      if (containsString(argumentType, seen)) return true
    }
    if (stateContainsString(superClass, seen)) return true
  }
  return false
}

private fun classIdOf(fqName: String) = ClassId.topLevel(FqName(fqName))

private val BOOLEAN = classIdOf("kotlin.Boolean")
private val STRING = classIdOf("kotlin.String")
private val INT = classIdOf("kotlin.Int")
private val LONG = classIdOf("kotlin.Long")
private val ANY = classIdOf("kotlin.Any")
private val JVM_INLINE = FqName("kotlin.jvm.JvmInline")
private val JSON_PACKAGE = FqName("kotlinx.serialization.json")
private val SERIALIZABLE = FqName("kotlinx.serialization.Serializable")
private val CONTEXTUAL = FqName("kotlinx.serialization.Contextual")
private val SERIAL_NAME = FqName("kotlinx.serialization.SerialName")
private val SERIAL_TRANSIENT = FqName("kotlinx.serialization.Transient")

private val LIST_LIKE_TYPES = listOf(
  "kotlin.Array",
  "kotlin.collections.Iterable", "kotlin.collections.MutableIterable",
  "kotlin.collections.Collection", "kotlin.collections.MutableCollection",
  "kotlin.collections.List", "kotlin.collections.MutableList",
  "kotlin.collections.Set", "kotlin.collections.MutableSet",
).map(::classIdOf).toSet()

private val MAP_TYPES = listOf("kotlin.collections.Map", "kotlin.collections.MutableMap").map(::classIdOf).toSet()

private val STRING_TYPES = listOf("kotlin.String", "kotlin.CharSequence", "kotlin.Char", "kotlin.CharArray")
  .map(::classIdOf).toSet()

private val NO_STRING_TYPES = listOf(
  "kotlin.Boolean", "kotlin.Byte", "kotlin.Short", "kotlin.Int", "kotlin.Long", "kotlin.Float", "kotlin.Double",
  "kotlin.UByte", "kotlin.UShort", "kotlin.UInt", "kotlin.ULong", "kotlin.Unit", "kotlin.Nothing",
  "kotlin.BooleanArray", "kotlin.ByteArray", "kotlin.ShortArray", "kotlin.IntArray", "kotlin.LongArray",
  "kotlin.FloatArray", "kotlin.DoubleArray", "kotlin.UByteArray", "kotlin.UShortArray", "kotlin.UIntArray",
  "kotlin.ULongArray",
).map(::classIdOf).toSet()

private val CONTAINER_TYPES = listOf(
  "kotlin.Array", "kotlin.Pair", "kotlin.Triple",
  "kotlin.collections.Iterable", "kotlin.collections.MutableIterable",
  "kotlin.collections.Collection", "kotlin.collections.MutableCollection",
  "kotlin.collections.List", "kotlin.collections.MutableList",
  "kotlin.collections.Set", "kotlin.collections.MutableSet",
  "kotlin.collections.Map", "kotlin.collections.MutableMap",
).map(::classIdOf).toSet() + ClassId(FqName("kotlin.collections"), FqName("Map.Entry"), isLocal = false)
