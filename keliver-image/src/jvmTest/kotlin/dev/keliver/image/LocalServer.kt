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
package dev.keliver.image

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.Collections

/**
 * An HTTP server on 127.0.0.1 that counts what it is asked ([requests], the paths). `/redirect?to=<address>` answers 302 to it,
 * `/missing` 404, `/text` a page that is no image; anything else a 20 x 20 PNG.
 */
internal class LocalServer : AutoCloseable {
  val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())
  private val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
  val origin = "http://127.0.0.1:${server.address.port}"

  init {
    server.createContext("/") { exchange ->
      val path = exchange.requestURI.rawPath
      requests += path
      when (path) {
        "/redirect" -> {
          exchange.responseHeaders.add("Location", URLDecoder.decode(exchange.requestURI.rawQuery.removePrefix("to="), "UTF-8"))
          exchange.sendResponseHeaders(302, -1)
        }
        "/missing" -> exchange.sendResponseHeaders(404, -1)
        else -> {
          val body = if (path == "/text") "<html>no image</html>".toByteArray() else png(20, 20).toByteArray()
          exchange.sendResponseHeaders(200, body.size.toLong())
          exchange.responseBody.write(body)
        }
      }
      exchange.close()
    }
    server.start()
  }

  override fun close() = server.stop(0)
}
