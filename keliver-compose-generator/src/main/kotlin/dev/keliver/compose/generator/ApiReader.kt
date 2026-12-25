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
package dev.keliver.compose.generator

import java.io.File
import java.util.zip.ZipFile
import kotlin.metadata.ClassKind
import kotlin.metadata.KmAnnotationArgument
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmFunction
import kotlin.metadata.KmType
import kotlin.metadata.Visibility
import kotlin.metadata.declaresDefaultValue
import kotlin.metadata.isInline
import kotlin.metadata.isNullable
import kotlin.metadata.isSuspend
import kotlin.metadata.isVar
import kotlin.metadata.jvm.KotlinClassMetadata
import kotlin.metadata.jvm.Metadata
import kotlin.metadata.jvm.annotations
import kotlin.metadata.kind
import kotlin.metadata.visibility
import org.jetbrains.org.objectweb.asm.AnnotationVisitor
import org.jetbrains.org.objectweb.asm.ClassReader
import org.jetbrains.org.objectweb.asm.ClassVisitor
import org.jetbrains.org.objectweb.asm.Opcodes

/**
 * Reads declarations from the Kotlin metadata of Compose's JVM jars (docs/COMPOSE_GENERATOR_DESIGN.md
 * §1): names, parameter names and types (with `@Composable` on function types), which parameters
 * declare a default, `inline`. Default expressions come from the sources ([SourceReader]).
 */
class ApiReader(jars: List<File>) {
  companion object {
    /** The part of `find`'s "no such function in the package" message that the app-components hint (a missing jvm() target) keys on. */
    const val NO_NAMED_MATCH = "with these parameters in"
  }

  private class Entry(val zip: ZipFile, val name: String)

  /** Class-file entries by package path (`androidx/compose/foundation/layout`). */
  private val byPackage: Map<String, List<Entry>> = jars.filter { it.name.endsWith(".jar") }
    .flatMap { jar ->
      val zip = ZipFile(jar)
      zip.entries().asSequence()
        .filter { it.name.endsWith(".class") && !it.name.startsWith("META-INF") }
        .map { Entry(zip, it.name) }
        .toList()
    }
    .groupBy { it.name.substringBeforeLast('/', "") }

  /** Finds the declaration a config spec names: `pkg.name(p1,p2)` or `pkg.Owner#name(p1,p2)`. */
  fun find(spec: String): DeclInfo {
    // `pkg.name@Receiver(…)` names an extension overload by its receiver's simple name
    // (`AnimatedVisibility@ColumnScope`); without it, an overload with no receiver (or a modifier's
    // `Modifier` receiver) is preferred.
    val receiverName = spec.substringBefore('(').substringAfter('@', "").takeIf { it.isNotEmpty() }
    val head = spec.substringBefore('(').substringBefore('@')
    // A parameter is `name` or `name:SimpleType` (to tell `size(size: Dp)` from `size(size: DpSize)`).
    val paramSpecs = spec.substringAfter('(').removeSuffix(")").split(',').map { it.trim() }.filter { it.isNotEmpty() }
    val paramNames = paramSpecs.map { it.substringBefore(':') }
    val owner = head.substringBefore('#', "").takeIf { '#' in head }?.substringAfterLast('.')
    val name = head.substringAfterLast('#').substringAfterLast('.')
    val pkg = if (owner != null) head.substringBefore('#').substringBeforeLast('.') else head.substringBeforeLast('.')
    val pkgPath = pkg.replace('.', '/')
    val entries = byPackage[pkgPath] ?: error("$spec: no classes in package $pkg on the classpath")
    val candidates = mutableListOf<KmFunction>()
    val sameName = mutableListOf<String>()
    for (e in entries) {
      val simple = e.name.substringAfterLast('/').removeSuffix(".class")
      if (owner != null && simple != owner) continue
      val md = readMetadata(e) ?: continue
      val functions = when (val m = KotlinClassMetadata.readLenient(md)) {
        is KotlinClassMetadata.FileFacade -> if (owner == null) m.kmPackage.functions else emptyList()
        is KotlinClassMetadata.MultiFileClassPart -> if (owner == null) m.kmPackage.functions else emptyList()
        is KotlinClassMetadata.Class -> if (owner != null) m.kmClass.functions else emptyList()
        else -> emptyList()
      }
      sameName += functions.filter { it.name == name && it.visibility == Visibility.PUBLIC }
        .map { fn -> "(" + fn.valueParameters.joinToString(",") { it.name } + ")" }
      candidates += functions.filter { f ->
        f.name == name &&
          f.visibility == Visibility.PUBLIC &&
          f.valueParameters.map { it.name } == paramNames &&
          paramSpecs.zip(f.valueParameters).all { (ps, vp) -> ':' !in ps || vp.type.toRef().simpleName == ps.substringAfter(':') }
      }
    }
    if (candidates.isEmpty() && owner != null) {
      // Say which overloads the class has, so a spec's parameter names can be corrected from the message.
      val have = entries.filter { it.name.substringAfterLast('/').removeSuffix(".class") == owner }.mapNotNull { readMetadata(it) }
        .flatMap { (KotlinClassMetadata.readLenient(it) as? KotlinClassMetadata.Class)?.kmClass?.functions.orEmpty() }
        .filter { it.name == name }.map { fn -> fn.visibility.toString() + " (" + fn.valueParameters.joinToString(",") { it.name } + ")" }
      error("$spec: no public $owner.$name with these parameters (the class has: ${have.ifEmpty { listOf("none") }.joinToString("; ")})")
    }
    if (candidates.isEmpty()) {
      error("$spec: no public $name $NO_NAMED_MATCH $pkg (the package has: ${sameName.ifEmpty { listOf("none") }.joinToString("; ")})")
    }
    val byReceiver = if (receiverName != null) {
      candidates.filter { it.receiverParameterType?.toRef()?.simpleName == receiverName }
    } else {
      candidates.filter { f -> f.receiverParameterType?.toRef()?.fq.let { it == null || it == MODIFIER } }.ifEmpty { candidates }
    }
    val f = byReceiver.distinctBy { fn -> fn.valueParameters.joinToString { it.name + ":" + it.type.toRef().canonical() } }
      .let { fns ->
        fns.singleOrNull() ?: error(
          "$spec: ${fns.size} public declarations match (want exactly 1)" +
            fns.joinToString("") { fn -> "\n  candidate: " + fn.valueParameters.joinToString { it.name + ":" + it.type.toRef().canonical() } },
        )
      }
    // MS4-18 remainder (§32): a composable member of an `object` that returns Unit (`PullToRefreshDefaults#Indicator`) is a
    // widget of its own; every other `Owner#member` is a scope's member modifier.
    val returns = f.returnType.toRef()
    val objectMember = owner != null &&
      returns.fq != MODIFIER &&
      classMetadata("$pkg.$owner")?.kind == ClassKind.OBJECT
    // MS4-17h (§40): a composable member of a scope CLASS or interface (`ExposedDropdownMenuBoxScope#ExposedDropdownMenu`), which is
    // called on the parent's real scope: a scope-receiving widget (§31) that the guest declares as a member of its scope mirror.
    val scopeMember = owner != null && returns.fq != MODIFIER && !objectMember && f.receiverParameterType == null
    return DeclInfo(
      spec = spec,
      pkg = pkg,
      name = name,
      owner = if (objectMember || scopeMember) null else owner,
      receiver = if (scopeMember) TypeRef("$pkg.$owner") else f.receiverParameterType?.toRef(),
      params = f.valueParameters.map { ParamInfo(it.name, it.type.toRef(), it.declaresDefaultValue) },

      returns = returns,
      isInline = f.isInline,
    ).also { d ->
      if (objectMember) d.objectOwner = owner
      d.isScopeMember = scopeMember
      // §31: an extension widget with no receiver-less twin (same parameter names) is called on the parent's real scope.
      d.needsScope = scopeMember || (d.widgetReceiver != null && candidates.none { it.receiverParameterType == null })
    }
  }

  /**
   * MS4-45c (design §39): the public read-only properties of an object with no receiver, in declaration order, with their types
   * (what [property] answers for one name): the candidates for a `*Defaults` constant. A HIDDEN `@Deprecated` is not in the class
   * metadata (only the annotation, in the sources), so the sweep reads it from [SourceReader.property] and skips such a constant there.
   */
  fun publicProperties(ownerFq: String): List<Pair<String, TypeRef>> =
    classMetadata(ownerFq)?.properties.orEmpty()
      .filter { it.visibility == Visibility.PUBLIC && it.receiverParameterType == null && !it.isVar }
      .map { it.name to it.returnType.toRef() }

  /** The names of the public functions of an object that have no receiver of their own (`Modifier.tabIndicatorOffset` in one has), once each. */
  fun publicFunctionNames(ownerFq: String): List<String> =
    classMetadata(ownerFq)?.functions.orEmpty()
      .filter { it.visibility == Visibility.PUBLIC && it.receiverParameterType == null }
      .map { it.name }.distinct()

  /** The names of the properties of [ownerFq] of any visibility (an object's `indicatorColor`, §32). */
  fun propertyNames(ownerFq: String): Set<String> = classMetadata(ownerFq)?.properties.orEmpty().map { it.name }.toSet()

  private fun classEntry(classFq: String): Entry? {
    val pkg = packageOf(classFq)
    val simple = classFq.removePrefix("$pkg.").replace('.', '$')
    return byPackage[pkg.replace('.', '/')]?.firstOrNull { it.name.substringAfterLast('/') == "$simple.class" }
  }

  private fun classMetadata(classFq: String): kotlin.metadata.KmClass? {
    val e = classEntry(classFq) ?: return null
    return (KotlinClassMetadata.readLenient(readMetadata(e) ?: return null) as? KotlinClassMetadata.Class)?.kmClass
  }

  /**
   * MS4-17g (design §31): the DSL marker Compose's own [classFq] carries (`androidx.compose.foundation.layout.LayoutScopeMarker`
   * on `RowScope`), read from the class file's annotations: the one whose class is itself annotated `@DslMarker`. Null for a
   * scope with none (`AnimatedVisibilityScope`), or when the marker's class is not on the classpath.
   */
  fun dslMarker(classFq: String): String? {
    val e = classEntry(classFq) ?: return null
    for (descriptor in classAnnotations(e)) {
      val fq = descriptor.removePrefix("L").removeSuffix(";").replace('/', '.').replace('$', '.')
      val annotation = classEntry(fq) ?: continue
      if ("Lkotlin/DslMarker;" in classAnnotations(annotation)) return fq
    }
    return null
  }

  /** The descriptors of the annotations a class file carries (visible or not). */
  private fun classAnnotations(e: Entry): List<String> {
    val bytes = e.zip.getInputStream(e.zip.getEntry(e.name)).use { it.readBytes() }
    val found = mutableListOf<String>()
    ClassReader(bytes).accept(
      object : ClassVisitor(Opcodes.API_VERSION) {
        override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor? {
          found += descriptor
          return null
        }
      },
      ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES,
    )
    return found
  }

  /** Every public top-level function [name] in [pkg] (or member of [owner]), as config specs. */
  fun overloadSpecs(pkg: String, owner: String?, name: String): List<String> {
    val entries = byPackage[pkg.replace('.', '/')] ?: return emptyList()
    val specs = mutableListOf<String>()
    for (e in entries) {
      if (owner != null && e.name.substringAfterLast('/').removeSuffix(".class") != owner) continue
      val md = readMetadata(e) ?: continue
      val functions = when (val m = KotlinClassMetadata.readLenient(md)) {
        is KotlinClassMetadata.FileFacade -> if (owner == null) m.kmPackage.functions else emptyList()
        is KotlinClassMetadata.MultiFileClassPart -> if (owner == null) m.kmPackage.functions else emptyList()
        is KotlinClassMetadata.Class -> if (owner != null) m.kmClass.functions else emptyList()
        else -> emptyList()
      }
      functions.filter { it.name == name && it.visibility == Visibility.PUBLIC }.forEach { f ->
        specs += "$pkg.${owner?.let { "$it#" } ?: ""}$name(${f.valueParameters.joinToString(",") { it.name }})"
      }
    }
    return specs.distinct()
  }

  /** A class's direct supertypes (`FlowRowScope` → `RowScope`, …), fully qualified. */
  fun supertypes(classFq: String): List<String> = classMetadata(classFq)?.supertypes.orEmpty()
    .mapNotNull { (it.classifier as? KmClassifier.Class)?.name?.replace('/', '.') }

  /** A public property of an object (`ButtonDefaults.shape`): its type, or null if there is none. */
  fun property(ownerFq: String, name: String): TypeRef? = classMetadata(ownerFq)?.properties
    ?.firstOrNull { it.name == name && it.visibility == Visibility.PUBLIC }?.returnType?.toRef()

  /** Whether [classFq] is a class callers outside its module can name (null: not a class on the classpath). */
  fun isPublicClass(classFq: String): Boolean? = classMetadata(classFq)?.visibility?.let { it == Visibility.PUBLIC }

  /** A property of a class or object of any visibility (`FilledButtonTokens.ContainerElevation`): its type. */
  fun anyProperty(ownerFq: String, name: String): TypeRef? =
    classMetadata(ownerFq)?.properties?.firstOrNull { it.name == name }?.returnType?.toRef()

  /**
   * A top-level property of [pkg] (`androidx.compose.material3.DisabledAlpha`): the JVM class that
   * holds it, its type, and whether it is public; null if the package has none by that name.
   */
  fun topLevelProperty(pkg: String, name: String): Triple<String, TypeRef, Boolean>? {
    for (e in byPackage[pkg.replace('.', '/')].orEmpty()) {
      val md = readMetadata(e) ?: continue
      val props = when (val m = KotlinClassMetadata.readLenient(md)) {
        is KotlinClassMetadata.FileFacade -> m.kmPackage.properties
        is KotlinClassMetadata.MultiFileClassPart -> m.kmPackage.properties
        else -> continue
      }
      val p = props.firstOrNull { it.name == name } ?: continue
      return Triple(e.name.removeSuffix(".class").replace('/', '.'), p.returnType.toRef(), p.visibility == Visibility.PUBLIC)
    }
    return null
  }

  /** Every public overload of an object's function (`ButtonDefaults.buttonColors`), in declaration order. */
  fun functions(ownerFq: String, name: String): List<DeclInfo> {
    val km = classMetadata(ownerFq) ?: return emptyList()
    val pkg = packageOf(ownerFq)
    val owner = ownerFq.removePrefix("$pkg.")
    return km.functions.filter { it.name == name && it.visibility == Visibility.PUBLIC }.map { f ->
      DeclInfo(
        spec = "$pkg.$owner#$name(${f.valueParameters.joinToString(",") { it.name }})",
        pkg = pkg,
        name = name,
        owner = owner,
        receiver = f.receiverParameterType?.toRef(),
        params = f.valueParameters.map { ParamInfo(it.name, it.type.toRef(), it.declaresDefaultValue) },
        returns = f.returnType.toRef(),
        isInline = f.isInline,
      )
    }
  }

  private fun readMetadata(e: Entry): Metadata? {
    val bytes = e.zip.getInputStream(e.zip.getEntry(e.name)).use { it.readBytes() }
    var result: Metadata? = null
    ClassReader(bytes).accept(
      object : ClassVisitor(Opcodes.API_VERSION) {
        override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor? {
          if (descriptor != "Lkotlin/Metadata;") return null
          val values = mutableMapOf<String, Any?>()
          return object : AnnotationVisitor(Opcodes.API_VERSION) {
            override fun visit(name: String, value: Any?) {
              values[name] = value
            }
            override fun visitArray(name: String): AnnotationVisitor {
              val list = mutableListOf<String>()
              return object : AnnotationVisitor(Opcodes.API_VERSION) {
                override fun visit(n: String?, value: Any?) {
                  list += value as String
                }
                override fun visitEnd() {
                  values[name] = list.toTypedArray()
                }
              }
            }
            override fun visitEnd() {
              @Suppress("UNCHECKED_CAST")
              result = Metadata(
                kind = values["k"] as Int?,
                metadataVersion = values["mv"] as IntArray?,
                data1 = values["d1"] as Array<String>?,
                data2 = values["d2"] as Array<String>?,
                extraString = values["xs"] as String?,
                packageName = values["pn"] as String?,
                extraInt = values["xi"] as Int?,
              )
            }
          }
        }
      },
      ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES,
    )
    return result
  }
}

internal fun KmType.toRef(): TypeRef = toRefUnnamed().also { ref ->
  if (ref.isFunction && !ref.suspend) {
    // `@ParameterName(name = "newValue")` on each argument type; the receiver of an extension function type is the first argument.
    val names = arguments.map { a ->
      a.type?.annotations?.firstOrNull { it.className == "kotlin/ParameterName" }
        ?.arguments?.get("name")?.let { (it as? KmAnnotationArgument.StringValue)?.value }
    }
    ref.functionParamNames = (if (ref.receiver != null) names.drop(1) else names).dropLast(1)
  }
}

private fun KmType.toRefUnnamed(): TypeRef {
  val name = when (val c = classifier) {
    is KmClassifier.Class -> c.name
    is KmClassifier.TypeAlias -> c.name
    is KmClassifier.TypeParameter -> "T${c.id}"
  }.replace('/', '.')
  val annotationNames = annotations.map { it.className.replace('/', '.') }
  val args = arguments.map { it.type?.toRef() ?: TypeRef("kotlin.Any", nullable = true) }
  val isExtension = "kotlin.ExtensionFunctionType" in annotationNames
  if (isSuspend && args.size >= 2 && name.startsWith("kotlin.Function")) {
    // A suspend function type is FunctionN<…, Continuation<R>, Any?> in metadata.
    val ret = args[args.size - 2].args.firstOrNull() ?: TypeRef("kotlin.Unit")
    val params = args.dropLast(2)
    return TypeRef(
      fq = "kotlin.Function${params.size - (if (isExtension) 1 else 0)}",
      nullable = isNullable,
      args = (if (isExtension) params.drop(1) else params) + ret,
      composable = false,
      receiver = if (isExtension) params.first() else null,
      suspend = true,
    )
  }
  return if (isExtension && args.isNotEmpty()) {
    TypeRef(
      fq = name.replace(Regex("\\d+$")) { (it.value.toInt() - 1).toString() },
      nullable = isNullable,
      args = args.drop(1),
      composable = "androidx.compose.runtime.Composable" in annotationNames,
      receiver = args.first(),
      suspend = isSuspend,
    )
  } else {
    TypeRef(
      fq = name,
      nullable = isNullable,
      args = args,
      composable = "androidx.compose.runtime.Composable" in annotationNames,
      suspend = isSuspend,
    )
  }
}
