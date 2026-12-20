package dev.gritmark.core.platform

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.camera.core.ImageProxy
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer

/** F-Droid build: only free software, so Android's GPS provider and ZXing for barcodes. */
internal object FlavorPlatform {
    fun location(context: Context): LocationSource = GpsSource(context)
    fun barcodeDecoder(): BarcodeDecoder = ZxingDecoder()
}

private fun Location.fix() = Fix(
    time = time, lat = latitude, lon = longitude,
    altitude = if (hasAltitude()) altitude else null,
    accuracy = if (hasAccuracy()) accuracy.toDouble() else null,
    speed = if (hasSpeed()) speed.toDouble() else null,
)

private class GpsSource(private val context: Context) : LocationSource {
    private val lm = context.getSystemService(LocationManager::class.java)
    private var listener: LocationListener? = null

    @SuppressLint("MissingPermission") // callers check
    override fun start(onFix: (Fix) -> Unit) {
        if (listener != null) return
        val l = LocationListener { onFix(it.fix()) }
        listener = l
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, l, Looper.getMainLooper())
    }

    override fun stop() { listener?.let { lm.removeUpdates(it) }; listener = null }

    @SuppressLint("MissingPermission")
    override fun current(onResult: (Fix?) -> Unit) {
        val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
            ?: return onResult(null)
        runCatching {
            val done = androidx.core.util.Consumer<Location?> { loc ->
                onResult((loc ?: runCatching { lm.getLastKnownLocation(provider) }.getOrNull())?.fix())
            }
            LocationManagerCompat.getCurrentLocation(lm, provider, null as androidx.core.os.CancellationSignal?, ContextCompat.getMainExecutor(context), done)
        }.onFailure { onResult(null) }
    }
}

/** ZXing on the frame's luminance (Y) plane; tries the frame as is, then turned 90°. */
internal class ZxingDecoder : BarcodeDecoder {
    private val reader = MultiFormatReader().apply {
        setHints(mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E),
            DecodeHintType.TRY_HARDER to true,
        ))
    }

    override fun decode(frame: ImageProxy, onCode: (String?) -> Unit) {
        val code = try {
            val plane = frame.planes[0]
            val w = frame.width; val h = frame.height
            val y = ByteArray(w * h)
            val buf = plane.buffer.duplicate().apply { rewind() }
            val stride = plane.rowStride
            for (row in 0 until h) { buf.position(row * stride); buf.get(y, row * w, w) }
            decodeLuminance(y, w, h)
        } catch (e: Exception) {
            null
        } finally {
            frame.close()
        }
        onCode(code)
    }

    /** Grey pixels row by row, [w] × [h]. Returns the digits (UPC-A as 12 digits) or null. */
    fun decodeLuminance(y: ByteArray, w: Int, h: Int): String? =
        tryDecode(y, w, h) ?: tryDecode(rotate(y, w, h), h, w)

    private fun tryDecode(y: ByteArray, w: Int, h: Int): String? = try {
        val r = reader.decodeWithState(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(y, w, h, 0, 0, w, h, false))))
        r.text
    } catch (e: NotFoundException) {
        null
    } catch (e: Exception) {
        null
    } finally {
        reader.reset()
    }

    private fun rotate(src: ByteArray, w: Int, h: Int): ByteArray {
        val out = ByteArray(src.size)
        for (row in 0 until h) for (col in 0 until w) out[col * h + (h - 1 - row)] = src[row * w + col]
        return out
    }

    override fun close() {}
}
