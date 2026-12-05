# Google's samples as guest code: the outside measure (generated)

Written by `:keliver-compose-google-samples:googleSamplesReport` from `samples.manifest` and
`expected-differences.txt`; `ManifestTest` checks it is fresh. **Compile**: both copies compile (the
guest against the product groups). **Rendered**: compiling and callable with no arguments, so
`GoogleSamplesTest` renders it. **Match**: rendered with 0 differing pixels and equal semantics trees.

| module | samples | compile | rendered | match | ms4 | experimental | nopr | never | jvm-only | android-only | unmapped |
|---|---|---|---|---|---|---|---|---|---|---|---|
| material3 | 179 | 53 | 51 | 48 | 101 | 0 | 1 | 6 | 2 | 16 | 0 |
| foundation | 165 | 27 | 27 | 26 | 58 | 4 | 14 | 45 | 0 | 17 | 0 |
| foundation-layout | 124 | 33 | 33 | 33 | 54 | 9 | 0 | 5 | 0 | 23 | 0 |
| animation | 49 | 3 | 3 | 3 | 27 | 2 | 7 | 0 | 0 | 10 | 0 |
| animation-core | 37 | 6 | 3 | 2 | 20 | 3 | 0 | 4 | 0 | 4 | 0 |
| ui | 141 | 21 | 18 | 18 | 29 | 3 | 4 | 60 | 3 | 21 | 0 |
| **all** | 695 | 143 | 135 | 130 | 289 | 21 | 26 | 120 | 5 | 91 | 0 |

**53 of 179 material3 samples compile; 48 match.**

## Google's semantics samples (MS4-45's gate)

The samples that call a semantics modifier (`semantics`, `clearAndSetSemantics`, `progressSemantics`, `testTag`; 15), and their class today. The plan counts 15 (eff-samples); this list is the calls, found by name:

| sample | class | reason |
|---|---|---|
| `foundation/ProgressSemanticsSamples.kt/DeterminateProgressSemanticsSample` | ms4 | stub: `progressSemantics` (modifier in `androidx.compose.foundation`) is not [progressSemantics] |
| `foundation/ProgressSemanticsSamples.kt/IndeterminateProgressSemanticsSample` | ms4 | stub: `progressSemantics` (modifier in `androidx.compose.foundation`) is not [progressSemantics] |
| `material3/BadgeSamples.kt/NavigationBarItemWithBadge` | compiles |  |
| `material3/NavigationRailSamples.kt/ModalWideNavigationRailSample` | ms4 | MS4-19 [FavoriteBorder, Home, MenuOpen, StarBorder]; stub: `rememberWideNavigationRailState` (composable function in `androidx.co [rememberWideNavigationRailState]; stub: `ModalWideNavigationRail` (composable function in `androidx.compose.ma [ModalWideNavigationRail]; stub: `WideNavigationRailValue` (class in `androidx.compose.material3`) is n [WideNavigationRailValue]; stub: `WideNavigationRailItem` (composable function in `androidx.compose.mat [WideNavigationRailItem] |
| `material3/NavigationRailSamples.kt/WideNavigationRailResponsiveSample` | ms4 | MS4-19 [FavoriteBorder, Home, MenuOpen, StarBorder]; stub: `rememberWideNavigationRailState` (composable function in `androidx.co [rememberWideNavigationRailState]; stub: `WideNavigationRail` (composable function in `androidx.compose.materia [WideNavigationRail]; stub: `WideNavigationRailValue` (class in `androidx.compose.material3`) is n [WideNavigationRailValue]; stub: `WideNavigationRailItem` (composable function in `androidx.compose.mat [WideNavigationRailItem] |
| `material3/RadioButtonSamples.kt/RadioButtonSample` | compiles |  |
| `material3/SwitchSamples.kt/SwitchSample` | compiles |  |
| `material3/SwitchSamples.kt/SwitchWithThumbIconSample` | ms4 | overloads/parameters: unresolved reference 'IconSize'. |
| `material3/TextFieldSamples.kt/TextFieldWithErrorState` | compiles |  |
| `ui/AutofillSamples.kt/AutofillableTextFieldWithContentTypeSemantics` | nopr | semantics (MS4-45) [contentType] |
| `ui/AutofillSamples.kt/AutofillableTextFieldWithFillableDataSemantics` | nopr | semantics (MS4-45) [contentType] |
| `ui/ModifierSamples.kt/DelegatedNodeSampleImplicit` | never | Modifier.Node API (guest node code) [Node, delegate]; guest pointer code (pointerInput) [PointerEventPass, raw] |
| `ui/ModifierSamples.kt/LazyDelegationExample` | never | Modifier.Node API (guest node code) [Node, delegate]; guest pointer code (pointerInput) [PointerEventPass, raw] |
| `ui/SetFrameRateCategorySample.kt/SetFrameRateCategorySample` | android-only | unresolved reference 'android'. |
| `ui/SetFrameRateSample.kt/SetFrameRateSample` | android-only | unresolved reference 'android'. |
