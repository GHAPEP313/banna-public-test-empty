package com.jaafar.prismdownload

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Public Download/TRISM+/<type> publishing.
 *
 * Downloads themselves stay in app-specific staging while bytes are
 * arriving: scoped storage does not allow a targetSdk 35 app to write
 * arbitrary public Download paths with File APIs, and multi-part /
 * torrent writers need real seekable files. When a download completes,
 * the finished file is copied into MediaStore.Downloads with
 * RELATIVE_PATH=Download/TRISM+/<type>, a real MIME type and
 * IS_PENDING cleared only after the copy. MediaProvider therefore
 * indexes video/audio/images in their media collections too, so they
 * appear in the gallery; no broad storage permission is requested on
 * Android 10+. Android 8/9 use the legacy public directory plus a
 * media scan (WRITE_EXTERNAL_STORAGE is declared maxSdk 28).
 */
object PublicDownloads {
    data class Published(
        val uri: String,
        val path: String,
        val displayName: String
    )

    fun publicRoot(folderName: String?): File {
        @Suppress("DEPRECATION")
        val downloads = Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_DOWNLOADS
        )
        return File(downloads, DownloadPaths.appFolder(folderName))
    }

    fun publicDirectory(
        folderName: String?,
        category: String?,
        fileName: String = ""
    ): File = File(
        publicRoot(folderName),
        DownloadPaths.categoryFolder(category, fileName)
    )

    fun stagingRoot(context: Context, folderName: String?): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "downloads-staging")
        val root = File(
            File(base, DownloadPaths.appFolder(folderName)),
            ".staging"
        ).apply { mkdirs() }
        // A finished staging file waiting to publish must never create
        // a duplicate gallery album from Android/data.
        runCatching {
            val marker = File(root, ".nomedia")
            if (!marker.exists()) marker.createNewFile()
        }
        return root
    }

    fun stagingDirectory(
        context: Context,
        folderName: String?,
        category: String?,
        fileName: String = ""
    ): File = File(
        stagingRoot(context, folderName),
        DownloadPaths.categoryFolder(category, fileName)
    ).apply { mkdirs() }

    /** Names already present in the public category folder. */
    fun existingNames(
        context: Context,
        folderName: String?,
        category: String?,
        fileName: String = ""
    ): Set<String> {
        val names = mutableSetOf<String>()
        runCatching {
            publicDirectory(folderName, category, fileName)
                .listFiles()?.forEach { names += it.name }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relative = DownloadPaths.relativePath(
                folderName, category, fileName
            )
            runCatching {
                context.contentResolver.query(
                    MediaStore.Downloads.getContentUri(
                        MediaStore.VOLUME_EXTERNAL_PRIMARY
                    ),
                    arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                    "${MediaStore.MediaColumns.RELATIVE_PATH}=?",
                    arrayOf("$relative/"),
                    null
                )?.use { cursor ->
                    val index = cursor.getColumnIndex(
                        MediaStore.MediaColumns.DISPLAY_NAME
                    )
                    while (index >= 0 && cursor.moveToNext()) {
                        cursor.getString(index)?.let { names += it }
                    }
                }
            }
        }
        return names
    }

    fun publish(
        context: Context,
        source: File,
        folderName: String?,
        category: String?,
        displayName: String = source.name,
        subDirectory: String = ""
    ): Published {
        if (!source.isFile) throw IOException("completed file is missing")
        val cleanName = FileTypes.sanitize(displayName)
        val relative = DownloadPaths.relativePath(
            folderName, category, cleanName, subDirectory
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            publishMediaStore(context, source, relative, cleanName)
        } else {
            publishLegacy(context, source, relative, cleanName)
        }
    }

    private fun publishMediaStore(
        context: Context,
        source: File,
        relativePath: String,
        displayName: String
    ): Published {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(
            MediaStore.VOLUME_EXTERNAL_PRIMARY
        )
        // Crash recovery: if a previous run published this exact file
        // but died before persisting mediaUri, reuse that entry rather
        // than creating a duplicate in the gallery.
        findExisting(context, relativePath, displayName, source.length())
            ?.let { return it }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(
                MediaStore.MediaColumns.MIME_TYPE,
                DownloadPaths.mimeType(displayName)
            )
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$relativePath/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw IOException("MediaStore refused the download")
        try {
            val output = resolver.openOutputStream(uri, "w")
                ?: throw IOException("MediaStore output unavailable")
            output.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
            }
            val publishedValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
                put(MediaStore.MediaColumns.SIZE, source.length())
            }
            if (resolver.update(uri, publishedValues, null, null) <= 0) {
                throw IOException("MediaStore publish failed")
            }
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        val published = describe(context, uri, relativePath, displayName)
        if (DownloadPaths.isGalleryMedia(published.displayName)) {
            // MediaStore already indexed the row; this extra scan
            // nudges OEM galleries (Xiaomi included) to refresh the
            // Download/TRISM+ album immediately.
            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(published.path),
                    arrayOf(DownloadPaths.mimeType(published.displayName)),
                    null
                )
            }
        }
        return published
    }

    private fun findExisting(
        context: Context,
        relativePath: String,
        displayName: String,
        size: Long
    ): Published? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val collection = MediaStore.Downloads.getContentUri(
            MediaStore.VOLUME_EXTERNAL_PRIMARY
        )
        return runCatching {
            context.contentResolver.query(
                collection,
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.IS_PENDING,
                    MediaStore.MediaColumns.OWNER_PACKAGE_NAME
                ),
                "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND " +
                    "${MediaStore.MediaColumns.DISPLAY_NAME}=?",
                arrayOf("$relativePath/", displayName),
                null
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val sizeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val pendingIndex = cursor.getColumnIndex(
                    MediaStore.MediaColumns.IS_PENDING
                )
                val ownerIndex = cursor.getColumnIndex(
                    MediaStore.MediaColumns.OWNER_PACKAGE_NAME
                )
                while (cursor.moveToNext()) {
                    val owner = if (ownerIndex >= 0) {
                        cursor.getString(ownerIndex)
                    } else null
                    val pending = if (pendingIndex >= 0) {
                        cursor.getInt(pendingIndex)
                    } else 0
                    val existingSize = if (sizeIndex >= 0) {
                        cursor.getLong(sizeIndex)
                    } else -1L
                    if (owner == context.packageName && pending == 0 &&
                        existingSize == size && idIndex >= 0
                    ) {
                        val uri = Uri.withAppendedPath(
                            collection, cursor.getLong(idIndex).toString()
                        )
                        return@use describe(
                            context, uri, relativePath, displayName
                        )
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun describe(
        context: Context,
        uri: Uri,
        relativePath: String,
        fallbackName: String
    ): Published {
        var actualName = fallbackName
        var actualPath = ""
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.DATA
                ),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(
                        MediaStore.MediaColumns.DISPLAY_NAME
                    )
                    val dataIndex = cursor.getColumnIndex(
                        MediaStore.MediaColumns.DATA
                    )
                    if (nameIndex >= 0) {
                        cursor.getString(nameIndex)?.let { actualName = it }
                    }
                    if (dataIndex >= 0) {
                        actualPath = cursor.getString(dataIndex).orEmpty()
                    }
                }
            }
        }
        if (actualPath.isBlank()) {
            @Suppress("DEPRECATION")
            val root = Environment.getExternalStorageDirectory()
            actualPath = File(File(root, relativePath), actualName).absolutePath
        }
        return Published(uri.toString(), actualPath, actualName)
    }

    private fun publishLegacy(
        context: Context,
        source: File,
        relativePath: String,
        displayName: String
    ): Published {
        @Suppress("DEPRECATION")
        val root = Environment.getExternalStorageDirectory()
        val directory = File(root, relativePath)
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("public download folder unavailable")
        }
        var target = File(directory, displayName)
        var counter = 1
        while (target.exists()) {
            val base = displayName.substringBeforeLast('.', displayName)
            val ext = displayName.substringAfterLast('.', "")
            target = File(
                directory,
                if (ext.isBlank()) "$base-$counter" else "$base-$counter.$ext"
            )
            counter++
        }
        source.inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        if (!target.isFile || target.length() != source.length()) {
            runCatching { target.delete() }
            throw IOException("public download copy failed")
        }
        // Legacy Android needs an explicit scan for gallery visibility.
        MediaScannerConnection.scanFile(
            context,
            arrayOf(target.absolutePath),
            arrayOf(DownloadPaths.mimeType(target.name)),
            null
        )
        return Published("", target.absolutePath, target.name)
    }

    /**
     * Actual byte size of a published copy, or null when it cannot be
     * measured. For MediaStore entries the file descriptor's stat
     * size is used (the SIZE column is a value we wrote ourselves, so
     * it proves nothing); the column is only a fallback. Legacy
     * (Android 8/9) publishes are plain files measured directly.
     * Callers delete the app-specific source only when this equals
     * the source size.
     */
    fun publishedSize(
        context: Context,
        published: Published
    ): Long? {
        if (published.uri.isNotBlank()) {
            val uri = runCatching { Uri.parse(published.uri) }
                .getOrNull()
            if (uri != null) {
                val statSize = runCatching {
                    context.contentResolver
                        .openFileDescriptor(uri, "r")?.use { it.statSize }
                }.getOrNull()
                if (statSize != null && statSize >= 0L) return statSize
                val columnSize = runCatching {
                    context.contentResolver.query(
                        uri,
                        arrayOf(MediaStore.MediaColumns.SIZE),
                        null, null, null
                    )?.use { cursor ->
                        val index = cursor.getColumnIndex(
                            MediaStore.MediaColumns.SIZE
                        )
                        if (index >= 0 && cursor.moveToFirst()) {
                            cursor.getLong(index)
                        } else null
                    }
                }.getOrNull()
                if (columnSize != null && columnSize >= 0L) {
                    return columnSize
                }
            }
        }
        val file = File(published.path)
        return if (file.isFile) file.length() else null
    }

    fun openInputStream(context: Context, uriText: String): InputStream? {
        if (uriText.isBlank()) return null
        return runCatching {
            context.contentResolver.openInputStream(Uri.parse(uriText))
        }.getOrNull()
    }

    fun delete(context: Context, uriText: String): Boolean {
        if (uriText.isBlank()) return false
        return runCatching {
            context.contentResolver.delete(Uri.parse(uriText), null, null) > 0
        }.getOrDefault(false)
    }

    fun rename(
        context: Context,
        uriText: String,
        currentPath: String,
        newName: String
    ): Published? {
        if (uriText.isBlank()) return null
        val uri = Uri.parse(uriText)
        val cleanName = FileTypes.sanitize(newName)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
            put(
                MediaStore.MediaColumns.MIME_TYPE,
                DownloadPaths.mimeType(cleanName)
            )
        }
        val updated = runCatching {
            context.contentResolver.update(uri, values, null, null)
        }.getOrDefault(0)
        if (updated <= 0) return null
        val parent = File(currentPath).parentFile
        val relative = parent?.let {
            @Suppress("DEPRECATION")
            val root = Environment.getExternalStorageDirectory()
            runCatching {
                it.canonicalPath.removePrefix(root.canonicalPath)
                    .trim('/')
            }.getOrDefault("")
        }.orEmpty()
        return describe(context, uri, relative, cleanName)
    }
}
