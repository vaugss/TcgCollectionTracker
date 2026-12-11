package app.tcgcollectiontracker.feature.scan

import app.tcgcollectiontracker.feature.LimitDialog
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tcgcollectiontracker.BuildConfig
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.feature.scan.ScanViewModel.Side
import app.tcgcollectiontracker.feature.scan.ScanViewModel.Stage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ScanScreen(onBack: () -> Unit, vm: ScanViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val limit by vm.limit.collectAsStateWithLifecycle()
    LimitDialog(limit) { vm.limit.value = null }
    val context = LocalContext.current
    val resources = LocalResources.current
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    // The guide and the controls are laid out for an upright screen; the scanner stays upright
    // however the phone is held (a sideways card is still read), and so do its photos.
    DisposableEffect(Unit) {
        val activity = context.findActivity()
        val before = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { if (activity != null && before != null) activity.requestedOrientation = before }
    }

    // Cards scanned in continuous mode aren't in the collection until the review adds them:
    // leaving (or switching mode) asks first.
    var confirmLeave by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guarded(action: () -> Unit) {
        if (state.session.cards.isEmpty()) action() else confirmLeave = action
    }
    val leave = { guarded(onBack) }
    BackHandler(enabled = state.session.cards.isNotEmpty()) { leave() }

    when (val stage = state.stage) {
        is Stage.Camera -> CameraPermissionGate(leave) {
            CameraStage(state, stage.side, vm, onBack = leave, onMode = { m -> if (m != state.mode) guarded { vm.setMode(m) } })
        }
        is Stage.Recognizing -> RecognizingScreen(stage.front, leave)
        is Stage.SingleResult -> {
            ScanResultScreen(
                stage.front, stage.result,
                onPick = vm::selectSingle,
                onRetake = vm::retake,
                onSearch = { vm.startChange(ScanViewModel.SINGLE) },
                onBack = leave,
            )
            val card = stage.selected
            if (card != null && state.changing == null) {
                val needsReview = stage.result?.needsReview == true && card.printingId == stage.result.best?.card?.printingId
                if (state.mode == ScanMode.CONTINUOUS) {
                    ScanConfirmDialog(
                        front = stage.front,
                        back = null,
                        card = card,
                        alternatives = stage.alternatives,
                        needsReview = needsReview,
                        error = false,
                        onPick = vm::selectSingle,
                        onSearch = { vm.startChange(ScanViewModel.SINGLE) },
                        onDismiss = { vm.selectSingle(null) },
                        title = stringResource(R.string.scan_found_title),
                        note = { options ->
                            state.session.quantityOf(card, options)?.let { had ->
                                resources.getString(R.string.scan_already_scanned, had + options.quantity)
                            }
                        },
                        confirmButton = { options ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { vm.keep(options, finish = true) {} }) { Text(stringResource(R.string.scan_finish)) }
                                Button(onClick = {
                                    vm.keep(options, finish = false) { row ->
                                        toast(resources.getString(R.string.scan_in_list, row.card.printedName ?: row.card.name, row.options.quantity))
                                    }
                                }) { Text(stringResource(R.string.scan_continue)) }
                            }
                        },
                        dismissButton = { TextButton(onClick = vm::retake) { Text(stringResource(R.string.scan_discard)) } },
                    )
                } else {
                    ScanConfirmDialog(
                        front = stage.front,
                        back = stage.back,
                        card = card,
                        alternatives = stage.alternatives,
                        needsReview = needsReview,
                        error = stage.error,
                        onPick = vm::selectSingle,
                        onSearch = { vm.startChange(ScanViewModel.SINGLE) },
                        onDismiss = { vm.selectSingle(null) },
                        confirmButton = { options ->
                            Button(onClick = {
                                vm.addSingle(options) { added -> toast(resources.getString(R.string.scan_added_one, added.printedName ?: added.name)) }
                            }, enabled = !stage.saving) { Text(stringResource(R.string.add)) }
                        },
                    )
                }
            }
            if (state.changing == ScanViewModel.SINGLE) {
                val query by vm.query.collectAsStateWithLifecycle()
                val results by vm.searchResults.collectAsStateWithLifecycle()
                ChangeMatchSheet(
                    photo = stage.front,
                    candidates = stage.alternatives,
                    selectedId = card?.printingId,
                    query = query,
                    onQuery = { vm.query.value = it },
                    searchResults = results,
                    onPick = { vm.choose(ScanViewModel.SINGLE, it) },
                    onDismiss = vm::cancelChange,
                )
            }
        }
        is Stage.Review -> {
            ScanReviewScreen(
                stage,
                state.session,
                onOpen = vm::edit,
                onScanMore = vm::scanMore,
                onAddAll = {
                    vm.addSession { n ->
                        toast(resources.getString(R.string.scan_added, n))
                        onBack()
                    }
                },
                onBack = leave,
            )
            val row = state.editing?.let { id -> state.session.cards.firstOrNull { it.id == id } }
            if (row != null && state.changing == null) {
                // Keyed by row, so reopening another row starts from its own details.
                key(row.id) {
                    ScanConfirmDialog(
                        front = row.photo,
                        back = null,
                        card = row.card,
                        alternatives = row.candidates,
                        needsReview = false,
                        error = false,
                        onPick = { vm.choose(row.id, it) },
                        onSearch = { vm.startChange(row.id) },
                        onDismiss = { vm.edit(null) },
                        title = stringResource(R.string.edit_card),
                        initialOptions = row.options,
                        note = { options ->
                            state.session.cards.firstOrNull { it.id != row.id && it.key == SessionKey(row.card.printingId, options.language, options.condition, options.finish) }
                                ?.let { resources.getString(R.string.scan_will_merge, it.options.quantity + options.quantity) }
                        },
                        confirmButton = { options -> Button(onClick = { vm.saveEdit(row.id, options) }) { Text(stringResource(R.string.save)) } },
                        dismissButton = {
                            TextButton(onClick = { vm.removeFromSession(row.id) }) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
                        },
                    )
                }
            }
            val changingRow = state.changing?.takeIf { it != ScanViewModel.SINGLE }?.let { id -> state.session.cards.firstOrNull { it.id == id } }
            if (changingRow != null) {
                val query by vm.query.collectAsStateWithLifecycle()
                val results by vm.searchResults.collectAsStateWithLifecycle()
                ChangeMatchSheet(
                    photo = changingRow.photo,
                    candidates = changingRow.candidates,
                    selectedId = changingRow.card.printingId,
                    query = query,
                    onQuery = { vm.query.value = it },
                    searchResults = results,
                    onPick = { vm.choose(changingRow.id, it) },
                    onDismiss = vm::cancelChange,
                )
            }
        }
    }

    confirmLeave?.let { action ->
        val n = state.session.totalCards
        AlertDialog(
            onDismissRequest = { confirmLeave = null },
            title = { Text(stringResource(R.string.scan_leave_title)) },
            text = { Text(pluralStringResource(R.plurals.scan_leave_text, n, n)) },
            confirmButton = {
                TextButton(onClick = { confirmLeave = null; action() }) { Text(stringResource(R.string.scan_discard), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Asks for the camera, explaining why first; offers the system settings once the user declined twice. */
@Composable
private fun CameraPermissionGate(onBack: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var hasPermission by remember { mutableStateOf(granted()) }
    var denials by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        hasPermission = ok
        if (!ok) denials++
    }
    if (hasPermission) { content(); return }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Default.CameraAlt, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.camera_rationale_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.camera_rationale_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            if (denials >= 2) {
                Button(onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    )
                }) { Text(stringResource(R.string.open_settings)) }
            } else {
                Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text(stringResource(R.string.allow_camera)) }
            }
            TextButton(onClick = onBack) { Text(stringResource(R.string.cancel)) }
        }
    }
    // Coming back from the settings screen: check again.
    LaunchedEffect(Unit) { hasPermission = granted() }
}

@Composable
private fun CameraStage(state: ScanViewModel.UiState, side: Side, vm: ScanViewModel, onBack: () -> Unit, onMode: (ScanMode) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var busy by remember { mutableStateOf(false) }
    val aspect = ScanGeometry.CARD_ASPECT

    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            val ratio = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .build()
            previewResolutionSelector = ratio
            imageCaptureResolutionSelector = ratio
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
            // By default the controller turns photos to how the phone is held (motion sensor), not
            // to the screen. Held flat over a table, or turned while the screen stays upright,
            // the photo came out sideways to the preview, so the guide's crop took the wrong part
            // of it. Photos now match the screen, so the guide always lines up.
            isAutoRotationEnabled = false
        }
    }
    DisposableEffect(lifecycleOwner) {
        controller.bindToLifecycle(lifecycleOwner)
        onDispose { controller.unbind() }
    }

    fun deliver(full: Bitmap, fromCamera: Boolean) {
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                val vw = viewSize.width.toFloat(); val vh = viewSize.height.toFloat()
                // A photo turned the other way than the preview can't be cropped to the guide; then
                // the card is looked for in the whole photo.
                if (fromCamera && viewSize != IntSize.Zero && ScanGeometry.sameOrientation(full.width, full.height, vw, vh)) {
                    val guide = ScanGeometry.guideBox(vw, vh, aspect)
                    val inner = ScanGeometry.viewToImage(guide, vw, vh, full.width, full.height)
                    // A little more than the guide, so the card's edges are in the photo even
                    // when it is held slightly off; then the card is found and straightened.
                    val outer = ScanGeometry.viewToImage(ScanGeometry.expand(guide, GUIDE_MARGIN), vw, vh, full.width, full.height)
                    val shot = ScanBitmaps.crop(full, outer)
                    ScanBitmaps.limit(ScanBitmaps.straighten(shot, inner.offset(-outer.left, -outer.top)))
                } else {
                    ScanBitmaps.limit(ScanBitmaps.straighten(full, null))
                }
            }
            busy = false
            vm.onCaptured(result)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { ScanBitmaps.decode(context, uri) }
            if (bmp == null) busy = false else deliver(bmp, fromCamera = false)
        }
    }

    fun capture() {
        if (busy) return
        busy = true
        controller.takePicture(
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val bmp = try { ScanBitmaps.upright(image) } finally { image.close() }
                    deliver(bmp, fromCamera = true)
                }
                override fun onError(exception: ImageCaptureException) { busy = false }
            },
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    this.controller = controller
                }
            },
            modifier = Modifier.fillMaxSize().onSizeChanged { viewSize = it },
        )
        GuideOverlay(aspect)

        // Top: back and mode.
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = Color.White) }
                Spacer(Modifier.weight(1f))
                SingleChoiceSegmentedButtonRow {
                    val modes = ScanMode.entries
                    modes.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = state.mode == m,
                            onClick = { onMode(m) },
                            shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                        ) { Text(stringResource(if (m == ScanMode.SINGLE) R.string.scan_single else R.string.scan_continuous)) }
                    }
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(48.dp))
            }
            if (state.mode == ScanMode.CONTINUOUS) {
                val n = state.session.totalCards
                Text(
                    pluralStringResource(R.plurals.scan_session_count, n, n),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)
                        .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }

        // Bottom: hint, shutter, skip / gallery.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val hint = when {
                state.mode == ScanMode.CONTINUOUS -> R.string.scan_hint_next
                side == Side.FRONT -> R.string.scan_hint_front
                else -> R.string.scan_hint_back
            }
            Text(
                stringResource(hint),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(96.dp), contentAlignment = Alignment.Center) {
                    if (BuildConfig.DEBUG) {
                        // Debug builds can feed the scanner from the gallery (no physical camera needed).
                        IconButton(onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }) { Icon(Icons.Default.PhotoLibrary, stringResource(R.string.scan_from_gallery), tint = Color.White) }
                    }
                }
                val shutterLabel = stringResource(R.string.scan_take_photo)
                Box(
                    Modifier.size(76.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(6.dp)
                        .clip(CircleShape).background(if (busy) Color.Gray else Color.White)
                        .clickable(enabled = !busy, onClickLabel = shutterLabel, role = Role.Button, onClick = ::capture)
                        .semantics { contentDescription = shutterLabel },
                )
                Box(Modifier.width(96.dp), contentAlignment = Alignment.Center) {
                    if (state.mode == ScanMode.SINGLE && side == Side.BACK) {
                        TextButton(onClick = vm::skipBack) { Text(stringResource(R.string.skip), color = Color.White) }
                    } else if (state.mode == ScanMode.CONTINUOUS && state.session.cards.isNotEmpty()) {
                        Button(onClick = vm::finish, enabled = !busy) { Text(stringResource(R.string.scan_finish)) }
                    }
                }
            }
        }
        if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
    }
}

/** Dims everything but the guide. */
@Composable
private fun GuideOverlay(aspect: Float) {
    Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val g = ScanGeometry.guideBox(size.width, size.height, aspect)
        val topLeft = Offset(g.left, g.top)
        val guideSize = Size(g.width, g.height)
        val radius = CornerRadius(12.dp.toPx())
        drawRect(Color.Black.copy(alpha = 0.55f))
        drawRoundRect(Color.Transparent, topLeft, guideSize, radius, blendMode = BlendMode.Clear)
        drawRoundRect(Color.White, topLeft, guideSize, radius, style = Stroke(3.dp.toPx()))
    }
}

/** How much wider than the guide (each side, as a share of the guide) a single-card shot is taken. */
private const val GUIDE_MARGIN = 0.12f

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
