package com.nshepperd.escript.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class QrTest {

    @Test
    fun `qr encodes bare token with error correction Q`() {
        val token = "A1B2C3D4E5F6G7H8I9"
        val matrix = Qr.encodeQrMatrix(token, size = 512)
        assertNotNull(matrix)

        val decoded = decode(matrix!!)
        assertEquals(BarcodeFormat.QR_CODE, decoded.barcodeFormat)
        assertEquals(token, decoded.text)
        assertEquals("Q", decoded.resultMetadata[ResultMetadataType.ERROR_CORRECTION_LEVEL])
    }

    @Test
    fun `barcode encodes bare token as code 128`() {
        val token = "A1B2C3D4E5F6G7H8I9"
        val matrix = Qr.encodeBarcodeMatrix(token, width = 1024, height = 256)
        assertNotNull(matrix)

        val decoded = decode(matrix!!)
        assertEquals(BarcodeFormat.CODE_128, decoded.barcodeFormat)
        assertEquals(token, decoded.text)
    }

    @Test
    fun `invalid inputs return null cleanly`() {
        assertNull(Qr.encodeQrMatrix(""))
        assertNull(Qr.encodeQrMatrix("A".repeat(2000)))
        assertNull(Qr.encodeBarcodeMatrix(""))
        assertNull(Qr.encodeBarcodeMatrix("A".repeat(81)))
        assertNull(Qr.encodeBarcodeMatrix("TOKEN\nWITH\tCTRL"))
        assertNull(Qr.encodeBarcodeMatrix("TOKEN—NONASCII"))
    }

    private fun decode(matrix: BitMatrix) =
        MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(BitMatrixLuminanceSource(matrix))))

    private class BitMatrixLuminanceSource(
        private val matrix: BitMatrix,
    ) : LuminanceSource(matrix.width, matrix.height) {
        override fun getRow(y: Int, row: ByteArray?): ByteArray {
            val out = if (row != null && row.size >= width) row else ByteArray(width)
            for (x in 0 until width) {
                out[x] = if (matrix.get(x, y)) 0 else 0xFF.toByte()
            }
            return out
        }

        override fun getMatrix(): ByteArray {
            val out = ByteArray(width * height)
            for (y in 0 until height) {
                val offset = y * width
                for (x in 0 until width) {
                    out[offset + x] = if (matrix.get(x, y)) 0 else 0xFF.toByte()
                }
            }
            return out
        }
    }
}
