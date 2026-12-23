/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.compose.bench

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** spike/bind-gap: a Node .cpuprofile of `gap=`, cut by step and phase; inclusive and self time per function, per lap. Args: file, laps. */
fun main(args: Array<String>) {
  val root = Json.parseToJsonElement(File(args[0]).readText()).jsonObject
  val laps = args[1].toDouble()

  class Node(val fn: String, val module: String, val children: List<Int>) {
    var parent: Node? = null
    val name get() = "$fn @$module"
  }
  val nodes = HashMap<Int, Node>()
  for (n in root["nodes"]!!.jsonArray) {
    val o = n.jsonObject
    val cf = o["callFrame"]!!.jsonObject
    nodes[o["id"]!!.jsonPrimitive.int] = Node(
      cf["functionName"]!!.jsonPrimitive.content,
      cf["url"]!!.jsonPrimitive.content.substringAfterLast('/').removeSuffix(".js").removeSuffix(".mjs").removePrefix("compose-multiplatform-core-"),
      (o["children"]?.jsonArray ?: emptyList()).map { it.jsonPrimitive.int },
    )
  }
  for (n in nodes.values) for (c in n.children) nodes[c]!!.parent = n
  val samples = root["samples"]!!.jsonArray.map { it.jsonPrimitive.int }
  val deltas = root["timeDeltas"]!!.jsonArray.map { it.jsonPrimitive.int }
  val incl = HashMap<String, HashMap<String, Long>>()
  val self = HashMap<String, HashMap<String, Long>>()
  val total = HashMap<String, Long>()
  for (i in samples.indices) {
    val w = if (i + 1 < deltas.size) deltas[i + 1].toLong() else 0L
    val stack = generateSequence(nodes[samples[i]]) { it.parent }.toList()
    val step = stack.firstOrNull { it.fn.startsWith("gapStep") }?.fn?.removePrefix("gapStep")?.take(4) ?: continue
    val cutAt = stack.indexOfFirst { it.fn.startsWith("gapPhase") }
    if (cutAt < 0) continue
    val cut = "$step ${stack[cutAt].fn.removePrefix("gapPhase").substringBefore('_')}"
    total.merge(cut, w, Long::plus)
    stack.take(cutAt).map { it.name }.toSet().forEach { incl.getOrPut(cut) { HashMap() }.merge(it, w, Long::plus) }
    self.getOrPut(cut) { HashMap() }.merge(stack[0].name, w, Long::plus)
  }
  for ((cut, t) in total.toSortedMap()) {
    println("== $cut: ${"%.2f".format(t / 1000.0 / laps)} ms per lap; inclusive, then self")
    incl[cut]!!.entries.sortedByDescending { it.value }.take(70).forEach { println("  %6.2f  %s".format(it.value / 1000.0 / laps, it.key)) }
    println("  -- self")
    self[cut]!!.entries.sortedByDescending { it.value }.take(15).forEach { println("  %6.2f  %s".format(it.value / 1000.0 / laps, it.key)) }
  }
}
