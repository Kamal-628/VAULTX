package com.vaultx.app.ocr

import android.graphics.Bitmap

data class OcrTextResult(
    val text: String,
    val blockCount: Int,
    val lineCount: Int,
    val width: Int,
    val height: Int
)

/**
 * Abstraction for on-device offline text recognition.
 * Implementations must never call remote APIs or log extracted document text.
 */
interface OcrEngine {
    suspend fun recognizeBitmap(bitmap: Bitmap): OcrTextResult
}
