/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.compose.bench

import java.io.File

/*
 * The difference between two outputs of CallCounts.kt (`counts=<dir>`): <out>/<kind>.<what>.diff.tsv, by function and by
 * module, largest difference first. Columns: difference, B, A, name. The groups' names are made equal first.
 * Args: <parent dir> <A> <B+C+...> (names of the counts directories, without `-counts`).
 */
fun main(args: Array<String>) {
  val parent = File(args[0])
  fun read(dir: String, file: String): Map<String, Double> {
    val m = HashMap<String, Double>()
    File(parent, "$dir-counts/$file").forEachLine { line ->
      val v = line.substringBefore('\t').toDoubleOrNull() ?: return@forEachLine
      val name = line.substringAfter('\t')
        .replace(Regex("keliver-keliver-compose-(gatea|core|root)-"), "GEN-")
        .replace("KeliverComposeGateA", "Group").replace("KeliverComposeCore", "Group").replace("KeliverComposeProtocol", "GroupProtocol")
      m[name] = (m[name] ?: 0.0) + v
    }
    return m
  }
  fun write(file: File, a: Map<String, Double>, b: Map<String, Double>) = file.writeText(
    (a.keys + b.keys).map { k -> Triple(k, a[k] ?: 0.0, b[k] ?: 0.0) }
      .sortedByDescending { kotlin.math.abs(it.third - it.second) }
      .joinToString("\n", postfix = "\n") { (k, x, y) -> "%10.1f %10.1f %10.1f  %s".format(y - x, y, x, k) },
  )
  for (other in args[2].split('+')) {
    val out = File(parent, "${args[1]}-to-$other").apply { mkdirs() }
    for (kind in listOf("first", "open", "back")) for (what in listOf("calls", "alloc", "self", "incl")) {
      val a = read(args[1], "$kind.$what.tsv")
      val b = read(other, "$kind.$what.tsv")
      write(File(out, "$kind.$what.diff"), a, b)
      if (what != "incl") {
        fun modules(m: Map<String, Double>) = m.entries.groupBy { it.key.substringBefore('|') }.mapValues { e -> e.value.sumOf { it.value } }
        write(File(out, "$kind.$what.modules.diff"), modules(a), modules(b))
      }
    }
  }
}
