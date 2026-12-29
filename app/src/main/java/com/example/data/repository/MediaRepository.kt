package com.example.data.repository

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.example.core.graphics.CoordinateSpace
import com.example.core.model.MediaItemRecord
import com.example.data.local.AftertapeDao
import com.example.data.local.MediaMetaEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class MediaRepository(
    private val context: Context,
    private val dao: AftertapeDao,
) {
    private val refreshTrigger = MutableStateFlow(0)
    private val scannedMedia = MutableStateFlow<List<MediaItemRecord>>(emptyList())

    val mediaItems: Flow<List<MediaItemRecord>> = combine(
        scannedMedia,
        dao.observeAllMediaMeta(),
    ) { items, metaList ->
        val metaByUri = metaList.associateBy { it.mediaUri }
        items.map { item ->
            val meta = metaByUri[item.uri.toString()]
            if (meta != null) {
                item.copy(
                    isFavorite = meta.isFavorite,
                    presetId = meta.presetId ?: item.presetId,
                    originalPath = meta.originalPath,
                    isAftertapeOwned = meta.isAftertapeOwned,
                )
            } else {
                item
            }
        }
    }

    suspend fun refreshMediaStore() = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val collected = mutableListOf<MediaItemRecord>()

        collected += queryCollection(
            resolver = resolver,
            collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            },
            isVideo = false,
        )
        collected += queryCollection(
            resolver = resolver,
            collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            },
            isVideo = true,
        )

        scannedMedia.value = collected.sortedByDescending { it.dateTakenMs }
        refreshTrigger.value++
    }

    /**
     * Lightweight startup query fetching at most 1 latest photo and 1 latest video so the
     * camera launcher can render the archive thumbnail badge without a full MediaStore scan.
     */
    suspend fun loadLatestThumbnailHint(): MediaItemRecord? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val latestImage = queryCollection(
            resolver = resolver,
            collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            },
            isVideo = false,
            limit = 1,
        ).firstOrNull()
        val latestVideo = queryCollection(
            resolver = resolver,
            collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            },
            isVideo = true,
            limit = 1,
        ).firstOrNull()
        listOfNotNull(latestImage, latestVideo).maxByOrNull { it.dateTakenMs }
    }

    private fun queryCollection(
        resolver: ContentResolver,
        collection: Uri,
        isVideo: Boolean,
        limit: Int = Int.MAX_VALUE,
    ): List<MediaItemRecord> {
        val results = mutableListOf<MediaItemRecord>()
        val projection = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.DATE_ADDED)
            add(MediaStore.MediaColumns.WIDTH)
            add(MediaStore.MediaColumns.HEIGHT)
            add(MediaStore.MediaColumns.SIZE)
            if (isVideo) add(MediaStore.Video.VideoColumns.DURATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.RELATIVE_PATH)
            }
        }.toTypedArray()

        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
        } else {
            "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
        }
        val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf("%AFTERTAPE%", "AFTERTAPE_%")
        } else {
            arrayOf("AFTERTAPE_%")
        }
        val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

        runCatching {
            resolver.query(collection, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                val widthCol = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
                val heightCol = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val durCol = if (isVideo) cursor.getColumnIndex(MediaStore.Video.VideoColumns.DURATION) else -1

                while (cursor.moveToNext() && results.size < limit) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val name = cursor.getString(nameCol) ?: "AFTERTAPE"
                    val dateAddedSec = cursor.getLong(dateCol)
                    val width = if (widthCol >= 0) cursor.getInt(widthCol) else 0
                    val height = if (heightCol >= 0) cursor.getInt(heightCol) else 0
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    val duration = if (durCol >= 0) cursor.getLong(durCol) else 0L

                    results += MediaItemRecord(
                        id = id,
                        uri = uri,
                        displayName = name,
                        isVideo = isVideo,
                        dateTakenMs = dateAddedSec * 1000L,
                        durationMs = duration,
                        width = width,
                        height = height,
                        sizeBytes = size,
                        isAftertapeOwned = true,
                    )
                }
            }
        }
        return results
    }

    suspend fun savePhotoToMediaStore(
        bitmap: Bitmap,
        presetId: String,
        jpegQuality: Int,
        originalCopy: Bitmap? = null,
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val timestamp = System.currentTimeMillis()
            val fileName = "AFTERTAPE_$timestamp.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/AFTERTAPE")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val uri = context.contentResolver.insert(collection, values)
                ?: error("Unable to create MediaStore entry")

            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(70, 100), out)) {
                        "JPEG compression failed"
                    }
                } ?: error("Unable to open output stream")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                }

                val originalPath = originalCopy?.let { copy ->
                    saveOriginalCopyInternal(copy, "orig_$timestamp.jpg")
                }

                dao.upsertMediaMeta(
                    MediaMetaEntity(
                        mediaUri = uri.toString(),
                        presetId = presetId,
                        originalPath = originalPath,
                        isAftertapeOwned = true,
                    ),
                )
                refreshMediaStore()
                uri
            } catch (t: Throwable) {
                context.contentResolver.delete(uri, null, null)
                throw t
            }
        }
    }

    suspend fun saveVideoFileToMediaStore(
        tempFile: File,
        presetId: String,
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            check(tempFile.exists() && tempFile.length() > 1024L) { "Exported video file is empty or invalid" }
            val timestamp = System.currentTimeMillis()
            val fileName = "AFTERTAPE_$timestamp.mp4"
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AFTERTAPE")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val uri = context.contentResolver.insert(collection, values)
                ?: error("Unable to create video MediaStore entry")

            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    tempFile.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Unable to open video output stream")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                }
                dao.upsertMediaMeta(
                    MediaMetaEntity(
                        mediaUri = uri.toString(),
                        presetId = presetId,
                        isAftertapeOwned = true,
                    ),
                )
                refreshMediaStore()
                uri
            } catch (t: Throwable) {
                context.contentResolver.delete(uri, null, null)
                throw t
            }
        }
    }

    suspend fun recordSavedVideoMeta(uri: Uri, presetId: String, originalPath: String? = null) {
        dao.upsertMediaMeta(
            MediaMetaEntity(
                mediaUri = uri.toString(),
                presetId = presetId,
                originalPath = originalPath,
                isAftertapeOwned = true,
            ),
        )
        refreshMediaStore()
    }

    suspend fun getMediaMeta(uri: Uri): MediaMetaEntity? = dao.getMediaMeta(uri.toString())

    suspend fun toggleFavorite(item: MediaItemRecord) {
        val current = dao.getMediaMeta(item.uri.toString())
        val updated = (current ?: MediaMetaEntity(mediaUri = item.uri.toString())).copy(
            isFavorite = !(current?.isFavorite ?: item.isFavorite),
            updatedAtMs = System.currentTimeMillis(),
        )
        dao.upsertMediaMeta(updated)
    }

    suspend fun deleteMedia(item: MediaItemRecord): Boolean = withContext(Dispatchers.IO) {
        val deleted = runCatching {
            context.contentResolver.delete(item.uri, null, null) > 0
        }.getOrDefault(false)
        if (deleted) {
            item.originalPath?.let { path -> runCatching { File(path).delete() } }
            dao.deleteMediaMeta(item.uri.toString())
            refreshMediaStore()
        }
        deleted
    }

    suspend fun loadBitmapForEditing(uri: Uri, maxEdgePx: Int = 2048): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                openUriOrFile(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
                val srcW = boundsOpts.outWidth
                val srcH = boundsOpts.outHeight
                if (srcW <= 0 || srcH <= 0) return@runCatching null

                var sample = 1
                val longest = maxOf(srcW, srcH)
                while (longest / sample > maxEdgePx) sample *= 2

                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val rawBitmap = openUriOrFile(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
                    ?: return@runCatching null
                val exifOrientation = runCatching {
                    openUriOrFile(uri)?.use { stream ->
                        ExifInterface(stream).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL,
                        )
                    } ?: ExifInterface.ORIENTATION_NORMAL
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                CoordinateSpace.applyExifOrientation(rawBitmap, exifOrientation, recycleSource = true)
            }.getOrNull()
        }

    private fun openUriOrFile(uri: Uri) =
        if (uri.scheme == "file") {
            uri.path?.let { File(it).inputStream() }
        } else {
            context.contentResolver.openInputStream(uri)
        }

    private fun saveOriginalCopyInternal(bitmap: Bitmap, fileName: String): String? = runCatching {
        val dir = File(context.filesDir, "originals").apply { mkdirs() }
        val target = File(dir, fileName)
        FileOutputStream(target).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 96, out)
        }
        target.absolutePath
    }.getOrNull()

    suspend fun clearTemporaryCache(): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        val dirs = listOf(
            File(context.cacheDir, "exports"),
            File(context.cacheDir, "thumbnails"),
            File(context.cacheDir, "camera_tmp"),
        )
        dirs.forEach { dir ->
            if (dir.exists()) {
                dir.walkBottomUp().forEach { file ->
                    if (file.isFile) {
                        freed += file.length()
                        file.delete()
                    }
                }
            }
        }
        freed
    }

    suspend fun cleanStaleExportCache(maxAgeMs: Long = 24L * 60L * 60L * 1000L) = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "exports")
        if (!dir.exists()) return@withContext
        val cutoff = System.currentTimeMillis() - maxAgeMs
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoff) {
                runCatching { file.delete() }
            }
        }
    }
}
