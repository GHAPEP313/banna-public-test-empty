package com.jaafar.prismdownload

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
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
        val displayName: String,
        val copiedBytes: Long = -1L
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
        fileName: String = "",
        customTreeUri: String = ""
    ): Set<String> {
        val names = mutableSetOf<String>()
        if (customTreeUri.isNotBlank()) {
            runCatching {
                val tree = Uri.parse(customTreeUri)
                val cat = DownloadPaths.categoryFolder(category, fileName)
                val catId = findChildDir(context, tree,
                    DocumentsContract.getTreeDocumentId(tree), cat)
                if (catId != null) {
                    listChildren(context, tree, catId).forEach { names += it.name }
                }
            }
            return names
        }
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
        subDirectory: String = "",
        customTreeUri: String = ""
    ): Published {
        if (!source.isFile) throw IOException("completed file is missing")
        return publishStream(
            context, { source.inputStream() }, source.length(),
            folderName, category, displayName, subDirectory, customTreeUri
        )
    }

    /**
     * Copy a stream (existing MediaStore/SAF file, for path migration)
     * into the current destination: the user's SAF tree when chosen,
     * else public Download/TRISM+/<type>. The source is never touched
     * here; callers delete it only after size verification + persist.
     */
    fun publishStream(
        context: Context,
        openInput: () -> InputStream?,
        sourceSize: Long,
        folderName: String?,
        category: String?,
        displayName: String,
        subDirectory: String = "",
        customTreeUri: String = "",
        reuseExisting: Boolean = true
    ): Published {
        val cleanName = FileTypes.sanitize(displayName)
        if (customTreeUri.isNotBlank()) {
            return publishSaf(
                context, openInput, sourceSize, Uri.parse(customTreeUri),
                DownloadPaths.categoryFolder(category, cleanName),
                cleanName, subDirectory
            )
        }
        val relative = DownloadPaths.relativePath(
            folderName, category, cleanName, subDirectory
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            publishMediaStore(context, openInput, sourceSize, relative, cleanName, reuseExisting)
        } else {
            publishLegacy(context, openInput, sourceSize, relative, cleanName)
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun publishMediaStore(
        context: Context,
        openInput: () -> InputStream?,
        sourceSize: Long,
        relativePath: String,
        displayName: String,
        reuseExisting: Boolean = true
    ): Published {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(
            MediaStore.VOLUME_EXTERNAL_PRIMARY
        )
        // Crash recovery: if a previous run published this exact file
        // but died before persisting mediaUri, reuse that entry rather
        // than creating a duplicate in the gallery.
        if (reuseExisting) {
            findExisting(context, relativePath, displayName, sourceSize)
                ?.let { return it }
        }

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
        var copied = -1L
        try {
            val output = resolver.openOutputStream(uri, "w")
                ?: throw IOException("MediaStore output unavailable")
            val input = openInput() ?: throw IOException("source unavailable")
            copied = output.use { out -> input.use { it.copyTo(out) } }
            if (sourceSize >= 0L && copied != sourceSize) {
                throw IOException("Incomplete MediaStore copy ($copied/$sourceSize bytes)")
            }
            val publishedValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
                put(MediaStore.MediaColumns.SIZE, if (sourceSize >= 0) sourceSize else copied)
            }
            if (resolver.update(uri, publishedValues, null, null) <= 0) {
                throw IOException("MediaStore publish failed")
            }
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        val published = describe(context, uri, relativePath, displayName).copy(copiedBytes = copied)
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
        openInput: () -> InputStream?,
        sourceSize: Long,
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
        val input = openInput() ?: throw IOException("source unavailable")
        val copied = input.use { inp ->
            target.outputStream().use { output -> inp.copyTo(output) }
        }
        if (!target.isFile || target.length() != copied ||
            (sourceSize >= 0 && copied != sourceSize)) {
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
        return Published("", target.absolutePath, target.name, copied)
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
        val uri = runCatching { Uri.parse(uriText) }.getOrNull() ?: return false
        if (DocumentsContract.isDocumentUri(context, uri)) {
            val done = runCatching {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            }.getOrDefault(false)
            if (done) return true
        }
        return runCatching {
            context.contentResolver.delete(uri, null, null) > 0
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
        if (DocumentsContract.isDocumentUri(context, uri)) {
            val renamed = runCatching {
                DocumentsContract.renameDocument(
                    context.contentResolver, uri, cleanName
                )
            }.getOrNull() ?: return null
            val parent = File(currentPath).parent.orEmpty()
            val path = if (parent.isBlank()) cleanName else "$parent/$cleanName"
            return Published(renamed.toString(), path, cleanName)
        }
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

    // ---- User-chosen SAF tree (custom download path) ----

    private data class SafChild(val docId: String, val name: String, val mime: String)

    private fun listChildren(
        context: Context, tree: Uri, parentDocId: String
    ): List<SafChild> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            tree, parentDocId
        )
        val out = mutableListOf<SafChild>()
        context.contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            ),
            null, null, null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                out += SafChild(
                    cursor.getString(0).orEmpty(),
                    cursor.getString(1).orEmpty(),
                    cursor.getString(2).orEmpty()
                )
            }
        }
        return out
    }

    private fun findChildDir(
        context: Context, tree: Uri, parentDocId: String, name: String
    ): String? = listChildren(context, tree, parentDocId).firstOrNull {
        it.name == name &&
            it.mime == DocumentsContract.Document.MIME_TYPE_DIR
    }?.docId

    /** Create (or reuse) nested dirs under the tree; returns leaf docId. */
    private fun ensureSafDirs(
        context: Context, tree: Uri, segments: List<String>
    ): String {
        var parentId = DocumentsContract.getTreeDocumentId(tree)
        for (segment in segments) {
            val existing = findChildDir(context, tree, parentId, segment)
            parentId = existing ?: run {
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(
                    tree, parentId
                )
                val created = DocumentsContract.createDocument(
                    context.contentResolver, parentUri,
                    DocumentsContract.Document.MIME_TYPE_DIR, segment
                ) ?: throw IOException("cannot create folder $segment")
                DocumentsContract.getDocumentId(created)
            }
        }
        return parentId
    }

    private fun publishSaf(
        context: Context,
        openInput: () -> InputStream?,
        sourceSize: Long,
        tree: Uri,
        category: String,
        displayName: String,
        subDirectory: String
    ): Published {
        val segments = mutableListOf(category)
        subDirectory.split('/', '\\')
            .map { FileTypes.sanitize(it.trim()) }
            .filter { it.isNotBlank() && it != "download.bin" && it != "." && it != ".." }
            .forEach { segments += it }
        val dirId = ensureSafDirs(context, tree, segments)
        val taken = listChildren(context, tree, dirId).map { it.name }.toMutableSet()
        var name = displayName
        var counter = 1
        while (name in taken) {
            val base = displayName.substringBeforeLast('.', displayName)
            val ext = displayName.substringAfterLast('.', "")
            name = if (ext.isBlank()) "$base-$counter" else "$base-$counter.$ext"
            counter++
        }
        val dirUri = DocumentsContract.buildDocumentUriUsingTree(tree, dirId)
        val docUri = DocumentsContract.createDocument(
            context.contentResolver, dirUri,
            DownloadPaths.mimeType(name), name
        ) ?: throw IOException("SAF refused the download")
        var copied = -1L
        try {
            val input = openInput() ?: throw IOException("source unavailable")
            val output = context.contentResolver.openOutputStream(docUri, "w")
                ?: throw IOException("SAF output unavailable")
            copied = output.use { out -> input.use { it.copyTo(out) } }
            if (sourceSize >= 0 && copied != sourceSize) {
                throw IOException("SAF copy size mismatch")
            }
        } catch (e: Exception) {
            runCatching {
                DocumentsContract.deleteDocument(context.contentResolver, docUri)
            }
            throw e
        }
        val actualName = queryDisplayName(context, docUri) ?: name
        val displayPath = treeLabel(tree) + "/" +
            segments.joinToString("/") + "/" + actualName
        // Gallery: when the chosen tree is a public folder on primary
        // storage, scan the real path so OEM galleries index it.
        if (DownloadPaths.isGalleryMedia(actualName)) {
            realPathForTree(tree)?.let { root ->
                val real = File(
                    File(root, segments.joinToString("/")), actualName
                )
                runCatching {
                    MediaScannerConnection.scanFile(
                        context, arrayOf(real.absolutePath),
                        arrayOf(DownloadPaths.mimeType(actualName)), null
                    )
                }
            }
        }
        return Published(docUri.toString(), displayPath, actualName, copied)
    }

    fun queryDisplayName(context: Context, uri: Uri): String? =
        runCatching {
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()

    fun querySize(context: Context, uriText: String): Long? {
        if (uriText.isBlank()) return null
        val uri = runCatching { Uri.parse(uriText) }.getOrNull() ?: return null
        val stat = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")
                ?.use { it.statSize }
        }.getOrNull()
        if (stat != null && stat >= 0) return stat
        return runCatching {
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.SIZE), null, null, null
            )?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
        }.getOrNull()
    }

    /** True when [uriText] is a document inside the chosen tree. */
    fun isInsideTree(uriText: String, treeUriText: String): Boolean {
        if (uriText.isBlank() || treeUriText.isBlank()) return false
        return runCatching {
            val treeId = DocumentsContract.getTreeDocumentId(Uri.parse(treeUriText))
            val docId = DocumentsContract.getDocumentId(Uri.parse(uriText))
            docId == treeId || docId.startsWith("$treeId/")
        }.getOrDefault(false)
    }

    fun isSafDocument(context: Context, uriText: String): Boolean =
        uriText.isNotBlank() && runCatching {
            DocumentsContract.isDocumentUri(context, Uri.parse(uriText))
        }.getOrDefault(false)

    /** Friendly label: primary:Download/Foo -> Download/Foo. */
    fun treeLabel(tree: Uri): String {
        val docId = runCatching {
            DocumentsContract.getTreeDocumentId(tree)
        }.getOrDefault("")
        val volume = docId.substringBefore(':', "")
        val path = docId.substringAfter(':', "")
        return when {
            path.isNotBlank() -> path
            volume == "primary" -> "التخزين الداخلي"
            volume.isNotBlank() -> volume
            else -> "مجلد مختار"
        }
    }

    fun treeLabel(treeUriText: String): String =
        if (treeUriText.isBlank()) "" else treeLabel(Uri.parse(treeUriText))

    private fun realPathForTree(tree: Uri): File? {
        val docId = runCatching {
            DocumentsContract.getTreeDocumentId(tree)
        }.getOrDefault("")
        val volume = docId.substringBefore(':', "")
        val path = docId.substringAfter(':', "")
        @Suppress("DEPRECATION")
        val root = when (volume) {
            "primary" -> Environment.getExternalStorageDirectory()
            "" -> return null
            else -> File("/storage/$volume")
        }
        return if (path.isBlank()) root else File(root, path)
    }
}
