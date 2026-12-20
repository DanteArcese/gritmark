package dev.gritmark.core.platform

import android.content.Context
import androidx.camera.core.ImageProxy
import java.io.Closeable

/** One GPS fix, whichever location API produced it. */
data class Fix(val time: Long, val lat: Double, val lon: Double, val altitude: Double?, val accuracy: Double?, val speed: Double?)

/**
 * Location updates. The GitHub build uses Google's fused provider; the F-Droid build (no
 * proprietary libraries allowed) uses Android's own GPS provider. Callbacks arrive on the main thread.
 */
interface LocationSource {
    /** Fixes about once a second until [stop]. Location permission must already be granted. */
    fun start(onFix: (Fix) -> Unit)
    fun stop()
    /** One rough current position (for centring a map), or null. */
    fun current(onResult: (Fix?) -> Unit)
}

/** Reads EAN/UPC barcodes from camera frames: ML Kit (GitHub build) or ZXing (F-Droid build). */
interface BarcodeDecoder : Closeable {
    /** Decodes one frame and must close [frame] when done; [onCode] gets the digits or null. */
    fun decode(frame: ImageProxy, onCode: (String?) -> Unit)
}

/** What differs between the GitHub and F-Droid builds; each flavour's source set implements [FlavorPlatform]. */
object Platform {
    fun location(context: Context): LocationSource = FlavorPlatform.location(context)
    /** Null if the decoder couldn't start. */
    fun barcodeDecoder(): BarcodeDecoder? = runCatching { FlavorPlatform.barcodeDecoder() }.getOrNull()
}
