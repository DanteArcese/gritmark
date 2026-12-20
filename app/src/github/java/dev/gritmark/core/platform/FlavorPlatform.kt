package dev.gritmark.core.platform

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageProxy
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage

/** GitHub build: Google's fused location provider and the bundled ML Kit barcode model. */
internal object FlavorPlatform {
    fun location(context: Context): LocationSource = FusedSource(context)
    fun barcodeDecoder(): BarcodeDecoder = MlKitDecoder()
}

private fun Location.fix() = Fix(
    time = time, lat = latitude, lon = longitude,
    altitude = if (hasAltitude()) altitude else null,
    accuracy = if (hasAccuracy()) accuracy.toDouble() else null,
    speed = if (hasSpeed()) speed.toDouble() else null,
)

private class FusedSource(context: Context) : LocationSource {
    private val client = LocationServices.getFusedLocationProviderClient(context)
    private var callback: LocationCallback? = null

    @SuppressLint("MissingPermission") // callers check
    override fun start(onFix: (Fix) -> Unit) {
        if (callback != null) return
        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) { result.locations.forEach { onFix(it.fix()) } }
        }
        callback = cb
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(1000L)
            .setWaitForAccurateLocation(true)
            .build()
        client.requestLocationUpdates(req, cb, Looper.getMainLooper())
    }

    override fun stop() { callback?.let { client.removeLocationUpdates(it) }; callback = null }

    @SuppressLint("MissingPermission")
    override fun current(onResult: (Fix?) -> Unit) {
        runCatching {
            client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                .addOnSuccessListener { onResult(it?.fix()) }
                .addOnFailureListener { onResult(null) }
        }.onFailure { onResult(null) }
    }
}

private class MlKitDecoder : BarcodeDecoder {
    private val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder().setBarcodeFormats(
            Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
        ).build()
    )

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    override fun decode(frame: ImageProxy, onCode: (String?) -> Unit) {
        val media = frame.image ?: run { frame.close(); onCode(null); return }
        scanner.process(InputImage.fromMediaImage(media, frame.imageInfo.rotationDegrees))
            .addOnSuccessListener { codes -> onCode(codes.firstNotNullOfOrNull { it.rawValue }) }
            .addOnFailureListener { onCode(null) }
            .addOnCompleteListener { frame.close() }
    }

    override fun close() = scanner.close()
}
