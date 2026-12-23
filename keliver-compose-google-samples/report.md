# Google's samples as guest code: the outside measure (generated)

Written by `:keliver-compose-google-samples:googleSamplesReport` from `samples.manifest` and
`expected-differences.txt`; `ManifestTest` checks it is fresh. **Compile**: both copies compile (the
guest against the product groups). **Rendered**: compiling and callable with no arguments, so
`GoogleSamplesTest` renders it. **Match**: rendered with 0 differing pixels and equal semantics trees.

| module | samples | compile | rendered | match | ms4 | experimental | nopr | never | jvm-only | android-only | unmapped |
|---|---|---|---|---|---|---|---|---|---|---|---|
| material3 | 179 | 81 | 79 | 79 | 69 | 0 | 1 | 4 | 8 | 16 | 0 |
| foundation | 165 | 45 | 41 | 40 | 45 | 4 | 14 | 40 | 0 | 17 | 0 |
| foundation-layout | 124 | 36 | 36 | 36 | 52 | 9 | 0 | 4 | 0 | 23 | 0 |
| animation | 49 | 6 | 6 | 6 | 29 | 2 | 1 | 1 | 0 | 10 | 0 |
| animation-core | 37 | 8 | 5 | 5 | 18 | 3 | 0 | 4 | 0 | 4 | 0 |
| ui | 141 | 27 | 24 | 24 | 26 | 3 | 1 | 60 | 3 | 21 | 0 |
| **all** | 695 | 203 | 191 | 190 | 239 | 21 | 17 | 113 | 11 | 91 | 0 |

**81 of 179 material3 samples compile; 79 match.**

## Google's semantics samples (MS4-45's gate)

The samples that call a semantics modifier (`semantics`, `clearAndSetSemantics`, `progressSemantics`, `testTag`; 15), and their class today. The plan counts 15 (eff-samples); this list is the calls, found by name:

| sample | class | reason |
|---|---|---|
| `foundation/ProgressSemanticsSamples.kt/DeterminateProgressSemanticsSample` | compiles |  |
| `foundation/ProgressSemanticsSamples.kt/IndeterminateProgressSemanticsSample` | compiles |  |
| `material3/BadgeSamples.kt/NavigationBarItemWithBadge` | compiles |  |
| `material3/NavigationRailSamples.kt/ModalWideNavigationRailSample` | ms4 | MS4-19 [FavoriteBorder, Home, MenuOpen, StarBorder]; stub: `ModalWideNavigationRail` (composable function in `androidx.compose.ma [ModalWideNavigationRail] |
| `material3/NavigationRailSamples.kt/WideNavigationRailResponsiveSample` | ms4 | MS4-19 [FavoriteBorder, Home, MenuOpen, StarBorder] |
| `material3/RadioButtonSamples.kt/RadioButtonSample` | compiles |  |
| `material3/SwitchSamples.kt/SwitchSample` | compiles |  |
| `material3/SwitchSamples.kt/SwitchWithThumbIconSample` | compiles |  |
| `material3/TextFieldSamples.kt/TextFieldWithErrorState` | compiles |  |
| `ui/AutofillSamples.kt/AutofillableTextFieldWithContentTypeSemantics` | compiles |  |
| `ui/AutofillSamples.kt/AutofillableTextFieldWithFillableDataSemantics` | compiles |  |
| `ui/ModifierSamples.kt/DelegatedNodeSampleImplicit` | never | Modifier.Node API (guest node code) [Node, delegate]; guest pointer code (pointerInput) [PointerEventPass, raw] |
| `ui/ModifierSamples.kt/LazyDelegationExample` | never | Modifier.Node API (guest node code) [Node, delegate]; guest pointer code (pointerInput) [PointerEventPass, raw] |
| `ui/SetFrameRateCategorySample.kt/SetFrameRateCategorySample` | android-only | unresolved reference 'android'. |
| `ui/SetFrameRateSample.kt/SetFrameRateSample` | android-only | unresolved reference 'android'. |
