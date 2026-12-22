package org.ungoogled.patches.samsungonehand.misc

// Generated the same way as NewerAndroidMembers.kt (.github/scripts/android13/newer_members.py, LEVEL=30) but scanning
// only OneHandOperationPlus-9.3.13.0.apk: the members above Android 11 (API 30) it calls without checking the version.
// Android 13+ members (since > 33) duplicate NewerAndroidMembers.kt; the since 31-33 ones are new -- Android 13's own
// target (minSdk 33) never needed them. Regenerate when the app version changes.

/** "<since> <member key>" for every Android member newer than Android 11 that One Hand Operation + calls or reads. */
internal val ONE_HAND_ANDROID11_MEMBERS: Map<String, Int> = MEMBERS.lineSequence().filter { it.isNotBlank() }
    .associate { line -> line.substringAfter(' ') to line.substringBefore(' ').toInt() }

private const val MEMBERS = """
33 Landroid/animation/ValueAnimator;->getDurationScale()F
33 Landroid/animation/ValueAnimator;->registerDurationScaleChangeListener(Landroid/animation/ValueAnimator${"$"}DurationScaleChangeListener;)Z
33 Landroid/animation/ValueAnimator;->unregisterDurationScaleChangeListener(Landroid/animation/ValueAnimator${"$"}DurationScaleChangeListener;)Z
33 Landroid/app/Activity;->getOnBackInvokedDispatcher()Landroid/window/OnBackInvokedDispatcher;
33 Landroid/app/Dialog;->getOnBackInvokedDispatcher()Landroid/window/OnBackInvokedDispatcher;
33 Landroid/app/LocaleManager;->getApplicationLocales()Landroid/os/LocaleList;
33 Landroid/app/LocaleManager;->setApplicationLocales(Landroid/os/LocaleList;)V
32 Landroid/app/TaskInfo;->isVisible()Z
31 Landroid/appwidget/AppWidgetHostView;->updateAppWidgetSize(Landroid/os/Bundle;Ljava/util/List;)V
31 Landroid/appwidget/AppWidgetProviderInfo;->getActivityInfo()Landroid/content/pm/ActivityInfo;
31 Landroid/appwidget/AppWidgetProviderInfo;->previewLayout:I
31 Landroid/appwidget/AppWidgetProviderInfo;->targetCellHeight:I
31 Landroid/appwidget/AppWidgetProviderInfo;->targetCellWidth:I
33 Landroid/content/pm/PackageManager${"$"}PackageInfoFlags;->of(J)Landroid/content/pm/PackageManager${"$"}PackageInfoFlags;
33 Landroid/content/pm/PackageManager;->getPackageInfo(Ljava/lang/String;Landroid/content/pm/PackageManager${"$"}PackageInfoFlags;)Landroid/content/pm/PackageInfo;
31 Landroid/content/res/Configuration;->fontWeightAdjustment:I
33 Landroid/graphics/RuntimeShader;->setFloatUniform(Ljava/lang/String;F)V
33 Landroid/graphics/RuntimeShader;->setFloatUniform(Ljava/lang/String;FF)V
33 Landroid/graphics/RuntimeShader;->setFloatUniform(Ljava/lang/String;FFFF)V
33 Landroid/graphics/RuntimeShader;->setIntUniform(Ljava/lang/String;I)V
31 Landroid/graphics/text/PositionedGlyphs;->getFont(I)Landroid/graphics/fonts/Font;
31 Landroid/graphics/text/PositionedGlyphs;->glyphCount()I
31 Landroid/graphics/text/TextRunShaper;->shapeTextRun(Ljava/lang/CharSequence;IIIIFFZLandroid/graphics/Paint;)Landroid/graphics/text/PositionedGlyphs;
36 Landroid/nfc/NfcAdapter;->disable()Z
36 Landroid/nfc/NfcAdapter;->enable()Z
35 Landroid/nfc/NfcAdapter;->isReaderOptionEnabled()Z
35 Landroid/nfc/NfcAdapter;->isReaderOptionSupported()Z
33 Landroid/os/Parcel;->enforceNoDataAvail()V
33 Landroid/os/Process;->myProcessName()Ljava/lang/String;
34 Landroid/util/TypedValue;->deriveDimension(IFLandroid/util/DisplayMetrics;)F
31 Landroid/view/RoundedCorner;->getRadius()I
35 Landroid/view/ScrollFeedbackProvider;->createProvider(Landroid/view/View;)Landroid/view/ScrollFeedbackProvider;
35 Landroid/view/ScrollFeedbackProvider;->onScrollLimit(IIIZ)V
35 Landroid/view/ScrollFeedbackProvider;->onScrollProgress(IIII)V
34 Landroid/view/VelocityTracker;->getAxisVelocity(I)F
33 Landroid/view/View;->findOnBackInvokedDispatcher()Landroid/window/OnBackInvokedDispatcher;
35 Landroid/view/View;->setFrameContentVelocity(F)V
34 Landroid/view/ViewConfiguration;->getScaledMaximumFlingVelocity(III)I
34 Landroid/view/ViewConfiguration;->getScaledMinimumFlingVelocity(III)I
34 Landroid/view/WindowInsets${"$"}Type;->systemOverlays()I
31 Landroid/view/WindowInsets;->getRoundedCorner(I)Landroid/view/RoundedCorner;
32 Landroid/view/accessibility/AccessibilityNodeInfo${"$"}AccessibilityAction;->ACTION_DRAG_CANCEL:Landroid/view/accessibility/AccessibilityNodeInfo${"$"}AccessibilityAction;
32 Landroid/view/accessibility/AccessibilityNodeInfo${"$"}AccessibilityAction;->ACTION_DRAG_DROP:Landroid/view/accessibility/AccessibilityNodeInfo${"$"}AccessibilityAction;
32 Landroid/view/accessibility/AccessibilityNodeInfo${"$"}AccessibilityAction;->ACTION_DRAG_START:Landroid/view/accessibility/AccessibilityNodeInfo${"$"}AccessibilityAction;
34 Landroid/view/accessibility/AccessibilityNodeInfo${"$"}AccessibilityAction;->ACTION_SCROLL_IN_DIRECTION:Landroid/view/accessibility/AccessibilityNodeInfo${"$"}AccessibilityAction;
33 Landroid/view/accessibility/AccessibilityNodeInfo${"$"}AccessibilityAction;->ACTION_SHOW_TEXT_SUGGESTIONS:Landroid/view/accessibility/AccessibilityNodeInfo${"$"}AccessibilityAction;
34 Landroid/view/accessibility/AccessibilityNodeInfo;->getBoundsInWindow(Landroid/graphics/Rect;)V
36 Landroid/view/accessibility/AccessibilityNodeInfo;->getChecked()I
34 Landroid/view/accessibility/AccessibilityNodeInfo;->getContainerTitle()Ljava/lang/CharSequence;
36 Landroid/view/accessibility/AccessibilityNodeInfo;->getExpandedState()I
36 Landroid/view/accessibility/AccessibilityNodeInfo;->getSupplementalDescription()Ljava/lang/CharSequence;
33 Landroid/view/accessibility/AccessibilityNodeInfo;->getUniqueId()Ljava/lang/String;
34 Landroid/view/accessibility/AccessibilityNodeInfo;->isAccessibilityDataSensitive()Z
36 Landroid/view/accessibility/AccessibilityNodeInfo;->isFieldRequired()Z
33 Landroid/view/accessibility/AccessibilityNodeInfo;->isTextSelectable()Z
33 Landroid/widget/AbsListView;->isSelectedChildViewEnabled()Z
33 Landroid/widget/AbsListView;->setSelectedChildViewEnabled(Z)V
31 Landroid/widget/EdgeEffect;->getDistance()F
31 Landroid/widget/EdgeEffect;->onPullDistance(FF)F
34 Landroid/widget/TextView;->setLineHeight(IF)V
34 Landroid/window/BackEvent;->getProgress()F
34 Landroid/window/BackEvent;->getSwipeEdge()I
34 Landroid/window/BackEvent;->getTouchX()F
34 Landroid/window/BackEvent;->getTouchY()F
33 Landroid/window/OnBackInvokedDispatcher;->registerOnBackInvokedCallback(ILandroid/window/OnBackInvokedCallback;)V
33 Landroid/window/OnBackInvokedDispatcher;->unregisterOnBackInvokedCallback(Landroid/window/OnBackInvokedCallback;)V
"""
