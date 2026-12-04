/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.sample.host.threeway

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** NF5 A6's pure helpers: the configuration key, the miss's field diff, the lookup model, A-5's encodings. */
class A6KeysTest {
  private fun configuration(fontScale: Float = 1f, locale: String = "en-GB", night: Boolean = false, widthDp: Float = 411.4f) =
    A6Keys.configuration(
      widthDp = widthDp,
      heightDp = 914.3f,
      density = 2.625f,
      landscape = false,
      fontScale = fontScale,
      locale = locale,
      rtl = false,
      night = night,
      timeZone = "Asia/Kolkata",
      is24Hour = true,
    )

  private fun fields(configuration: String = configuration(), session: String = "h:abc", release: String = "1/aa/bb", route: String = "list") =
    A6Keys.fields(release, "engine", "1", "gatea", route, configuration, "default", session, "android:1:2")

  @Test fun configurationRoundsSizeAndFontScale() {
    assertEquals(
      "w=408;h=912;density=2.63;orientation=portrait;fontScale=1.00;locale=en-GB;direction=ltr;night=no;timeZone=Asia/Kolkata;h24=yes",
      configuration(),
    )
    // A font scale within 0.025 of another rounds to it; 1.3 does not round to 1.0.
    assertEquals(configuration(fontScale = 1.01f), configuration(fontScale = 1f))
    assertTrue("fontScale=1.30" in configuration(fontScale = 1.3f))
    // A width within 4 dp of another is the same key.
    assertEquals(configuration(widthDp = 409f), configuration(widthDp = 411.4f))
  }

  @Test fun diffNamesTheFieldThatChanged() {
    val base = fields()
    assertEquals(emptyList<String>(), A6Keys.diff(base, fields()))
    assertEquals(listOf("configuration.fontScale"), A6Keys.diff(base, fields(configuration(fontScale = 1.3f))))
    assertEquals(listOf("configuration.locale"), A6Keys.diff(base, fields(configuration(locale = "hi-IN"))))
    assertEquals(listOf("configuration.night"), A6Keys.diff(base, fields(configuration(night = true))))
    assertEquals(listOf("session"), A6Keys.diff(base, fields(session = "signedOut")))
    assertEquals(listOf("release"), A6Keys.diff(base, fields(release = "1/aa/cc")))
    assertEquals(listOf("route"), A6Keys.diff(base, fields(route = "detail/7")))
    // A field present on one side only counts.
    assertEquals(listOf("extra"), A6Keys.diff(base + ("extra" to "x"), base))
  }

  @Test fun fieldsSurviveTheirEncoding() {
    val base = fields()
    assertEquals(base, A6Keys.decode(A6Keys.encode(base)))
    assertEquals(emptyMap<String, String>(), A6Keys.decode(null))
    assertEquals(emptyMap<String, String>(), A6Keys.decode(""))
  }

  @Test fun lookupModelIsTheDesignsThreeGProfile() {
    // 300 ms RTT, 1.6 Mbit/s, cold DNS + TCP + TLS 1.3 (3 round trips), the request's own, 2,048 bytes.
    assertEquals(4 * 300L + 11, A6Keys.lookupDelayMillis(300, 1_600, 3, 2_048))
    assertEquals(100L, A6Keys.lookupDelayMillis(100, 1_600, 0, 0))
  }

  @Test fun drawSequenceRunLengthEncodes() {
    val s = A6Keys.DrawSequence()
    assertTrue(s.isEmpty)
    s.add('N', 1_000)
    s.add('N', 1_016)
    s.add('F', 1_033)
    s.add('F', 1_050)
    s.add('F', 1_066)
    s.add('D', 1_400)
    assertEquals("N@0x2,F@33x3,D@400x1", s.encode(1_000))
  }

  @Test fun pixelDiffCountsAndBoxes() {
    val a = IntArray(12) { 0xFFFFFFFF.toInt() }
    assertEquals("differing=0", A6Keys.pixelDiff(a, a.copyOf(), 4))
    val b = a.copyOf()
    b[5] = 0 // (1, 1)
    b[10] = 0 // (2, 2)
    assertEquals("differing=2;box=1,1-2,2", A6Keys.pixelDiff(a, b, 4))
  }

  @Test fun lookupBodyIsTheAskedSize() {
    assertEquals(2_048, LocalFixture.lookupBody(2_048).size)
    assertEquals(64, LocalFixture.lookupBody(64).size)
  }
}
