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
package dev.keliver.compose.core.composeui

import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler

/**
 * A screen is ordinary Compose: what it reaches of the call records (`dev.keliver.calls`) asks for no opt-in, and the rest, which only
 * generated code uses, has `@KeliverGeneratedApi`. This module's own sources opt in, so they cannot tell: the snippets are compiled against
 * the guest as a screen is, with no opt-in.
 */
class ScreenNeedsNoOptInTest {
  private fun compile(source: String): Pair<ExitCode, String> {
    val dir = Files.createTempDirectory("keliver-screen")
    val file = dir.resolve("Screen.kt").also { Files.writeString(it, source) }
    val out = ByteArrayOutputStream()
    val code = K2JVMCompiler().exec(
      PrintStream(out),
      file.toString(),
      "-d",
      dir.resolve("out").toString(),
      "-classpath",
      System.getProperty("java.class.path"),
      "-no-stdlib",
      "-no-reflect",
      "-jvm-target",
      "17",
    )
    return code to out.toString()
  }

  private fun compiles(source: String) {
    val (code, text) = compile(source.trimIndent())
    assertEquals(ExitCode.OK, code, text)
  }

  @Test fun drawing() = compiles(
    """
    import androidx.compose.runtime.Composable
    import androidx.compose.ui.geometry.CornerRadius
    import androidx.compose.ui.geometry.Offset
    import androidx.compose.ui.geometry.Rect
    import androidx.compose.ui.geometry.RoundRect
    import dev.keliver.compose.foundation.Canvas
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.compose.ui.draw.drawBehind
    import dev.keliver.compose.ui.draw.drawWithContent
    import dev.keliver.compose.ui.graphics.Brush
    import dev.keliver.compose.ui.graphics.ClipOp
    import dev.keliver.compose.ui.graphics.Color
    import dev.keliver.compose.ui.graphics.Matrix
    import dev.keliver.compose.ui.graphics.Path
    import dev.keliver.compose.ui.graphics.PointMode
    import dev.keliver.compose.ui.graphics.StrokeCap
    import dev.keliver.compose.ui.graphics.drawscope.DrawScope
    import dev.keliver.compose.ui.graphics.drawscope.Stroke
    import dev.keliver.compose.ui.graphics.drawscope.clipPath
    import dev.keliver.compose.ui.graphics.drawscope.rotate

    fun outline(): Path {
      val path = Path()
      path.moveTo(0f, 0f)
      path.lineTo(10f, 0f)
      path.cubicTo(1f, 2f, 3f, 4f, 5f, 6f)
      path.addOval(Rect(0f, 0f, 4f, 4f))
      path.addRoundRect(RoundRect(0f, 0f, 8f, 8f, CornerRadius.Zero.copy(x = 2f)))
      path.addRoundRect(RoundRect(0f, 0f, 8f, 8f, 2f, 2f))
      path.transform(Matrix())
      path.addPath(path, Offset(1f, 1f))
      path.close()
      return path
    }

    fun DrawScope.dots(points: List<Offset>) = drawPoints(points, PointMode.Polygon, Color.Red, cap = StrokeCap.Round)

    @Composable fun Drawing() {
      val fill = Brush.linearGradient(listOf(Color.Red, Color.Blue))
      Canvas(Modifier) {
        drawCircle(Color.Red)
        drawCircle(fill, radius = 4f, style = Stroke(width = 2f))
        drawPath(outline(), fill)
        dots(listOf(Offset(0f, 0f), Offset(size.width, size.height)))
        rotate(45f) { drawRect(fill) }
        clipPath(outline(), ClipOp.Difference) { drawRect(Color.Blue) }
      }
      Canvas(Modifier.drawBehind { drawRect(fill) }.drawWithContent { drawContent() }) {}
    }
    """,
  )

  /** `CornerRadius` and `RoundRect` are Compose's own, as all of `androidx.compose.ui.geometry` is in a screen. */
  @Test fun roundCorners() = compiles(
    """
    import androidx.compose.runtime.Composable
    import androidx.compose.ui.geometry.CornerRadius
    import androidx.compose.ui.geometry.Rect
    import androidx.compose.ui.geometry.RoundRect
    import androidx.compose.ui.geometry.Size
    import dev.keliver.compose.foundation.Canvas
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.compose.ui.graphics.Color
    import dev.keliver.compose.ui.graphics.Path

    fun card(rect: Rect): Path = Path().apply { addRoundRect(RoundRect(rect, CornerRadius(8f))) }

    fun sheet(rect: Rect): Path = Path().apply {
      addRoundRect(RoundRect(rect, topLeft = CornerRadius(8f, 8f), topRight = CornerRadius(8f, 8f)))
      addRoundRect(RoundRect(0f, 0f, 8f, 8f, CornerRadius(4f)))
      addRoundRect(RoundRect(left = 0f, top = 0f, right = 8f, bottom = 8f, bottomLeftCornerRadius = CornerRadius(4f)))
    }

    @Composable fun Corners() {
      Canvas(Modifier) {
        drawRoundRect(Color.Red, size = Size(20f, 20f), cornerRadius = CornerRadius(8f, 8f))
        drawPath(card(Rect(0f, 0f, 20f, 20f)), Color.Blue)
        drawPath(sheet(Rect(0f, 0f, 20f, 20f)), Color.Blue)
      }
    }
    """,
  )

  @Test fun shapesLayersAndText() = compiles(
    """
    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.background
    import dev.keliver.compose.foundation.shape.CircleShape
    import dev.keliver.compose.foundation.shape.RoundedCornerShape
    import dev.keliver.compose.foundation.text.KeyboardOptions
    import dev.keliver.compose.material3.OutlinedTextField
    import dev.keliver.compose.material3.Text
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.compose.ui.draw.clip
    import dev.keliver.compose.ui.graphics.BlurEffect
    import dev.keliver.compose.ui.graphics.Color
    import dev.keliver.compose.ui.graphics.CompositingStrategy
    import dev.keliver.compose.ui.graphics.RenderEffect
    import dev.keliver.compose.ui.graphics.Shape
    import dev.keliver.compose.ui.graphics.TileMode
    import dev.keliver.compose.ui.graphics.TransformOrigin
    import dev.keliver.compose.ui.graphics.graphicsLayer
    import dev.keliver.compose.ui.text.TextStyle
    import dev.keliver.compose.ui.text.font.FontWeight
    import dev.keliver.compose.ui.text.input.ImeAction
    import dev.keliver.compose.ui.text.input.KeyboardType
    import dev.keliver.compose.ui.text.input.PasswordVisualTransformation
    import dev.keliver.compose.ui.text.input.VisualTransformation
    import dev.keliver.compose.ui.unit.dp
    import dev.keliver.compose.ui.unit.sp

    val corner: Shape = RoundedCornerShape(8.dp)
    val title = TextStyle(color = Color.Red, fontSize = 20.sp, fontWeight = FontWeight.Bold)

    fun transformation(hidden: Boolean): VisualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None

    fun blur(on: Boolean): RenderEffect? = if (on) BlurEffect(4f, 4f, TileMode.Decal) else null

    @Composable fun Texts(text: String, onText: (String) -> Unit) {
      Text(
        "Title",
        Modifier.clip(CircleShape).background(Color.Blue, corner).graphicsLayer {
          alpha = 0.5f
          shape = corner
          transformOrigin = TransformOrigin.Center
          compositingStrategy = CompositingStrategy.Offscreen
          renderEffect = BlurEffect(4f, 4f)
          renderEffect = blur(true)
        },
        style = title.copy(fontSize = 24.sp),
      )
      val options = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)
      OutlinedTextField(text, onText, visualTransformation = transformation(true), keyboardOptions = options.copy(imeAction = ImeAction.Next))
    }
    """,
  )

  /** An app's own theme file, as Android Studio's template writes it, and a screen under it. */
  @Test fun theme() = compiles(
    """
    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.background
    import dev.keliver.compose.foundation.isSystemInDarkTheme
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.foundation.layout.padding
    import dev.keliver.compose.foundation.shape.CutCornerShape
    import dev.keliver.compose.foundation.shape.RoundedCornerShape
    import dev.keliver.compose.material3.Button
    import dev.keliver.compose.material3.ButtonDefaults
    import dev.keliver.compose.material3.Card
    import dev.keliver.compose.material3.LocalTextStyle
    import dev.keliver.compose.material3.MaterialTheme
    import dev.keliver.compose.material3.Shapes
    import dev.keliver.compose.material3.Text
    import dev.keliver.compose.material3.Typography
    import dev.keliver.compose.material3.darkColorScheme
    import dev.keliver.compose.material3.lightColorScheme
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.compose.ui.graphics.Color
    import dev.keliver.compose.ui.text.TextStyle
    import dev.keliver.compose.ui.text.font.FontFamily
    import dev.keliver.compose.ui.text.font.FontWeight
    import dev.keliver.compose.ui.unit.dp
    import dev.keliver.compose.ui.unit.sp

    private val Light = lightColorScheme(primary = Color(0xFF6650A4), secondary = Color(0xFF625B71))
    private val Dark = darkColorScheme(primary = Color(0xFFD0BCFF))

    val AppTypography = Typography(
      bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp,
      ),
      titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp),
    )
    val AppShapes = Shapes(small = RoundedCornerShape(4.dp), medium = CutCornerShape(8.dp), large = RoundedCornerShape(topStart = 16.dp))

    @Composable fun AppTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
      MaterialTheme(colorScheme = if (darkTheme) Dark else Light, typography = AppTypography, shapes = AppShapes, content = content)

    @Composable fun Themed() = AppTheme {
      Column(Modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.large).padding(8.dp)) {
        Text("Title", style = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.primary))
        Text("Body", style = LocalTextStyle.current.merge(TextStyle(fontWeight = FontWeight.Medium)))
        Card(shape = MaterialTheme.shapes.medium) { Text("Card") }
        Button({}, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)) { Text("Go") }
      }
      MaterialTheme(typography = MaterialTheme.typography.copy(bodyLarge = TextStyle(fontSize = 18.sp)), shapes = AppShapes.copy(small = CutCornerShape(2.dp))) {
        Text("Inner")
      }
    }
    """,
  )

  @Test fun semantics() = compiles(
    """
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.compose.ui.autofill.ContentType
    import dev.keliver.compose.ui.semantics.CollectionInfo
    import dev.keliver.compose.ui.semantics.LiveRegionMode
    import dev.keliver.compose.ui.semantics.ProgressBarRangeInfo
    import dev.keliver.compose.ui.semantics.Role
    import dev.keliver.compose.ui.semantics.SemanticsPropertyReceiver
    import dev.keliver.compose.ui.semantics.collectionInfo
    import dev.keliver.compose.ui.semantics.contentDescription
    import dev.keliver.compose.ui.semantics.contentType
    import dev.keliver.compose.ui.semantics.heading
    import dev.keliver.compose.ui.semantics.liveRegion
    import dev.keliver.compose.ui.semantics.onClick
    import dev.keliver.compose.ui.semantics.progressBarRangeInfo
    import dev.keliver.compose.ui.semantics.role
    import dev.keliver.compose.ui.semantics.semantics
    import dev.keliver.compose.ui.semantics.stateDescription

    fun SemanticsPropertyReceiver.busy() {
      progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    }

    fun SemanticsPropertyReceiver.loaded(part: Float) {
      progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f)
      progressBarRangeInfo = ProgressBarRangeInfo(current = 3f, range = 0f..10f, steps = 9)
    }

    fun described(): Modifier = Modifier.semantics(mergeDescendants = true) {
      contentDescription = "half"
      stateDescription = "on"
      role = Role.Button
      contentType = ContentType.Password + ContentType.Username
      liveRegion = LiveRegionMode.Polite
      collectionInfo = CollectionInfo(1, 2)
      heading()
      busy()
      onClick("open") { true }
    }
    """,
  )

  /** Every Kotlin value has these three; the class that writes them for a recorded value is Keliver's own. */
  @Test fun aValuesOwnMembers() = compiles(
    """
    import dev.keliver.compose.foundation.text.KeyboardOptions
    import dev.keliver.compose.ui.text.input.ImeAction

    val done = ImeAction.Done
    val same = done == ImeAction.Done && done.equals(ImeAction.Done)
    val text = done.toString() + done.hashCode() + KeyboardOptions.Default.toString()
    """,
  )

  private val wildcardImports = listOf(
    "androidx.compose.ui.geometry.Offset",
    "androidx.compose.ui.geometry.Rect",
  ) + listOf(
    "animation.core.*", "foundation.shape.*", "foundation.text.input.*", "foundation.text.selection.*", "material3.*", "ui.*", "ui.draw.*",
    "ui.graphics.*", "ui.graphics.painter.*", "ui.graphics.shadow.Shadow", "ui.layout.*", "ui.text.AnnotatedString", "ui.text.font.*",
    "ui.text.input.*", "ui.unit.*",
  ).map { "dev.keliver.compose.$it" }

  /** Under the same imports: the aliases of the call mirrors and every corner form in dp and percent resolve, stubs of their names or not. */
  @Test fun aliasesAndCornerFormsUnderWildcardImports() = compiles(
    wildcardImports.joinToString("\n") { "import $it" } + "\n" +
      """
      val matrix: Matrix = Matrix()
      val blur: BlurEffect = BlurEffect(4f, 4f)
      val moved: OffsetEffect = OffsetEffect(blur, Offset(1f, 1f))
      val effect: RenderEffect = moved
      val corners = listOf(
        CutCornerShape(8.dp),
        CutCornerShape(50),
        CutCornerShape(CornerSize(8.dp)),
        CutCornerShape(CornerSize(8.dp), CornerSize(0.dp), CornerSize(8.dp), CornerSize(0.dp)),
        CutCornerShape(topStart = 8.dp),
        CutCornerShape(8.dp, 0.dp, 8.dp, 0.dp),
        CutCornerShape(topStartPercent = 10, bottomEndPercent = 20),
        CutCornerShape(10, 0, 20, 0),
        RoundedCornerShape(8.dp),
        RoundedCornerShape(50),
        RoundedCornerShape(topStart = 8.dp, bottomEnd = 4.dp),
        RoundedCornerShape(topEndPercent = 30),
        RoundedCornerShape(10, 20, 30, 40),
      )
      """.trimIndent(),
  )

  /**
   * Design §60: a value the guest has no form of, written as Compose writes it, fails with a message that says what to write instead (the
   * second of each pair), never with only an "unresolved reference" or an error about arguments.
   */
  @Test fun aValueTheGuestDoesNotHaveSaysWhatToWrite() {
    val lines = listOf(
      "GenericShape { size, _ -> lineTo(size.width, 0f) }" to "RoundedCornerShape",
      "Outline.Rectangle(Rect(0f, 0f, 1f, 1f))" to "RoundedCornerShape",
      "AbsoluteRoundedCornerShape(8.dp)" to "RoundedCornerShape",
      "AbsoluteCutCornerShape(8.dp)" to "CutCornerShape",
      "RoundedCornerShape(8f)" to "RoundedCornerShape(8.dp)",
      "RoundedCornerShape(topStart = 8f, topEnd = 8f)" to "RoundedCornerShape(topStart = 8.dp)",
      "CutCornerShape(topStart = 8f)" to "CutCornerShape(topStart = 8.dp)",
      "CornerSize(8f)" to "CornerSize(8.dp)",
      "ShaderBrush(LinearGradientShader(Offset.Zero, Offset.Zero, listOf(Color.Red)))" to "Brush.linearGradient",
      "RadialGradientShader(Offset.Zero, 1f, listOf(Color.Red))" to "Brush.radialGradient",
      "SweepGradientShader(Offset.Zero, listOf(Color.Red))" to "Brush.sweepGradient",
      "ImageShader(null)" to "AsyncImage",
      "ColorMatrix()" to "ColorFilter.tint",
      "ColorMatrix(FloatArray(20))" to "ColorFilter.tint",
      "ColorFilter.colorMatrix(1)" to "ColorFilter.tint",
      "ColorFilter.lighting(Color.Red, Color.Blue)" to "BlendMode.Modulate",
      "BrushPainter(Brush.linearGradient(listOf(Color.Red, Color.Blue)))" to "Modifier.background(brush)",
      "BitmapPainter(null)" to "AsyncImage",
      "ImageBitmap(8, 8)" to "AsyncImage",
      "Shadow(radius = 4.dp, spread = 2.dp, color = Color.Red)" to "Modifier.shadow",
      "Shadow(4.dp, Brush.linearGradient(listOf(Color.Red)))" to "Modifier.shadow",
      "Modifier.dropShadow(CircleShape, 1)" to "Modifier.shadow",
      "FixedScale(2f)" to "ContentScale.Crop",
      "ScaleFactor(1f, 1f)" to "ContentScale.Crop",
      "BiasAbsoluteAlignment(0f, 1f)" to "BiasAlignment",
      "AbsoluteAlignment.TopLeft" to "Alignment.TopStart",
      "Constraints(maxWidth = 8)" to "widthIn",
      "DpRect(0.dp, 0.dp, 8.dp, 8.dp)" to "geometry.Rect",
      "IntRect(0, 0, 8, 8)" to "geometry.Rect",
      "Velocity(1f, 1f)" to "geometry.Offset",
      "FontFamily(Font(1))" to "FontFamily.named",
      "TransformedText(AnnotatedString(\"\"), OffsetMapping.Identity)" to "PasswordVisualTransformation",
      "VisualTransformation { it }" to "onValueChange",
      "InputTransformation.maxLength(4)" to "onValueChange",
      "InputTransformation { }" to "onValueChange",
      "OutputTransformation { }" to "onValueChange",
      "TextSelectionColors(Color.Red, Color.Blue)" to "Leave it out",
      "ButtonColors(containerColor = Color.Red, contentColor = Color.Red, disabledContainerColor = Color.Red, disabledContentColor = Color.Red)" to "ButtonDefaults.buttonColors",
      "CardColors(Color.Red, Color.Red, Color.Red, Color.Red)" to "CardDefaults.cardColors",
      "ModalWideNavigationRailProperties(shouldDismissOnBackPress = false)" to "Leave it out",
      "RippleConfiguration(color = Color.Red)" to "Leave it out",
      "PathEasing(1)" to "CubicBezierEasing",
      "keyframesWithSpline<Float> { durationMillis = 1 }" to "keyframes",
    )
    val head = wildcardImports.map { "import $it" }
    val (code, text) = compile((head + lines.withIndex().map { (i, l) -> "val v$i = ${l.first}" }).joinToString("\n"))
    assertEquals(ExitCode.COMPILATION_ERROR, code, text)
    val silent = lines.withIndex().filter { (i, l) ->
      val errors = text.lines().filter { "Screen.kt:${head.size + i + 1}:" in it && " error: " in it }
      errors.none { "eliver: " in it && l.second in it }
    }
    assertTrue(
      silent.isEmpty(),
      silent.joinToString("\n") { (i, l) -> "${l.first}: no message naming ${l.second}:\n" + text.lines().filter { "Screen.kt:${head.size + i + 1}:" in it }.joinToString("\n") },
    )
  }

  @Test fun whatOnlyGeneratedCodeNamesIsRefused() {
    val (code, text) = compile(
      """
      import dev.keliver.calls.compose.ui.text.TextStyle
      import dev.keliver.calls.compose.ui.graphics.Brush
      import dev.keliver.calls.runtime.CallRecord
      import dev.keliver.compose.remote.CommandLedger
      val style = TextStyle()
      fun brush(b: Brush) = b
      fun record(r: CallRecord) = r
      fun claim() = CommandLedger.claim(1, 1)
      """.trimIndent(),
    )
    assertEquals(ExitCode.COMPILATION_ERROR, code, text)
    for (line in 5..8) {
      // The compiler writes a message's first letter small.
      assertTrue(Regex("""Screen\.kt:$line:.*[Kk]eliver's generated API uses this to talk to the host""").containsMatchIn(text), "line $line: $text")
    }
  }
}
