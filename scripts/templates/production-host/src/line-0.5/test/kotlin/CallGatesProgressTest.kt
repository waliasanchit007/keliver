package @@PACKAGE@@

import dev.keliver.http.HostHttpProgressListener
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.HttpProgress
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A held app's request that asks for its progress (CallGates.kt, `keliver.hostHttp@3`): it waits as any other, and its listener is closed however it ends. */
class CallGatesProgressTest {
  private class Listener : HostHttpProgressListener {
    var closed = 0
    override fun onProgress(progress: HttpProgress) = Unit
    override fun close() {
      closed++
    }
  }

  private val sent = mutableListOf<String>()
  private val network = object : HostHttpProvider {
    override suspend fun execute(request: HttpRequest): HttpResponse = error("the plain call was made")
    override suspend fun executeWithProgress(request: HttpRequest, listener: HostHttpProgressListener): HttpResponse {
      sent += request.path
      listener.close()
      return HttpResponse(200, "ok")
    }
  }
  private val fence = LoadFence(held = true, post = { it() })
  private val http = GatedHostHttp(network, fence.calls)
  private val listener = Listener()
  private val request = HttpRequest("POST", "/photos")

  @Test
  fun itGoesOnceTheAppShows() = runBlocking {
    val call = async(start = CoroutineStart.UNDISPATCHED) { http.executeWithProgress(request, listener) }
    assertFalse(call.isCompleted)
    assertEquals(0, listener.closed)
    fence.goLive()
    assertEquals(200, call.await().status)
    assertEquals(listOf("/photos"), sent)
    assertEquals("by the host's own HostHttp alone", 1, listener.closed)
  }

  @Test
  fun aDroppedAppsFailsUnsentAndClosesTheListener() = runBlocking {
    val call = async(start = CoroutineStart.UNDISPATCHED) { runCatching { http.executeWithProgress(request, listener) } }
    fence.drop()
    assertTrue(DROPPED_CALL in call.await().exceptionOrNull()?.message.orEmpty())
    assertEquals(emptyList<String>(), sent)
    assertEquals(1, listener.closed)
  }

  @Test
  fun aGuestThatStopsWaitingClosesTheListener() = runBlocking {
    val call = launch(start = CoroutineStart.UNDISPATCHED) { http.executeWithProgress(request, listener) }
    call.cancelAndJoin()
    fence.goLive()
    assertEquals(emptyList<String>(), sent)
    assertEquals(1, listener.closed)
  }
}
