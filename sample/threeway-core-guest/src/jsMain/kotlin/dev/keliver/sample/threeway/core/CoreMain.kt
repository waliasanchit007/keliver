/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.sample.threeway.core

import androidx.compose.runtime.Composable
import app.cash.zipline.Zipline
import dev.keliver.capabilities.HostHttp
import dev.keliver.capabilities.HostHttpRequest
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.http.HOST_HTTP_SERVICE
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.asHostHttp
import dev.keliver.sample.threeway.ThreewayAppService
import dev.keliver.sample.threeway.ThreewayHost
import dev.keliver.sample.threeway.data.Item
import dev.keliver.sample.threeway.data.ItemsPage
import dev.keliver.sample.threeway.data.ThreewayApi
import dev.keliver.sample.threeway.data.ThreewayMarks
import dev.keliver.sample.threeway.data.parseItems
import dev.keliver.treehouse.StandardAppLifecycle
import dev.keliver.treehouse.TreehouseUi
import dev.keliver.treehouse.ZiplineTreehouseUi
import dev.keliver.treehouse.asZiplineTreehouseUi
import kotlin.js.Date
import kotlinx.serialization.json.Json

/**
 * NF5 B5's guest: the three-way bench's app on the production groups (docs/nf5-b5/README.md). The root's protocol (core at
 * its tag), keliver-nav's kinds in the arm the run's experiments name ([CoreMode]). The service, the marks and HostHttp are
 * the prototype guest's (Main.kt), without its experiments: only what the arms need.
 */
public fun main() {
  Zipline.get().bind<ThreewayAppService>("app", CoreAppService())
}

private class CoreAppService : ThreewayAppService {
  override val appLifecycle: StandardAppLifecycle = StandardAppLifecycle(
    protocolWidgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory,
    json = Json,
    widgetVersion = 1U,
  )

  override fun launch(): ZiplineTreehouseUi {
    val ui = object : TreehouseUi {
      @Composable
      override fun Show() {
        CoreThreewayApp(CoreApi, CoreMarks, CoreMode(experiments), counts)
      }
    }
    return ui.asZiplineTreehouseUi(appLifecycle)
  }
}

private val counts = KindCounts()

/** The host's HTTP, as an adopter's guest takes it: taken once, never closed. */
private val hostHttp: HostHttp by lazy { Zipline.get().take<HostHttpProvider>(HOST_HTTP_SERVICE).asHostHttp() }

private val threewayHost: ThreewayHost by lazy { Zipline.get().take<ThreewayHost>("threewayHost") }

/** The run's experiments (ThreewayHost.experiments). */
private val experiments: Set<String> by lazy {
  threewayHost.experiments().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}

private val itemJson = Json { ignoreUnknownKeys = true }

private object CoreApi : ThreewayApi {
  override suspend fun items(size: String, seq: Int): ItemsPage {
    val response = hostHttp.execute(
      HostHttpRequest(method = "GET", path = "/items", query = mapOf("size" to size, "seq" to seq.toString())),
    )
    CoreMarks.mark(seq, "response")
    check(response.status == 200) { "HTTP ${response.status}" }
    val page = parseItems(response.body)
    CoreMarks.mark(seq, "parsed")
    return page
  }

  override suspend fun item(id: Int): Item {
    val response = hostHttp.execute(HostHttpRequest(method = "GET", path = "/item", query = mapOf("id" to id.toString())))
    check(response.status == 200) { "HTTP ${response.status}" }
    return itemJson.decodeFromString(Item.serializer(), response.body)
  }
}

/** Marks on the guest's clock, buffered and sent with the next `composed` report (one bridge call), as Main.kt's. */
private object CoreMarks : ThreewayMarks {
  private val pending = LinkedHashMap<Int, LinkedHashMap<String, Long>>()

  override val frameMarks: Boolean get() = "split" in experiments

  override val heavyDetail: Boolean get() = "heavy" in experiments

  override val variedDetail: Boolean get() = "varied" in experiments

  override val detailFetch: Boolean get() = "detailfetch" in experiments

  override fun now(): Long = Date.now().toLong()

  override fun mark(seq: Int, name: String, atMillis: Long) {
    pending.getOrPut(seq) { LinkedHashMap() }[name] = atMillis
  }

  override fun composed(screen: String, seq: Int) {
    mark(seq, "composed")
    val json = pending.entries.joinToString(",", "{", "}") { (s, marks) ->
      marks.entries.joinToString(",", "\"$s\":{", "}") { (name, at) -> "\"$name\":$at" }
    }
    pending.clear()
    threewayHost.composed(screen, seq, json)
  }
}
