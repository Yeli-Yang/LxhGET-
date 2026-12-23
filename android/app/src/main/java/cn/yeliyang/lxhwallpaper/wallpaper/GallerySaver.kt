package cn.yeliyang.lxhwallpaper.wallpaper

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import cn.yeliyang.lxhwallpaper.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object GallerySaver {

    fun supportsDirectMediaStoreSave(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /**
     * Permissionless gallery save on Android 10+ (API 29+) via MediaStore.
     */
    suspend fun saveToMediaStore(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String,
    ): Boolean = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext false
        val albumName = context.getString(R.string.app_short_name)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$albumName")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext false

        return@withContext try {
            val stream = resolver.openOutputStream(uri)
            if (stream == null) {
                resolver.delete(uri, null, null)
                return@withContext false
            }
            stream.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            }

            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (_: Exception) {
            resolver.delete(uri, null, null)
            false
        }
    }

    /**
     * Fallback for Android 8-9 (API 26-28) using SAF ACTION_CREATE_DOCUMENT Uri (zero storage permissions).
     */
    suspend fun copyToDocumentUri(
        context: Context,
        sourceFile: File,
        targetUri: Uri,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            } ?: return@withContext false
            true
        } catch (_: Exception) {
            false
        }
    }
}
