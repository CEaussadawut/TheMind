package com.themind.game.network

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * High-contrast QR codes for the host lobby: deep-cosmos modules on crisp white with a 2-module
 * quiet zone. ZXing scales by whole-module multiples, so every module edge lands on a pixel
 * boundary and phone cameras lock on instantly.
 */
object QrCodeRenderer {
    const val MODULE_COLOR: Int = 0xFF070816.toInt()
    const val BACKGROUND_COLOR: Int = 0xFFFFFFFF.toInt()

    private const val MIN_SIZE = 64
    private const val MAX_SIZE = 2048

    /** Encodes [content] into a square module matrix of roughly [sizePx]; null if it cannot be encoded. */
    fun encodeMatrix(content: String, sizePx: Int): BitMatrix? {
        if (content.isBlank()) return null
        val size = sizePx.coerceIn(MIN_SIZE, MAX_SIZE)
        val hints = mapOf(
            EncodeHintType.MARGIN to 2,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8"
        )
        return runCatching { QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints) }.getOrNull()
    }

    /** Converts a module matrix into ARGB pixels (row-major). */
    fun toPixels(matrix: BitMatrix): IntArray {
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                pixels[offset + x] = if (matrix[x, y]) MODULE_COLOR else BACKGROUND_COLOR
            }
        }
        return pixels
    }

    fun render(content: String, sizePx: Int): Bitmap? {
        val matrix = encodeMatrix(content, sizePx) ?: return null
        return runCatching {
            Bitmap.createBitmap(toPixels(matrix), matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }
}
