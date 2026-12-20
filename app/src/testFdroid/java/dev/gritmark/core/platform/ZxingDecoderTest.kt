package dev.gritmark.core.platform

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The F-Droid build's barcode reader on synthetic frames (a printed code as the camera sees it). */
class ZxingDecoderTest {
    /** Renders a barcode into a grey frame with a quiet margin, like the camera's Y plane. */
    private fun frame(code: String, format: BarcodeFormat, w: Int = 640, h: Int = 480): ByteArray {
        val m = MultiFormatWriter().encode(code, format, 480, 200)
        val y = ByteArray(w * h) { 0xE0.toByte() } // light background
        val ox = (w - m.width) / 2; val oy = (h - m.height) / 2
        for (r in 0 until m.height) for (c in 0 until m.width) if (m[c, r]) y[(oy + r) * w + ox + c] = 0x20
        return y
    }

    private fun rotate(src: ByteArray, w: Int, h: Int): ByteArray {
        val out = ByteArray(src.size)
        for (row in 0 until h) for (col in 0 until w) out[col * h + (h - 1 - row)] = src[row * w + col]
        return out
    }

    @Test fun readsEan13() = assertEquals("4006381333931", ZxingDecoder().decodeLuminance(frame("4006381333931", BarcodeFormat.EAN_13), 640, 480))

    @Test fun readsEan8() = assertEquals("96385074", ZxingDecoder().decodeLuminance(frame("96385074", BarcodeFormat.EAN_8), 640, 480))

    @Test fun readsUpcA() = assertEquals("036000291452", ZxingDecoder().decodeLuminance(frame("036000291452", BarcodeFormat.UPC_A), 640, 480))

    @Test fun readsAPortraitFrame() {
        // Phone held upright: the sensor image is turned 90° relative to the printed code.
        val y = rotate(frame("4006381333931", BarcodeFormat.EAN_13), 640, 480)
        assertEquals("4006381333931", ZxingDecoder().decodeLuminance(y, 480, 640))
    }

    @Test fun blankFrameIsNull() = assertNull(ZxingDecoder().decodeLuminance(ByteArray(640 * 480) { 0x80.toByte() }, 640, 480))
}
