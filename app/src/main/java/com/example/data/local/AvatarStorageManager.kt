package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Manages app-private user profile avatars imported via the zero-permission Android Photo Picker
 * (`ActivityResultContracts.PickVisualMedia`). Files live inside `filesDir/avatars/` and are
 * excluded from cloud backups by `android:allowBackup="false"` and `backup_rules.xml`.
 */
object AvatarStorageManager {
  private const val AVATARS_DIR = "avatars"
  private const val MAX_AVATAR_PX = 256
  private const val JPEG_QUALITY = 88

  fun avatarFile(context: Context, userId: String): File {
    val safeUid = userId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
    val dir = File(context.applicationContext.filesDir, AVATARS_DIR)
    if (!dir.exists()) {
      dir.mkdirs()
    }
    return File(dir, "$safeUid.jpg")
  }

  fun existingAvatarFile(context: Context, userId: String): File? {
    val file = avatarFile(context, userId)
    return file.takeIf { it.exists() && it.length() > 0L }
  }

  suspend fun saveAvatarFromUri(
    context: Context,
    userId: String,
    sourceUri: Uri,
  ): Result<File> = withContext(Dispatchers.IO) {
    runCatching {
      val resolver = context.applicationContext.contentResolver
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      resolver.openInputStream(sourceUri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
      } ?: error("Unable to read selected image.")

      require(bounds.outWidth > 0 && bounds.outHeight > 0) {
        "Selected file is not a valid image."
      }

      val maxDim = max(bounds.outWidth, bounds.outHeight)
      var sampleSize = 1
      while (maxDim / sampleSize > MAX_AVATAR_PX * 2) {
        sampleSize *= 2
      }

      val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
      }
      val decoded = resolver.openInputStream(sourceUri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, decodeOpts)
      } ?: error("Failed to decode selected image.")

      try {
        val squareBitmap = centerCropAndScale(decoded, MAX_AVATAR_PX)
        try {
          val dest = avatarFile(context, userId)
          FileOutputStream(dest).use { out ->
            check(squareBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
              "Failed to compress avatar image."
            }
          }
          dest
        } finally {
          if (squareBitmap !== decoded) {
            squareBitmap.recycle()
          }
        }
      } finally {
        decoded.recycle()
      }
    }
  }

  suspend fun clearAvatar(context: Context, userId: String): Boolean = withContext(Dispatchers.IO) {
    val file = avatarFile(context, userId)
    !file.exists() || file.delete()
  }

  internal fun centerCropAndScale(source: Bitmap, targetSizePx: Int): Bitmap {
    val side = min(source.width, source.height).coerceAtLeast(1)
    val left = (source.width - side) / 2
    val top = (source.height - side) / 2
    val cropped = Bitmap.createBitmap(source, left, top, side, side)
    if (cropped.width == targetSizePx && cropped.height == targetSizePx) {
      return cropped
    }
    return Bitmap.createScaledBitmap(cropped, targetSizePx, targetSizePx, true).also {
      if (cropped !== source && cropped !== it) {
        cropped.recycle()
      }
    }
  }
}
