# Google's samples as guest code: the outside measure (generated)

Written by `:keliver-compose-google-samples:googleSamplesReport` from `samples.manifest` and
`expected-differences.txt`; `ManifestTest` checks it is fresh. **Compile**: both copies compile (the
guest against the product groups). **Rendered**: compiling and callable with no arguments, so
`GoogleSamplesTest` renders it. **Match**: rendered with 0 differing pixels and equal semantics trees.

| module | samples | compile | rendered | match | ms4 | experimental | nopr | never | jvm-only | android-only | unmapped |
|---|---|---|---|---|---|---|---|---|---|---|---|
| material3 | 179 | 34 | 33 | 30 | 113 | 0 | 8 | 6 | 2 | 16 | 0 |
| foundation | 165 | 27 | 27 | 26 | 57 | 4 | 14 | 46 | 0 | 17 | 0 |
| foundation-layout | 124 | 33 | 33 | 33 | 54 | 9 | 0 | 5 | 0 | 23 | 0 |
| animation | 49 | 3 | 3 | 3 | 27 | 2 | 7 | 0 | 0 | 10 | 0 |
| animation-core | 37 | 2 | 2 | 2 | 24 | 3 | 0 | 4 | 0 | 4 | 0 |
| ui | 141 | 21 | 18 | 18 | 27 | 3 | 4 | 62 | 3 | 21 | 0 |
| **all** | 695 | 120 | 116 | 112 | 302 | 21 | 33 | 123 | 5 | 91 | 0 |

**34 of 179 material3 samples compile; 30 match.**

## Google's semantics samples (MS4-45's gate)

The samples that call a semantics modifier (`semantics`, `clearAndSetSemantics`, `progressSemantics`, `testTag`; 15), and their class today. The plan counts 15 (eff-samples); this list is the calls, found by name:

| sample | class | reason |
|---|---|---|
| `foundation/ProgressSemanticsSamples.kt/DeterminateProgressSemanticsSample` | ms4 | stub: `progressSemantics` (modifier in `androidx.compose.foundation`) is not [progressSemantics] |
| `foundation/ProgressSemanticsSamples.kt/IndeterminateProgressSemanticsSample` | ms4 | stub: `progressSemantics` (modifier in `androidx.compose.foundation`) is not [progressSemantics] |
| `material3/BadgeSamples.kt/NavigationBarItemWithBadge` | nopr | semantics (MS4-45) [contentDescription] |
| `material3/NavigationRailSamples.kt/ModalWideNavigationRailSample` | nopr | semantics (MS4-45) [stateDescription] |
| `material3/NavigationRailSamples.kt/WideNavigationRailResponsiveSample` | nopr | semantics (MS4-45) [stateDescription] |
| `material3/RadioButtonSamples.kt/RadioButtonSample` | nopr | semantics (MS4-45) [contentDescription] |
| `material3/SwitchSamples.kt/SwitchSample` | nopr | semantics (MS4-45) [contentDescription] |
| `material3/SwitchSamples.kt/SwitchWithThumbIconSample` | nopr | semantics (MS4-45) [contentDescription] |
| `material3/TextFieldSamples.kt/TextFieldWithErrorState` | nopr | semantics (MS4-45) [error, maxTextLength] |
| `ui/AutofillSamples.kt/AutofillableTextFieldWithContentTypeSemantics` | nopr | semantics (MS4-45) [ContentType, contentType] |
| `ui/AutofillSamples.kt/AutofillableTextFieldWithFillableDataSemantics` | nopr | semantics (MS4-45) [ContentType, contentType, fillableData, onFillData] |
| `ui/ModifierSamples.kt/DelegatedNodeSampleImplicit` | never | Modifier.Node API (guest node code) [Node, delegate]; guest pointer code (pointerInput) [PointerEventPass, raw] |
| `ui/ModifierSamples.kt/LazyDelegationExample` | never | Modifier.Node API (guest node code) [Node, delegate]; guest pointer code (pointerInput) [PointerEventPass, raw] |
| `ui/SetFrameRateCategorySample.kt/SetFrameRateCategorySample` | android-only | unresolved reference 'android'. |
| `ui/SetFrameRateSample.kt/SetFrameRateSample` | android-only | unresolved reference 'android'. |
