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
package dev.keliver.compose.googlesamples

/** One compiler error, attributed to a declaration's line or an import line of its file. */
class Diagnostic(val file: SampleFile, val message: String, val import: Import? = null)

/**
 * Puts a sample that does not compile as guest code in one class by its ROOT causes: the Compose names it
 * uses that the guest API lacks (by the package of the import that names them, or a known member), and the
 * product's error stubs by their message. The tables are the research spike's (stone U1, 2026-11-25,
 * `origin/research/google-samples`, classify.py), with its reading of docs/MS4_PLAN.md §2.1: a name's PR is
 * the one that was to generate it, which may have merged since without it (then the stub's or the
 * compiler's message says why).
 */
object Classify {
  private class Bucket(val sampleClass: SampleClass, val reason: String)

  private val names = mutableMapOf<String, Bucket>()

  private fun put(sampleClass: SampleClass, reason: String, list: String) {
    for (n in list.split(Regex("\\s+")).filter { it.isNotEmpty() }) names[n] = Bucket(sampleClass, reason)
  }

  private val m3: Map<String, String> = buildMap {
    fun pr(pr: String, list: String) = list.split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { put(it, pr) }
    pr(
      "MS4-16",
      """Text Button ElevatedButton FilledTonalButton OutlinedButton TextButton IconButton
      FilledIconButton FilledTonalIconButton OutlinedIconButton IconToggleButton FilledIconToggleButton
      FilledTonalIconToggleButton OutlinedIconToggleButton Surface Card ElevatedCard OutlinedCard
      AssistChip ElevatedAssistChip FilterChip ElevatedFilterChip InputChip SuggestionChip
      ElevatedSuggestionChip ListItem ListItemDefaults HorizontalDivider VerticalDivider Divider Badge BadgedBox
      LinearProgressIndicator CircularProgressIndicator ProgressIndicatorDefaults Icon ButtonDefaults
      CardDefaults AssistChipDefaults FilterChipDefaults InputChipDefaults SuggestionChipDefaults
      IconButtonDefaults ChipDefaults ProvideTextStyle LocalTextStyle LocalContentColor
      LocalMinimumInteractiveComponentSize minimumInteractiveComponentSize ContentAlpha
      ButtonColors CardColors""",
    )
    pr(
      "MS4-17",
      """TextField OutlinedTextField TextFieldDefaults OutlinedTextFieldDefaults Checkbox
      TriStateCheckbox CheckboxDefaults Switch SwitchDefaults RadioButton RadioButtonDefaults Slider
      RangeSlider SliderDefaults SliderState RangeSliderState rememberSliderState rememberRangeSliderState
      SegmentedButton SingleChoiceSegmentedButtonRow MultiChoiceSegmentedButtonRow
      SegmentedButtonDefaults SecureTextField OutlinedSecureTextField""",
    )
    pr(
      "MS4-18",
      """Scaffold ScaffoldDefaults TopAppBar CenterAlignedTopAppBar MediumTopAppBar LargeTopAppBar
      BottomAppBar BottomAppBarDefaults TopAppBarDefaults NavigationBar NavigationBarItem
      NavigationBarItemDefaults NavigationRail NavigationRailItem NavigationRailItemDefaults
      ModalNavigationDrawer DismissibleNavigationDrawer PermanentNavigationDrawer ModalDrawerSheet
      DismissibleDrawerSheet PermanentDrawerSheet NavigationDrawerItem NavigationDrawerItemDefaults Tab
      TabRow PrimaryTabRow SecondaryTabRow ScrollableTabRow PrimaryScrollableTabRow
      SecondaryScrollableTabRow LeadingIconTab TabRowDefaults TabPosition ModalBottomSheet
      BottomSheetScaffold BottomSheetDefaults AlertDialog BasicAlertDialog AlertDialogDefaults Snackbar
      SnackbarHost SnackbarDuration SnackbarResult DropdownMenu DropdownMenuItem ExposedDropdownMenuBox
      ExposedDropdownMenuDefaults MenuAnchorType ExposedDropdownMenuAnchorType DatePicker
      DatePickerDialog DateRangePicker DatePickerDefaults DisplayMode SelectableDates TimePicker TimeInput
      TimePickerDialog TimePickerDefaults TimePickerLayoutType PlainTooltip RichTooltip TooltipBox
      TooltipDefaults TooltipAnchorPosition SwipeToDismissBox SwipeToDismissBoxValue SearchBar
      DockedSearchBar SearchBarDefaults ExpandedFullScreenSearchBar ExpandedDockedSearchBar TopSearchBar
      FloatingActionButton ExtendedFloatingActionButton SmallFloatingActionButton
      LargeFloatingActionButton FloatingActionButtonDefaults FabPosition PullToRefreshBox
      PullToRefreshDefaults VerticalDragHandle pullToRefresh""",
    )
    pr(
      "MS4-39",
      """rememberModalBottomSheetState SheetState SheetValue rememberDrawerState DrawerState
      DrawerValue SnackbarHostState rememberDatePickerState rememberDateRangePickerState
      DatePickerState rememberTimePickerState TimePickerState rememberTopAppBarState
      TopAppBarScrollBehavior rememberTooltipState TooltipState rememberSwipeToDismissBoxState
      rememberBottomSheetScaffoldState rememberStandardBottomSheetState rememberSearchBarState
      SearchBarState SearchBarValue rememberPullToRefreshState PullToRefreshState""",
    )
    pr("MS4-14", "MaterialTheme ColorScheme lightColorScheme darkColorScheme Typography Shapes contentColorFor surfaceColorAtElevation")
  }

  private val m3NoPr = """HorizontalMultiBrowseCarousel HorizontalUncontainedCarousel HorizontalCenteredHeroCarousel
    rememberCarouselState CarouselDefaults WideNavigationRail WideNavigationRailItem
    ModalWideNavigationRail rememberWideNavigationRailState WideNavigationRailValue
    ShortNavigationBar ShortNavigationBarItem LoadingIndicator ContainedLoadingIndicator""".split(Regex("\\s+")).toSet()

  init {
    val ms4 = SampleClass.Ms4
    put(
      ms4,
      "MS4-12",
      """wrapContentSize wrapContentHeight wrapContentWidth requiredHeight requiredWidth
      requiredSize requiredSizeIn aspectRatio offset absoluteOffset absolutePadding FlowColumn FlowRow
      IntrinsicSize width height heightIn widthIn sizeIn defaultMinSize weight paddingFrom
      paddingFromBaseline alignByBaseline matchParentSize BasicText SelectionContainer DisableSelection
      toggleable triStateToggleable selectable selectableGroup focusable hoverable combinedClickable
      basicMarquee verticalScroll horizontalScroll rememberScrollState clipToBounds clip alpha rotate scale
      shadow blur zIndex progressSemantics Image ContextualFlowRow ContextualFlowColumn
      FlowRowOverflow FlowColumnOverflow dropShadow innerShadow""",
    )
    put(ms4, "MS4-09", "BoxWithConstraints Constraints")
    put(
      ms4,
      "MS4-15",
      """rememberTextFieldState TextFieldState BasicTextField TextFieldLineLimits
      MutableInteractionSource collectIsPressedAsState collectIsFocusedAsState collectIsHoveredAsState
      collectIsDraggedAsState PressInteraction DragInteraction FocusInteraction HoverInteraction Interaction
      ScrollState scrollBy animateScrollBy animateScrollTo rememberLazyListState LazyListState
      rememberLazyGridState LazyGridState rememberLazyStaggeredGridState LazyStaggeredGridState
      rememberPagerState PagerState TextFieldValue delete insert append replace setTextAndPlaceCursorAtEnd
      clearText""",
    )
    put(
      ms4,
      "MS4-38",
      """HorizontalPager VerticalPager LazyVerticalGrid LazyHorizontalGrid GridCells
      GridItemSpan LazyVerticalStaggeredGrid LazyHorizontalStaggeredGrid StaggeredGridCells
      StaggeredGridItemSpan PagerDefaults PageSize""",
    )
    put(
      ms4,
      "MS4-20",
      """AnimatedContent Crossfade updateTransition rememberInfiniteTransition keyframes
      repeatable infiniteRepeatable RepeatMode tween spring snap Transition MutableTransitionState
      rememberTransition animateFloat animateDp animateColor animateValue animateOffset
      animateFloatAsState animateDpAsState animateColorAsState animateIntAsState animateOffsetAsState
      animateSizeAsState animateIntOffsetAsState togetherWith ContentTransform SizeTransform fadeIn fadeOut
      slideIn slideOut slideInVertically slideOutVertically slideInHorizontally slideOutHorizontally
      expandIn shrinkOut expandVertically shrinkVertically expandHorizontally shrinkHorizontally scaleIn
      scaleOut EnterTransition ExitTransition animateEnterExit using KeyframesSpec FastOutSlowInEasing
      LinearEasing FastOutLinearInEasing LinearOutSlowInEasing CubicBezierEasing Easing AnimationSpec
      Spring InfiniteTransition animateContentSize AnimatedVisibility animateItem
      createChildTransition AnimatedVisibilityScope AnimatedContentTransitionScope
      rememberSplineBasedDecay exponentialDecay VectorConverter TwoWayConverter""",
    )
    put(ms4, "MS4-21", "Animatable animateTo animateDecay snapTo animate AnimationVector1D")
    put(
      ms4,
      "G1",
      """RoundedCornerShape CircleShape CutCornerShape AbsoluteRoundedCornerShape
      GenericShape Brush SolidColor TileMode linearGradient horizontalGradient verticalGradient
      radialGradient sweepGradient TextStyle SpanStyle ParagraphStyle FontWeight FontStyle FontFamily
      TextAlign TextDecoration TextOverflow AnnotatedString buildAnnotatedString withStyle TextRange
      KeyboardOptions KeyboardType ImeAction KeyboardActions PasswordVisualTransformation
      VisualTransformation Orientation ContentScale ColorFilter BlendMode StrokeCap StrokeJoin PathEffect
      Stroke Fill BorderStroke Shadow LineHeightStyle BaselineShift TextIndent Hyphens LineBreak
      TextAutoSize CornerSize TransformOrigin Role ToggleableState BlurredEdgeTreatment LayoutDirection
      MarqueeSpacing TextObfuscationMode ExpandPolicy""",
    )
    put(ms4, "MS4-13", "Offset Size Rect DpSize DpOffset IntOffset IntSize center Dp TextUnit Painter painterResource paint IntRect")
    put(
      ms4,
      "G3",
      """graphicsLayer Canvas drawBehind drawWithContent drawWithCache Path DrawScope
      ContentDrawScope drawRect drawCircle drawLine drawRoundRect drawOval drawArc drawPath drawContent
      toPx roundToPx toDp toSp translate inset clipRect clipPath withTransform drawPoints
      CacheDrawScope onDrawBehind onDrawWithContent GraphicsLayerScope""",
    )
    put(
      ms4,
      "MS4-18",
      """nestedScroll windowInsetsPadding safeDrawingPadding systemBarsPadding
      statusBarsPadding navigationBarsPadding imePadding WindowInsets consumeWindowInsets
      windowInsetsTopHeight windowInsetsBottomHeight Dialog Popup DialogProperties PopupProperties
      displayCutoutPadding safeContentPadding asPaddingValues""",
    )
    put(ms4, "MS4-14", "isSystemInDarkTheme")
    put(ms4, "MS4-07", "Preview")

    val never = SampleClass.Never
    put(
      never,
      "custom layout (measure in guest)",
      """Layout layout measure place Measurable MeasureResult
      MeasureScope Placeable SubcomposeLayout MultiMeasureLayout LayoutModifier LookaheadScope
      IntrinsicMeasurable IntrinsicMeasureScope AlignmentLine FirstBaseline LastBaseline
      HorizontalAlignmentLine VerticalAlignmentLine MeasurePolicy layoutId LayoutIdParentData
      approachLayout ApproachLayoutModifierNode placeRelative LazyLayout LazyLayoutItemProvider
      HorizontalRuler VerticalRuler WindowInsetsRulers Ruler TextAutoSizeLayoutScope PopupPositionProvider""",
    )
    put(
      never,
      "guest pointer code (pointerInput)",
      """pointerInput awaitPointerEventScope
      awaitPointerEvent awaitFirstDown awaitEachGesture detectTapGestures detectDragGestures
      detectTransformGestures detectHorizontalDragGestures detectVerticalDragGestures PointerEvent
      PointerEventPass PointerInputChange PointerInputScope AwaitPointerEventScope consume
      positionChange changedToUp changedToDown drag awaitTouchSlopOrCancellation
      verticalDrag horizontalDrag awaitDragOrCancellation PointerType PointerIcon pointerHoverIcon
      pointerInteropFilter onKeyEvent onPreviewKeyEvent Key KeyEvent""",
    )
    put(
      never,
      "Modifier.Node API (guest node code)",
      """Node ModifierNodeElement DelegatingNode
      DrawModifierNode LayoutModifierNode PointerInputModifierNode SemanticsModifierNode
      GlobalPositionAwareModifierNode CompositionLocalConsumerModifierNode TraversableNode
      traverseAncestors traverseChildren traverseDescendants ObserverModifierNode invalidateDraw
      invalidateMeasurement invalidateSemantics delegate currentValueOf requireDensity
      InspectorInfo debugInspectorInfo inspectable modifierLocalOf modifierLocalProvider
      modifierLocalConsumer ModifierLocalModifierNode composed DrawModifier InspectorValueInfo
      NodeCoordinator""",
    )
    put(
      never,
      "host locals / layout coordinates read synchronously",
      """LocalDensity LocalLayoutDirection
      LocalConfiguration LocalView LocalContext LocalUriHandler LocalClipboardManager LocalClipboard
      LocalHapticFeedback LocalSoftwareKeyboardController LocalFocusManager LocalViewConfiguration
      LayoutCoordinates boundsInRoot positionInRoot positionInWindow boundsInWindow LocalWindowInfo
      rememberTextMeasurer TextMeasurer drawText Density InterceptPlatformTextInput""",
    )
    put(
      never,
      "per-keystroke guest code (#312: outside the mechanism)",
      """InputTransformation OutputTransformation byValue maxLength allCaps KeyboardActionHandler TextFieldBuffer
      forEachChange forEachChangeReversed toTextFieldBuffer""",
    )
    put(SampleClass.Ms4, "MS4-13", "round")
    put(SampleClass.NoPr, "text context menu (1.12)", "filterTextContextMenuComponents appendTextContextMenuComponents")

    val noPr = SampleClass.NoPr
    put(
      noPr,
      "size/position callbacks (MS4-46)",
      "onSizeChanged onGloballyPositioned onPlaced onVisibilityChanged onFirstVisible onLayoutRectChanged",
    )
    put(
      noPr,
      "focus (MS4-44)",
      """FocusRequester focusRequester requestFocus onFocusChanged onFocusEvent
      focusProperties focusTarget focusGroup FocusDirection FocusState freeFocus captureFocus""",
    )
    put(
      noPr,
      "semantics (MS4-45)",
      """semantics clearAndSetSemantics SemanticsPropertyReceiver contentDescription
      stateDescription heading role contentType ContentType testTag traversalIndex
      isTraversalGroup customActions CustomAccessibilityAction LiveRegionMode liveRegion
      FillableData createFromText fillableData onFillData""",
    )
    put(
      noPr,
      "shared elements (MS4-48)",
      """SharedTransitionLayout SharedTransitionScope
      sharedElement sharedBounds rememberSharedContentState skipToLookaheadSize animateBounds
      BoundsTransform renderInSharedTransitionScopeOverlay""",
    )
    put(
      noPr,
      "gesture state with guest callbacks (MS4-47)",
      """draggable
      draggable2D rememberDraggableState rememberDraggable2DState scrollable rememberScrollableState
      ScrollableState transformable rememberTransformableState anchoredDraggable AnchoredDraggableState
      DraggableAnchors overscroll rememberOverscrollEffect OverscrollEffect NestedScrollConnection
      NestedScrollSource NestedScrollDispatcher flingBehavior FlingBehavior SnapLayoutInfoProvider
      rememberSnapFlingBehavior snapFlingBehavior scrollableArea MutatorMutex MutatePriority
      BringIntoViewRequester bringIntoViewRequester DragAndDropTarget dragAndDropSource
      dragAndDropTarget magnifier LazyLayoutScrollScope rememberScrollable2DState scrollable2D""",
    )
    put(noPr, "text selection state (1.12)", "rememberSelectionState")
    put(noPr, "AnnotatedString inline content (MS4-49)", "InlineTextContent appendInlineContent")
    put(noPr, "custom Indication (guest implementation)", "LocalIndication indication")

    val exp = SampleClass.Experimental
    put(
      exp,
      "FlexBox (1.12, ExperimentalFlexBoxApi)",
      "FlexBox FlexBoxConfig FlexConfig FlexDirection FlexWrap FlexAlignSelf FlexBasis FlexAlignItems FlexAlignContent FlexJustifyContent",
    )
    put(exp, "Grid (1.12, ExperimentalGridApi)", "Grid gridItem fr GridTrackSize GridConfig")
    put(exp, "Style (1.12, ExperimentalFoundationStyleApi)", "Style styleable pressed hovered focused StyleScope MutableStyleState rememberUpdatedStyleState")
    put(exp, "media queries (ExperimentalMediaQueryApi)", "mediaQuery windowWidth windowHeight")
    put(exp, "deferred transitions (ExperimentalDeferredTransitionApi)", "DeferredTargetAnimation DeferredTransitionState updateTarget defer")
    put(exp, "keyframesWithSpline / arc (ExperimentalAnimationSpecApi)", "keyframesWithSpline ArcMode ArcAnimationSpec")
  }

  /** Names reported unresolved only because something they hang off is: never a root cause on their own. */
  private val cascade = """it x y width height name value direction maxWidth maxHeight durationMillis div at
    targetState properties column row unaryMinus isTransitioningTo isIdle id text length left
    minHeight minWidth constraints shownItemCount colors scroll times coroutineScope isFocused
    hasBoundedWidth hasBoundedHeight align alignItems alignSelf gap flex grow wrap shrink basis
    background asCharSequence layoutInfo calculateDistanceTo snapToItem format translationX
    translationY rotationZ scaleX scaleY transformOrigin item items itemsIndexed""".split(Regex("\\s+")).toSet()

  private fun byPackage(pkg: String, name: String): Bucket {
    if (pkg.startsWith("androidx.compose.material.icons")) return Bucket(SampleClass.Ms4, "MS4-19")
    if (pkg.startsWith("androidx.lifecycle")) return Bucket(SampleClass.NoPr, "androidx.lifecycle (an app library, not guest API)")
    if (pkg.startsWith("androidx.compose.material3") || pkg == "androidx.compose.material") {
      m3[name]?.let { return Bucket(SampleClass.Ms4, it) }
      if (name in m3NoPr) return Bucket(SampleClass.NoPr, "M3 1.4 additions (MS4-50)")
      return Bucket(SampleClass.Ms4, "MS4-16..18 (unlisted M3 name)")
    }
    names[name]?.let { return it }
    for (segment in pkg.split('.')) if (segment.firstOrNull()?.isUpperCase() == true) names[segment]?.let { return it }
    return when {
      pkg.startsWith("androidx.compose.ui.node") -> names.getValue("Node")
      pkg.startsWith("androidx.compose.ui.input.pointer") || pkg.startsWith("androidx.compose.ui.input.rotary") -> names.getValue("pointerInput")
      pkg.startsWith("androidx.compose.ui.input.key") -> names.getValue("onKeyEvent")
      pkg.startsWith("androidx.compose.ui.input.InputMode") -> names.getValue("LocalDensity")
      pkg.startsWith("androidx.compose.ui.UiMediaScope") -> names.getValue("mediaQuery")
      pkg.startsWith("androidx.compose.foundation.style") -> names.getValue("Style")
      pkg.startsWith("androidx.compose.ui.semantics") -> names.getValue("semantics")
      pkg.startsWith("androidx.compose.ui.focus") -> names.getValue("FocusRequester")
      // What text.input has beyond the state (MS4-15's) is the transformations' per-keystroke code.
      pkg.startsWith("androidx.compose.foundation.text.input") -> names.getValue("InputTransformation")
      pkg.startsWith("androidx.compose.animation") -> Bucket(SampleClass.Ms4, "MS4-20")
      pkg.startsWith("androidx.compose.ui.text") || pkg.startsWith("androidx.compose.foundation.shape") -> Bucket(SampleClass.Ms4, "G1")
      pkg.startsWith("androidx.compose.ui.graphics") -> Bucket(SampleClass.Ms4, "G1/G3")
      pkg.startsWith("androidx.compose.foundation.lazy") -> Bucket(SampleClass.Ms4, "MS4-38")
      pkg.startsWith("androidx.compose.foundation.layout") -> Bucket(SampleClass.Ms4, "MS4-12")
      else -> Bucket(SampleClass.Unmapped, "$pkg.$name")
    }
  }

  /** A product error stub, by what its message says. */
  private fun stub(message: String): Bucket {
    val text = message.substringAfter("Keliver:").trim()
    // The whole message: the signature before the reason can name the cause too (an `overscrollEffect` parameter).
    val m = message.lowercase()
    return when {
      // "not yet" is work to do, whatever the reason beside it mentions (`alignBy`: the host measures).
      text.startsWith("not yet") -> Bucket(SampleClass.Ms4, "stub: " + text.take(70))
      "key handler" in m -> names.getValue("onKeyEvent")
      // A buffer's functions are per-keystroke code, as when they had no stub.
      "in `androidx.compose.foundation.text.input`)" in m ->
        byPackage("androidx.compose.foundation.text.input", text.substringAfter('`').substringBefore('`'))
      "pointer" in m -> names.getValue("pointerInput")
      "custom measuring" in m || "custom layout" in m || "measure" in m -> names.getValue("Layout")
      "fling" in m || "overscroll" in m -> names.getValue("draggable")
      else -> Bucket(SampleClass.Ms4, "stub: " + text.take(70))
    }
  }

  // The CLI renders a message with its first letter lower-cased ("unresolved reference 'Foo'.").
  private val unresolved = Regex("""unresolved reference[: ]+'?([A-Za-z_][A-Za-z0-9_]*)'?""", RegexOption.IGNORE_CASE)

  private val rank = listOf(SampleClass.Never, SampleClass.NoPr, SampleClass.Experimental, SampleClass.Unmapped, SampleClass.Ms4)

  /** The class and reason of a sample whose guest copy fails with [diagnostics]. */
  fun guest(diagnostics: List<Diagnostic>): Pair<SampleClass, String> {
    val causes = linkedMapOf<String, Bucket>()
    val other = mutableListOf<String>()
    for (d in diagnostics) {
      val name = d.import?.visibleName ?: unresolved.find(d.message)?.groupValues?.get(1)
      when {
        "Keliver:" in d.message -> {
          val head = d.message.substringAfter("Keliver:").trim().substringBefore(' ').trim('`', ':', '.')
          causes[head] = stub(d.message)
        }
        name != null -> {
          val import = d.import ?: d.file.imports.firstOrNull { it.visibleName == name && !it.isStar }
          when {
            import != null -> causes[name] = byPackage(import.fqName.substringBeforeLast('.'), name)
            name in names && name !in cascade -> causes[name] = names.getValue(name)
          }
        }
        else -> other += d.message
      }
    }
    if (causes.isEmpty()) {
      val first = (other.firstOrNull() ?: diagnostics.firstOrNull()?.message ?: "no message").take(100)
      return SampleClass.Ms4 to "overloads/parameters: $first"
    }
    val worst = rank.first { c -> causes.values.any { it.sampleClass == c } }
    val reasons = causes.entries.filter { it.value.sampleClass == worst }.groupBy({ it.value.reason }, { it.key })
    return worst to reasons.entries.joinToString("; ") { (reason, ns) -> "$reason [${ns.sorted().joinToString(", ")}]" }
  }
}
