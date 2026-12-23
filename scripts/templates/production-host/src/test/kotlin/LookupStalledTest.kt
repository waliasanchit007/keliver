package @@PACKAGE@@

import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which failures of the lookup's request are a connection that STALLED or BROKE (asked again), and which are not. */
class LookupStalledTest {
  @Test
  fun `timeouts, refused and reset connections and a close before a response are stalls`() {
    assertTrue(lookupStalled(SocketTimeoutException("connect timed out")))
    assertTrue(lookupStalled(InterruptedIOException("timeout"))) // the call's own deadline
    assertTrue(lookupStalled(ConnectException("Connection refused")))
    assertTrue(lookupStalled(NoRouteToHostException("No route to host")))
    assertTrue(lookupStalled(SocketException("Connection reset")))
    assertTrue(lookupStalled(EOFException("\\n not found: limit=0")))
    assertTrue(lookupStalled(IOException("unexpected end of stream on http://10.0.2.2:8077/...")))
  }

  @Test
  fun `a TLS, cleartext or key refusal, an unknown name and anything else are not`() {
    assertFalse(lookupStalled(SSLHandshakeException("handshake failed")))
    assertFalse(lookupStalled(SSLPeerUnverifiedException("Hostname not verified")))
    assertFalse(lookupStalled(UnknownServiceException("CLEARTEXT communication to 10.0.2.2 not permitted by network security policy")))
    assertFalse(lookupStalled(UnknownHostException("no such host")))
    assertFalse(lookupStalled(IOException("the bundle lookup used up its 10000 ms")))
    assertFalse(lookupStalled(IllegalStateException("not an IO error")))
  }
}
