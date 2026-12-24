package ru.sostavscan.rf.ui

import android.Manifest
import android.content.pm.PackageManager
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import ru.sostavscan.rf.camera.CameraScanner
import ru.sostavscan.rf.camera.BarcodeCameraScanner
import ru.sostavscan.rf.camera.IngredientOverlay
import ru.sostavscan.rf.data.Additive
import ru.sostavscan.rf.data.AdditiveRepository
import ru.sostavscan.rf.data.ControlProfile
import ru.sostavscan.rf.data.FoundIngredient
import ru.sostavscan.rf.data.IngredientMatcher
import ru.sostavscan.rf.ocr.OfflineRussianOcr
import ru.sostavscan.rf.ocr.extractLatinECodeText
import ru.sostavscan.rf.ocr.mergeOcrText
import ru.sostavscan.rf.data.IngredientMatch
import ru.sostavscan.rf.data.LocalStorage
import ru.sostavscan.rf.data.MatchStatus
import ru.sostavscan.rf.data.MatchConfidence
import ru.sostavscan.rf.data.EvidenceLevel
import ru.sostavscan.rf.data.ScanHistoryEntry
import ru.sostavscan.rf.data.ProductCatalogRepository
import ru.sostavscan.rf.data.BarcodeIndexRepository
import ru.sostavscan.rf.data.BarcodeIndexEntry
import ru.sostavscan.rf.data.OfflineDatabaseDownloadRepository
import ru.sostavscan.rf.data.ProductRecord
import ru.sostavscan.rf.data.Gtin
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Shared ownership for a bitmap used by Compose and asynchronous OCR. */
private class BitmapLease(val bitmap: Bitmap) {
    private val references = AtomicInteger(1)
    fun retain() { check(references.incrementAndGet() > 1) }
    fun release() {
        val remaining = references.decrementAndGet()
        check(remaining >= 0)
        if (remaining == 0 && !bitmap.isRecycled) bitmap.recycle()
    }
}

private enum class MainTab(val label: String) { SCAN("Сканер"), PRODUCTS("Штрихкод"), DIRECTORY("Справочник"), HISTORY("История"), FILTERS("Фильтры") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SostavScanApp() {
    val context = LocalContext.current
    val repository = remember { AdditiveRepository(context) }
    val productCatalog = remember { ProductCatalogRepository(context) }
    val barcodeIndex = remember { BarcodeIndexRepository(context) }
    val storage = remember { LocalStorage(context) }
    val matcher = remember(repository.all) { IngredientMatcher(repository.all) }
    var profile by remember { mutableStateOf(storage.loadProfile()) }
    var history by remember { mutableStateOf(storage.loadHistory()) }
    var selectedTab by remember { mutableStateOf(MainTab.SCAN) }
    val tabStateHolder = rememberSaveableStateHolder()
    var rawText by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<FoundIngredient>>(emptyList()) }
    var showResults by remember { mutableStateOf(false) }
    var selectedAdditive by remember { mutableStateOf<Additive?>(null) }
    var warningSignature by remember { mutableStateOf("") }

    var hasCameraPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCameraPermission = it }
    LaunchedEffect(Unit) { if (!hasCameraPermission) permissionLauncher.launch(Manifest.permission.CAMERA) }

    fun updateProfile(newProfile: ControlProfile) {
        profile = newProfile
        storage.saveProfile(newProfile)
        found = matcher.findMatches(rawText, newProfile).map { FoundIngredient(it, null) }
    }

    fun persistScan(text: String, items: List<FoundIngredient>) {
        if (text.isBlank() && items.isEmpty()) return
        val unique = items.distinctBy { it.match.additive.id }
        val verdict = when {
            unique.isEmpty() -> "Совпадений не найдено"
            unique.any { it.match.status == MatchStatus.AVOID } -> "Есть компоненты с высоким риском или конфликтом профиля"
            unique.any { it.match.status == MatchStatus.CAUTION } -> "Есть компоненты, требующие внимания"
            else -> "Найден только низкий риск по справочнику"
        }
        val profileSummary = buildList {
            if (profile.kidsControl) add("Детский контроль")
            if (profile.halalControl) add("Халяль")
            if (profile.noAddedSugar) add("Без добавленного сахара")
            if (profile.allergenControl) add("Аллергены")
            if (profile.veganControl) add("Веган")
        }.takeIf { it.isNotEmpty() }?.joinToString(" · ") ?: "Фильтры не включены"
        val details = unique.map { item ->
            val match = item.match
            buildString {
                append(match.additive.name)
                match.additive.code.takeIf { it.isNotBlank() }?.let { append(" ($it)") }
                match.additive.id.takeIf { it.isNotBlank() }?.let { append(" [ID: $it]") }
                append(" — ")
                append(when (match.status) {
                    MatchStatus.SAFE -> "НИЗКИЙ РИСК"
                    MatchStatus.CAUTION -> "ОСТОРОЖНО"
                    MatchStatus.AVOID -> "НЕ РЕКОМЕНДУЕТСЯ"
                })
                match.reason?.takeIf { it.isNotBlank() }?.let { append(". Основание: $it") }
                match.warning?.takeIf { it.isNotBlank() }?.let { append(". Предупреждение: $it") }
                if (match.profileConflict) append(". Конфликт с профилем")
                append(". Категория: ${match.additive.category}")
                append(". Уровень справочника: ${when (match.additive.hazard.trim().uppercase(Locale.ROOT)) {
                    "LOW" -> "низкий"
                    "MEDIUM" -> "умеренный"
                    "HIGH" -> "высокий"
                    else -> "неизвестен"
                }}")
                match.additive.description.takeIf { it.isNotBlank() }?.let { append(". Описание: $it") }
                match.additive.purpose.takeIf { it.isNotBlank() }?.let { append(". Назначение: $it") }
            }
        }
        val now = System.currentTimeMillis()
        val nextId = maxOf(now, (history.maxOfOrNull { it.id } ?: 0L) + 1L)
        val entry = ScanHistoryEntry(
            id = nextId,
            scannedAt = now,
            rawText = text,
            matchedNames = unique.map { it.match.additive.name },
            verdict = verdict,
            matchedDetails = details,
            profileSummary = profileSummary
        )
        history = (listOf(entry) + history).take(100)
        storage.saveHistory(history)
    }

    fun onScan(text: String, items: List<FoundIngredient>) {
        rawText = text
        found = items
        val violations = items.filter { it.match.profileConflict }
        val signature = violations.joinToString("|") { it.match.additive.id }
        if (signature.isNotBlank() && signature != warningSignature) {
            vibrate(context)
            warningSignature = signature
        } else if (signature.isBlank()) warningSignature = ""
    }

    Scaffold(
        containerColor = Color(0xFF090B0E),
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF11161B), windowInsets = WindowInsets.navigationBars) {
                MainTab.entries.forEach { tab ->
                    val icon = when (tab) {
                        MainTab.SCAN -> Icons.Default.CameraAlt
                        MainTab.DIRECTORY -> Icons.Default.Book
                        MainTab.PRODUCTS -> Icons.Default.QrCodeScanner
                        MainTab.HISTORY -> Icons.Default.History
                        MainTab.FILTERS -> Icons.Default.Tune
                    }
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                        alwaysShowLabel = true
                    )
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            AppHeader()
            tabStateHolder.SaveableStateProvider(selectedTab.name) {
                when (selectedTab) {
                MainTab.SCAN -> ScannerTab(
                    hasCameraPermission = hasCameraPermission,
                    onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    profile = profile,
                    additives = repository.all,
                    found = found,
                    onScan = ::onScan,
                    onPersist = { text, items -> persistScan(text, items) },
                    showResults = { showResults = true }
                )
                MainTab.PRODUCTS -> ProductLookupTab(productCatalog, barcodeIndex, hasCameraPermission) { permissionLauncher.launch(Manifest.permission.CAMERA) }
                MainTab.DIRECTORY -> DirectoryTab(repository.all, matcher) { selectedAdditive = it }
                MainTab.HISTORY -> HistoryTab(
                    history = history,
                    onDelete = { id -> history = history.filterNot { it.id == id }; storage.saveHistory(history) },
                    onClear = { history = emptyList(); storage.saveHistory(history) },
                    onList = { id, type ->
                        history = history.map { if (it.id == id) it.copy(listType = type) else it }
                        storage.saveHistory(history)
                    },
                    onRepeat = { entry ->
                        // A re-check is a new event: evaluate with the current profile
                        // and persist a fresh snapshot instead of silently reusing stale history.
                        val refreshed = matcher.findMatches(entry.rawText, profile)
                            .map { FoundIngredient(it, null) }
                        rawText = entry.rawText
                        found = refreshed
                        persistScan(entry.rawText, refreshed)
                        selectedTab = MainTab.SCAN
                        showResults = true
                    }
                )
                MainTab.FILTERS -> FiltersTab(profile, ::updateProfile)
                }
            }
        }
    }

    if (showResults) {
        ModalBottomSheet(onDismissRequest = { showResults = false }, containerColor = Color(0xFF11161B)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.9f)
                    .padding(horizontal = 18.dp)
            ) {
                val verdict = when {
                    found.any { it.match.status == MatchStatus.AVOID } -> "Нежелательные компоненты / Нарушен профиль"
                    found.any { it.match.status == MatchStatus.CAUTION } -> "Есть замечания"
                    found.isNotEmpty() -> "Низкий уровень риска по найденным записям"
                    else -> "Нет совпадений — состав не подтверждён"
                }
                val verdictColor = when {
                    found.any { it.match.status == MatchStatus.AVOID } -> Color(0xFFFF5252)
                    found.any { it.match.status == MatchStatus.CAUTION } -> Color(0xFFFFB300)
                    found.isNotEmpty() -> Color(0xFF00E676)
                    else -> Color(0xFF8F9AA4)
                }
                Text("Результаты сканирования", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Card(colors = CardDefaults.cardColors(containerColor = verdictColor.copy(alpha = 0.12f)), modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Text(verdict, color = verdictColor, fontWeight = FontWeight.Bold)
                        val rules = buildList {
                            if (profile.halalControl && found.isNotEmpty()) {
                                if (found.all { it.match.additive.isHalal && !it.match.additive.isHaram }) {
                                    add("По найденным записям явных противопоказаний для Халяль не отмечено; происхождение уточняйте у производителя.")
                                } else {
                                    add("Статус некоторых найденных компонентов для Халяль требует проверки.")
                                }
                            }
                            if (profile.noAddedSugar && found.any { it.match.additive.hasSugar }) add("Обнаружены компоненты, учитываемые фильтром «Без добавленного сахара».")
                            if (profile.allergenControl && found.any { it.match.additive.isAllergen }) add("Обнаружен компонент из списка аллергенов.")
                            if (profile.veganControl && found.any { !it.match.additive.isVegan }) add("Есть компоненты с неподтверждённым веганским статусом.")
                            if (found.isEmpty()) add("Совпадений в локальном справочнике нет. Это не подтверждает безопасность или соответствие выбранным профилям.")
                            else if (isEmpty()) add("Сработавших предупреждений по активным фильтрам нет.")
                        }
                        rules.forEach { Text("• $it", color = Color(0xFFB8C2CB), style = MaterialTheme.typography.bodySmall) }
                    }
                }
                Text(if (found.isEmpty()) "Компоненты из базы не найдены" else "Найдено ${found.size} компонентов", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (found.isEmpty()) {
                        item {
                            Text(
                                "Проверьте фокус, освещение или выберите снимок этикетки из галереи.",
                                color = Color(0xFFA8B2BC),
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    } else {
                        items(found) { item ->
                            ResultRow(item.match) { selectedAdditive = item.match.additive }
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }

    selectedAdditive?.let { additive -> AdditiveDetails(additive) { selectedAdditive = null } }
}

@Composable
private fun AppHeader() {
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF090B0E)).padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(36.dp).background(Color(0xFF003B24), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Text("Е", color = Color(0xFF00E676), fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text("СоставСкан", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Состав и добавки · офлайн", style = MaterialTheme.typography.labelSmall, color = Color(0xFF8F9AA4))
        }
        Spacer(Modifier.weight(1f))
        Surface(color = Color(0xFF14251D), shape = CircleShape) {
            Text("OFFLINE", modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = Color(0xFF00E676), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ScannerTab(
    hasCameraPermission: Boolean,
    onRequestPermission: () -> Unit,
    profile: ControlProfile,
    additives: List<Additive>,
    found: List<FoundIngredient>,
    onScan: (String, List<FoundIngredient>) -> Unit,
    onPersist: (String, List<FoundIngredient>) -> Unit,
    showResults: () -> Unit
) {
    val context = LocalContext.current
    var camera by remember { mutableStateOf<Camera?>(null) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var frozenBitmapLease by remember { mutableStateOf<BitmapLease?>(null) }
    val currentBitmapLease = remember { AtomicReference<BitmapLease?>(null) }
    val frozenBitmap = frozenBitmapLease?.bitmap
    var isFrozen by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var highContrast by rememberSaveable { mutableStateOf(false) }
    var ocrConfidence by rememberSaveable { mutableStateOf(0) }
    var zoom by remember { mutableStateOf(1f) }
    var rawTextForHistory by rememberSaveable { mutableStateOf("") }
    var editingText by rememberSaveable { mutableStateOf("") }
    var showTextEditor by rememberSaveable { mutableStateOf(false) }
    var scanSaved by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(profile) {
        if (rawTextForHistory.isNotBlank()) scanSaved = false
    }
    LaunchedEffect(Unit) {
        // Rebuild match overlays after process recreation or returning to the saved scanner tab.
        if (rawTextForHistory.isNotBlank()) {
            val restoredMatches = IngredientMatcher(additives).findMatches(rawTextForHistory, profile)
                .map { FoundIngredient(it, null) }
            onScan(rawTextForHistory, restoredMatches)
        }
    }
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val russianOcr = remember(context) { OfflineRussianOcr(context) }
    val galleryOcrExecutor = remember { java.util.concurrent.Executors.newSingleThreadExecutor() }
    val screenDisposed = remember { AtomicBoolean(false) }
    DisposableEffect(Unit) {
        screenDisposed.set(false)
        onDispose {
            screenDisposed.set(true)
            galleryOcrExecutor.shutdown()
            currentBitmapLease.getAndSet(null)?.release()
            russianOcr.close()
            recognizer.close()
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching { decodeLabelBitmap(context, uri) }.getOrNull()?.let { bitmap ->
                val lease = BitmapLease(bitmap)
                lease.retain()
                currentBitmapLease.getAndSet(lease)?.release()
                frozenBitmapLease = lease
                isFrozen = true
                scanSaved = false
                showTextEditor = false
                val input = InputImage.fromBitmap(bitmap, 0)
                runCatching {
                    galleryOcrExecutor.execute {
                        if (screenDisposed.get()) {
                            lease.release()
                            return@execute
                        }
                        val russianResult = runCatching { russianOcr.recognizeDetailed(bitmap) }
                            .getOrDefault(ru.sostavscan.rf.ocr.RussianOcrResult("", emptyList()))
                        val russianText = russianResult.text
                        ContextCompat.getMainExecutor(context).execute {
                            if (!screenDisposed.get()) ocrConfidence = russianResult.meanConfidence
                        }
                        if (screenDisposed.get()) {
                            lease.release()
                            return@execute
                        }
                        val task = runCatching { recognizer.process(input) }.getOrNull()
                        if (task == null) {
                            if (!screenDisposed.get() && russianText.isNotBlank()) {
                                val fallbackMatches = IngredientMatcher(additives).findMatches(russianResult.reliableText, profile)
                                    .map { FoundIngredient(it, null) }
                                rawTextForHistory = russianText
                                editingText = russianText
                                scanSaved = false
                                onScan(russianText, fallbackMatches)
                            }
                            lease.release()
                            return@execute
                        }
                        task.addOnSuccessListener { result ->
                            if (screenDisposed.get()) return@addOnSuccessListener
                            val fullText = mergeOcrText(russianText, result.text)
                            val galleryMatcher = IngredientMatcher(additives)
                            val foundItems = result.textBlocks.flatMap { it.lines }.flatMap { line ->
                                val rect = line.boundingBox
                                val matches = galleryMatcher.findMatches(extractLatinECodeText(line.text), profile)
                                matches.map { match ->
                                    val box = rect?.let {
                                        ru.sostavscan.rf.data.NormalizedBox(
                                            (it.left.toFloat() / bitmap.width).coerceIn(0f, 1f),
                                            (it.top.toFloat() / bitmap.height).coerceIn(0f, 1f),
                                            (it.right.toFloat() / bitmap.width).coerceIn(0f, 1f),
                                            (it.bottom.toFloat() / bitmap.height).coerceIn(0f, 1f)
                                        )
                                    }
                                    FoundIngredient(match, box)
                                }
                            }.distinctBy { it.match.additive.id }
                            val matchingText = mergeOcrText(russianResult.reliableText, result.text)
                            val wholeTextFound = galleryMatcher.findMatches(matchingText, profile)
                                .map { FoundIngredient(it, null) }
                            val allFound = (foundItems + wholeTextFound).distinctBy { it.match.additive.id }
                            rawTextForHistory = fullText
                            editingText = fullText
                            scanSaved = false
                            onScan(fullText, allFound)
                        }.addOnFailureListener {
                            if (screenDisposed.get() || russianText.isBlank()) return@addOnFailureListener
                            val fallbackMatches = IngredientMatcher(additives).findMatches(russianResult.reliableText, profile)
                                .map { FoundIngredient(it, null) }
                            rawTextForHistory = russianText
                            editingText = russianText
                            scanSaved = false
                            onScan(russianText, fallbackMatches)
                        }.addOnCompleteListener {
                            lease.release()
                        }
                    }
                }.onFailure {
                    lease.release()
                    if (!screenDisposed.get()) {
                        // The screen may be leaving while the gallery request is being queued.
                        scanSaved = false
                    }
                }
            }
        }
    }


    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        val violations = found.filter { it.match.profileConflict }
        if (violations.isNotEmpty()) {
            Surface(color = Color(0xFF471B20), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("ВНИМАНИЕ: ПРОВЕРЬТЕ КОМПОНЕНТЫ ПО ПРОФИЛЮ", color = Color(0xFFFF8A80), fontWeight = FontWeight.Black)
                    Text(violations.joinToString { it.match.additive.name }, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(360.dp).background(Color(0xFF11161B), RoundedCornerShape(22.dp))) {
            if (hasCameraPermission) {
                CameraScanner(
                    hasPermission = true,
                    profile = profile,
                    additives = additives,
                    onScan = { text, items ->
                        if (text != rawTextForHistory) scanSaved = false
                        rawTextForHistory = text
                        if (!showTextEditor) editingText = text
                        onScan(text, items)
                    },
                    onCameraReady = { camera = it },
                    onPreviewReady = { previewView = it },
                    onOcrConfidence = { ocrConfidence = it },
                    frozenBitmap = frozenBitmap,
                    isFrozen = isFrozen,
                    highContrast = highContrast,
                    modifier = Modifier.fillMaxSize()
                )
                IngredientOverlay(found, Modifier.fillMaxSize())
            } else {
                Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.CameraAlt, null, tint = Color(0xFF00E676), modifier = Modifier.size(42.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Нужен доступ к камере", fontWeight = FontWeight.Bold)
                    Text("Камера используется для локального распознавания этикетки.", color = Color(0xFFA8B2BC))
                    Button(onClick = onRequestPermission) { Text("Разрешить камеру") }
                }
            }
            Surface(color = Color(0xB3090B0E), shape = RoundedCornerShape(10.dp), modifier = Modifier.align(Alignment.TopStart).padding(12.dp)) {
                Text(if (isFrozen) "КАДР ЗАМОРОЖЕН" else "НАВЕДИТЕ НА СОСТАВ", modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), color = Color(0xFF00E676), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
            if (found.isNotEmpty()) {
                Surface(color = Color(0xCC090B0E), shape = RoundedCornerShape(12.dp), modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp)) {
                    Row(Modifier.clickable(onClick = showResults).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${found.size} совпадений", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text("Открыть результаты  ›", color = Color(0xFF00E676))
                    }
                }
            }
        }
        Text(
            "Для фокусировки коснитесь строки состава. При блике слегка поверните упаковку, чтобы отражение ушло с текста; при слабом свете включите фонарик.",
            color = Color(0xFF8F9AA4),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 7.dp, bottom = 3.dp)
        )
        if (rawTextForHistory.isNotBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF11161B)),
                modifier = Modifier.fillMaxWidth().padding(top = 9.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Column(Modifier.fillMaxWidth()) {
                        Text("Распознанный состав", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Проверьте текст перед сохранением результата.",
                            color = Color(0xFF8F9AA4),
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (ocrConfidence < 55) {
                            Text(
                                if (ocrConfidence == 0) "Качество распознавания не подтверждено. Проверьте и исправьте текст вручную."
                                else "Низкая уверенность OCR ($ocrConfidence%). Сомнительные слова не участвуют в автоматическом поиске.",
                                color = Color(0xFFFFB300),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val pasted = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                                    if (pasted.isNotBlank()) {
                                        val checked = IngredientMatcher(additives).findMatches(pasted, profile)
                                            .map { FoundIngredient(it, null) }
                                        rawTextForHistory = pasted
                                        editingText = pasted
                                        scanSaved = false
                                        showTextEditor = false
                                        onScan(pasted, checked)
                                    }
                                }
                            ) { Text("Вставить текст") }
                            TextButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    editingText = rawTextForHistory
                                    showTextEditor = !showTextEditor
                                }
                            ) { Text(if (showTextEditor) "Свернуть" else "Исправить текст") }
                        }
                    }
                    if (showTextEditor) {
                        OutlinedTextField(
                            value = editingText,
                            onValueChange = { editingText = it },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            maxLines = 7,
                            placeholder = { Text("Распознанный текст этикетки") }
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                editingText = rawTextForHistory
                                showTextEditor = false
                            }) { Text("Отмена") }
                            Button(onClick = {
                                val corrected = editingText.trim()
                                if (corrected.isNotBlank()) {
                                    val recalculated = IngredientMatcher(additives)
                                        .findMatches(corrected, profile)
                                        .map { FoundIngredient(it, null) }
                                    rawTextForHistory = corrected
                                    scanSaved = false
                                    onScan(corrected, recalculated)
                                    showTextEditor = false
                                }
                            }, enabled = editingText.isNotBlank()) { Text("Применить и проверить") }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (scanSaved) "Проверка сохранена" else "Результат ещё не сохранён", color = Color(0xFF8F9AA4), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                        Button(
                            onClick = {
                                onPersist(rawTextForHistory, found)
                                scanSaved = true
                            },
                            enabled = !scanSaved && rawTextForHistory.isNotBlank()
                        ) { Text(if (scanSaved) "Сохранено" else "Сохранить проверку") }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { highContrast = !highContrast }) { Text(if (highContrast) "Контраст: ВКЛ" else "Контраст: ВЫКЛ") }
            Spacer(Modifier.weight(1f))
            Text("Зум ${String.format(Locale.US, "%.1f", zoom)}×", style = MaterialTheme.typography.labelMedium, color = Color(0xFFB7C0C8))
            Slider(value = zoom, onValueChange = { zoom = it; camera?.cameraControl?.setZoomRatio(it) }, valueRange = 1f..5f, modifier = Modifier.weight(1f))
            TextButton(onClick = { torchEnabled = !torchEnabled; camera?.cameraControl?.enableTorch(torchEnabled) }) {
                Icon(Icons.Default.FlashlightOn, "Фонарик", tint = if (torchEnabled) Color(0xFFFFB300) else Color(0xFFB7C0C8))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = {
                if (isFrozen) {
                    isFrozen = false
                    frozenBitmapLease = null
                    currentBitmapLease.getAndSet(null)?.release()
                } else {
                    val bitmap = previewView?.bitmap
                    val lease = bitmap?.let(::BitmapLease)
                    currentBitmapLease.getAndSet(lease)?.release()
                    frozenBitmapLease = lease
                    isFrozen = lease != null
                }
            }, modifier = Modifier.weight(1f)) {
                Icon(if (isFrozen) Icons.Default.PlayCircle else Icons.Default.PauseCircle, null)
                Spacer(Modifier.width(6.dp))
                Text(if (isFrozen) "Продолжить" else "Заморозить кадр")
            }
            TextButton(onClick = { galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Icon(Icons.Default.Image, "Галерея")
                Spacer(Modifier.width(4.dp))
                Text("Фото")
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}


/**
 * Decode label photos at a bounded resolution. Full camera-roll images can be
 * 8K+ and otherwise allocate hundreds of megabytes before OCR even starts.
 */
private fun decodeLabelBitmap(context: android.content.Context, uri: android.net.Uri): Bitmap? {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    val maxDimension = 2048
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxDimension ||
        bounds.outHeight / sampleSize > maxDimension
    ) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val decoded = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, options)
    } ?: return null

    // Some gallery providers return the encoded pixels unchanged and store the
    // display rotation only in EXIF. Normalize all eight EXIF orientations before OCR.
    val orientation = runCatching {
        resolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val matrixValues = exifOrientationMatrixValues(orientation) ?: return decoded
    val transform = Matrix().apply { setValues(matrixValues) }
    return runCatching {
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, transform, true)
    }.getOrElse { decoded }.also { corrected ->
        if (corrected !== decoded) decoded.recycle()
    }
}

/**
 * Affine EXIF orientation matrices in Android's (x-right, y-down) bitmap coordinates.
 * Translation is intentionally omitted: Bitmap.createBitmap normalizes the transformed bounds.
 */
internal fun exifOrientationMatrixValues(orientation: Int): FloatArray? = when (orientation) {
    ExifInterface.ORIENTATION_FLIP_HORIZONTAL ->
        floatArrayOf(-1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    ExifInterface.ORIENTATION_ROTATE_180 ->
        floatArrayOf(-1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 1f)
    ExifInterface.ORIENTATION_FLIP_VERTICAL ->
        floatArrayOf(1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 1f)
    ExifInterface.ORIENTATION_TRANSPOSE ->
        floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
    ExifInterface.ORIENTATION_ROTATE_90 ->
        floatArrayOf(0f, -1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
    ExifInterface.ORIENTATION_TRANSVERSE ->
        floatArrayOf(0f, -1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f)
    ExifInterface.ORIENTATION_ROTATE_270 ->
        floatArrayOf(0f, 1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f)
    else -> null
}

@Composable
private fun ProductLookupTab(catalog: ProductCatalogRepository, barcodeIndex: BarcodeIndexRepository, hasCameraPermission: Boolean, onRequestPermission: () -> Unit) {
    val context = LocalContext.current
    var barcode by rememberSaveable { mutableStateOf("") }
    var searchedCode by rememberSaveable { mutableStateOf("") }
    val normalized = Gtin.normalize(barcode)
    val product = remember(searchedCode, catalog) {
        searchedCode.takeIf { it.isNotBlank() }?.let(catalog::findByBarcode)
    }
    var indexEntry by remember { mutableStateOf<BarcodeIndexEntry?>(null) }
    var indexLookupCompleteFor by remember { mutableStateOf("") }
    val downloader = remember(context) { OfflineDatabaseDownloadRepository(context) }
    val downloadScope = rememberCoroutineScope()
    var databaseInstalled by remember { mutableStateOf(downloader.isInstalled()) }
    var downloadRunning by remember { mutableStateOf(false) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var downloadedRows by remember { mutableStateOf(0L) }
    var databaseRevision by remember { mutableStateOf(0) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    val knownCount = remember(catalog) { catalog.all().size }

    LaunchedEffect(searchedCode, barcodeIndex, databaseRevision) {
        indexEntry = null
        indexLookupCompleteFor = ""
        if (searchedCode.isNotBlank()) {
            val result = withContext(Dispatchers.IO) { barcodeIndex.findByBarcode(searchedCode) }
            indexEntry = result
            indexLookupCompleteFor = searchedCode
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Text("Поиск товара по штрихкоду", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Скачанный каталог хранится на устройстве. После загрузки поиск работает без интернета.", color = Color(0xFFA8B2BC))
        Spacer(Modifier.height(10.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF11161B)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text("Дополнительная база штрихкодов", fontWeight = FontWeight.Bold)
                Text(
                    if (databaseInstalled) "Каталог установлен на устройстве. Названия и бренды из Open Food Facts не проверены по упаковке."
                    else "База загружается по запросу и устанавливается автоматически. Состав и пищевая ценность в этом каталоге не гарантируются.",
                    color = Color(0xFFA8B2BC),
                    style = MaterialTheme.typography.bodySmall
                )
                if (downloadRunning) {
                    Spacer(Modifier.height(8.dp))
                    Text("Обработка выгрузки: $downloadedRows строк", color = Color(0xFFA8B2BC))
                }
                downloadError?.let {
                    Text(it, color = Color(0xFFFF8A80), style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        downloadError = null
                        downloadedRows = 0L
                        downloadRunning = true
                        downloadJob = downloadScope.launch {
                            runCatching {
                                downloader.downloadAndInstall { rows -> downloadScope.launch { downloadedRows = rows } }
                            }.onSuccess {
                                databaseInstalled = true
                                databaseRevision++
                            }.onFailure { error ->
                                downloadError = error.message ?: "Не удалось загрузить базу. Проверьте подключение и повторите."
                            }
                            downloadRunning = false
                        }
                    },
                    enabled = !downloadRunning,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (downloadRunning) "Загрузка и установка…" else if (databaseInstalled) "Обновить базу" else "Скачать базу")
                }
                if (downloadRunning) {
                    TextButton(
                        onClick = { downloadJob?.cancel() },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Отменить загрузку") }
                }
                Text(
                    "Источник: Open Food Facts · ODbL / DbCL. Загрузка требует интернета и свободного места; после установки интернет для поиска не нужен.",
                    color = Color(0xFF8F9AA4),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("Сканирование камерой", fontWeight = FontWeight.SemiBold)
        Box(Modifier.fillMaxWidth().height(230.dp).background(Color(0xFF11161B), RoundedCornerShape(18.dp))) {
            BarcodeCameraScanner(
                hasPermission = hasCameraPermission,
                onRequestPermission = onRequestPermission,
                onDetected = { code ->
                    barcode = code
                    searchedCode = code
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        Text("Наведите камеру на EAN-8, EAN-13, UPC-A или ITF-штрихкод. Модель встроена в приложение и работает офлайн.", color = Color(0xFFA8B2BC), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = barcode,
            onValueChange = { barcode = it.filter { ch -> ch in '0'..'9' || ch.isWhitespace() }.take(24) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("EAN / UPC / GTIN") },
            placeholder = { Text("Например, 4006381333931") },
            supportingText = { Text("Поддерживаются GTIN-8, GTIN-12, GTIN-13 и GTIN-14") }
        )
        Button(
            onClick = { searchedCode = normalized.orEmpty() },
            enabled = normalized != null,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Найти в офлайн-базе") }
        Spacer(Modifier.height(12.dp))
        if (searchedCode.isNotBlank()) {
            if (product == null && indexLookupCompleteFor != searchedCode) {
                Text("Поиск в дополнительном офлайн-индексе…", color = Color(0xFFA8B2BC))
            } else if (product == null && indexEntry != null) {
                indexEntry?.let { entry -> BarcodeIndexEntryCard(entry) }
            } else if (product == null) {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF11161B)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Товар не найден в локальной базе", fontWeight = FontWeight.Bold)
                        Text("Штрихкод $searchedCode распознан и прошёл проверку контрольной цифры, но карточки товара в установленном каталоге нет.", color = Color(0xFFA8B2BC))
                        Text("Это не означает, что товар неизвестен или плох: база пока содержит только записи, добавленные в приложение.", color = Color(0xFFA8B2BC), style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else {
                ProductRecordCard(product)
            }
        } else {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF11161B)), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("Локальный каталог: $knownCount товаров", fontWeight = FontWeight.Bold)
                    Text("Сейчас каталог подготовлен, но проверенные товарные карточки ещё не добавлены. Мы не подставляем вымышленные составы и пищевую ценность.", color = Color(0xFFA8B2BC))
                }
            }
        }
    }
}

@Composable
private fun BarcodeIndexEntryCard(entry: BarcodeIndexEntry) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF11161B)), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(entry.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            entry.brand?.let { Text(it, color = Color(0xFFA8B2BC)) }
            Text("GTIN: ${entry.gtin}", color = Color(0xFF8F9AA4), style = MaterialTheme.typography.labelSmall)
            HorizontalDivider(Modifier.padding(vertical = 10.dp))
            Text("Найдено в дополнительном офлайн-индексе Open Food Facts.", fontWeight = FontWeight.SemiBold)
            Text(
                "Это неподтверждённая запись каталога: название и бренд не сверены с упаковкой. Индекс не содержит состава или пищевой ценности. Не используйте его для оценки аллергенов или безопасности товара.",
                color = Color(0xFFB8A77A),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun ProductRecordCard(product: ProductRecord) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF11161B)), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(product.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            product.brand?.let { Text(it, color = Color(0xFFA8B2BC)) }
            Text("GTIN: ${product.gtin}", color = Color(0xFF8F9AA4), style = MaterialTheme.typography.labelSmall)
            HorizontalDivider(Modifier.padding(vertical = 10.dp))
            Text("Пищевая ценность · ${product.servingBasis}", fontWeight = FontWeight.SemiBold)
            val facts = listOf(
                "Энергетическая ценность" to product.energyKcal?.let { "${it} ккал" },
                "Жиры" to product.fatGrams?.let { "${it} г" },
                "Насыщенные жиры" to product.saturatedFatGrams?.let { "${it} г" },
                "Углеводы" to product.carbohydrateGrams?.let { "${it} г" },
                "Сахара" to product.sugarsGrams?.let { "${it} г" },
                "Клетчатка" to product.fiberGrams?.let { "${it} г" },
                "Белки" to product.proteinGrams?.let { "${it} г" },
                "Соль" to product.saltGrams?.let { "${it} г" }
            )
            val availableFacts = facts.filter { it.second != null }
            if (availableFacts.isEmpty()) Text("Данные о пищевой ценности не внесены.", color = Color(0xFFA8B2BC))
            availableFacts.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, color = Color(0xFFA8B2BC))
                    Text(value.orEmpty(), fontWeight = FontWeight.Medium)
                }
            }
            product.ingredients?.let {
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Text("Состав", fontWeight = FontWeight.SemiBold)
                Text(it)
            }
            product.sourceName?.let { Text("Источник: $it", color = Color(0xFF8F9AA4), style = MaterialTheme.typography.labelSmall) }
            product.sourceUrl?.let { Text("Ссылка источника: $it", color = Color(0xFF8F9AA4), style = MaterialTheme.typography.labelSmall) }
            product.sourceLicense?.let { Text("Право использования: $it", color = Color(0xFF8F9AA4), style = MaterialTheme.typography.labelSmall) }
            product.reviewedAt?.let { Text("Проверено: $it", color = Color(0xFF8F9AA4), style = MaterialTheme.typography.labelSmall) }
            if (product.sourceName == null) {
                Text("Источник и дата проверки не подтверждены.", color = Color(0xFFB8A77A), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun DirectoryTab(additives: List<Additive>, matcher: IngredientMatcher, onSelect: (Additive) -> Unit) {
    var query by remember { mutableStateOf("") }
    var selectedHazard by remember { mutableStateOf("Все") }
    val hazards = listOf("Все", "Низкий", "Умеренный", "Высокий")
    val filtered = remember(query, selectedHazard, additives) {
        val base = if (query.isBlank()) additives else matcher.search(query).ifEmpty {
            additives.filter { matcher.normalize(it.name).contains(matcher.normalize(query)) || it.synonyms.any { synonym -> matcher.normalize(synonym).contains(matcher.normalize(query)) } }
        }
        base.filter { additive ->
            selectedHazard == "Все" || when (selectedHazard) {
                "Низкий" -> additive.hazard == "LOW"
                "Умеренный" -> additive.hazard == "MEDIUM"
                else -> additive.hazard == "HIGH"
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("Офлайн-справочник", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Добавки, ингредиенты и аллергены", color = Color(0xFFA8B2BC))
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Код E621 или глутамат натрия") }, singleLine = true)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            hazards.forEach { hazard ->
                FilterChip(
                    selected = selectedHazard == hazard,
                    onClick = { selectedHazard = hazard },
                    label = { Text(hazard, maxLines = 1, softWrap = false) }
                )
            }
        }
        Text("${filtered.size} записей", color = Color(0xFF8F9AA4), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(vertical = 8.dp))
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filtered, key = { it.id }) { additive -> AdditiveRow(additive, onClick = { onSelect(additive) }) }
        }
    }
}

@Composable
private fun HistoryTab(
    history: List<ScanHistoryEntry>,
    onDelete: (Long) -> Unit,
    onClear: () -> Unit,
    onList: (Long, String) -> Unit,
    onRepeat: (ScanHistoryEntry) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedList by remember { mutableStateOf("Все") }
    var selectedEntry by remember { mutableStateOf<ScanHistoryEntry?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val whiteCount = history.count { it.listType == "white" }
    val blackCount = history.count { it.listType == "black" }
    val filtered = remember(history, query, selectedList) {
        history.filter { entry ->
            val matchesQuery = query.isBlank() ||
                entry.rawText.contains(query, ignoreCase = true) ||
                entry.verdict.contains(query, ignoreCase = true) ||
                entry.matchedNames.any { it.contains(query, ignoreCase = true) }
            val matchesList = when (selectedList) {
                "Можно брать" -> entry.listType == "white"
                "Не брать" -> entry.listType == "black"
                "Без метки" -> entry.listType == null
                else -> true
            }
            matchesQuery && matchesList
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("История сканирований", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("${history.size} из 100 · ${whiteCount} можно брать · ${blackCount} не брать", color = Color(0xFFA8B2BC))
            }
            if (history.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) { Text("Очистить") }
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Поиск по составу и найденным добавкам") },
            singleLine = true
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("Все", "Можно брать", "Не брать", "Без метки").forEach { filter ->
                FilterChip(
                    selected = selectedList == filter,
                    onClick = { selectedList = filter },
                    label = { Text(filter, maxLines = 1, softWrap = false) }
                )
            }
        }
        Text("Показано: ${filtered.size}", color = Color(0xFF8F9AA4), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(vertical = 8.dp))
        if (history.isEmpty()) {
            EmptyState("Здесь появятся ваши сканирования", "Наведите камеру на состав или выберите фото из галереи.")
        } else if (filtered.isEmpty()) {
            EmptyState("Ничего не найдено", "Измените запрос или выберите другой фильтр.")
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(filtered, key = { it.id }) { entry ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { selectedEntry = entry },
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF11161B))
                    ) {
                        Column(Modifier.padding(13.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(entry.verdict, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                Text(
                                    SimpleDateFormat("dd.MM.yy HH:mm", Locale.getDefault()).format(Date(entry.scannedAt)),
                                    color = Color(0xFF8F9AA4),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (entry.matchedNames.isNotEmpty()) {
                                Text(entry.matchedNames.joinToString(" · "), color = Color(0xFFFFB300), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Text(entry.rawText, color = Color(0xFF8F9AA4), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { onList(entry.id, "white") }) { Text("Можно брать", color = Color(0xFF00E676)) }
                                TextButton(onClick = { onList(entry.id, "black") }) { Text("Не брать", color = Color(0xFFFF5252)) }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { onDelete(entry.id) }) { Text("Удалить") }
                            }
                            entry.listType?.let {
                                Text(if (it == "white") "В белом списке" else "В чёрном списке", color = Color(0xFF8F9AA4), style = MaterialTheme.typography.labelSmall)
                            }
                            Text("Нажмите, чтобы открыть подробности", color = Color(0xFF8F9AA4), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }

    selectedEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { selectedEntry = null },
            containerColor = Color(0xFF151B21),
            title = { Text("Проверка от " + SimpleDateFormat("dd.MM.yy HH:mm", Locale.getDefault()).format(Date(entry.scannedAt))) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Text(entry.verdict, fontWeight = FontWeight.Bold)
                    if (entry.profileSummary.isNotBlank()) {
                        Text("Профиль на момент проверки", fontWeight = FontWeight.SemiBold)
                        Text(entry.profileSummary, color = Color(0xFFB8C2CB))
                    }
                    if (entry.matchedDetails.isNotEmpty()) {
                        Text("Сохранённые оценки", fontWeight = FontWeight.SemiBold)
                        entry.matchedDetails.forEach { detail ->
                            Text(detail, color = Color(0xFFB8C2CB))
                        }
                    } else if (entry.matchedNames.isNotEmpty()) {
                        Text("Найденные компоненты", fontWeight = FontWeight.SemiBold)
                        Text(entry.matchedNames.joinToString("\n"))
                    } else {
                        Text("Совпадений в локальном справочнике не найдено.")
                    }
                    Text("Распознанный текст", fontWeight = FontWeight.SemiBold)
                    Text(entry.rawText.ifBlank { "Текст не сохранён." }, color = Color(0xFFB8C2CB))
                }
            },
            confirmButton = {
                TextButton(onClick = { onRepeat(entry); selectedEntry = null }) { Text("Проверить снова") }
            },
            dismissButton = {
                TextButton(onClick = { selectedEntry = null }) { Text("Закрыть") }
            }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = Color(0xFF151B21),
            title = { Text("Очистить историю?") },
            text = { Text("Все сохранённые проверки будут удалены с этого устройства.") },
            confirmButton = {
                TextButton(onClick = { onClear(); confirmClear = false }) { Text("Очистить") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun FiltersTab(profile: ControlProfile, onChange: (ControlProfile) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Text("Мои фильтры", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Выберите, на что обращать внимание при сканировании.", color = Color(0xFFA8B2BC))
        Spacer(Modifier.height(16.dp))
        FilterSwitch("Детский контроль", "Показывает красители, для которых требуется специальная предупреждающая надпись на маркировке.", profile.kidsControl) { onChange(profile.copy(kidsControl = it)) }
        FilterSwitch("Контроль Халяль", "Помечает компоненты с неподтверждённым статусом; это предупреждение, а не утверждение, что добавка запрещена.", profile.halalControl) { onChange(profile.copy(halalControl = it)) }
        FilterSwitch("Без добавленного сахара", "Ищет сахар, сиропы, мёд, фруктозу, декстрозу и мальтодекстрин в списке ингредиентов.", profile.noAddedSugar) { onChange(profile.copy(noAddedSugar = it)) }
        FilterSwitch("Аллергены", "Молоко, глютен, соя, орехи и другие основные аллергены.", profile.allergenControl) { onChange(profile.copy(allergenControl = it)) }
        FilterSwitch("Веган", "Помечает компоненты животного или неопределённого происхождения. Предупреждение требует проверки состава и сведений производителя.", profile.veganControl) { onChange(profile.copy(veganControl = it)) }
        Spacer(Modifier.height(12.dp))
        Surface(color = Color(0xFF14251D), shape = RoundedCornerShape(14.dp)) {
            Text("Важно: статусы справочные и не заменяют этикетку, медицинские рекомендации или сертификат Halal/Vegan. Состав и происхождение некоторых добавок зависят от производителя.", modifier = Modifier.padding(14.dp), color = Color(0xFFB9DCC9), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun FilterSwitch(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF11161B)), modifier = Modifier.fillMaxWidth().padding(bottom = 9.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = Color(0xFF8F9AA4), style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun AdditiveRow(additive: Additive, onClick: () -> Unit) {
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = Color(0xFF11161B)), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (additive.code.isBlank()) additive.name else "${additive.code} · ${additive.name}", fontWeight = FontWeight.SemiBold)
                Text(additive.category, color = Color(0xFF8F9AA4), style = MaterialTheme.typography.labelSmall)
            }
            StatusBadge(hazardToStatus(additive.hazard))
        }
    }
}

@Composable
private fun ResultRow(match: IngredientMatch, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (match.additive.code.isBlank()) match.additive.name else "${match.additive.code} · ${match.additive.name}", fontWeight = FontWeight.SemiBold)
            Text(listOfNotNull(match.reason, match.warning, match.additive.purpose).joinToString(" · "), color = Color(0xFF8F9AA4), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                when (match.confidence) {
                    MatchConfidence.EXACT_CODE -> "Совпадение по E-коду"
                    MatchConfidence.EXACT_NAME -> "Точное совпадение по названию"
                    MatchConfidence.SYNONYM -> "Совпадение по синониму"
                    MatchConfidence.FUZZY -> "Приблизительное совпадение — проверьте текст"
                },
                color = if (match.confidence == MatchConfidence.FUZZY) Color(0xFFFFB300) else Color(0xFF78909C),
                style = MaterialTheme.typography.labelSmall
            )
        }
        StatusBadge(match.status)
    }
    HorizontalDivider(color = Color(0xFF26313A))
}

@Composable
private fun StatusBadge(status: MatchStatus) {
    val (label, color) = when (status) {
        MatchStatus.SAFE -> "НИЗКИЙ РИСК" to Color(0xFF00E676)
        MatchStatus.CAUTION -> "ВНИМАНИЕ" to Color(0xFFFFB300)
        MatchStatus.AVOID -> "НЕЖЕЛАТЕЛЬНО" to Color(0xFFFF5252)
    }
    Surface(color = color.copy(alpha = 0.13f), shape = RoundedCornerShape(8.dp)) {
        Text(label, color = color, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun AdditiveDetails(additive: Additive, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF151B21),
        title = { Text(if (additive.code.isBlank()) additive.name else "${additive.code} · ${additive.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                StatusBadge(hazardToStatus(additive.hazard))
                Text("Основание оценки: ${when (additive.hazard.trim().uppercase(Locale.ROOT)) {
                    "LOW" -> "низкий уровень в справочнике"
                    "MEDIUM" -> "умеренный уровень; важны количество и частота"
                    "HIGH" -> "повышенный уровень в справочнике"
                    else -> "недостаточно подтверждённых данных"
                }}", color = Color(0xFFB8C2CB))
                HorizontalDivider(color = Color(0xFF26313A))
                Text("Доказательность записи", fontWeight = FontWeight.SemiBold)
                Text(
                    additive.evidenceLevel.labelRu,
                    color = if (additive.evidenceLevel == EvidenceLevel.NOT_REVIEWED) Color(0xFFFFB300) else Color(0xFF00E676),
                    fontWeight = FontWeight.Medium
                )
                if (additive.evidenceLevel == EvidenceLevel.NOT_REVIEWED) {
                    Text(
                        "Для этой записи не указан проверенный внешний источник и дата проверки. Это справочная информация, а не подтверждённое заключение.",
                        color = Color(0xFFB8C2CB),
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    Text("Источник: ${additive.evidenceSource.orEmpty()}", color = Color(0xFFB8C2CB))
                    Text("Ссылка: ${additive.evidenceUrl.orEmpty()}", color = Color(0xFF8F9AA4), style = MaterialTheme.typography.bodySmall)
                    Text("Дата проверки: ${additive.reviewedAt.orEmpty()}", color = Color(0xFFB8C2CB), style = MaterialTheme.typography.bodySmall)
                }
                if (additive.hazard.trim().uppercase(Locale.ROOT) !in setOf("LOW", "MEDIUM", "HIGH")) {
                    Text("Оценка ограничена: в справочнике нет подтверждённых данных об уровне риска. Это не означает, что компонент безопасен.", color = Color(0xFFFFB300))
                }
                Text(additive.description)
                Text("Зачем добавляют: ${additive.purpose}", color = Color(0xFFB8C2CB))
                Text("Детская маркировка: ${if (additive.kidsSafe) "специальная надпись не требуется" else "требуется предупреждение о возможном влиянии на активность и внимание"}")
                Text("Халяль: ${when { additive.isHaram -> "запрещено: свинина или продукт её переработки"; additive.isHalal -> "обычно подходит по происхождению"; else -> "источник/статус требует проверки" }}")
                Text("Веган: ${if (additive.isVegan) "обычно подходит" else "может быть животное или неопределённое сырьё"}")
                if (additive.isAllergen) Text("Аллергенный компонент или потенциальный источник аллергена", color = Color(0xFFFFB300))
                if (additive.hasSugar) Text("Учитывается фильтром «Без добавленного сахара»", color = Color(0xFFFF5252))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Понятно") } }
    )
}

@Composable
private fun EmptyState(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Color(0xFF8F9AA4))
    }
}

private fun hazardToStatus(hazard: String) = when (hazard) {
    "LOW" -> MatchStatus.SAFE
    "HIGH" -> MatchStatus.AVOID
    else -> MatchStatus.CAUTION
}

private fun vibrate(context: android.content.Context) {
    runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(android.content.Context.VIBRATOR_SERVICE) as Vibrator
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(45L)
        }
    }
}
