package com.nshepperd.escript.qr

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

object Qr {
    /**
     * The QR format tops out near 2900 bytes and the encoder throws past that.
     * Tokens are far shorter, so refuse anything long rather than risk it.
     */
    private const val MAX_QR_CONTENT_LENGTH = 1024

    /** ZXing's Code 128 encoder rejects inputs longer than 80 characters. */
    private const val MAX_BARCODE_CONTENT_LENGTH = 80

    /**
     * Makes a QR code bitmap for [content], or null when it cannot be encoded.
     * Uses error correction level Q to match official Australian eScript QR codes.
     */
    fun encode(content: String, size: Int = 1024): Bitmap? =
        encodeQrMatrix(content, size)?.toBitmap()

    /**
     * Makes a Code 128 linear barcode bitmap for [content], or null when it
     * cannot be encoded. Matches the 1D fallback barcode on official eScript pages.
     */
    fun encodeBarcode(content: String, width: Int = 1024, height: Int = 256): Bitmap? =
        encodeBarcodeMatrix(content, width, height)?.toBitmap()

    internal fun encodeQrMatrix(content: String, size: Int = 1024): BitMatrix? {
        if (content.isEmpty() || content.length > MAX_QR_CONTENT_LENGTH) return null
        return runCatching {
            MultiFormatWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                size,
                size,
                mapOf(
                    EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.Q,
                    EncodeHintType.MARGIN to 1,
                ),
            )
        }.getOrNull()
    }

    internal fun encodeBarcodeMatrix(
        content: String,
        width: Int = 1024,
        height: Int = 256,
    ): BitMatrix? {
        if (content.isEmpty() || content.length > MAX_BARCODE_CONTENT_LENGTH) return null
        if (!content.all { it.code in 32..126 }) return null
        return runCatching {
            MultiFormatWriter().encode(
                content,
                BarcodeFormat.CODE_128,
                width,
                height,
                mapOf(EncodeHintType.MARGIN to 12),
            )
        }.getOrNull()
    }

    private fun BitMatrix.toBitmap(): Bitmap {
        val w = width
        val h = height
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val offset = y * w
            for (x in 0 until w) {
                pixels[offset + x] = if (get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.RGB_565)
    }
}
