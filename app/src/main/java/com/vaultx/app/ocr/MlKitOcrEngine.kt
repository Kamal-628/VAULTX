package com.vaultx.app.ocr

import android.graphics.Bitmap
import android.graphics.Matrix
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Bundled, 100% offline ML Kit Text Recognition (Latin v2).
 * Handles rotated images gracefully by retrying 90° / 270° / 180° when the initial pass
 * extracts very little text (e.g., sideways gallery photos without EXIF rotation tags).
 * Never logs or persists extracted text.
 */
class MlKitOcrEngine : OcrEngine {
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun recognizeBitmap(bitmap: Bitmap): OcrTextResult {
        var best = runPass(bitmap)
        if (nonWhitespaceCount(best.text) >= MIN_GOOD_CHARS) {
            return best
        }

        for (degrees in listOf(90f, 270f, 180f)) {
            val rotated = rotateBitmap(bitmap, degrees)
            try {
                val candidate = runPass(rotated)
                if (nonWhitespaceCount(candidate.text) > nonWhitespaceCount(best.text)) {
                    best = candidate
                }
                if (nonWhitespaceCount(best.text) >= MIN_GOOD_CHARS) {
                    return best
                }
            } finally {
                if (rotated !== bitmap && !rotated.isRecycled) {
                    rotated.recycle()
                }
            }
        }
        return best
    }

    private suspend fun runPass(bitmap: Bitmap): OcrTextResult =
        suspendCancellableCoroutine { cont ->
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { visionText: Text ->
                    if (cont.isActive) {
                        val lineCount = visionText.textBlocks.sumOf { it.lines.size }
                        cont.resume(
                            OcrTextResult(
                                text = visionText.text,
                                blockCount = visionText.textBlocks.size,
                                lineCount = lineCount,
                                width = bitmap.width,
                                height = bitmap.height
                            )
                        )
                    }
                }
                .addOnFailureListener { error ->
                    if (cont.isActive) {
                        cont.resumeWithException(error)
                    }
                }
        }

    private fun rotateBitmap(source: Bitmap, degrees: Float): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun nonWhitespaceCount(text: String): Int = text.count { !it.isWhitespace() }

    companion object {
        private const val MIN_GOOD_CHARS = 35
    }
}
