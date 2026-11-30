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
            if (granted && state == ScanState.Scanning) CameraPreview(vm::onBarcode)
            if (!granted) Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Gritmark needs the camera to read barcodes. Images never leave the phone.")
                Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }, modifier = Modifier.padding(top = 12.dp)) { Text("Allow camera") }
            }
            Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), tonalElevation = 3.dp) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (val s = state) {
                        ScanState.Scanning -> Text("Point the camera at a barcode")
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
private fun CameraPreview(onCode: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(
                Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
            ).build()
        )
    }
    DisposableEffect(Unit) { onDispose { scanner.close(); executor.shutdown() } }

    AndroidView(factory = { ctx ->
        val view = PreviewView(ctx)
        val providerFuture = ProcessCameraProvider.getInstance(ctx)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(executor) { proxy ->
                val media = proxy.image
                if (media == null) { proxy.close(); return@setAnalyzer }
                scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener { codes -> codes.firstNotNullOfOrNull { it.rawValue }?.let { c -> ContextCompat.getMainExecutor(context).execute { onCode(c) } } }
                    .addOnCompleteListener { proxy.close() }
            }
            provider.unbindAll()
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, ContextCompat.getMainExecutor(ctx))
        view
    }, modifier = Modifier.fillMaxSize(), onRelease = {
        runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
    })
}
