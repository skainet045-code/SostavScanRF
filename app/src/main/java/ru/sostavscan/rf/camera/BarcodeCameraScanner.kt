package ru.sostavscan.rf.camera

import android.annotation.SuppressLint
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.Barcode
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import ru.sostavscan.rf.data.Gtin
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@SuppressLint("UnsafeOptInUsageError")
@Composable
fun BarcodeCameraScanner(
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    onDetected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val onDetectedState by rememberUpdatedState(onDetected)
    val options = remember {
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_EAN_13,
                Barcode.FORMAT_EAN_8,
                Barcode.FORMAT_UPC_A,
                Barcode.FORMAT_ITF
            )
            .build()
    }
    val scanner = remember(options) { BarcodeScanning.getClient(options) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val disposed = remember { AtomicBoolean(false) }
    val lastDetected = remember { AtomicReference<String?>(null) }
    val providerRef = remember { AtomicReference<ProcessCameraProvider?>(null) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var cameraError by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        disposed.set(false)
        onDispose {
            disposed.set(true)
            runCatching { providerRef.get()?.unbindAll() }
            runCatching { scanner.close() }
            executor.shutdown()
        }
    }

    Box(modifier.background(Color(0xFF11161B)), contentAlignment = Alignment.Center) {
        if (!hasPermission) {
            Button(onClick = onRequestPermission) { Text("Разрешить камеру для штрихкода") }
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PreviewView(ctx).also { view ->
                        view.scaleType = PreviewView.ScaleType.FILL_CENTER
                        view.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        previewView = view
                    }
                },
                update = { previewView = it }
            )
            LaunchedEffect(previewView, lifecycleOwner, hasPermission) {
                val view = previewView ?: return@LaunchedEffect
                val future = ProcessCameraProvider.getInstance(context)
                future.addListener({
                    if (disposed.get()) return@addListener
                    runCatching {
                        val provider = future.get()
                        providerRef.set(provider)
                        provider.unbindAll()
                        val preview = Preview.Builder().build().also {
                            it.setSurfaceProvider(view.surfaceProvider)
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                        analysis.setAnalyzer(executor) { proxy ->
                            val mediaImage = proxy.image
                            if (disposed.get() || mediaImage == null) {
                                proxy.close()
                            } else {
                                val input = runCatching {
                                    InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
                                }.getOrNull()
                                if (input == null) {
                                    proxy.close()
                                } else {
                                    runCatching { scanner.process(input) }
                                        .onSuccess { task ->
                                            task.addOnSuccessListener { barcodes ->
                                                if (disposed.get()) return@addOnSuccessListener
                                                val code = barcodes.asSequence()
                                                    .filter { it.format in setOf(
                                                        Barcode.FORMAT_EAN_13,
                                                        Barcode.FORMAT_EAN_8,
                                                        Barcode.FORMAT_UPC_A,
                                                        Barcode.FORMAT_ITF
                                                    ) }
                                                    .mapNotNull { it.rawValue?.let(Gtin::normalize) }
                                                    .firstOrNull()
                                                if (code != null && lastDetected.getAndSet(code) != code) {
                                                    onDetectedState(code)
                                                }
                                            }.addOnCompleteListener { proxy.close() }
                                        }
                                        .onFailure { proxy.close() }
                                }
                            }
                        }
                        if (disposed.get()) {
                            provider.unbindAll()
                        } else {
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis
                            )
                            cameraError = false
                        }
                    }.onFailure {
                        cameraError = true
                    }
                }, ContextCompat.getMainExecutor(context))
            }
            if (cameraError) {
                Text("Не удалось запустить камеру. Можно ввести код вручную.", color = Color.White)
            }
        }
    }
}
