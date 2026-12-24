# What the visual editor reads (0.5.0)

Your app code is ordinary Compose, using the generated `dev.keliver.compose.*` imports. The editor reads a **subset** of it.
Code outside the subset is not an error: it still compiles and runs, and the editor leaves it as it is.

| The editor… | Meaning |
|---|---|
| **shows and edits** | a node with properties; an edit rewrites only that token |
| **keeps as code** (RawCode) | listed with a reason, **not drawn on the canvas** (the panel "Not drawn on the canvas" names it), changed only if you replace its text yourself |
| **refuses** | the write-back is not made, the file is untouched, and the reason names what it would have lost |

The tests named below are in `portal-ingest/src/test`. The screen is the file's **first** `@Composable` function: keep one
screen per file, above any helper composable.

## Shows and edits

| You write | Example | Test |
|---|---|---|
| Generated widgets, with literal arguments | `Text("Inbox", fontSize = 16.sp)` | `ComposeIngestTest` |
| Modifier chains | `Modifier.padding(8.dp).fillMaxWidth()` | `ComposeIngestTest`, `ComposeWriteBackTest` |
| Palette values: colours, icons, shapes, alignments | `Icon(Icons.Filled.Search, "Search")` | `ComposeValuesTest`, `CommonValueTypesIngestTest` |
| `*Defaults` colour and position factories | `ButtonDefaults.buttonColors(containerColor = Color(0xFF112233))` | `FactoryValuesIngestTest` |
| Float ranges | `valueRange = 0f..10f` | `RemainingReadsIngestTest` |
| Semantics blocks of known setters | `Modifier.semantics { contentDescription = "Close" }` | `SemanticsIngestTest` |
| A screen's data, from a `…Bindings` parameter | `Text(b.title)` | `ShippedScreensRoundTripTest` |
| Templates of `String`, `Int`, `Long` and `Boolean` values | `Text("${b.count} items")` | `TemplateListGrammarTest` |
| Actions: one call on the bindings | `onClick = { b.open(item.id) }`, `b::save` | `RecognizerTest` |
| `if`/`else` on a Boolean field, `!`, `isEmpty()`, `==`; `&&` only or `\|\|` only | `if (b.isEmpty) { … }` | `ConditionalGrammarTest`, `CompoundConditionGrammarTest` |
| A conditional value, in your own component's arguments only | `StatCard(title = if (b.open) "Hide" else "Show")` | `ComponentConditionalTest` |
| `forEach` over a bindings list (a Repeat) | `b.items.forEach { item -> Text(item.name) }` | `RecognizerTest` |
| Lazy lists, grids, pagers, and their scopes | `LazyColumn { items(b.items) { item -> Text(item.name) } }` | `RemainingReadsIngestTest`, `ScopeFamiliesIngestTest` |
| A state factory with literal arguments only | `state = rememberLazyListState(initialFirstVisibleItemIndex = 2)` | `RemainingReadsIngestTest` |
| Named or implicit slot parameters, used where padding goes | `Scaffold { inner -> Column(Modifier.padding(inner)) { … } }` | `SlotParameterIngestTest` |
| Your own component | `StatCard(title = "Open", value = b.open)` | `ComponentRecognizerTest` |

Design tokens and `Int` arithmetic are described in [PORTAL_USAGE.md](PORTAL_USAGE.md). Generated widgets read these only inside
text templates.

## Keeps as code

| You write | Shown as | Test |
|---|---|---|
| `var x by remember { … }`, `LaunchedEffect`, `rememberCoroutineScope` | RawCode | `ShippedScreensRoundTripTest` |
| `for` and `when` statements | RawCode (use `forEach`, `if`) | `ComposeIngestTest`, `ShippedScreensRoundTripTest` |
| `else if`, nested `if` values, `length > 3`, `!= null` | RawCode | `ConditionalGrammarTest` |
| A conditional value in a generated widget: `Text(if (b.open) "Hide" else "Show")` | the whole widget call is RawCode | |
| `val ready = …` in a screen | RawCode | |
| `if (item.done) { … }` inside a list | RawCode | |
| A path of two fields: `Text(b.user.name)` | the whole widget call is RawCode | |
| Your own component with positional arguments: `StatCard("Open")` | RawCode (name them) | |
| A value that is not a literal, binding or listed form: local state, a helper call, `Color(red = 1f, …)` | the **whole widget call** is RawCode | `ComposeIngestTest` |
| An empty or multi-statement event: `onClick = {}` | the whole widget call is RawCode | `GeneratedCorpusIngestTest` |
| Per-frame lambdas: `progress = { fill }`, `Modifier.offset { … }` | RawCode | `PerFrameIngestTest` |
| A widget the generated catalog lacks (`Crossfade`, `AnimatedContent`) | RawCode | `GeneratedCorpusIngestTest` |
| A modifier held in a variable: `modifier = someModifier` | RawCode | `ComposeIngestTest` |
| A typed or destructured slot parameter, or one used in an expression | RawCode | `SlotParameterIngestTest` |
| A name the editor cannot resolve to one declaration | RawCode, never a guess | `ComposeIngestTest` |

## Refuses

| You ask for | Why | Test |
|---|---|---|
| Removing an argument with a comment beside it | the comment would go with it | `ComposeWriteBackTest` |
| Removing a required argument | the call would not compile | `ComposeWriteBackTest` |
| Removing an argument so the call binds another overload | the screen would change meaning | `ComposeWriteBackTest` |
| Reordering a modifier chain | not a surgical edit | `ComposeWriteBackTest` |
| Moving a node out of the scope that declares what it reads (a slot parameter, a lazy item) | it would not compile | `SlotParameterIngestTest`, `RemainingReadsIngestTest` |
| Moving a scope modifier where its scope is absent | it would not compile | `CarouselStaggeredIngestTest`, `AnimateItemSpecsIngestTest` |
| Any edit that would not read back as intended | the safety net | `WriteBackSafetyNetTest` |

## The canvas is not the device

The canvas draws what the editor reads. RawCode is left out of the drawing. An app component whose body the editor cannot
read is a placeholder (the migration tool's `StyledText` recipe is drawn from a table, U83). Fonts, the app around the screen
and SVG images differ too: [Editor canvas fidelity](EDITOR_FIDELITY.md) and [KNOWN_BUGS.md](KNOWN_BUGS.md).
