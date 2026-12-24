package ru.sostavscan.rf.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.YuvImage
import android.graphics.ImageFormat
import android.graphics.Matrix
import java.io.ByteArrayOutputStream
import android.os.SystemClock
import android.util.Size as CameraSize
import android.annotation.SuppressLint
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import ru.sostavscan.rf.data.Additive
import ru.sostavscan.rf.data.ControlProfile
import ru.sostavscan.rf.data.FoundIngredient
import ru.sostavscan.rf.data.IngredientMatcher
import ru.sostavscan.rf.data.MatchStatus
import ru.sostavscan.rf.data.NormalizedBox
import ru.sostavscan.rf.ocr.OfflineRussianOcr
import ru.sostavscan.rf.ocr.MIN_OCR_WORD_CONFIDENCE
import ru.sostavscan.rf.ocr.extractLatinECodeText
import ru.sostavscan.rf.ocr.mergeOcrText
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@SuppressLint("UnsafeOptInUsageError") // The CameraX marker is accepted at the frame processor and its analyzer call site.
@Composable
fun CameraScanner(
    hasPermission: Boolean,
    profile: ControlProfile,
    additives: List<Additive>,
    onScan: (String, List<FoundIngredient>) -> Unit,
    onCameraReady: (Camera?) -> Unit,
    onPreviewReady: (PreviewView?) -> Unit,
    onOcrConfidence: (Int) -> Unit,
    frozenBitmap: Bitmap?,
    isFrozen: Boolean,
    highContrast: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val matcher = remember(additives) { IngredientMatcher(additives) }
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val russianOcr = remember(context) { OfflineRussianOcr(context) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val paused = remember { AtomicBoolean(isFrozen) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    val cameraProviderRef = remember { AtomicReference<ProcessCameraProvider?>(null) }
    val disposed = remember { AtomicBoolean(false) }

    LaunchedEffect(isFrozen) { paused.set(isFrozen) }

    DisposableEffect(Unit) {
        disposed.set(false)
        onDispose {
            disposed.set(true)
            runCatching { cameraProviderRef.get()?.unbindAll() }
            runCatching { recognizer.close() }
            runCatching { russianOcr.close() }
            executor.shutdown()
            boundCamera = null
            onCameraReady(null)
            onPreviewReady(null)
        }
    }

    Box(modifier = modifier.background(Color(0xFF11161B))) {
        if (isFrozen && frozenBitmap != null) {
            Image(
                bitmap = frozenBitmap.asImageBitmap(),
                contentDescription = "Замороженный кадр этикетки",
                modifier = Modifier.fillMaxSize()
            )
        } else if (hasPermission) {
            AndroidView(
                modifier = Modifier.fillMaxSize().pointerInput(previewView, boundCamera) {
                    detectTapGestures { tap ->
                        val view = previewView
                        val activeCamera = boundCamera
                        if (view != null && activeCamera != null) {
                            val point = view.meteringPointFactory.createPoint(tap.x, tap.y)
                            val action = androidx.camera.core.FocusMeteringAction.Builder(point)
                                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                .build()
                            activeCamera.cameraControl.startFocusAndMetering(action)
                        }
                    }
                },
                factory = { ctx ->
                    PreviewView(ctx).also { view ->
                        view.scaleType = PreviewView.ScaleType.FILL_CENTER
                        view.implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                        previewView = view
                        onPreviewReady(view)
                    }
                },
                update = { view ->
                    previewView = view
                    onPreviewReady(view)
                }
            )
            LaunchedEffect(previewView, lifecycleOwner, hasPermission, profile, highContrast) {
                val view = previewView ?: return@LaunchedEffect
                val providerFuture = ProcessCameraProvider.getInstance(context)
                providerFuture.addListener({
                    if (disposed.get()) return@addListener
                    runCatching {
                        if (disposed.get()) return@runCatching
                        val provider = providerFuture.get()
                        cameraProviderRef.set(provider)
                        provider.unbindAll()
                        val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                        @Suppress("DEPRECATION")
                        val analysis = ImageAnalysis.Builder()
                            .setTargetResolution(CameraSize(1280, 720))
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                        // OCR is expensive: do not run it on every preview frame.
                        // The live preview remains smooth while analysis is deliberately sampled.
                        var lastFrameAt = 0L
                        analysis.setAnalyzer(executor) { proxy ->
                            if (disposed.get() || paused.get()) {
                                proxy.close()
                            } else {
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastFrameAt < 1_200L) {
                                    proxy.close()
                                } else {
                                    lastFrameAt = now
                                    runCatching {
                                        processFrame(proxy, recognizer, russianOcr, matcher, profile, highContrast, onScan) { confidence ->
                                            ContextCompat.getMainExecutor(context).execute {
                                                if (!disposed.get()) onOcrConfidence(confidence)
                                            }
                                        }
                                    }.onFailure {
                                        // Unexpected native/OCR exceptions must not exhaust CameraX's frame queue.
                                        runCatching { proxy.close() }
                                    }
                                }
                            }
                        }
                        if (disposed.get()) {
                            provider.unbindAll()
                            return@runCatching
                        }
                        val camera = provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis
                        )
                        if (!disposed.get()) {
                            boundCamera = camera
                            onCameraReady(camera)
                        } else provider.unbindAll()
                    }
                }, ContextCompat.getMainExecutor(context))
            }
        } else {
            // Permission affordance is rendered by the parent.
        }

        if (!isFrozen && hasPermission) {
            Canvas(Modifier.fillMaxSize()) {
                val left = size.width * 0.10f
                val top = size.height * 0.27f
                val width = size.width * 0.80f
                val height = size.height * 0.46f
                drawRect(Color.White.copy(alpha = 0.8f), Offset(left, top), Size(width, height), style = Stroke(width = 2.dp.toPx()))
                drawRect(Color.Black.copy(alpha = 0.14f), Offset(0f, 0f), Size(size.width, top))
                drawRect(Color.Black.copy(alpha = 0.14f), Offset(0f, top + height), Size(size.width, size.height - top - height))
            }
        }
    }
}

@ExperimentalGetImage
private fun processFrame(
    proxy: ImageProxy,
    recognizer: com.google.mlkit.vision.text.TextRecognizer,
    russianOcr: OfflineRussianOcr,
    matcher: IngredientMatcher,
    profile: ControlProfile,
    highContrast: Boolean,
    onScan: (String, List<FoundIngredient>) -> Unit,
    onOcrConfidence: (Int) -> Unit
) {
    val mediaImage = proxy.image
    if (mediaImage == null) {
        proxy.close()
        return
    }
    val input = runCatching {
        InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
    }.getOrElse {
        proxy.close()
        return
    }
    // A native OCR failure must never leave the ImageProxy open and stall CameraX.
    // Tesseract handles Cyrillic locally; ML Kit remains useful for Latin-script E-codes.
    val russianResult = runCatching {
        val bitmap = imageProxyToBitmap(proxy)
        if (bitmap == null) {
            ru.sostavscan.rf.ocr.RussianOcrResult("", emptyList())
        } else {
            try {
                val cropLeft = (bitmap.width * 0.10f).toInt()
                val cropTop = (bitmap.height * 0.27f).toInt()
                val cropRight = (bitmap.width * 0.90f).toInt()
                val cropBottom = (bitmap.height * 0.73f).toInt()
                val crop = Bitmap.createBitmap(bitmap, cropLeft, cropTop, cropRight - cropLeft, cropBottom - cropTop)
                try {
                    val recognized = russianOcr.recognizeDetailed(crop, highContrast)
                    val words = recognized.words.map { word ->
                        val bounds = Rect(word.bounds).apply { offset(cropLeft, cropTop) }
                        ru.sostavscan.rf.ocr.RussianOcrWord(word.text, bounds, word.confidence)
                    }
                    ru.sostavscan.rf.ocr.RussianOcrResult(recognized.text, words, recognized.reliableText, recognized.meanConfidence)
                } finally { crop.recycle() }
            } finally { bitmap.recycle() }
        }
    }.getOrDefault(ru.sostavscan.rf.ocr.RussianOcrResult("", emptyList()))
    val russianText = russianResult.text
    onOcrConfidence(russianResult.meanConfidence)
    val width = if (proxy.imageInfo.rotationDegrees % 180 == 0) proxy.width else proxy.height
    val height = if (proxy.imageInfo.rotationDegrees % 180 == 0) proxy.height else proxy.width
    val task = runCatching { recognizer.process(input) }.getOrElse {
        if (russianText.isNotBlank()) {
            val fallback = buildRussianFound(russianResult, width, height, matcher, profile)
            runCatching { onScan(russianText, fallback) }
        }
        proxy.close()
        return
    }
    task.addOnSuccessListener { result ->
        val rawText = mergeOcrText(russianText, result.text)
        val matchingText = mergeOcrText(russianResult.reliableText, result.text)
        val mlKitFound = buildFound(result.textBlocks.flatMap { it.lines }, width, height, matcher, profile)
        // Run a second pass over the complete OCR text: ingredient names can
        // wrap across physical label lines and must not disappear at line boundaries.
        val russianFound = buildRussianFound(russianResult, width, height, matcher, profile)
        val wholeTextFound = matcher.findMatches(matchingText, profile).map { FoundIngredient(it, null) }
        runCatching { onScan(rawText, (mlKitFound + russianFound + wholeTextFound).distinctBy { it.match.additive.id }) }
    }.addOnFailureListener {
        // Preserve the local Cyrillic result even if the ML Kit task fails.
        if (russianText.isNotBlank()) {
            val fallback = matcher.findMatches(russianResult.reliableText, profile).map { FoundIngredient(it, null) }
            runCatching { onScan(russianText, fallback) }
        }
    }.addOnCompleteListener {
        proxy.close()
    }
}

/** Converts YUV_420_888 ImageProxy to a Bitmap without network or external services. */
private fun imageProxyToBitmap(proxy: ImageProxy): Bitmap? {
    return try {
        val width = proxy.width
        val height = proxy.height
        val yPlane = proxy.planes[0]
        val uPlane = proxy.planes[1]
        val vPlane = proxy.planes[2]
        val nv21 = ByteArray(width * height * 3 / 2)
        var outputOffset = 0
        for (row in 0 until height) {
            val rowOffset = row * yPlane.rowStride
            for (col in 0 until width) {
                nv21[outputOffset++] = yPlane.buffer.get(rowOffset + col * yPlane.pixelStride)
            }
        }
        val chromaHeight = height / 2
        val chromaWidth = width / 2
        for (row in 0 until chromaHeight) {
            for (col in 0 until chromaWidth) {
                val vIndex = row * vPlane.rowStride + col * vPlane.pixelStride
                val uIndex = row * uPlane.rowStride + col * uPlane.pixelStride
                nv21[outputOffset++] = vPlane.buffer.get(vIndex)
                nv21[outputOffset++] = uPlane.buffer.get(uIndex)
            }
        }
        val jpeg = ByteArrayOutputStream()
        YuvImage(nv21, ImageFormat.NV21, width, height, null)
            .compressToJpeg(Rect(0, 0, width, height), 82, jpeg)
        val decoded = BitmapFactory.decodeByteArray(jpeg.toByteArray(), 0, jpeg.size()) ?: return null
        val rotation = proxy.imageInfo.rotationDegrees
        if (rotation == 0) decoded else {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        }
    } catch (_: Exception) {
        null
    }
}

private fun buildRussianFound(
    result: ru.sostavscan.rf.ocr.RussianOcrResult,
    width: Int,
    height: Int,
    matcher: IngredientMatcher,
    profile: ControlProfile
): List<FoundIngredient> {
    if (width <= 0 || height <= 0 || result.words.isEmpty()) return emptyList()
    val matches = matcher.findMatches(result.reliableText, profile)
    if (matches.isEmpty()) return emptyList()

    // Match each ingredient alias against adjacent Tesseract words and draw
    // only the union of the words that formed that match, not the whole label.
    val reliableWords = result.words.filter { it.confidence >= MIN_OCR_WORD_CONFIDENCE }
    val normalizedWords = reliableWords.map { matcher.normalize(it.text) }
    fun boxFor(alias: String): NormalizedBox? {
        val tokens = matcher.normalize(alias).split(' ').filter(String::isNotBlank)
        if (tokens.isEmpty() || tokens.size > normalizedWords.size) return null
        val start = (0..normalizedWords.size - tokens.size).firstOrNull { index ->
            tokens.indices.all { offset -> normalizedWords[index + offset] == tokens[offset] }
        } ?: return null
        val matched = reliableWords.subList(start, start + tokens.size)
        val left = matched.minOf { it.bounds.left }.toFloat() / width
        val top = matched.minOf { it.bounds.top }.toFloat() / height
        val right = matched.maxOf { it.bounds.right }.toFloat() / width
        val bottom = matched.maxOf { it.bounds.bottom }.toFloat() / height
        return NormalizedBox(
            left.coerceIn(0f, 1f), top.coerceIn(0f, 1f),
            right.coerceIn(0f, 1f), bottom.coerceIn(0f, 1f)
        )
    }
    return matches.map { match ->
        val aliases = sequenceOf(match.additive.name, match.additive.code)
            .plus(match.additive.synonyms.asSequence())
        val box = aliases.mapNotNull(::boxFor).firstOrNull()
        FoundIngredient(match, box)
    }
}
internal fun buildFound(
    lines: List<com.google.mlkit.vision.text.Text.Line>,
    width: Int,
    height: Int,
    matcher: IngredientMatcher,
    profile: ControlProfile
): List<FoundIngredient> {
    if (width <= 0 || height <= 0) return emptyList()
    return lines.flatMap { line ->
        val bounds: Rect? = line.boundingBox
        matcher.findMatches(extractLatinECodeText(line.text), profile).map { match ->
            val normalized = bounds?.let {
                NormalizedBox(
                    left = (it.left.toFloat() / width).coerceIn(0f, 1f),
                    top = (it.top.toFloat() / height).coerceIn(0f, 1f),
                    right = (it.right.toFloat() / width).coerceIn(0f, 1f),
                    bottom = (it.bottom.toFloat() / height).coerceIn(0f, 1f)
                )
            }
            FoundIngredient(match, normalized)
        }
    }.distinctBy { it.match.additive.id }
}

@Composable
fun IngredientOverlay(found: List<FoundIngredient>, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        found.forEach { item ->
            val box = item.bounds ?: return@forEach
            val color = when (item.match.status) {
                MatchStatus.SAFE -> Color(0xFF00E676)
                MatchStatus.CAUTION -> Color(0xFFFFB300)
                MatchStatus.AVOID -> Color(0xFFFF5252)
            }
            drawRect(
                color = color,
                topLeft = Offset(box.left * size.width, box.top * size.height),
                size = Size((box.right - box.left) * size.width, (box.bottom - box.top) * size.height),
                style = Stroke(width = 3.5f)
            )
        }
    }
}
