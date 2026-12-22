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
package pictures.pairs

import androidx.compose.runtime.Composable
import dev.keliver.material.compose.StyledText

// MS4-31, review fix: StyledText, the most used legacy text widget, one pair per parameter. The legacy side is the legacy
// host's own StyledText renderer; the converted side is drawn by the REAL host-side recipe (`legacy.recipes.StyledText`,
// migration-recipes), called directly (the build's filter points this file's import at it), with the arguments the tool wrote.
@Composable fun pair_StyledTextPlain() { StyledText(text = "Styled text") }
@Composable fun pair_StyledTextSizeBold() { StyledText(text = "Big and bold", fontSize = 22, bold = true) }
@Composable fun pair_StyledTextColour() { StyledText(text = "Coloured", colorArgb = -65536) }
@Composable fun pair_StyledTextColourRole() { StyledText(text = "A role", colorRole = 1) }
@Composable fun pair_StyledTextAlign() { StyledText(text = "Centred", align = 1) }
@Composable fun pair_StyledTextMaxLines() { StyledText(text = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen", maxLines = 2) }
@Composable fun pair_StyledTextEllipsis() { StyledText(text = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen", maxLines = 1, overflow = 1) }
@Composable fun pair_StyledTextLineHeight() { StyledText(text = "Tall lines", lineHeightSp = 40) }
@Composable fun pair_StyledTextSpacing() { StyledText(text = "Spaced", letterSpacingX100 = 200) }
@Composable fun pair_StyledTextItalic() { StyledText(text = "Slanted", italic = true) }
@Composable fun pair_StyledTextUnderline() { StyledText(text = "Underlined", underline = true) }
@Composable fun pair_StyledTextStrike() { StyledText(text = "Struck", strikethrough = true) }
@Composable fun pair_StyledTextWeight() { StyledText(text = "Light", weight = 300) }
