# Google's samples as guest code: the outside measure (generated)

Written by `:keliver-compose-google-samples:googleSamplesReport` from `samples.manifest` and
`expected-differences.txt`; `ManifestTest` checks it is fresh. **Compile**: both copies compile (the
guest against the product groups). **Rendered**: compiling and callable with no arguments, so
`GoogleSamplesTest` renders it. **Match**: rendered with 0 differing pixels and equal semantics trees.

| module | samples | compile | rendered | match | unpromoted | ms4 | experimental | nopr | never | jvm-only | android-only | unmapped |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| material3 | 179 | 108 | 106 | 106 | 0 | 44 | 0 | 1 | 2 | 8 | 16 | 0 |
| foundation | 165 | 63 | 59 | 58 | 1 | 33 | 4 | 11 | 36 | 0 | 17 | 0 |
| foundation-layout | 124 | 43 | 43 | 43 | 0 | 43 | 9 | 0 | 6 | 0 | 23 | 0 |
| animation | 49 | 11 | 9 | 9 | 0 | 25 | 2 | 1 | 0 | 0 | 10 | 0 |
| animation-core | 37 | 9 | 5 | 5 | 0 | 17 | 3 | 0 | 4 | 0 | 4 | 0 |
| ui | 141 | 31 | 28 | 28 | 0 | 22 | 3 | 1 | 60 | 3 | 21 | 0 |
| **all** | 695 | 265 | 250 | 249 | 1 | 184 | 21 | 14 | 108 | 11 | 91 | 0 |

**108 of 179 material3 samples compile; 106 match.**

## Compiles, but no test draws it

`unpromoted` samples, and compiling samples that take arguments (the harness cannot call them; a picture they
would draw wrongly is not found here):

| sample | why |
|---|---|
| `animation-core/KeyframesBuilderSample.kt/FloatKeyframesBuilder` | takes arguments |
| `animation-core/KeyframesBuilderSample.kt/FloatKeyframesBuilderInline` | takes arguments |
| `animation-core/KeyframesBuilderSample.kt/KeyframesBuilderForPosition` | takes arguments |
| `animation-core/KeyframesBuilderSample.kt/KeyframesBuilderWithEasing` | takes arguments |
| `animation/AnimatedContentSamples.kt/AnimatedContentTransitionSpecSample` | takes arguments |
| `animation/AnimatedVisibilitySamples.kt/AnimatedFloatingActionButton` | takes arguments |
| `foundation/BasicTextFieldSamples.kt/BasicTextFieldStateCompleteSample` | takes arguments |
| `foundation/BasicTextFieldSamples.kt/BasicTextFieldStateEditSample` | takes arguments |
| `foundation/BasicTextFieldSamples.kt/BasicTextFieldTextDerivedStateSample` | takes arguments |
| `foundation/BasicTextFieldSamples.kt/BasicTextFieldTextValuesSample` | takes arguments |
| `foundation/BorderSamples.kt/BorderSampleWithDynamicData` | random: its width, shape and brush come from `.random()`, so two compositions differ by chance; BorderDynamicTest compares it with fixed values (0 pixels) |
| `material3/TabSamples.kt/FancyIndicator` | takes arguments |
| `material3/TabSamples.kt/FancyTab` | takes arguments |
| `ui/OnSizeChangedSamples.kt/OnSizeChangedSample` | takes arguments |
| `ui/VisibilitySamples.kt/OnFirstVisibleImpressionLoggingSample` | takes arguments |
| `ui/VisibilitySamples.kt/OnVisibilityChangedAutoplaySample` | takes arguments |

## Google's semantics samples (MS4-45's gate)

The samples that call a semantics modifier (`semantics`, `clearAndSetSemantics`, `progressSemantics`, `testTag`; 15), and their class today. The plan counts 15 (eff-samples); this list is the calls, found by name:

| sample | class | reason |
|---|---|---|
| `foundation/ProgressSemanticsSamples.kt/DeterminateProgressSemanticsSample` | compiles |  |
| `foundation/ProgressSemanticsSamples.kt/IndeterminateProgressSemanticsSample` | compiles |  |
| `material3/BadgeSamples.kt/NavigationBarItemWithBadge` | compiles |  |
| `material3/NavigationRailSamples.kt/ModalWideNavigationRailSample` | ms4 | MS4-19 [MenuOpen, StarBorder]; stub: `Icons.Outlined.Home` is not in the guest: the host draws an icon by i [Icons.Outlined.Home]; stub: `Icons.Outlined.FavoriteBorder` is not in the guest: the host draws an [Icons.Outlined.FavoriteBorder]; stub: `ModalWideNavigationRail` (composable function in `androidx.compose.ma [ModalWideNavigationRail] |
| `material3/NavigationRailSamples.kt/WideNavigationRailResponsiveSample` | ms4 | MS4-19 [MenuOpen, StarBorder]; stub: `Icons.Outlined.Home` is not in the guest: the host draws an icon by i [Icons.Outlined.Home]; stub: `Icons.Outlined.FavoriteBorder` is not in the guest: the host draws an [Icons.Outlined.FavoriteBorder] |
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
