# Call records: what crosses (generated; do not edit)

Written by `:keliver-compose-generator:generateComposeApiValues` from `values.json`. Every key of the values lock has a replay case (a producer, a member, or a hidden overload's alias), and the lock only appends, so the producer and member counts below never shrink (ValuesTest).

- 226 mirrored types, 718 producers (constructors, factories, constants), 117 receiver members, 0 hidden overloads kept through their successors
- 324 readable constructor-backed properties; 190 property error stubs (computed by Compose on the host)

## What a screen names (37)

The mirrored types without `@KeliverGeneratedApi`. Every other one has the marker, as its top-level producers have: a screen uses `dev.keliver.compose`'s own type of that name.

- `androidx.compose.foundation.text.KeyboardOptions`: a parameter of the widget API
- `androidx.compose.foundation.text.input.TextObfuscationMode`: a parameter of the widget API
- `androidx.compose.material3.ExposedDropdownMenuAnchorType`: a parameter of the widget API
- `androidx.compose.material3.FabPosition`: a parameter of the widget API
- `androidx.compose.material3.NavigationItemIconPosition`: a parameter of the widget API
- `androidx.compose.material3.TooltipAnchorPosition`: a parameter of the widget API
- `androidx.compose.ui.autofill.ContentDataType`: a parameter of the widget API
- `androidx.compose.ui.autofill.ContentType`: a parameter of the widget API
- `androidx.compose.ui.geometry.CornerRadius`: `RoundRect` makes it
- `androidx.compose.ui.geometry.RoundRect`: `Path.addRoundRect` takes it
- `androidx.compose.ui.graphics.BlurEffect`: a `RenderEffect`
- `androidx.compose.ui.graphics.ClipOp`: a parameter of the widget API
- `androidx.compose.ui.graphics.CompositingStrategy`: a parameter of the widget API
- `androidx.compose.ui.graphics.LayerOutsets`: a parameter of the widget API
- `androidx.compose.ui.graphics.Matrix`: `Path.transform` and `DrawTransform.transform` take it
- `androidx.compose.ui.graphics.OffsetEffect`: a `RenderEffect`
- `androidx.compose.ui.graphics.PaintingStyle`: a parameter of the widget API
- `androidx.compose.ui.graphics.PathOperation`: a parameter of the widget API
- `androidx.compose.ui.graphics.PointMode`: a parameter of the widget API
- `androidx.compose.ui.graphics.RenderEffect`: `graphicsLayer { renderEffect = … }` takes it
- `androidx.compose.ui.graphics.TileMode`: `BlurEffect` takes it
- `androidx.compose.ui.graphics.TransformOrigin`: a parameter of the widget API
- `androidx.compose.ui.graphics.VertexMode`: a parameter of the widget API
- `androidx.compose.ui.layout.AlignmentLine`: a parameter of the widget API
- `androidx.compose.ui.layout.HorizontalAlignmentLine`: a parameter of the widget API
- `androidx.compose.ui.semantics.CollectionInfo`: a parameter of the widget API
- `androidx.compose.ui.semantics.CollectionItemInfo`: a parameter of the widget API
- `androidx.compose.ui.semantics.InputTextSuggestionState`: a parameter of the widget API
- `androidx.compose.ui.semantics.LiveRegionMode`: a parameter of the widget API
- `androidx.compose.ui.semantics.ProgressBarRangeInfo`: a parameter of the widget API
- `androidx.compose.ui.text.input.ImeAction`: a parameter of the widget API
- `androidx.compose.ui.text.input.KeyboardCapitalization`: a parameter of the widget API
- `androidx.compose.ui.text.input.KeyboardType`: a parameter of the widget API
- `androidx.compose.ui.text.input.OffsetMapping`: `TransformedText` takes it
- `androidx.compose.ui.text.input.PasswordVisualTransformation`: a parameter of the widget API
- `androidx.compose.ui.text.input.TransformedText`: `PasswordVisualTransformation` makes it
- `androidx.compose.ui.text.input.VisualTransformation`: a parameter of the widget API

## Does not cross

### a required parameter's type has no mirror (2)

- `androidx.compose.ui.text.AnnotatedString#flatMapAnnotations(transform:Function1<AnnotatedString.Range<AnnotatedString.Annotation>,List<AnnotatedString.Range<AnnotatedString.Annotation>>>)`
- `androidx.compose.ui.text.AnnotatedString#mapAnnotations(transform:Function1<AnnotatedString.Range<AnnotatedString.Annotation>,AnnotatedString.Range<AnnotatedString.Annotation>>)`

### a required parameter's type has no producer (70)

- `androidx.compose.animation.SplineBasedFloatDecayAnimationSpec#<init>(density:Density)`
- `androidx.compose.animation.core.PathEasing#<init>(path:Path)`
- `androidx.compose.animation.slideIn(animationSpec:FiniteAnimationSpec<IntOffset>,initialOffset:Function1<IntSize,IntOffset>)`
- `androidx.compose.animation.slideOut(animationSpec:FiniteAnimationSpec<IntOffset>,targetOffset:Function1<IntSize,IntOffset>)`
- `androidx.compose.foundation.ContextMenuData#<init>(items:Function0<List<ContextMenuItem>>,next:ContextMenuData?)`
- `androidx.compose.foundation.ContextMenuItem#<init>(label:String,enabled:Boolean,onClick:Function0<Unit>)`
- `androidx.compose.foundation.ContextMenuItem#<init>(label:String,onClick:Function0<Unit>)`
- `androidx.compose.foundation.JPopupContextMenuRepresentation#<init>(owner:Component,createMenu:Function1<List<ContextMenuItem>,JPopupMenu>)`
- `androidx.compose.foundation.layout.ContextualFlowColumnOverflow.Companion#expandIndicator(content:Function1<ContextualFlowColumnOverflowScope,Unit>)`
- `androidx.compose.foundation.layout.ContextualFlowRowOverflow.Companion#expandIndicator(content:Function1<ContextualFlowRowOverflowScope,Unit>)`
- `androidx.compose.foundation.layout.FlexBoxConfig(configs:FlexBoxConfig...)`
- `androidx.compose.foundation.layout.FlexBoxConfig(first:FlexBoxConfig,second:FlexBoxConfig)`
- `androidx.compose.foundation.layout.FlexBoxConfig(first:FlexBoxConfig,second:FlexBoxConfig,third:FlexBoxConfig)`
- `androidx.compose.foundation.layout.FlexBoxConfig.Companion#then(other:FlexBoxConfig)`
- `androidx.compose.foundation.layout.FlexConfig(configs:FlexConfig...)`
- `androidx.compose.foundation.layout.FlexConfig(first:FlexConfig,second:FlexConfig)`
- `androidx.compose.foundation.layout.FlexConfig(first:FlexConfig,second:FlexConfig,third:FlexConfig)`
- `androidx.compose.foundation.layout.FlexConfig.Companion#then(other:FlexConfig)`
- `androidx.compose.foundation.layout.FlowColumnOverflow.Companion#expandIndicator(content:Function1<FlowColumnOverflowScope,Unit>)`
- `androidx.compose.foundation.layout.FlowRowOverflow.Companion#expandIndicator(content:Function1<FlowRowOverflowScope,Unit>)`
- `androidx.compose.foundation.shape.GenericShape#<init>(builder:Function3<Path,Size,LayoutDirection,Unit>)`
- `androidx.compose.foundation.text.InlineTextContent#<init>(placeholder:Placeholder,children:Function1<String,Unit>)`
- `androidx.compose.foundation.text.JPopupTextMenu#<init>(owner:Component,createMenu:Function2<TextContextMenu.TextManager,List<ContextMenuItem>,JPopupMenu>)`
- `androidx.compose.foundation.text.KeyboardActions(onAny:Function1<KeyboardActionScope,Unit>)`
- `androidx.compose.material3.BottomSheetScaffoldState#<init>(bottomSheetState:SheetState,snackbarHostState:SnackbarHostState)`
- `androidx.compose.material3.DatePickerColors#<init>(containerColor:Color,titleContentColor:Color,headlineContentColor:Color,weekdayContentColor:Color,subheadContentColor:Color,navigationContentColor:Color,yearContentColor:Color,disabledYearContentColor:Color,currentYearContentColor:Color,selectedYearContentColor:Color,disabledSelectedYearContentColor:Color,selectedYearContainerColor:Color,disabledSelectedYearContainerColor:Color,dayContentColor:Color,disabledDayContentColor:Color,selectedDayContentColor:Color,disabledSelectedDayContentColor:Color,selectedDayContainerColor:Color,disabledSelectedDayContainerColor:Color,todayContentColor:Color,todayDateBorderColor:Color,dayInSelectionRangeContainerColor:Color,dayInSelectionRangeContentColor:Color,dividerColor:Color,dateTextFieldColors:TextFieldColors)`
- `androidx.compose.material3.SearchBarColors#<init>(containerColor:Color,dividerColor:Color,inputFieldColors:TextFieldColors)`
- `androidx.compose.material3.TextFieldColors#<init>(focusedTextColor:Color,unfocusedTextColor:Color,disabledTextColor:Color,errorTextColor:Color,focusedContainerColor:Color,unfocusedContainerColor:Color,disabledContainerColor:Color,errorContainerColor:Color,cursorColor:Color,errorCursorColor:Color,textSelectionColors:TextSelectionColors,focusedIndicatorColor:Color,unfocusedIndicatorColor:Color,disabledIndicatorColor:Color,errorIndicatorColor:Color,focusedLeadingIconColor:Color,unfocusedLeadingIconColor:Color,disabledLeadingIconColor:Color,errorLeadingIconColor:Color,focusedTrailingIconColor:Color,unfocusedTrailingIconColor:Color,disabledTrailingIconColor:Color,errorTrailingIconColor:Color,focusedLabelColor:Color,unfocusedLabelColor:Color,disabledLabelColor:Color,errorLabelColor:Color,focusedPlaceholderColor:Color,unfocusedPlaceholderColor:Color,disabledPlaceholderColor:Color,errorPlaceholderColor:Color,focusedSupportingTextColor:Color,unfocusedSupportingTextColor:Color,disabledSupportingTextColor:Color,errorSupportingTextColor:Color,focusedPrefixColor:Color,unfocusedPrefixColor:Color,disabledPrefixColor:Color,errorPrefixColor:Color,focusedSuffixColor:Color,unfocusedSuffixColor:Color,disabledSuffixColor:Color,errorSuffixColor:Color)`
- `androidx.compose.material3.ripple(color:ColorProducer,bounded:Boolean,radius:Dp)`
- `androidx.compose.ui.CombinedModifier#<init>(outer:Modifier,inner:Modifier)`
- `androidx.compose.ui.graphics.ImageShader(image:ImageBitmap,tileModeX:TileMode,tileModeY:TileMode)`
- `androidx.compose.ui.graphics.MeshGradientPainter#<init>(rows:Int,columns:Int,hasBicubicColor:Boolean,block:Function1<MeshGradientScope,Unit>)`
- `androidx.compose.ui.graphics.PathEffect.Companion#stampedPathEffect(shape:Path,advance:Float,phase:Float,style:StampedPathEffectStyle)`
- `androidx.compose.ui.graphics.PathIterator(path:Path,conicEvaluation:PathIterator.ConicEvaluation,tolerance:Float)`
- `androidx.compose.ui.graphics.PixelMap#<init>(buffer:IntArray,width:Int,height:Int,bufferOffset:Int,stride:Int)`
- `androidx.compose.ui.graphics.computeCubicVerticalBounds(p0y:Float,p1y:Float,p2y:Float,p3y:Float,roots:FloatArray,index:Int)`
- `androidx.compose.ui.graphics.computeHorizontalBounds(segment:PathSegment,roots:FloatArray,index:Int)`
- `androidx.compose.ui.layout.HorizontalAlignmentLine#<init>(merger:Function2<Int,Int,Int>)`
- `androidx.compose.ui.layout.ModifierInfo#<init>(modifier:Modifier,coordinates:LayoutCoordinates,extra:Any?)`
- `androidx.compose.ui.layout.VerticalAlignmentLine#<init>(merger:Function2<Int,Int,Int>)`
- `androidx.compose.ui.layout.onVisibilityChangedNode(minDurationMs:Long,minFractionVisible:Float,viewportBounds:LayoutBoundsHolder?,callback:Function1<Boolean,Unit>)`
- `androidx.compose.ui.semantics.CustomAccessibilityAction#<init>(label:String,action:Function0<Boolean>)`
- `androidx.compose.ui.semantics.ProgressBarRangeInfo#<init>(current:Float,range:ClosedFloatingPointRange<Float>,steps:Int)`
- `androidx.compose.ui.text.MultiParagraph#<init>(annotatedString:AnnotatedString,style:TextStyle,constraints:Constraints,density:Density,fontFamilyResolver:FontFamily.Resolver,placeholders:List<AnnotatedString.Range<Placeholder>>,maxLines:Int,overflow:TextOverflow)`
- `androidx.compose.ui.text.MultiParagraph#<init>(annotatedString:AnnotatedString,style:TextStyle,placeholders:List<AnnotatedString.Range<Placeholder>>,maxLines:Int,ellipsis:Boolean,width:Float,density:Density,resourceLoader:Font.ResourceLoader)`
- `androidx.compose.ui.text.MultiParagraph#<init>(annotatedString:AnnotatedString,style:TextStyle,width:Float,density:Density,fontFamilyResolver:FontFamily.Resolver,placeholders:List<AnnotatedString.Range<Placeholder>>,maxLines:Int,ellipsis:Boolean)`
- `androidx.compose.ui.text.MultiParagraph#<init>(intrinsics:MultiParagraphIntrinsics,constraints:Constraints,maxLines:Int,overflow:TextOverflow)`
- `androidx.compose.ui.text.MultiParagraph#<init>(intrinsics:MultiParagraphIntrinsics,maxLines:Int,ellipsis:Boolean,width:Float)`
- `androidx.compose.ui.text.MultiParagraphIntrinsics#<init>(annotatedString:AnnotatedString,style:TextStyle,placeholders:List<AnnotatedString.Range<Placeholder>>,density:Density,fontFamilyResolver:FontFamily.Resolver)`
- `androidx.compose.ui.text.MultiParagraphIntrinsics#<init>(annotatedString:AnnotatedString,style:TextStyle,placeholders:List<AnnotatedString.Range<Placeholder>>,density:Density,fontFamilyResolver:FontFamily.Resolver,softWrap:Boolean)`
- `androidx.compose.ui.text.MultiParagraphIntrinsics#<init>(annotatedString:AnnotatedString,style:TextStyle,placeholders:List<AnnotatedString.Range<Placeholder>>,density:Density,resourceLoader:Font.ResourceLoader)`
- `androidx.compose.ui.text.Paragraph(paragraphIntrinsics:ParagraphIntrinsics,constraints:Constraints,maxLines:Int,overflow:TextOverflow)`
- `androidx.compose.ui.text.Paragraph(paragraphIntrinsics:ParagraphIntrinsics,maxLines:Int,ellipsis:Boolean,width:Float)`
- `androidx.compose.ui.text.Paragraph(text:String,style:TextStyle,constraints:Constraints,density:Density,fontFamilyResolver:FontFamily.Resolver,spanStyles:List<AnnotatedString.Range<SpanStyle>>,placeholders:List<AnnotatedString.Range<Placeholder>>,maxLines:Int,overflow:TextOverflow)`
- `androidx.compose.ui.text.Paragraph(text:String,style:TextStyle,spanStyles:List<AnnotatedString.Range<SpanStyle>>,placeholders:List<AnnotatedString.Range<Placeholder>>,maxLines:Int,ellipsis:Boolean,width:Float,density:Density,resourceLoader:Font.ResourceLoader)`
- `androidx.compose.ui.text.Paragraph(text:String,style:TextStyle,width:Float,density:Density,fontFamilyResolver:FontFamily.Resolver,spanStyles:List<AnnotatedString.Range<SpanStyle>>,placeholders:List<AnnotatedString.Range<Placeholder>>,maxLines:Int,ellipsis:Boolean)`
- `androidx.compose.ui.text.ParagraphIntrinsics(text:String,style:TextStyle,annotations:List<AnnotatedString.Range<AnnotatedString.Annotation>>,density:Density,fontFamilyResolver:FontFamily.Resolver,placeholders:List<AnnotatedString.Range<Placeholder>>)`
- `androidx.compose.ui.text.ParagraphIntrinsics(text:String,style:TextStyle,annotations:List<AnnotatedString.Range<AnnotatedString.Annotation>>,density:Density,fontFamilyResolver:FontFamily.Resolver,placeholders:List<AnnotatedString.Range<Placeholder>>,softWrap:Boolean)`
- `androidx.compose.ui.text.ParagraphIntrinsics(text:String,style:TextStyle,spanStyles:List<AnnotatedString.Range<SpanStyle>>,placeholders:List<AnnotatedString.Range<Placeholder>>,density:Density,fontFamilyResolver:FontFamily.Resolver)`
- `androidx.compose.ui.text.ParagraphIntrinsics(text:String,style:TextStyle,spanStyles:List<AnnotatedString.Range<SpanStyle>>,placeholders:List<AnnotatedString.Range<Placeholder>>,density:Density,resourceLoader:Font.ResourceLoader)`
- `androidx.compose.ui.text.TextLayoutInput#<init>(text:AnnotatedString,style:TextStyle,placeholders:List<AnnotatedString.Range<Placeholder>>,maxLines:Int,softWrap:Boolean,overflow:TextOverflow,density:Density,layoutDirection:LayoutDirection,fontFamilyResolver:FontFamily.Resolver,constraints:Constraints)`
- `androidx.compose.ui.text.TextLayoutInput#<init>(text:AnnotatedString,style:TextStyle,placeholders:List<AnnotatedString.Range<Placeholder>>,maxLines:Int,softWrap:Boolean,overflow:TextOverflow,density:Density,layoutDirection:LayoutDirection,resourceLoader:Font.ResourceLoader,constraints:Constraints)`
- `androidx.compose.ui.text.TextLayoutResult#<init>(layoutInput:TextLayoutInput,multiParagraph:MultiParagraph,size:IntSize)`
- `androidx.compose.ui.text.TextMeasurer#<init>(defaultFontFamilyResolver:FontFamily.Resolver,defaultDensity:Density,defaultLayoutDirection:LayoutDirection,cacheSize:Int)`
- `androidx.compose.ui.text.buildAnnotatedString(builder:Function1<AnnotatedString.Builder,Unit>)`
- `androidx.compose.ui.text.font.FontFamily(typeface:Typeface)`
- `androidx.compose.ui.text.input.TextInputService#<init>(platformTextInputService:PlatformTextInputService)`
- `androidx.compose.ui.text.input.TextInputSession#<init>(textInputService:TextInputService,platformTextInputService:PlatformTextInputService)`
- `androidx.compose.ui.text.style.LineHeightStyle#<init>(alignment:LineHeightStyle.Alignment,trim:LineHeightStyle.Trim)`
- `androidx.compose.ui.text.style.LineHeightStyle#<init>(alignment:LineHeightStyle.Alignment,trim:LineHeightStyle.Trim,mode:LineHeightStyle.Mode)`

### crosses, but an explicit null cannot be told from not passed (no per-type sentinel) (2)

- `androidx.compose.foundation.text.KeyboardOptions#copy(capitalization:KeyboardCapitalization,autoCorrectEnabled:Boolean?,keyboardType:KeyboardType,imeAction:ImeAction,platformImeOptions:PlatformImeOptions?,showKeyboardOnFocus:Boolean?,hintLocales:LocaleList?) · autoCorrectEnabled: Boolean?`
- `androidx.compose.foundation.text.KeyboardOptions#copy(capitalization:KeyboardCapitalization,autoCorrectEnabled:Boolean?,keyboardType:KeyboardType,imeAction:ImeAction,platformImeOptions:PlatformImeOptions?,showKeyboardOnFocus:Boolean?,hintLocales:LocaleList?) · showKeyboardOnFocus: Boolean?`

### default expressions not found in the sources (6)

- `androidx.compose.ui.geometry.CornerRadius(x:Float,y:Float)`
- `androidx.compose.ui.geometry.RoundRect#<init>(left:Float,top:Float,right:Float,bottom:Float,topLeftCornerRadius:CornerRadius,topRightCornerRadius:CornerRadius,bottomRightCornerRadius:CornerRadius,bottomLeftCornerRadius:CornerRadius)`
- `androidx.compose.ui.geometry.RoundRect(rect:Rect,topLeft:CornerRadius,topRight:CornerRadius,bottomRight:CornerRadius,bottomLeft:CornerRadius)`
- `androidx.compose.ui.unit.Constraints(minWidth:Int,maxWidth:Int,minHeight:Int,maxHeight:Int)`
- `androidx.compose.ui.unit.Constraints.Companion#restrictConstraints(minWidth:Int,maxWidth:Int,minHeight:Int,maxHeight:Int,prioritizeWidth:Boolean)`
- `androidx.compose.ui.unit.Density(density:Float,fontScale:Float)`

### host-owned state (a remote object, G2), not a value (34)

- `androidx.compose.animation.core.AnimationVector1D (public var property value)`
- `androidx.compose.animation.core.AnimationVector2D (public var property v1)`
- `androidx.compose.animation.core.AnimationVector3D (public var property v1)`
- `androidx.compose.animation.core.AnimationVector4D (public var property v1)`
- `androidx.compose.foundation.BasicTooltipState (public suspend function show)`
- `androidx.compose.foundation.MutatorMutex (public suspend function mutate)`
- `androidx.compose.foundation.ScrollState (public var property value)`
- `androidx.compose.foundation.layout.MutableWindowInsets (public var property insets)`
- `androidx.compose.foundation.text.TextFieldScrollState (public var property offset)`
- `androidx.compose.foundation.v2.ScrollbarAdapter (public suspend function scrollTo)`
- `androidx.compose.material3.AppBarMenuState (public var property isExpanded)`
- `androidx.compose.material3.BottomAppBarState (public var property heightOffsetLimit)`
- `androidx.compose.material3.DatePickerState (public var property selectedDateMillis)`
- `androidx.compose.material3.DateRangePickerState (public var property displayedMonthMillis)`
- `androidx.compose.material3.DrawerState (public suspend function open)`
- `androidx.compose.material3.RangeSliderState (public var property onValueChangeFinished)`
- `androidx.compose.material3.SearchBarState (public var property collapsedCoords)`
- `androidx.compose.material3.SheetState (public suspend function expand)`
- `androidx.compose.material3.SliderPositions (public var property activeRange)`
- `androidx.compose.material3.SliderState (public var property onValueChangeFinished)`
- `androidx.compose.material3.SnackbarHostState (public var property currentSnackbarData)`
- `androidx.compose.material3.SwipeToDismissBoxState (public suspend function snapTo)`
- `androidx.compose.material3.TimePickerState (public var property minute)`
- `androidx.compose.material3.TooltipState (public suspend function show)`
- `androidx.compose.material3.TopAppBarState (public var property heightOffsetLimit)`
- `androidx.compose.ui.autofill.AutofillNode (public var property boundingBox)`
- `androidx.compose.ui.geometry.MutableRect (public var property left)`
- `androidx.compose.ui.graphics.GraphicsLayerScope (public var property scaleX)`
- `androidx.compose.ui.graphics.Paint (public var property alpha)`
- `androidx.compose.ui.graphics.Path (public var property fillType)`
- `androidx.compose.ui.graphics.ShaderBrush (public var property transform)`
- `androidx.compose.ui.layout.LayoutBoundsHolder (public var property bounds)`
- `androidx.compose.ui.semantics.SemanticsConfiguration (public var property isMergingSemanticsOfDescendants)`
- `androidx.compose.ui.text.input.PartialGapBuffer (public var property text)`

### its guest signature equals another overload's (dropped parameters) (2)

- `androidx.compose.ui.text.AnnotatedString#<init>(text:String,spanStyles:List<AnnotatedString.Range<SpanStyle>>,paragraphStyles:List<AnnotatedString.Range<ParagraphStyle>>)`
- `androidx.compose.ui.text.font.Font(resId:Int,weight:FontWeight,style:FontStyle,loadingStrategy:FontLoadingStrategy,variationSettings:FontVariation.Settings)`

### more than two defaults need a presence split (4)

- `androidx.compose.material3.SelectableChipColors#copy(containerColor:Color,labelColor:Color,leadingIconColor:Color,trailingIconColor:Color,disabledContainerColor:Color,disabledLabelColor:Color,disabledLeadingIconColor:Color,disabledTrailingIconColor:Color,selectedContainerColor:Color,disabledSelectedContainerColor:Color,selectedLabelColor:Color,selectedLeadingIconColor:Color,selectedTrailingIconColor:Color)`
- `androidx.compose.material3.Typography#<init>(displayLarge:TextStyle,displayMedium:TextStyle,displaySmall:TextStyle,headlineLarge:TextStyle,headlineMedium:TextStyle,headlineSmall:TextStyle,titleLarge:TextStyle,titleMedium:TextStyle,titleSmall:TextStyle,bodyLarge:TextStyle,bodyMedium:TextStyle,bodySmall:TextStyle,labelLarge:TextStyle,labelMedium:TextStyle,labelSmall:TextStyle)`
- `androidx.compose.material3.darkColorScheme(primary:Color,onPrimary:Color,primaryContainer:Color,onPrimaryContainer:Color,inversePrimary:Color,secondary:Color,onSecondary:Color,secondaryContainer:Color,onSecondaryContainer:Color,tertiary:Color,onTertiary:Color,tertiaryContainer:Color,onTertiaryContainer:Color,background:Color,onBackground:Color,surface:Color,onSurface:Color,surfaceVariant:Color,onSurfaceVariant:Color,surfaceTint:Color,inverseSurface:Color,inverseOnSurface:Color,error:Color,onError:Color,errorContainer:Color,onErrorContainer:Color,outline:Color,outlineVariant:Color,scrim:Color,surfaceBright:Color,surfaceContainer:Color,surfaceContainerHigh:Color,surfaceContainerHighest:Color,surfaceContainerLow:Color,surfaceContainerLowest:Color,surfaceDim:Color,primaryFixed:Color,primaryFixedDim:Color,onPrimaryFixed:Color,onPrimaryFixedVariant:Color,secondaryFixed:Color,secondaryFixedDim:Color,onSecondaryFixed:Color,onSecondaryFixedVariant:Color,tertiaryFixed:Color,tertiaryFixedDim:Color,onTertiaryFixed:Color,onTertiaryFixedVariant:Color)`
- `androidx.compose.material3.lightColorScheme(primary:Color,onPrimary:Color,primaryContainer:Color,onPrimaryContainer:Color,inversePrimary:Color,secondary:Color,onSecondary:Color,secondaryContainer:Color,onSecondaryContainer:Color,tertiary:Color,onTertiary:Color,tertiaryContainer:Color,onTertiaryContainer:Color,background:Color,onBackground:Color,surface:Color,onSurface:Color,surfaceVariant:Color,onSurfaceVariant:Color,surfaceTint:Color,inverseSurface:Color,inverseOnSurface:Color,error:Color,onError:Color,errorContainer:Color,onErrorContainer:Color,outline:Color,outlineVariant:Color,scrim:Color,surfaceBright:Color,surfaceContainer:Color,surfaceContainerHigh:Color,surfaceContainerHighest:Color,surfaceContainerLow:Color,surfaceContainerLowest:Color,surfaceDim:Color,primaryFixed:Color,primaryFixedDim:Color,onPrimaryFixed:Color,onPrimaryFixedVariant:Color,secondaryFixed:Color,secondaryFixedDim:Color,onSecondaryFixed:Color,onSecondaryFixedVariant:Color,tertiaryFixed:Color,tertiaryFixedDim:Color,onTertiaryFixed:Color,onTertiaryFixedVariant:Color)`

### recorded scope, a defaulted parameter's type does not cross (left out of the guest's function) (4)

- `androidx.compose.ui.graphics.Path#addOval(oval:Rect,direction:Path.Direction): direction (Path.Direction)`
- `androidx.compose.ui.graphics.Path#addRect(rect:Rect,direction:Path.Direction): direction (Path.Direction)`
- `androidx.compose.ui.graphics.Path#addRoundRect(roundRect:RoundRect,direction:Path.Direction): direction (Path.Direction)`
- `androidx.compose.ui.graphics.drawscope.DrawScope#drawText(textMeasurer:TextMeasurer,text:AnnotatedString,topLeft:Offset,style:TextStyle,overflow:TextOverflow,softWrap:Boolean,maxLines:Int,placeholders:List<AnnotatedString.Range<Placeholder>>,size:Size,blendMode:BlendMode): placeholders (List<AnnotatedString.Range<Placeholder>>)`

### recorded scope, a property the guest cannot read, so an error stub (10)

- `androidx.compose.ui.graphics.GraphicsLayerScope#density`
- `androidx.compose.ui.graphics.GraphicsLayerScope#fontScale`
- `androidx.compose.ui.graphics.Path#isConvex`
- `androidx.compose.ui.graphics.Path#isEmpty`
- `androidx.compose.ui.graphics.drawscope.DrawScope#center`
- `androidx.compose.ui.graphics.drawscope.DrawScope#density`
- `androidx.compose.ui.graphics.drawscope.DrawScope#drawContext`
- `androidx.compose.ui.graphics.drawscope.DrawScope#fontScale`
- `androidx.compose.ui.graphics.drawscope.DrawScope#layoutDirection`
- `androidx.compose.ui.graphics.drawscope.DrawTransform#center`

### recorded scope, does not cross, so an error stub: a parameter's type does not cross (Density, Canvas) (1)

- `androidx.compose.ui.graphics.drawscope.DrawScope#draw(density:Density,layoutDirection:LayoutDirection,canvas:Canvas,size:Size,graphicsLayer:GraphicsLayer?,block:Function1<DrawScope,Unit>)`

### recorded scope, does not cross, so an error stub: a parameter's type does not cross (Function0<Boolean>?) (2)

- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#onImeAction(imeActionType:ImeAction,label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#performImeAction(label:String?,action:Function0<Boolean>?)`

### recorded scope, does not cross, so an error stub: a parameter's type does not cross (Function0<Float?>) (1)

- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#getScrollViewportLength(label:String?,action:Function0<Float?>)`

### recorded scope, does not cross, so an error stub: a parameter's type does not cross (Function1<Any,Int>) (1)

- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#indexForKey(mapping:Function1<Any,Int>)`

### recorded scope, does not cross, so an error stub: a parameter's type does not cross (Function1<Canvas,Unit>) (1)

- `androidx.compose.ui.graphics.drawscope.DrawScope#drawIntoCanvas(block:Function1<Canvas,Unit>)`

### recorded scope, does not cross, so an error stub: a parameter's type does not cross (Function1<MutableList<TextLayoutResult>,Boolean>?) (1)

- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#getTextLayoutResult(label:String?,action:Function1<MutableList<TextLayoutResult>,Boolean>?)`

### recorded scope, does not cross, so an error stub: a parameter's type does not cross (Function2<Offset,Continuation<Offset>,Any?>) (1)

- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#scrollByOffset(action:Function2<Offset,Continuation<Offset>,Any?>)`

### recorded scope, does not cross, so an error stub: a parameter's type does not cross (Outline) (1)

- `androidx.compose.ui.graphics.Path#addOutline(outline:Outline)`

### recorded scope, does not cross, so an error stub: a parameter's type does not cross (TextLayoutResult) (2)

- `androidx.compose.ui.graphics.drawscope.DrawScope#drawText(textLayoutResult:TextLayoutResult,brush:Brush,topLeft:Offset,alpha:Float,shadow:Shadow?,textDecoration:TextDecoration?,drawStyle:DrawStyle?,blendMode:BlendMode)`
- `androidx.compose.ui.graphics.drawscope.DrawScope#drawText(textLayoutResult:TextLayoutResult,color:Color,topLeft:Offset,alpha:Float,shadow:Shadow?,textDecoration:TextDecoration?,drawStyle:DrawStyle?,blendMode:BlendMode)`

### recorded scope, does not cross, so an error stub: it is an extension member (1)

- `androidx.compose.ui.graphics.drawscope.DrawScope#record(size:IntSize,block:Function1<DrawScope,Unit>)`

### recorded scope, does not cross, so an error stub: it is generic (1)

- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#set(key:SemanticsPropertyKey<T>,value:T)`

### recorded scope, does not cross, so an error stub: it returns a value, which the guest cannot read (16)

- `androidx.compose.ui.graphics.Path#and(path:Path)`
- `androidx.compose.ui.graphics.Path#asSkiaPath()`
- `androidx.compose.ui.graphics.Path#computeDirection()`
- `androidx.compose.ui.graphics.Path#copy()`
- `androidx.compose.ui.graphics.Path#divide(contours:MutableList<Path>)`
- `androidx.compose.ui.graphics.Path#getBounds()`
- `androidx.compose.ui.graphics.Path#iterator()`
- `androidx.compose.ui.graphics.Path#iterator(conicEvaluation:PathIterator.ConicEvaluation,tolerance:Float)`
- `androidx.compose.ui.graphics.Path#materializeSkiaPath()`
- `androidx.compose.ui.graphics.Path#minus(path:Path)`
- `androidx.compose.ui.graphics.Path#op(path1:Path,path2:Path,operation:PathOperation)`
- `androidx.compose.ui.graphics.Path#or(path:Path)`
- `androidx.compose.ui.graphics.Path#plus(path:Path)`
- `androidx.compose.ui.graphics.Path#reverse(destination:Path)`
- `androidx.compose.ui.graphics.Path#toSvg(asDocument:Boolean)`
- `androidx.compose.ui.graphics.Path#xor(path:Path)`

### recorded scope, does not cross, so an error stub: it stays a hand piece (see the config's `stubs`) (2)

- `androidx.compose.ui.graphics.drawscope.DrawScope#drawImage(image:ImageBitmap,srcOffset:IntOffset,srcSize:IntSize,dstOffset:IntOffset,dstSize:IntSize,alpha:Float,style:DrawStyle,colorFilter:ColorFilter?,blendMode:BlendMode,filterQuality:FilterQuality)`
- `androidx.compose.ui.graphics.drawscope.DrawScope#drawImage(image:ImageBitmap,topLeft:Offset,alpha:Float,style:DrawStyle,colorFilter:ColorFilter?,blendMode:BlendMode)`

### recorded scope, written by hand (the config's `excluded`), so neither a command nor a stub (24)

- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#clearTextSubstitution(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#collapse(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#copyText(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#cutText(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#dismiss(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#expand(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#insertTextAtCursor(label:String?,action:Function1<AnnotatedString,Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#onAutofillText(label:String?,action:Function1<AnnotatedString,Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#onClick(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#onFillData(label:String?,action:Function1<FillableData,Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#onLongClick(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#pageDown(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#pageLeft(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#pageRight(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#pageUp(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#pasteText(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#requestFocus(label:String?,action:Function0<Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#scrollBy(label:String?,action:Function2<Float,Float,Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#scrollToIndex(label:String?,action:Function1<Int,Boolean>)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#setProgress(label:String?,action:Function1<Float,Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#setSelection(label:String?,action:Function3<Int,Int,Boolean,Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#setText(label:String?,action:Function1<AnnotatedString,Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#setTextSubstitution(label:String?,action:Function1<AnnotatedString,Boolean>?)`
- `androidx.compose.ui.semantics.SemanticsPropertyReceiver#showTextSubstitution(label:String?,action:Function1<Boolean,Boolean>?)`

### the type is nested, hidden, excluded or a hand codec (345)

- `androidx.compose.animation.core.Animatable#<init>(initialValue:T,typeConverter:TwoWayConverter<T,T>,visibilityThreshold:T?,label:String)`
- `androidx.compose.animation.core.AnimationResult#<init>(endState:AnimationState<T,T>,endReason:AnimationEndReason)`
- `androidx.compose.animation.core.AnimationState#<init>(typeConverter:TwoWayConverter<T,T>,initialValue:T,initialVelocityVector:T?,lastFrameTimeNanos:Long,finishedTimeNanos:Long,isRunning:Boolean)`
- `androidx.compose.animation.core.AnimationVector(v1:Float)`
- `androidx.compose.animation.core.AnimationVector(v1:Float,v2:Float)`
- `androidx.compose.animation.core.AnimationVector(v1:Float,v2:Float,v3:Float)`
- `androidx.compose.animation.core.AnimationVector(v1:Float,v2:Float,v3:Float,v4:Float)`
- `androidx.compose.animation.core.AnimationVector1D#<init>(initVal:Float)`
- `androidx.compose.animation.core.AnimationVector2D#<init>(v1:Float,v2:Float)`
- `androidx.compose.animation.core.AnimationVector3D#<init>(v1:Float,v2:Float,v3:Float)`
- `androidx.compose.animation.core.AnimationVector4D#<init>(v1:Float,v2:Float,v3:Float,v4:Float)`
- `androidx.compose.animation.core.ArcAnimationSpec#<init>(mode:ArcMode,durationMillis:Int,delayMillis:Int,easing:Easing)`
- `androidx.compose.animation.core.DecayAnimation#<init>(animationSpec:DecayAnimationSpec<T>,typeConverter:TwoWayConverter<T,T>,initialValue:T,initialVelocity:T)`
- `androidx.compose.animation.core.DecayAnimation#<init>(animationSpec:DecayAnimationSpec<T>,typeConverter:TwoWayConverter<T,T>,initialValue:T,initialVelocityVector:T)`
- `androidx.compose.animation.core.DecayAnimation#<init>(animationSpec:VectorizedDecayAnimationSpec<T>,typeConverter:TwoWayConverter<T,T>,initialValue:T,initialVelocityVector:T)`
- `androidx.compose.animation.core.DeferredTargetAnimation#<init>(vectorConverter:TwoWayConverter<T,T>)`
- `androidx.compose.animation.core.DeferredTransitionState#<init>(initialState:T)`
- `androidx.compose.animation.core.InfiniteRepeatableSpec#<init>(animation:DurationBasedAnimationSpec<T>,repeatMode:RepeatMode,initialStartOffset:StartOffset)`
- `androidx.compose.animation.core.KeyframesSpec#<init>(config:KeyframesSpec.KeyframesSpecConfig<T>)`
- `androidx.compose.animation.core.KeyframesWithSplineSpec#<init>(config:KeyframesWithSplineSpec.KeyframesWithSplineSpecConfig<T>)`
- `androidx.compose.animation.core.KeyframesWithSplineSpec#<init>(config:KeyframesWithSplineSpec.KeyframesWithSplineSpecConfig<T>,periodicBias:Float)`
- `androidx.compose.animation.core.MutableTransitionState#<init>(initialState:T)`
- `androidx.compose.animation.core.RepeatableSpec#<init>(iterations:Int,animation:DurationBasedAnimationSpec<T>,repeatMode:RepeatMode,initialStartOffset:StartOffset)`
- `androidx.compose.animation.core.SeekableTransitionState#<init>(initialState:T)`
- `androidx.compose.animation.core.SnapSpec#<init>(delay:Int)`
- `androidx.compose.animation.core.SpringSpec#<init>(dampingRatio:Float,stiffness:Float,visibilityThreshold:T?)`
- `androidx.compose.animation.core.TargetBasedAnimation#<init>(animationSpec:AnimationSpec<T>,typeConverter:TwoWayConverter<T,T>,initialValue:T,targetValue:T,initialVelocityVector:T?)`
- `androidx.compose.animation.core.TweenSpec#<init>(durationMillis:Int,delay:Int,easing:Easing)`
- `androidx.compose.animation.core.VectorizedFloatAnimationSpec#<init>(anim:FloatAnimationSpec)`
- `androidx.compose.animation.core.VectorizedInfiniteRepeatableSpec#<init>(animation:VectorizedDurationBasedAnimationSpec<T>,repeatMode:RepeatMode,initialStartOffset:StartOffset)`
- `androidx.compose.animation.core.VectorizedKeyframesSpec#<init>(keyframes:Map<Int,Pair<T,Easing>>,durationMillis:Int,delayMillis:Int)`
- `androidx.compose.animation.core.VectorizedRepeatableSpec#<init>(iterations:Int,animation:VectorizedDurationBasedAnimationSpec<T>,repeatMode:RepeatMode,initialStartOffset:StartOffset)`
- `androidx.compose.animation.core.VectorizedSnapSpec#<init>(delayMillis:Int)`
- `androidx.compose.animation.core.VectorizedSpringSpec#<init>(dampingRatio:Float,stiffness:Float,visibilityThreshold:T?)`
- `androidx.compose.animation.core.VectorizedTweenSpec#<init>(durationMillis:Int,delayMillis:Int,easing:Easing)`
- `androidx.compose.foundation.BasicTooltipState(initialIsVisible:Boolean,isPersistent:Boolean,mutatorMutex:MutatorMutex)`
- `androidx.compose.foundation.ContextMenuState#<init>()`
- `androidx.compose.foundation.DarkDefaultContextMenuRepresentation`
- `androidx.compose.foundation.DefaultContextMenuRepresentation#<init>(backgroundColor:Color,textColor:Color,itemHoverColor:Color,disabledTextColor:Color)`
- `androidx.compose.foundation.DesktopPlatform.Companion#Current`
- `androidx.compose.foundation.GestureState.Companion#Idle`
- `androidx.compose.foundation.GestureState.Companion#Recognized`
- `androidx.compose.foundation.GestureState.Companion#Waiting`
- `androidx.compose.foundation.LightDefaultContextMenuRepresentation`
- `androidx.compose.foundation.MutatorMutex#<init>()`
- `androidx.compose.foundation.OldScrollbarAdapter(scrollState:LazyListState)`
- `androidx.compose.foundation.OldScrollbarAdapter(scrollState:ScrollState)`
- `androidx.compose.foundation.PointerMatcher.Companion#Primary`
- `androidx.compose.foundation.PointerMatcher.Companion#eraser`
- `androidx.compose.foundation.PointerMatcher.Companion#mouse(button:PointerButton)`
- `androidx.compose.foundation.PointerMatcher.Companion#pointer(pointerType:PointerType,button:PointerButton?)`
- `androidx.compose.foundation.PointerMatcher.Companion#stylus`
- `androidx.compose.foundation.PointerMatcher.Companion#stylus(button:PointerButton?)`
- `androidx.compose.foundation.PointerMatcher.Companion#touch`
- `androidx.compose.foundation.ScrollState#<init>(initial:Int)`
- `androidx.compose.foundation.ScrollbarAdapter(scrollState:LazyGridState)`
- `androidx.compose.foundation.ScrollbarAdapter(scrollState:LazyListState)`
- `androidx.compose.foundation.ScrollbarAdapter(scrollState:ScrollState)`
- `androidx.compose.foundation.ScrollbarAdapter(scrollState:TextFieldScrollState)`
- `androidx.compose.foundation.ScrollbarStyle#<init>(minimalHeight:Dp,thickness:Dp,shape:Shape,hoverDurationMillis:Int,unhoverColor:Color,hoverColor:Color)`
- `androidx.compose.foundation.defaultScrollbarStyle()`
- `androidx.compose.foundation.layout.CrossAxisAlignment.Companion#AlignmentLine(alignmentLine:AlignmentLine)`
- `androidx.compose.foundation.layout.FillElement.Companion#height(fraction:Float)`
- `androidx.compose.foundation.layout.FillElement.Companion#size(fraction:Float)`
- `androidx.compose.foundation.layout.FillElement.Companion#width(fraction:Float)`
- `androidx.compose.foundation.layout.MutableWindowInsets#<init>(initialInsets:WindowInsets)`
- `androidx.compose.foundation.layout.WrapContentElement.Companion#height(align:Alignment.Vertical,unbounded:Boolean)`
- `androidx.compose.foundation.layout.WrapContentElement.Companion#size(align:Alignment,unbounded:Boolean)`
- `androidx.compose.foundation.layout.WrapContentElement.Companion#width(align:Alignment.Horizontal,unbounded:Boolean)`
- `androidx.compose.foundation.text.ContextMenuIcons.Companion#ActionModeCopyDrawable`
- `androidx.compose.foundation.text.ContextMenuIcons.Companion#ActionModeCutDrawable`
- `androidx.compose.foundation.text.ContextMenuIcons.Companion#ActionModePasteDrawable`
- `androidx.compose.foundation.text.ContextMenuIcons.Companion#ActionModeSelectAllDrawable`
- `androidx.compose.foundation.text.ContextMenuIcons.Companion#ID_NULL`
- `androidx.compose.foundation.text.ContextMenuStrings.Companion#Autofill`
- `androidx.compose.foundation.text.ContextMenuStrings.Companion#Copy`
- `androidx.compose.foundation.text.ContextMenuStrings.Companion#Cut`
- `androidx.compose.foundation.text.ContextMenuStrings.Companion#Paste`
- `androidx.compose.foundation.text.ContextMenuStrings.Companion#SelectAll`
- `androidx.compose.foundation.text.KeyModifiers.Companion#Alt`
- `androidx.compose.foundation.text.KeyModifiers.Companion#AltMeta`
- `androidx.compose.foundation.text.KeyModifiers.Companion#AltShift`
- `androidx.compose.foundation.text.KeyModifiers.Companion#Ctrl`
- `androidx.compose.foundation.text.KeyModifiers.Companion#CtrlAlt`
- `androidx.compose.foundation.text.KeyModifiers.Companion#CtrlMeta`
- `androidx.compose.foundation.text.KeyModifiers.Companion#CtrlShift`
- `androidx.compose.foundation.text.KeyModifiers.Companion#Meta`
- `androidx.compose.foundation.text.KeyModifiers.Companion#None`
- `androidx.compose.foundation.text.KeyModifiers.Companion#Shift`
- `androidx.compose.foundation.text.KeyModifiers.Companion#ShiftMeta`
- `androidx.compose.foundation.text.MenuItemsAvailability.Companion#None`
- `androidx.compose.foundation.text.TextContextMenu.Companion#Default`
- `androidx.compose.foundation.text.TextContextMenu.Companion#HideDisabledMenuItems`
- `androidx.compose.foundation.text.TextFieldDelegate.Companion#applyCompositionDecoration(compositionRange:TextRange,transformed:TransformedText)`
- `androidx.compose.foundation.text.TextFieldScrollState#<init>(orientation:Orientation,initial:Int)`
- `androidx.compose.foundation.text.input.ExpandPolicy.Companion#AtBoth`
- `androidx.compose.foundation.text.input.ExpandPolicy.Companion#AtEnd`
- `androidx.compose.foundation.text.input.ExpandPolicy.Companion#AtStart`
- `androidx.compose.foundation.text.input.ExpandPolicy.Companion#InsideOnly`
- `androidx.compose.foundation.text.input.TextFieldLineLimits.Companion#Default`
- `androidx.compose.foundation.text.input.TextFieldState#<init>(initialText:String,initialSelection:TextRange)`
- `androidx.compose.foundation.text.input.TextHighlightType.Companion#HandwritingDeletePreview`
- `androidx.compose.foundation.text.input.TextHighlightType.Companion#HandwritingSelectPreview`
- `androidx.compose.material3.AppBarMenuState#<init>()`
- `androidx.compose.material3.BottomAppBarState(initialHeightOffsetLimit:Float,initialHeightOffset:Float,initialContentOffset:Float)`
- `androidx.compose.material3.DatePickerState(locale:Locale,initialSelectedDate:LocalDate?,initialDisplayedMonth:YearMonth?,yearRange:IntRange,initialDisplayMode:DisplayMode,selectableDates:SelectableDates)`
- `androidx.compose.material3.DatePickerState(locale:Locale,initialSelectedDateMillis:Long?,initialDisplayedMonthMillis:Long?,yearRange:IntRange,initialDisplayMode:DisplayMode,selectableDates:SelectableDates)`
- `androidx.compose.material3.DateRangePickerState(locale:Locale,initialSelectedStartDate:LocalDate?,initialSelectedEndDate:LocalDate?,initialDisplayedMonth:YearMonth?,yearRange:IntRange,initialDisplayMode:DisplayMode,selectableDates:SelectableDates)`
- `androidx.compose.material3.DateRangePickerState(locale:Locale,initialSelectedStartDateMillis:Long?,initialSelectedEndDateMillis:Long?,initialDisplayedMonthMillis:Long?,yearRange:IntRange,initialDisplayMode:DisplayMode,selectableDates:SelectableDates)`
- `androidx.compose.material3.DrawerState#<init>(initialValue:DrawerValue,confirmStateChange:Function1<DrawerValue,Boolean>)`
- `androidx.compose.material3.InputIdentifier.Companion#EndDateInput`
- `androidx.compose.material3.InputIdentifier.Companion#SingleDateInput`
- `androidx.compose.material3.InputIdentifier.Companion#StartDateInput`
- `androidx.compose.material3.ListItemType.Companion#OneLine`
- `androidx.compose.material3.ListItemType.Companion#ThreeLine`
- `androidx.compose.material3.ListItemType.Companion#TwoLine`
- `androidx.compose.material3.RangeSliderState#<init>(activeRangeStart:Float,activeRangeEnd:Float,steps:Int,onValueChangeFinished:Function0<Unit>?,valueRange:ClosedFloatingPointRange<Float>)`
- `androidx.compose.material3.SearchBarState#<init>(initialValue:SearchBarValue,animationSpecForExpand:AnimationSpec<Float>,animationSpecForCollapse:AnimationSpec<Float>)`
- `androidx.compose.material3.SheetState#<init>(skipPartiallyExpanded:Boolean,positionalThreshold:Function0<Float>,velocityThreshold:Function0<Float>,initialValue:SheetValue,confirmValueChange:Function1<SheetValue,Boolean>,skipHiddenState:Boolean)`
- `androidx.compose.material3.SliderPositions#<init>(initialActiveRange:ClosedFloatingPointRange<Float>,initialTickFractions:FloatArray)`
- `androidx.compose.material3.SliderRange.Companion#Unspecified`
- `androidx.compose.material3.SliderState#<init>(value:Float,steps:Int,onValueChangeFinished:Function0<Unit>?,valueRange:ClosedFloatingPointRange<Float>)`
- `androidx.compose.material3.SnackbarHostState#<init>()`
- `androidx.compose.material3.SwipeToDismissBoxState#<init>(initialValue:SwipeToDismissBoxValue,density:Density,confirmValueChange:Function1<SwipeToDismissBoxValue,Boolean>,positionalThreshold:Function1<Float,Float>)`
- `androidx.compose.material3.SwipeToDismissBoxState#<init>(initialValue:SwipeToDismissBoxValue,positionalThreshold:Function1<Float,Float>)`
- `androidx.compose.material3.TimePickerState(initialHour:Int,initialMinute:Int,is24Hour:Boolean)`
- `androidx.compose.material3.TooltipState(initialIsVisible:Boolean,isPersistent:Boolean,mutatorMutex:MutatorMutex)`
- `androidx.compose.material3.TopAppBarState#<init>(initialHeightOffsetLimit:Float,initialHeightOffset:Float,initialContentOffset:Float)`
- `androidx.compose.ui.Alignment.Companion#Bottom`
- `androidx.compose.ui.Alignment.Companion#CenterHorizontally`
- `androidx.compose.ui.Alignment.Companion#CenterVertically`
- `androidx.compose.ui.Alignment.Companion#End`
- `androidx.compose.ui.Alignment.Companion#Start`
- `androidx.compose.ui.Alignment.Companion#Top`
- `androidx.compose.ui.ImageComposeScene#<init>(width:Int,height:Int,density:Density,coroutineContext:CoroutineContext,content:Function0<Unit>)`
- `androidx.compose.ui.ImageComposeScene#<init>(width:Int,height:Int,density:Density,layoutDirection:LayoutDirection,coroutineContext:CoroutineContext,content:Function0<Unit>)`
- `androidx.compose.ui.LayerType.Companion#parse(property:String?)`
- `androidx.compose.ui.Modifier.Companion#then(other:Modifier)`
- `androidx.compose.ui.SessionMutex#<init>()`
- `androidx.compose.ui.SystemTheme#Dark`
- `androidx.compose.ui.SystemTheme#Light`
- `androidx.compose.ui.SystemTheme#Unknown`
- `androidx.compose.ui.autofill.AutofillNode#<init>(autofillTypes:List<AutofillType>,boundingBox:Rect?,onFill:Function1<String,Unit>?)`
- `androidx.compose.ui.autofill.AutofillTree#<init>()`
- `androidx.compose.ui.autofill.AutofillType#AddressAuxiliaryDetails`
- `androidx.compose.ui.autofill.AutofillType#AddressCountry`
- `androidx.compose.ui.autofill.AutofillType#AddressLocality`
- `androidx.compose.ui.autofill.AutofillType#AddressRegion`
- `androidx.compose.ui.autofill.AutofillType#AddressStreet`
- `androidx.compose.ui.autofill.AutofillType#BirthDateDay`
- `androidx.compose.ui.autofill.AutofillType#BirthDateFull`
- `androidx.compose.ui.autofill.AutofillType#BirthDateMonth`
- `androidx.compose.ui.autofill.AutofillType#BirthDateYear`
- `androidx.compose.ui.autofill.AutofillType#CreditCardExpirationDate`
- `androidx.compose.ui.autofill.AutofillType#CreditCardExpirationDay`
- `androidx.compose.ui.autofill.AutofillType#CreditCardExpirationMonth`
- `androidx.compose.ui.autofill.AutofillType#CreditCardExpirationYear`
- `androidx.compose.ui.autofill.AutofillType#CreditCardNumber`
- `androidx.compose.ui.autofill.AutofillType#CreditCardSecurityCode`
- `androidx.compose.ui.autofill.AutofillType#EmailAddress`
- `androidx.compose.ui.autofill.AutofillType#Gender`
- `androidx.compose.ui.autofill.AutofillType#NewPassword`
- `androidx.compose.ui.autofill.AutofillType#NewUsername`
- `androidx.compose.ui.autofill.AutofillType#Password`
- `androidx.compose.ui.autofill.AutofillType#PersonFirstName`
- `androidx.compose.ui.autofill.AutofillType#PersonFullName`
- `androidx.compose.ui.autofill.AutofillType#PersonLastName`
- `androidx.compose.ui.autofill.AutofillType#PersonMiddleInitial`
- `androidx.compose.ui.autofill.AutofillType#PersonMiddleName`
- `androidx.compose.ui.autofill.AutofillType#PersonNamePrefix`
- `androidx.compose.ui.autofill.AutofillType#PersonNameSuffix`
- `androidx.compose.ui.autofill.AutofillType#PhoneCountryCode`
- `androidx.compose.ui.autofill.AutofillType#PhoneNumber`
- `androidx.compose.ui.autofill.AutofillType#PhoneNumberDevice`
- `androidx.compose.ui.autofill.AutofillType#PhoneNumberNational`
- `androidx.compose.ui.autofill.AutofillType#PostalAddress`
- `androidx.compose.ui.autofill.AutofillType#PostalCode`
- `androidx.compose.ui.autofill.AutofillType#PostalCodeExtended`
- `androidx.compose.ui.autofill.AutofillType#SmsOtpCode`
- `androidx.compose.ui.autofill.AutofillType#Username`
- `androidx.compose.ui.geometry.MutableRect#<init>(left:Float,top:Float,right:Float,bottom:Float)`
- `androidx.compose.ui.geometry.MutableRect(center:Offset,radius:Float)`
- `androidx.compose.ui.geometry.MutableRect(offset:Offset,size:Size)`
- `androidx.compose.ui.geometry.MutableRect(topLeft:Offset,bottomRight:Offset)`
- `androidx.compose.ui.geometry.Offset#<init>(packedValue:Long)`
- `androidx.compose.ui.geometry.Offset(x:Float,y:Float)`
- `androidx.compose.ui.geometry.Offset.Companion#Infinite`
- `androidx.compose.ui.geometry.Offset.Companion#Unspecified`
- `androidx.compose.ui.geometry.Offset.Companion#Zero`
- `androidx.compose.ui.geometry.Rect#<init>(left:Float,top:Float,right:Float,bottom:Float)`
- `androidx.compose.ui.geometry.Rect(center:Offset,radius:Float)`
- `androidx.compose.ui.geometry.Rect(offset:Offset,size:Size)`
- `androidx.compose.ui.geometry.Rect(topLeft:Offset,bottomRight:Offset)`
- `androidx.compose.ui.geometry.Rect.Companion#Zero`
- `androidx.compose.ui.geometry.Size#<init>(packedValue:Long)`
- `androidx.compose.ui.geometry.Size(width:Float,height:Float)`
- `androidx.compose.ui.geometry.Size.Companion#Unspecified`
- `androidx.compose.ui.geometry.Size.Companion#Zero`
- `androidx.compose.ui.geometry.lerp(start:Offset,stop:Offset,fraction:Float)`
- `androidx.compose.ui.geometry.lerp(start:Rect,stop:Rect,fraction:Float)`
- `androidx.compose.ui.geometry.lerp(start:Size,stop:Size,fraction:Float)`
- `androidx.compose.ui.graphics.Canvas(image:ImageBitmap)`
- `androidx.compose.ui.graphics.Color#<init>(value:ULong)`
- `androidx.compose.ui.graphics.Color(color:Int)`
- `androidx.compose.ui.graphics.Color(color:Long)`
- `androidx.compose.ui.graphics.Color(red:Float,green:Float,blue:Float,alpha:Float,colorSpace:ColorSpace)`
- `androidx.compose.ui.graphics.Color(red:Int,green:Int,blue:Int,alpha:Int)`
- `androidx.compose.ui.graphics.Color.Companion#Black`
- `androidx.compose.ui.graphics.Color.Companion#Blue`
- `androidx.compose.ui.graphics.Color.Companion#Cyan`
- `androidx.compose.ui.graphics.Color.Companion#DarkGray`
- `androidx.compose.ui.graphics.Color.Companion#Gray`
- `androidx.compose.ui.graphics.Color.Companion#Green`
- `androidx.compose.ui.graphics.Color.Companion#LightGray`
- `androidx.compose.ui.graphics.Color.Companion#Magenta`
- `androidx.compose.ui.graphics.Color.Companion#Red`
- `androidx.compose.ui.graphics.Color.Companion#Transparent`
- `androidx.compose.ui.graphics.Color.Companion#Unspecified`
- `androidx.compose.ui.graphics.Color.Companion#White`
- `androidx.compose.ui.graphics.Color.Companion#Yellow`
- `androidx.compose.ui.graphics.Color.Companion#hsl(hue:Float,saturation:Float,lightness:Float,alpha:Float,colorSpace:Rgb)`
- `androidx.compose.ui.graphics.Color.Companion#hsv(hue:Float,saturation:Float,value:Float,alpha:Float,colorSpace:Rgb)`
- `androidx.compose.ui.graphics.DefaultShadowColor`
- `androidx.compose.ui.graphics.Float16.Companion#Epsilon`
- `androidx.compose.ui.graphics.Float16.Companion#LowestValue`
- `androidx.compose.ui.graphics.Float16.Companion#MaxValue`
- `androidx.compose.ui.graphics.Float16.Companion#MinNormal`
- `androidx.compose.ui.graphics.Float16.Companion#MinValue`
- `androidx.compose.ui.graphics.Float16.Companion#NaN`
- `androidx.compose.ui.graphics.Float16.Companion#NegativeInfinity`
- `androidx.compose.ui.graphics.Float16.Companion#NegativeZero`
- `androidx.compose.ui.graphics.Float16.Companion#PositiveInfinity`
- `androidx.compose.ui.graphics.Float16.Companion#PositiveZero`
- `androidx.compose.ui.graphics.GraphicsLayerScope()`
- `androidx.compose.ui.graphics.ImageBitmap(width:Int,height:Int,config:ImageBitmapConfig,hasAlpha:Boolean,colorSpace:ColorSpace)`
- `androidx.compose.ui.graphics.Interval#<init>(start:Float,end:Float,data:T?)`
- `androidx.compose.ui.graphics.IntervalTree#<init>()`
- `androidx.compose.ui.graphics.Paint()`
- `androidx.compose.ui.graphics.Path()`
- `androidx.compose.ui.graphics.Path.Companion#combine(operation:PathOperation,path1:Path,path2:Path)`
- `androidx.compose.ui.graphics.PathHitTester#<init>()`
- `androidx.compose.ui.graphics.PathHitTester(path:Path,tolerance:Float)`
- `androidx.compose.ui.graphics.PathMeasure()`
- `androidx.compose.ui.graphics.ShaderBrush(shader:Shader)`
- `androidx.compose.ui.graphics.SkiaGraphicsContext#<init>(measureDrawBounds:Boolean)`
- `androidx.compose.ui.graphics.drawscope.CanvasDrawScope#<init>()`
- `androidx.compose.ui.graphics.drawscope.DrawScope.Companion#DefaultBlendMode`
- `androidx.compose.ui.graphics.drawscope.DrawScope.Companion#DefaultFilterQuality`
- `androidx.compose.ui.graphics.lerp(start:Color,stop:Color,fraction:Float)`
- `androidx.compose.ui.layout.HorizontalRuler#<init>()`
- `androidx.compose.ui.layout.HorizontalRuler.Companion#derived(calculation:Function2<Placeable.PlacementScope,Float,Float>)`
- `androidx.compose.ui.layout.HorizontalRuler.Companion#maxOf(rulers:HorizontalRuler...)`
- `androidx.compose.ui.layout.HorizontalRuler.Companion#minOf(rulers:HorizontalRuler...)`
- `androidx.compose.ui.layout.LayoutBoundsHolder#<init>()`
- `androidx.compose.ui.layout.RectRulers()`
- `androidx.compose.ui.layout.SLOperation.Companion#ApplyPaused`
- `androidx.compose.ui.layout.SLOperation.Companion#CancelPausedPrecomposition`
- `androidx.compose.ui.layout.SLOperation.Companion#DeactivateOutOfFrame`
- `androidx.compose.ui.layout.SLOperation.Companion#DeactivateOutOfFrameCancelled`
- `androidx.compose.ui.layout.SLOperation.Companion#PausePaused`
- `androidx.compose.ui.layout.SLOperation.Companion#ResumePaused`
- `androidx.compose.ui.layout.SLOperation.Companion#ReuseDeactivationViaHost`
- `androidx.compose.ui.layout.SLOperation.Companion#ReuseForceSyncDeactivation`
- `androidx.compose.ui.layout.SLOperation.Companion#ReuseScheduleOutOfFrameDeactivation`
- `androidx.compose.ui.layout.SLOperation.Companion#ReuseSyncDeactivation`
- `androidx.compose.ui.layout.SLOperation.Companion#Reused`
- `androidx.compose.ui.layout.SLOperation.Companion#SlotToReusedFromOnDeactivate`
- `androidx.compose.ui.layout.SLOperation.Companion#SlotToReusedFromOnReuse`
- `androidx.compose.ui.layout.SLOperation.Companion#Subcompose`
- `androidx.compose.ui.layout.SLOperation.Companion#SubcomposeForceReuse`
- `androidx.compose.ui.layout.SLOperation.Companion#SubcomposeNew`
- `androidx.compose.ui.layout.SLOperation.Companion#SubcomposePausable`
- `androidx.compose.ui.layout.SLOperation.Companion#TookFromPrecomposeMap`
- `androidx.compose.ui.layout.SubcomposeLayoutState#<init>()`
- `androidx.compose.ui.layout.SubcomposeLayoutState#<init>(maxSlotsToRetainForReuse:Int)`
- `androidx.compose.ui.layout.SubcomposeLayoutState#<init>(slotReusePolicy:SubcomposeSlotReusePolicy)`
- `androidx.compose.ui.layout.VerticalRuler#<init>()`
- `androidx.compose.ui.layout.VerticalRuler.Companion#derived(calculation:Function2<Placeable.PlacementScope,Float,Float>)`
- `androidx.compose.ui.layout.VerticalRuler.Companion#maxOf(rulers:VerticalRuler...)`
- `androidx.compose.ui.layout.VerticalRuler.Companion#minOf(rulers:VerticalRuler...)`
- `androidx.compose.ui.semantics.AccessibilityAction#<init>(label:String?,action:T?)`
- `androidx.compose.ui.semantics.Role.Companion#Button`
- `androidx.compose.ui.semantics.Role.Companion#Carousel`
- `androidx.compose.ui.semantics.Role.Companion#Checkbox`
- `androidx.compose.ui.semantics.Role.Companion#DropdownList`
- `androidx.compose.ui.semantics.Role.Companion#Image`
- `androidx.compose.ui.semantics.Role.Companion#RadioButton`
- `androidx.compose.ui.semantics.Role.Companion#Switch`
- `androidx.compose.ui.semantics.Role.Companion#Tab`
- `androidx.compose.ui.semantics.Role.Companion#ValuePicker`
- `androidx.compose.ui.semantics.ScrollAxisRange#<init>(value:Function0<Float>,maxValue:Function0<Float>,reverseScrolling:Boolean)`
- `androidx.compose.ui.semantics.SemanticsConfiguration#<init>()`
- `androidx.compose.ui.semantics.SemanticsPropertyKey#<init>(name:String,mergePolicy:Function2<T?,T,T?>)`
- `androidx.compose.ui.text.Bullet.Companion#DefaultIndentation`
- `androidx.compose.ui.text.Bullet.Companion#DefaultPadding`
- `androidx.compose.ui.text.Bullet.Companion#DefaultSize`
- `androidx.compose.ui.text.DeprecatedBridgeFontResourceLoader.Companion#from(fontFamilyResolver:FontFamily.Resolver)`
- `androidx.compose.ui.text.DeprecatedBridgeFontResourceLoader.Companion#lock`
- `androidx.compose.ui.text.FontHinting#Full`
- `androidx.compose.ui.text.FontHinting#None`
- `androidx.compose.ui.text.FontHinting#Normal`
- `androidx.compose.ui.text.FontHinting#Slight`
- `androidx.compose.ui.text.FontRasterizationSettings#<init>(smoothing:FontSmoothing,hinting:FontHinting,subpixelPositioning:Boolean,autoHintingForced:Boolean)`
- `androidx.compose.ui.text.FontRasterizationSettings.Companion#PlatformDefault`
- `androidx.compose.ui.text.FontSmoothing#AntiAlias`
- `androidx.compose.ui.text.FontSmoothing#None`
- `androidx.compose.ui.text.FontSmoothing#SubpixelAntiAlias`
- `androidx.compose.ui.text.PlatformParagraphStyle#<init>()`
- `androidx.compose.ui.text.PlatformParagraphStyle#<init>(fontRasterizationSettings:FontRasterizationSettings)`
- `androidx.compose.ui.text.PlatformParagraphStyle.Companion#Default`
- `androidx.compose.ui.text.PlatformSpanStyle#<init>()`
- `androidx.compose.ui.text.PlatformSpanStyle#<init>(textDecorationLineStyle:TextDecorationLineStyle?)`
- `androidx.compose.ui.text.PlatformSpanStyle.Companion#Default`
- `androidx.compose.ui.text.PlatformTextStyle#<init>(spanStyle:PlatformSpanStyle?,paragraphStyle:PlatformParagraphStyle?)`
- `androidx.compose.ui.text.PlatformTextStyle#<init>(textDecorationLineStyle:TextDecorationLineStyle?)`
- `androidx.compose.ui.text.StrongDirectionType.Companion#Ltr`
- `androidx.compose.ui.text.StrongDirectionType.Companion#None`
- `androidx.compose.ui.text.StrongDirectionType.Companion#Rtl`
- `androidx.compose.ui.text.TextDecorationLineStyle.Companion#Dashed`
- `androidx.compose.ui.text.TextDecorationLineStyle.Companion#Dotted`
- `androidx.compose.ui.text.TextDecorationLineStyle.Companion#Double`
- `androidx.compose.ui.text.TextDecorationLineStyle.Companion#Solid`
- `androidx.compose.ui.text.TextDecorationLineStyle.Companion#Wavy`
- `androidx.compose.ui.text.UnresolvedSymbolsRegistry#<init>()`
- `androidx.compose.ui.text.font.FontListFontFamilyTypefaceAdapter.Companion#fontMatcher`
- `androidx.compose.ui.text.font.createFontFamilyResolver()`
- `androidx.compose.ui.text.font.createFontFamilyResolver(coroutineContext:CoroutineContext)`
- `androidx.compose.ui.text.input.EditProcessor#<init>()`
- `androidx.compose.ui.text.input.PartialGapBuffer#<init>(text:String)`
- `androidx.compose.ui.text.input.PlatformImeOptions#<init>()`
- `androidx.compose.ui.text.lerp(start:PlatformParagraphStyle,stop:PlatformParagraphStyle,fraction:Float)`
- `androidx.compose.ui.text.lerp(start:PlatformSpanStyle,stop:PlatformSpanStyle,fraction:Float)`
- `androidx.compose.ui.text.style.TextForegroundStyle.Companion#from(brush:Brush?,alpha:Float)`
- `androidx.compose.ui.text.style.TextForegroundStyle.Companion#from(color:Color)`
- `androidx.compose.ui.unit.Dp#<init>(value:Float)`
- `androidx.compose.ui.unit.Dp.Companion#Hairline`
- `androidx.compose.ui.unit.Dp.Companion#Infinity`
- `androidx.compose.ui.unit.Dp.Companion#Unspecified`
- `androidx.compose.ui.unit.DpInsets#<init>(top:Dp,left:Dp,bottom:Dp,right:Dp)`
- `androidx.compose.ui.unit.TextUnit(value:Float,type:TextUnitType)`
- `androidx.compose.ui.unit.TextUnit.Companion#Unspecified`
- `androidx.compose.ui.unit.lerp(start:Dp,stop:Dp,fraction:Float)`
- `androidx.compose.ui.unit.lerp(start:TextUnit,stop:TextUnit,fraction:Float)`
- `androidx.compose.ui.unit.max(a:Dp,b:Dp)`
- `androidx.compose.ui.unit.min(a:Dp,b:Dp)`
