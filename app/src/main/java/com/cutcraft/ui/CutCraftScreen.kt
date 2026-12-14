package com.cutcraft.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cutcraft.R
import com.cutcraft.billing.BillingProManager
import com.cutcraft.billing.InterstitialAdManager
import com.cutcraft.billing.RewardedAdManager
import com.cutcraft.export.BackgroundStyle
import com.cutcraft.export.CutoutExporter
import com.cutcraft.export.CutoutRenderer
import com.cutcraft.export.CutoutStyleOptions
import com.cutcraft.export.ExportFormat
import com.cutcraft.segmentation.BrushStroke
import com.cutcraft.segmentation.DemoSampleGenerator
import com.cutcraft.segmentation.ImageLoader
import com.cutcraft.segmentation.MaskBounds
import com.cutcraft.segmentation.MaskRefineParams
import com.cutcraft.segmentation.MobileSamEngine
import com.cutcraft.segmentation.OfflineBackgroundSegmenter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class EditSnapshot(
    val promptPoints: List<MobileSamEngine.PromptPoint>,
    val brushStrokes: List<BrushStroke>,
    val refineParams: MaskRefineParams
)

@Composable
fun CutCraftScreen(
    incomingImageUri: Uri?,
    onIncomingImageConsumed: () -> Unit,
    onRequestPickGallery: () -> Unit,
    onRequestTakePhoto: () -> Unit,
    billingManager: BillingProManager,
    adManager: RewardedAdManager,
    interstitialManager: InterstitialAdManager
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiPrefs = remember { context.getSharedPreferences("cutcraft_ui", Context.MODE_PRIVATE) }

    val segmenter = remember { OfflineBackgroundSegmenter(context.applicationContext) }
    DisposableEffect(Unit) {
        onDispose { segmenter.close() }
    }

    val proState by billingManager.state.collectAsState()
    val isAdLoading by adManager.isLoading.collectAsState()

    var showOnboarding by remember {
        mutableStateOf(!uiPrefs.getBoolean("has_seen_onboarding", false))
    }

    fun dismissOnboarding() {
        showOnboarding = false
        uiPrefs.edit().putBoolean("has_seen_onboarding", true).apply()
    }

    // Image & segmentation state
    var fullBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var rawLogits by remember { mutableStateOf<MobileSamEngine.RawMaskLogits?>(null) }
    var renderedPreview by remember { mutableStateOf<Bitmap?>(null) }
    var previewTrimBounds by remember { mutableStateOf<MaskBounds?>(null) }

    var promptPoints by remember { mutableStateOf<List<MobileSamEngine.PromptPoint>>(emptyList()) }
    var brushStrokes by remember { mutableStateOf<List<BrushStroke>>(emptyList()) }
    var refineParams by remember { mutableStateOf(MaskRefineParams()) }
    var styleOptions by remember { mutableStateOf(CutoutStyleOptions()) }
    var undoStack by remember { mutableStateOf<List<EditSnapshot>>(emptyList()) }

    // UI controls state
    var activeTool by remember { mutableStateOf(StudioTool.AI_KEEP) }
    var brushRadiusNorm by remember { mutableFloatStateOf(0.045f) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showOriginalPeek by remember { mutableStateOf(false) }

    var isBusy by remember { mutableStateOf(false) }
    var busyMessage by remember { mutableStateOf<String?>(null) }

    var showExportSheet by remember { mutableStateOf(false) }
    var selectedExportFormat by remember { mutableStateOf(ExportFormat.PNG_STANDARD) }
    var isExporting by remember { mutableStateOf(false) }

    var showProSheet by remember { mutableStateOf(false) }
    var proSheetReason by remember { mutableStateOf<String?>(null) }

    // Surface billing messages in snackbar
    LaunchedEffect(proState.lastMessage) {
        val msg = proState.lastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        billingManager.clearMessage()
    }

    fun pushUndoSnapshot() {
        val snap = EditSnapshot(promptPoints, brushStrokes, refineParams)
        undoStack = (undoStack + snap).takeLast(18)
    }

    fun runDecodeForPrompts(targetPrompts: List<MobileSamEngine.PromptPoint>) {
        val src = fullBitmap ?: return
        if (targetPrompts.isEmpty()) {
            rawLogits = null
            renderedPreview = null
            previewTrimBounds = null
            return
        }
        scope.launch {
            isBusy = true
            busyMessage = context.getString(R.string.status_refining)
            val result = withContext(Dispatchers.Default) {
                segmenter.decodeWithPrompts(src, targetPrompts)
            }
            isBusy = false
            busyMessage = null
            result.onSuccess { logits ->
                rawLogits = logits
            }.onFailure { err ->
                snackbarHostState.showSnackbar(
                    context.getString(R.string.error_ai_failed, err.localizedMessage ?: "unknown")
                )
            }
        }
    }

    fun loadBitmapIntoEditor(loaded: Bitmap) {
        scope.launch {
            isBusy = true
            busyMessage = context.getString(R.string.status_encoding)
            val prev = withContext(Dispatchers.Default) {
                ImageLoader.createPreviewCopy(loaded)
            }

            // Reset editor state for the new image
            fullBitmap = loaded
            previewBitmap = prev
            rawLogits = null
            renderedPreview = null
            previewTrimBounds = null
            promptPoints = emptyList()
            brushStrokes = emptyList()
            refineParams = MaskRefineParams()
            styleOptions = CutoutStyleOptions()
            undoStack = emptyList()
            showOriginalPeek = false
            activeTool = StudioTool.AI_KEEP

            // Encode + auto-select main subject in one smooth offline pass
            val autoRes = withContext(Dispatchers.Default) {
                segmenter.autoSelectMainSubject(loaded)
            }
            isBusy = false
            busyMessage = null

            autoRes.onSuccess { (autoPts, logits) ->
                promptPoints = autoPts
                rawLogits = logits
            }.onFailure { err ->
                snackbarHostState.showSnackbar(
                    context.getString(R.string.error_ai_failed, err.localizedMessage ?: "unknown")
                )
            }
        }
    }

    fun loadImageFromUri(uri: Uri) {
        scope.launch {
            isBusy = true
            busyMessage = context.getString(R.string.status_encoding)
            val loaded = withContext(Dispatchers.IO) {
                ImageLoader.loadFromUri(context, uri)
            }
            if (loaded == null) {
                isBusy = false
                busyMessage = null
                snackbarHostState.showSnackbar(context.getString(R.string.error_load_image))
                return@launch
            }
            loadBitmapIntoEditor(loaded)
        }
    }

    fun loadDemoSample() {
        dismissOnboarding()
        scope.launch {
            val sample = withContext(Dispatchers.Default) {
                DemoSampleGenerator.createStudioCameraSample()
            }
            loadBitmapIntoEditor(sample)
        }
    }

    // Consume any picked / captured / shared image URI
    LaunchedEffect(incomingImageUri) {
        val uri = incomingImageUri ?: return@LaunchedEffect
        onIncomingImageConsumed()
        loadImageFromUri(uri)
    }

    // Live preview renderer (runs in milliseconds whenever mask/edges/style update)
    LaunchedEffect(previewBitmap, rawLogits, refineParams, brushStrokes, styleOptions) {
        val prev = previewBitmap ?: return@LaunchedEffect
        val logits = rawLogits ?: run {
            renderedPreview = null
            previewTrimBounds = null
            return@LaunchedEffect
        }
        val rendered = withContext(Dispatchers.Default) {
            // Keep preview un-trimmed so tap coordinates match original photo 1:1
            CutoutRenderer.render(
                sourceBitmap = prev,
                rawLogits = logits,
                refineParams = refineParams,
                brushStrokes = brushStrokes,
                style = styleOptions.copy(autoTrim = false)
            )
        }
        renderedPreview = rendered.bitmap
        previewTrimBounds = rendered.alphaMask.computeTightBounds(threshold = 16)
    }

    fun executeExport(format: ExportFormat, shareAfterSave: Boolean) {
        val src = fullBitmap ?: return
        val logits = rawLogits ?: return

        val needsPro = format.requiresPro || styleOptions.usesProStyling
        if (needsPro && !proState.isPro) {
            proSheetReason = if (format.requiresPro) {
                val fmtName = when (format) {
                    ExportFormat.PNG_ULTRA_HD -> context.getString(R.string.fmt_png_hd_title)
                    ExportFormat.WEBP_LOSSLESS -> context.getString(R.string.fmt_webp_title)
                    ExportFormat.SVG_EDITABLE_MASK -> context.getString(R.string.fmt_svg_mask_title)
                    ExportFormat.SVG_VECTOR_LAYERS -> context.getString(R.string.fmt_svg_layers_title)
                    ExportFormat.SVG_SILHOUETTE -> context.getString(R.string.fmt_svg_silhouette_title)
                    else -> "Pro"
                }
                context.getString(R.string.pro_reason_format, fmtName)
            } else {
                context.getString(R.string.pro_reason_style)
            }
            showProSheet = true
            return
        }

        scope.launch {
            isExporting = true
            val res = withContext(Dispatchers.Default) {
                CutoutExporter.exportToDeviceAndOptionallyShare(
                    context = context,
                    sourceBitmap = src,
                    rawLogits = logits,
                    refineParams = refineParams,
                    brushStrokes = brushStrokes,
                    style = styleOptions,
                    format = format,
                    shareAfterSave = shareAfterSave
                )
            }
            isExporting = false
            res.onSuccess { outcome ->
                showExportSheet = false
                if (!shareAfterSave && !proState.isPro && activity != null) {
                    interstitialManager.showIfEligible(activity = activity, isPro = false)
                }
                snackbarHostState.showSnackbar(
                    context.getString(
                        R.string.status_export_saved,
                        outcome.savedLocationHint,
                        outcome.width,
                        outcome.height
                    )
                )
            }.onFailure { err ->
                snackbarHostState.showSnackbar(
                    context.getString(R.string.error_export_failed, err.localizedMessage ?: "error")
                )
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = { AdaptiveBannerAd(isPro = proState.isPro) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        val currentPreview = previewBitmap
        if (currentPreview == null) {
            HomeLandingView(
                isPro = proState.isPro,
                isLoading = isBusy,
                loadingText = busyMessage,
                onPickGallery = onRequestPickGallery,
                onTakePhoto = onRequestTakePhoto,
                onTryDemo = { loadDemoSample() },
                onShowHelp = { showOnboarding = true },
                onOpenPro = {
                    proSheetReason = null
                    showProSheet = true
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Top Studio Action Bar
                StudioTopBar(
                    canUndo = undoStack.isNotEmpty(),
                    showOriginalPeek = showOriginalPeek,
                    isPro = proState.isPro,
                    hasMask = rawLogits != null,
                    onNewPhoto = onRequestPickGallery,
                    onUndo = {
                        val last = undoStack.lastOrNull() ?: return@StudioTopBar
                        undoStack = undoStack.dropLast(1)
                        val promptsChanged = last.promptPoints != promptPoints
                        promptPoints = last.promptPoints
                        brushStrokes = last.brushStrokes
                        refineParams = last.refineParams
                        if (promptsChanged) {
                            runDecodeForPrompts(last.promptPoints)
                        }
                    },
                    onTogglePeek = { showOriginalPeek = !showOriginalPeek },
                    onProClick = {
                        proSheetReason = null
                        showProSheet = true
                    },
                    onExportClick = { showExportSheet = true }
                )

                // Interactive Canvas Area
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xFF0F172A))
                ) {
                    CutoutCanvas(
                        originalPreview = currentPreview,
                        cutoutPreview = renderedPreview,
                        showOriginalPeek = showOriginalPeek,
                        activeTool = activeTool,
                        brushRadiusNorm = brushRadiusNorm,
                        promptPoints = promptPoints,
                        trimBounds = previewTrimBounds,
                        showTrimBox = styleOptions.autoTrim,
                        onAiStrokeCompleted = { strokePts, isPos ->
                            val newPrompts = MobileSamEngine.promptsFromSwipeStroke(strokePts, isPos)
                            if (newPrompts.isNotEmpty()) {
                                pushUndoSnapshot()
                                val updated = promptPoints + newPrompts
                                promptPoints = updated
                                runDecodeForPrompts(updated)
                            }
                        },
                        onBrushStrokeCompleted = { pts, isRestore ->
                            pushUndoSnapshot()
                            brushStrokes = brushStrokes + BrushStroke(
                                points = pts,
                                radiusNorm = brushRadiusNorm,
                                isRestore = isRestore
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Subtle status pill on top of canvas
                    if (isBusy) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color(0xDD0F172A),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = busyMessage ?: stringResource(R.string.status_refining),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xBB0F172A),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.status_hint_tap),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFCBD5E1),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // Bottom Studio Control Dock
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        TabRow(
                            selectedTabIndex = selectedTab,
                            containerColor = Color.Transparent
                        ) {
                            Tab(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                text = { Text(stringResource(R.string.tab_select)) },
                                icon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp)) }
                            )
                            Tab(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                text = { Text(stringResource(R.string.tab_edges)) },
                                icon = { Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp)) }
                            )
                            Tab(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                text = { Text(stringResource(R.string.tab_style)) },
                                icon = { Icon(Icons.Rounded.Palette, contentDescription = null, modifier = Modifier.size(18.dp)) }
                            )
                        }

                        when (selectedTab) {
                            0 -> SelectToolsPanel(
                                activeTool = activeTool,
                                brushRadiusNorm = brushRadiusNorm,
                                onSelectTool = { activeTool = it },
                                onBrushRadiusChange = { brushRadiusNorm = it },
                                onAutoSubject = {
                                    val src = fullBitmap ?: return@SelectToolsPanel
                                    pushUndoSnapshot()
                                    scope.launch {
                                        isBusy = true
                                        busyMessage = context.getString(R.string.status_refining)
                                        val res = withContext(Dispatchers.Default) {
                                            segmenter.autoSelectMainSubject(src)
                                        }
                                        isBusy = false
                                        busyMessage = null
                                        res.onSuccess { (pts, logits) ->
                                            promptPoints = pts
                                            brushStrokes = emptyList()
                                            refineParams = refineParams.copy(inverted = false)
                                            rawLogits = logits
                                        }
                                    }
                                },
                                onInvert = {
                                    pushUndoSnapshot()
                                    refineParams = refineParams.copy(inverted = !refineParams.inverted)
                                },
                                onReset = {
                                    pushUndoSnapshot()
                                    promptPoints = emptyList()
                                    brushStrokes = emptyList()
                                    refineParams = MaskRefineParams()
                                    rawLogits = null
                                    renderedPreview = null
                                }
                            )

                            1 -> EdgesPanel(
                                refineParams = refineParams,
                                autoTrim = styleOptions.autoTrim,
                                onEdgeShiftChange = { refineParams = refineParams.copy(edgeShift = it) },
                                onFeatherChange = { refineParams = refineParams.copy(feather = it) },
                                onAutoTrimChange = { styleOptions = styleOptions.copy(autoTrim = it) }
                            )

                            2 -> StylePanel(
                                styleOptions = styleOptions,
                                isPro = proState.isPro,
                                onStyleChange = { styleOptions = it }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showExportSheet) {
        ExportSheet(
            selectedFormat = selectedExportFormat,
            styleOptions = styleOptions,
            isPro = proState.isPro,
            isExporting = isExporting,
            onSelectFormat = { selectedExportFormat = it },
            onAutoTrimChange = { styleOptions = styleOptions.copy(autoTrim = it) },
            onSvgColorsChange = { styleOptions = styleOptions.copy(svgColorLayers = it) },
            onSaveClick = { executeExport(selectedExportFormat, shareAfterSave = false) },
            onSaveAndShareClick = { executeExport(selectedExportFormat, shareAfterSave = true) },
            onDismiss = { showExportSheet = false }
        )
    }

    if (showOnboarding) {
        OnboardingDialog(
            onTryDemoSample = { loadDemoSample() },
            onDismiss = { dismissOnboarding() }
        )
    }

    if (showProSheet) {
        ProUpgradeSheet(
            proState = proState,
            isAdLoading = isAdLoading,
            reasonText = proSheetReason,
            onWatchRewardedAdClick = {
                val act = activity ?: return@ProUpgradeSheet
                adManager.showRewardedAd(
                    activity = act,
                    onRewardEarned = {
                        billingManager.grant24HourFreePass(
                            context.getString(R.string.pro_pass_granted)
                        )
                        showProSheet = false
                    },
                    onUnavailable = { reason ->
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.pro_ad_unavailable, reason)
                            )
                        }
                    }
                )
            },
            onPurchaseClick = {
                val act = activity ?: return@ProUpgradeSheet
                billingManager.launchPurchaseFlow(act)
            },
            onRestoreClick = { billingManager.restorePurchases(silent = false) },
            onDebugTogglePro = { billingManager.setDebugProOverride(it) },
            onDismiss = { showProSheet = false }
        )
    }
}

@Composable
private fun HomeLandingView(
    isPro: Boolean,
    isLoading: Boolean,
    loadingText: String?,
    onPickGallery: () -> Unit,
    onTakePhoto: () -> Unit,
    onTryDemo: () -> Unit,
    onShowHelp: () -> Unit,
    onOpenPro: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0B1120), Color(0xFF0F172A), Color(0xFF0B1120))
                )
            )
            .padding(24.dp)
    ) {
        // Top header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = onShowHelp) {
                    Icon(
                        imageVector = Icons.Rounded.HelpOutline,
                        contentDescription = stringResource(R.string.action_help),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    onClick = onOpenPro,
                    shape = RoundedCornerShape(20.dp),
                    color = if (isPro) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WorkspacePremium,
                            contentDescription = null,
                            tint = if (isPro) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isPro) stringResource(R.string.badge_pro_active) else stringResource(R.string.badge_pro),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Center Hero
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.home_badge_offline),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Text(
                text = stringResource(R.string.home_headline),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )

            Text(
                text = stringResource(R.string.home_subheadline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FeaturePill(stringResource(R.string.home_pill_png))
                FeaturePill(stringResource(R.string.home_pill_svg))
                FeaturePill(stringResource(R.string.home_pill_private))
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (isLoading) {
                CircularProgressIndicator()
                Text(
                    text = loadingText ?: stringResource(R.string.status_encoding),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Button(
                    onClick = onPickGallery,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.action_pick_gallery),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = onTakePhoto,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.action_take_photo),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                TextButton(onClick = onTryDemo) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_try_demo),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun FeaturePill(text: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun StudioTopBar(
    canUndo: Boolean,
    showOriginalPeek: Boolean,
    isPro: Boolean,
    hasMask: Boolean,
    onNewPhoto: () -> Unit,
    onUndo: () -> Unit,
    onTogglePeek: () -> Unit,
    onProClick: () -> Unit,
    onExportClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onNewPhoto) {
                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = stringResource(R.string.action_new_photo))
            }
            IconButton(onClick = onUndo, enabled = canUndo) {
                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = stringResource(R.string.action_undo))
            }
            IconButton(onClick = onTogglePeek) {
                Icon(
                    imageVector = Icons.Rounded.Visibility,
                    contentDescription = stringResource(R.string.action_compare),
                    tint = if (showOriginalPeek) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                onClick = onProClick,
                shape = RoundedCornerShape(14.dp),
                color = if (isPro) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
            ) {
                Text(
                    text = if (isPro) stringResource(R.string.badge_pro_active) else stringResource(R.string.badge_pro),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            Button(
                onClick = onExportClick,
                enabled = hasMask,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_export),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun SelectToolsPanel(
    activeTool: StudioTool,
    brushRadiusNorm: Float,
    onSelectTool: (StudioTool) -> Unit,
    onBrushRadiusChange: (Float) -> Unit,
    onAutoSubject: () -> Unit,
    onInvert: () -> Unit,
    onReset: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToolChip(
                label = stringResource(R.string.tool_ai_keep),
                icon = Icons.Rounded.AutoAwesome,
                selected = activeTool == StudioTool.AI_KEEP,
                onClick = { onSelectTool(StudioTool.AI_KEEP) }
            )
            ToolChip(
                label = stringResource(R.string.tool_ai_remove),
                icon = Icons.Rounded.RemoveCircleOutline,
                selected = activeTool == StudioTool.AI_REMOVE,
                onClick = { onSelectTool(StudioTool.AI_REMOVE) }
            )
            ToolChip(
                label = stringResource(R.string.tool_brush_restore),
                icon = Icons.Rounded.Brush,
                selected = activeTool == StudioTool.BRUSH_RESTORE,
                onClick = { onSelectTool(StudioTool.BRUSH_RESTORE) }
            )
            ToolChip(
                label = stringResource(R.string.tool_brush_erase),
                icon = Icons.Rounded.CleaningServices,
                selected = activeTool == StudioTool.BRUSH_ERASE,
                onClick = { onSelectTool(StudioTool.BRUSH_ERASE) }
            )
        }

        if (activeTool == StudioTool.BRUSH_RESTORE || activeTool == StudioTool.BRUSH_ERASE) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.label_brush_size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = brushRadiusNorm,
                    onValueChange = onBrushRadiusChange,
                    valueRange = 0.015f..0.11f,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onAutoSubject,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.action_auto_subject), style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = onInvert,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Flip, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.action_invert), style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = onReset,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun ToolChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) }
    )
}

@Composable
private fun EdgesPanel(
    refineParams: MaskRefineParams,
    autoTrim: Boolean,
    onEdgeShiftChange: (Float) -> Unit,
    onFeatherChange: (Float) -> Unit,
    onAutoTrimChange: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = stringResource(R.string.label_edge_shift),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = refineParams.edgeShift,
            onValueChange = onEdgeShiftChange,
            valueRange = -1f..1f
        )

        Text(
            text = stringResource(R.string.label_edge_feather),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = refineParams.feather,
            onValueChange = onFeatherChange,
            valueRange = 0f..1f
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.label_auto_trim),
                style = MaterialTheme.typography.labelLarge
            )
            Switch(checked = autoTrim, onCheckedChange = onAutoTrimChange)
        }
    }
}

@Composable
private fun StylePanel(
    styleOptions: CutoutStyleOptions,
    isPro: Boolean,
    onStyleChange: (CutoutStyleOptions) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.label_background),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = styleOptions.backgroundStyle == BackgroundStyle.TRANSPARENT,
                onClick = { onStyleChange(styleOptions.copy(backgroundStyle = BackgroundStyle.TRANSPARENT)) },
                label = { Text(stringResource(R.string.bg_transparent)) }
            )
            FilterChip(
                selected = styleOptions.backgroundStyle == BackgroundStyle.SOLID_WHITE,
                onClick = { onStyleChange(styleOptions.copy(backgroundStyle = BackgroundStyle.SOLID_WHITE)) },
                label = { Text(stringResource(R.string.bg_white)) }
            )
            FilterChip(
                selected = styleOptions.backgroundStyle == BackgroundStyle.SOLID_CUSTOM && styleOptions.solidBgColor == 0xFF0F172A.toInt(),
                onClick = {
                    onStyleChange(
                        styleOptions.copy(
                            backgroundStyle = BackgroundStyle.SOLID_CUSTOM,
                            solidBgColor = 0xFF0F172A.toInt()
                        )
                    )
                },
                label = { Text(stringResource(R.string.bg_dark) + if (!isPro) " ★" else "") }
            )
            FilterChip(
                selected = styleOptions.backgroundStyle == BackgroundStyle.SOLID_CUSTOM && styleOptions.solidBgColor == 0xFF0284C7.toInt(),
                onClick = {
                    onStyleChange(
                        styleOptions.copy(
                            backgroundStyle = BackgroundStyle.SOLID_CUSTOM,
                            solidBgColor = 0xFF0284C7.toInt()
                        )
                    )
                },
                label = { Text(stringResource(R.string.bg_blue) + if (!isPro) " ★" else "") }
            )
            FilterChip(
                selected = styleOptions.backgroundStyle == BackgroundStyle.GRADIENT_STUDIO,
                onClick = { onStyleChange(styleOptions.copy(backgroundStyle = BackgroundStyle.GRADIENT_STUDIO)) },
                label = { Text(stringResource(R.string.bg_gradient) + if (!isPro) " ★" else "") }
            )
        }

        Text(
            text = stringResource(R.string.label_sticker_outline) + if (!isPro) " ★ PRO" else "",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                0f to stringResource(R.string.outline_none),
                0.012f to stringResource(R.string.outline_thin),
                0.022f to stringResource(R.string.outline_medium),
                0.036f to stringResource(R.string.outline_thick)
            ).forEach { (fraction, label) ->
                FilterChip(
                    selected = styleOptions.stickerOutlineFraction == fraction,
                    onClick = { onStyleChange(styleOptions.copy(stickerOutlineFraction = fraction)) },
                    label = { Text(label) }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.label_drop_shadow) + if (!isPro) " ★ PRO" else "",
                style = MaterialTheme.typography.labelLarge
            )
            Switch(
                checked = styleOptions.dropShadowEnabled,
                onCheckedChange = { onStyleChange(styleOptions.copy(dropShadowEnabled = it)) }
            )
        }
    }
}
