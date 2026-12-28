package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Which values an app build type reads (buildValue), and the development key refused where no checkKeliver<Variant> task ran. */
class DevelopmentKeyRefusalTest {
  private val dev = "ab".repeat(32)
  private val production = "cd".repeat(32)

  @Test fun onlyTheDebugVariantInAnAppThatIsNotDebuggableTakesTheReleaseValues() {
    assertTrue(debugVariantOutsideDebuggableApp(debugVariant = true, debuggableApp = false))
    assertFalse(debugVariantOutsideDebuggableApp(debugVariant = true, debuggableApp = true))
    assertFalse(debugVariantOutsideDebuggableApp(debugVariant = false, debuggableApp = false))
    assertFalse(debugVariantOutsideDebuggableApp(debugVariant = false, debuggableApp = true))
  }

  @Test fun theDevelopmentKeyIsRefusedThere() {
    val refused = assertNotNull(developmentKeyRefusal(listOf(dev, null), dev, debugVariantOutsideDebuggableApp = true))
    assertTrue(refused.message.contains("abababab..."), refused.message)
    assertTrue(refused.message.endsWith("Nothing was loaded."), refused.message)
  }

  @Test fun asTheNextKeyAndInAnyCaseToo() {
    assertNotNull(developmentKeyRefusal(listOf(production, dev.uppercase()), "$production-not-a-key, $dev", debugVariantOutsideDebuggableApp = true))
  }

  @Test fun aProductionKeyIsNot() {
    assertNull(developmentKeyRefusal(listOf(production, null), dev, debugVariantOutsideDebuggableApp = true))
  }

  @Test fun nothingIsRefusedWhenTheBuildSaysTheHostIsNeverReleased() {
    assertNull(developmentKeyRefusal(listOf(dev, null), "", debugVariantOutsideDebuggableApp = true))
  }

  @Test fun aDebuggableAppAndEveryOtherVariantKeepTheirKeys() {
    assertNull(developmentKeyRefusal(listOf(dev, null), dev, debugVariantOutsideDebuggableApp = false))
  }

  @Test fun theRefusalIsWhatTheHostShows() {
    val refused = developmentKeyRefusal(listOf(dev), dev, debugVariantOutsideDebuggableApp = true)
    assertEquals(ProductionTrust.Refused::class, refused!!::class)
  }
}
