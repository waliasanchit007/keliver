/*
 * Acme's per-app preview entry: map each portal screen name (the .kt basename
 * the relay ingests) to a ScreenPreview running the REAL presenter. See
 * keliver docs/ROADMAP.md item ② + docs/SCREEN_ARCHITECTURE.md §8.
 */
import dev.keliver.portal.render.AppPreviewEntry
import dev.keliver.portal.render.PreviewFrame
import dev.keliver.portal.render.ScreenPreview

object AcmePreview : AppPreviewEntry {
  override val label = "acme"

  override val screens: Map<String, ScreenPreview> = mapOf(
    // "MyScreen" to ScreenPreview { env ->
    //   val b = MyPresenter(onAction = { env.log("→ $it") })
    //   PreviewFrame(
    //     values = mapOf("field" to b.field),           // + putRows(...) for lists
    //     dispatch = { action, arg -> /* route to b.* */ },
    //   )
    // },
  )

  // Canvas fidelity: put each screen inside what your app puts around it on a
  // device, so a Theme the app applies outside the screen file shows here too.
  // override val screenWrapper = dev.keliver.portal.render.PreviewWrapper { content -> AppTheme { content() } } // guest side: your keliver Theme
  // override val hostWrapper = dev.keliver.portal.render.PreviewWrapper { content -> MaterialTheme(appColorScheme) { content() } } // your native host's scheme

  // Compiled component preview (needs Keliver libraries >= 0.4.0 and tools
  // >= 0.3.12): draw OPAQUE components with your compiled code instead of a
  // placeholder. The components must compile into this editor: pass their dir
  // to keliver-new-editor.sh (or add it to kotlin.srcDir in build.gradle.kts).
  // Add to keliver.portal.json
  //   "compiledComponents": {"out": "editor/src/wasmJsMain/kotlin/AppCompiledComponents.kt", "sameModule": true}
  // (keliver-portal writes that file before it builds this editor; restart it
  // after adding, removing or changing the signature of a component, or when
  // one becomes opaque or transparent), then:
  // override val compiledComponents = AppCompiledComponents
}
