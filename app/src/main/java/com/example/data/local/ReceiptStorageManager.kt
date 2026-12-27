package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Manages app-private transaction receipt photos imported via the zero-permission
 * Android Photo Picker (`ActivityResultContracts.PickVisualMedia`).
 * Files live inside `filesDir/receipts/<safeUid>/<safeTxId>.jpg`, excluded from cloud backup.
 */
object ReceiptStorageManager {
  private const val RECEIPTS_DIR = "receipts"
  private const val MAX_RECEIPT_DIMENSION_PX = 1440
  private const val JPEG_QUALITY = 84

  fun receiptFile(context: Context, userId: String, transactionId: String): File {
    val safeUid = sanitizeSegment(userId)
    val safeTxId = sanitizeSegment(transactionId)
    val dir = File(File(context.applicationContext.filesDir, RECEIPTS_DIR), safeUid)
    if (!dir.exists()) {
      dir.mkdirs()
    }
    return File(dir, "$safeTxId.jpg")
  }

  fun existingReceiptFile(context: Context, userId: String, transactionId: String): File? {
    val file = receiptFile(context, userId, transactionId)
    return file.takeIf { it.exists() && it.length() > 0L }
  }

  suspend fun saveReceiptFromUri(
    context: Context,
    userId: String,
    transactionId: String,
    sourceUri: Uri,
  ): Result<File> = withContext(Dispatchers.IO) {
    runCatching {
      val resolver = context.applicationContext.contentResolver
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      resolver.openInputStream(sourceUri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
      } ?: error("Unable to read selected receipt image.")

      require(bounds.outWidth > 0 && bounds.outHeight > 0) {
        "Selected file is not a valid image."
      }

      val maxDim = max(bounds.outWidth, bounds.outHeight)
      var sampleSize = 1
      while (maxDim / sampleSize > MAX_RECEIPT_DIMENSION_PX * 2) {
        sampleSize *= 2
      }

      val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
      }
      val decoded = resolver.openInputStream(sourceUri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, decodeOpts)
      } ?: error("Failed to decode selected receipt image.")

      try {
        val scaled = scaleDownKeepingAspect(decoded, MAX_RECEIPT_DIMENSION_PX)
        try {
          val dest = receiptFile(context, userId, transactionId)
          FileOutputStream(dest).use { out ->
            check(scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
              "Failed to compress receipt image."
            }
          }
          dest
        } finally {
          if (scaled !== decoded) {
            scaled.recycle()
          }
        }
      } finally {
        decoded.recycle()
      }
    }
  }

  suspend fun deleteReceipt(context: Context, userId: String, transactionId: String): Boolean =
    withContext(Dispatchers.IO) {
      val file = receiptFile(context, userId, transactionId)
      !file.exists() || file.delete()
    }

  fun formatFileSize(bytes: Long): String = when {
    bytes >= 1_048_576L -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
    bytes >= 1024L -> "${(bytes / 1024.0).roundToInt()} KB"
    else -> "$bytes B"
  }

  internal fun sanitizeSegment(raw: String): String =
    raw.trim().ifBlank { "default" }.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(80)

  internal fun scaleDownKeepingAspect(source: Bitmap, maxDimensionPx: Int): Bitmap {
    val maxSide = max(source.width, source.height).coerceAtLeast(1)
    if (maxSide <= maxDimensionPx) return source
    val ratio = maxDimensionPx.toFloat() / maxSide.toFloat()
    val targetW = (source.width * ratio).roundToInt().coerceAtLeast(1)
    val targetH = (source.height * ratio).roundToInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(source, targetW, targetH, true)
  }
}
