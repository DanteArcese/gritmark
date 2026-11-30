package dev.gritmark.nutrition.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.nutrition.data.NutritionRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import javax.inject.Inject

sealed interface ScanState {
    data object Scanning : ScanState
    data class Looking(val code: String) : ScanState
    data class Found(val foodId: Long) : ScanState
    data class NotFound(val code: String) : ScanState
    data class Failed(val code: String, val message: String) : ScanState
}

@HiltViewModel
class BarcodeScanViewModel @Inject constructor(private val repo: NutritionRepository, handle: SavedStateHandle) : ViewModel() {
    val route = handle.toRoute<BarcodeScanRoute>()
    val state = MutableStateFlow<ScanState>(ScanState.Scanning)

    fun onBarcode(code: String) {
        if (state.value != ScanState.Scanning) return
        state.value = ScanState.Looking(code)
        viewModelScope.launch {
            state.value = runCatching { repo.lookupBarcode(code) }.fold(
                onSuccess = { id -> if (id != null) ScanState.Found(id) else ScanState.NotFound(code) },
                onFailure = { ScanState.Failed(code, it.message ?: "Lookup failed") },
            )
        }
    }

    fun retry() { state.value = ScanState.Scanning }
}

@Composable
fun BarcodeScanScreen(nav: NavController, vm: BarcodeScanViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }
    val r = vm.route

    LaunchedEffect(state) {
        when (val s = state) {
            is ScanState.Found -> nav.navigate(FoodDetailRoute(s.foodId, r.date, r.meal, recipeId = r.recipeId)) { popUpTo<BarcodeScanRoute> { inclusive = true } }
            else -> Unit
        }
    }

    Scaffold(topBar = { BackTopBar("Scan barcode", { nav.popBackStack() }) }) { p ->
        Box(Modifier.fillMaxSize().padding(p)) {
            // The camera stays bound for the whole screen; it just ignores codes while a lookup runs.
            // (Removing the view mid-scan tore down the analyzer thread under a live camera → crash.)
            var cameraError by remember { mutableStateOf<String?>(null) }
            if (granted && cameraError == null) CameraPreview(active = state == ScanState.Scanning, onCode = vm::onBarcode, onError = { cameraError = it })
            cameraError?.let { Text("Camera unavailable: $it", Modifier.align(Alignment.Center).padding(24.dp)) }
            if (!granted) Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Gritmark needs the camera to read barcodes. Images never leave the phone.")
                Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }, modifier = Modifier.padding(top = 12.dp)) { Text("Allow camera") }
            }
            Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), tonalElevation = 3.dp) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (val s = state) {
                        ScanState.Scanning -> {
                            Text("Point the camera at a barcode")
                            var typed by remember { mutableStateOf("") }
                            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                androidx.compose.material3.OutlinedTextField(
                                    typed, { typed = it.filter(Char::isDigit).take(14) },
                                    label = { Text("Or type the number") }, singleLine = true, modifier = Modifier.weight(1f),
                                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                                )
                                Button(enabled = typed.length >= 8, onClick = { vm.onBarcode(typed) }) { Text("Look up") }
                            }
                        }
                        is ScanState.Looking -> Row { CircularProgressIndicator(Modifier.padding(end = 12.dp)); Text("Looking up ${s.code}…") }
                        is ScanState.Found -> Text("Found it")
                        is ScanState.NotFound -> {
                            Text("${s.code} isn't in Open Food Facts or USDA.", style = MaterialTheme.typography.bodyLarge)
                            Button(onClick = {
                                nav.navigate(CustomFoodRoute(barcode = s.code, date = r.date, meal = r.meal, recipeId = r.recipeId)) { popUpTo<BarcodeScanRoute> { inclusive = true } }
                            }, modifier = Modifier.fillMaxWidth()) { Text("Enter it from the label") }
                            Button(onClick = vm::retry, modifier = Modifier.fillMaxWidth()) { Text("Scan again") }
                        }
                        is ScanState.Failed -> {
                            Text("Couldn't look up ${s.code}: ${s.message}")
                            Button(onClick = vm::retry, modifier = Modifier.fillMaxWidth()) { Text("Try again") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Row(content: @Composable () -> Unit) =
    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) { content() }

@androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
@Composable
private fun CameraPreview(active: Boolean, onCode: (String) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val isActive by androidx.compose.runtime.rememberUpdatedState(active)
    val codeCallback by androidx.compose.runtime.rememberUpdatedState(onCode)
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        runCatching {
            BarcodeScanning.getClient(
                BarcodeScannerOptions.Builder().setBarcodeFormats(
                    Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
                ).build()
            )
        }.getOrNull()
    }
    if (scanner == null) { LaunchedEffect(Unit) { onError("the barcode reader couldn't start") }; return }
    val analysis = remember { ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build() }
    val preview = remember { Preview.Builder().build() }
    val closed = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val providerRef = remember { java.util.concurrent.atomic.AtomicReference<ProcessCameraProvider?>(null) }

    DisposableEffect(Unit) {
        analysis.setAnalyzer(executor) { proxy ->
            try {
                val media = proxy.image
                if (closed.get() || !isActive || media == null) { proxy.close(); return@setAnalyzer }
                scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener { codes ->
                        val c = codes.firstNotNullOfOrNull { it.rawValue } ?: return@addOnSuccessListener
                        ContextCompat.getMainExecutor(context).execute { if (!closed.get()) codeCallback(c) }
                    }
                    .addOnCompleteListener { proxy.close() }
            } catch (e: Exception) {
                proxy.close() // e.g. the scanner was closed between frames
            }
        }
        onDispose {
            // Order matters: stop frames, unbind the camera, then release the scanner and thread.
            closed.set(true)
            analysis.clearAnalyzer()
            runCatching { providerRef.get()?.unbind(preview, analysis) }
            scanner.close()
            executor.shutdown()
        }
    }

    AndroidView(factory = { ctx ->
        val view = PreviewView(ctx)
        preview.surfaceProvider = view.surfaceProvider
        val providerFuture = ProcessCameraProvider.getInstance(ctx)
        providerFuture.addListener({
            if (closed.get()) return@addListener
            try {
                val provider = providerFuture.get()
                providerRef.set(provider)
                provider.unbind(preview, analysis)
                provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (e: Exception) {
                onError(e.message ?: e.javaClass.simpleName)
            }
        }, ContextCompat.getMainExecutor(ctx))
        view
    }, modifier = Modifier.fillMaxSize())
}
