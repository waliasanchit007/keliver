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
package dev.keliver.widget

import dev.keliver.RedwoodCodegenApi

/**
 * What a newer report does to an older one of the same element that the guest has not taken yet
 * (docs/COMPOSE_GENERATOR_DESIGN.md §47). A report sent without one is always delivered.
 */
@RedwoodCodegenApi
public fun interface EventReportMerge {
  /**
   * The words of the one report that stands for both [older] and [newer] (without the handle), or null when each must reach
   * the guest. Called on the UI thread; it must not change either array.
   */
  public fun merge(older: IntArray, newer: IntArray): IntArray?

  @RedwoodCodegenApi
  public companion object {
    /** A state (a position, a size): only the newest counts. */
    public val Newest: EventReportMerge = EventReportMerge { _, newer -> newer }
  }
}

/**
 * A report of several words that crosses to the guest as ONE event (docs/COMPOSE_GENERATOR_DESIGN.md §47). A widget's
 * modifier-event callback takes one `Int`, so a report calls it once per word and then with the element's handle; while [send]
 * runs, the protocol's sink collects those calls ([take]) and sends them as one event, in their order. A sink that never calls
 * [take] gets them one by one, as a guest's callback does.
 *
 * Main thread only, like every widget call.
 */
@RedwoodCodegenApi
public object EventReport {
  private class Open(val merge: EventReportMerge?) {
    var owner: Any? = null
    var flush: ((List<Any>, EventReportMerge?) -> Unit)? = null
    val events = ArrayList<Any>()
  }

  private var open: Open? = null

  /**
   * Reports [words] (each 0 or more) for the element whose handle is [handle], through its widget's modifier-event callback
   * [sink]. [merge]: what this report does to an undelivered one of the same element; null: nothing, both are delivered.
   */
  public fun send(sink: (Int) -> Unit, words: IntArray, handle: Int, merge: EventReportMerge? = null) {
    val outer = open
    val report = Open(merge)
    open = report
    try {
      for (word in words) sink(-1 - word)
      sink(handle)
    } finally {
      open = outer
    }
    report.flush?.invoke(report.events, merge)
  }

  /**
   * Takes [event] into the report being sent and returns true; false when none is, and [owner] (a sink's identity) sends the
   * event itself. When the report is complete, [flush] is called once with its events in order.
   */
  public fun take(owner: Any, event: Any, flush: (List<Any>, EventReportMerge?) -> Unit): Boolean {
    val report = open ?: return false
    if (report.owner == null) {
      report.owner = owner
      report.flush = flush
    }
    if (report.owner !== owner) return false
    report.events += event
    return true
  }
}
