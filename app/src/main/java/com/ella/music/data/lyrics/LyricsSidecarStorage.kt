package com.ella.music.data.lyrics

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import com.ella.music.data.AllFilesAccess
import com.ella.music.data.isContentAudioSource
import com.ella.music.data.isFileUriAudioSource
import com.ella.music.data.isHttpAudioSource
import com.ella.music.data.lyrics.edit.TargetInspectionResult
import com.ella.music.data.model.Song
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

internal sealed interface LyricsSidecarSaveResult {
    /** [fileName] is the sidecar's display name, [location] a path or document uri for logs. */
    data class Saved(val fileName: String, val location: String) : LyricsSidecarSaveResult
    /** Streamed/remote songs (WebDAV, Navidrome, NetEase online…) have no writable folder. */
    data object RemoteUnsupported : LyricsSidecarSaveResult
    /** Neither direct file access nor a persisted SAF folder grant allows writing there. */
    data object NoWriteAccess : LyricsSidecarSaveResult
}

/**
 * Writes/reads external lyric files (`<song basename>.lrc|.ttml`) in the song's own folder.
 *
 * Resolution order for a write:
 *  1. direct [File] write next to the audio file (all-files access, legacy storage, app dirs);
 *  2. a persisted, writable SAF tree grant (scan-folder / USB picker) covering that folder,
 *     via [DocumentsContract] on the ExternalStorageProvider;
 *  3. otherwise [LyricsSidecarSaveResult.NoWriteAccess]. The audio file itself is never opened.
 */
internal object LyricsSidecarStorage {
    private const val TAG = "LyricsSidecar"
    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

    // Generic binary type: ExternalStorageProvider keeps the display name verbatim instead of
    // appending a MIME-derived extension (e.g. "song.lrc.txt").
    private const val SIDECAR_MIME_TYPE = "application/octet-stream"
    internal const val MAX_SIDECAR_BYTES = 8L * 1024L * 1024L

    private const val PREFERRED_PREFS = "lyrics_sidecar_preferred"

    /**
     * Songs whose sidecar the user saved explicitly. Their external lyrics are tried before
     * embedded ones, otherwise a song with embedded lyrics would keep showing the old text.
     */
    fun prefersSidecar(context: Context, song: Song): Boolean =
        song.path.isNotBlank() &&
            context.getSharedPreferences(PREFERRED_PREFS, Context.MODE_PRIVATE).contains(song.path.trim())

    private fun markPreferred(context: Context, song: Song) {
        context.getSharedPreferences(PREFERRED_PREFS, Context.MODE_PRIVATE).edit()
            .putLong(song.path.trim(), System.currentTimeMillis()).apply()
    }

    internal data class ExistingSidecarInspection(
        val fileName: String,
        val state: TargetInspectionResult
    )

    /**
     * Pure JVM-testable file inspection honoring [TargetInspectionResult].
     *
     * Checks existence and readability first. Files larger than [maxInlineBytes] are hashed via
     * streaming SHA-256 rather than skipped, so oversized or unreadable files are never treated
     * as empty.
     */
    internal fun inspectFileTarget(
        target: File,
        maxInlineBytes: Long = MAX_SIDECAR_BYTES
    ): TargetInspectionResult {
        if (!target.exists()) return TargetInspectionResult.NotFound
        if (!target.isFile || !target.canRead()) {
            return TargetInspectionResult.Unreadable("Sidecar file is not readable")
        }
        return runCatching {
            val length = target.length()
            if (length == 0L) return@runCatching TargetInspectionResult.Empty
            target.inputStream().use { input ->
                inspectInputStream(input, maxInlineBytes)
            }
        }.getOrElse { err ->
            TargetInspectionResult.Unreadable(err.message)
        }
    }

    internal fun inspectInputStream(
        input: InputStream,
        maxInlineBytes: Long = MAX_SIDECAR_BYTES
    ): TargetInspectionResult {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        var total = 0L
        var streamingDigest: MessageDigest? = null
        var hasNonWhitespaceByte = false

        while (true) {
            val read = input.read(chunk)
            if (read < 0) break
            if (read == 0) continue
            total += read
            if (streamingDigest == null && total <= maxInlineBytes) {
                buffer.write(chunk, 0, read)
            } else {
                if (streamingDigest == null) {
                    val md = MessageDigest.getInstance("SHA-256")
                    val buffered = buffer.toByteArray()
                    if (buffered.isNotEmpty()) {
                        md.update(buffered)
                        if (!hasNonWhitespaceByte) {
                            hasNonWhitespaceByte = containsNonWhitespaceByte(buffered, buffered.size)
                        }
                    }
                    buffer.reset()
                    streamingDigest = md
                }
                streamingDigest.update(chunk, 0, read)
                if (!hasNonWhitespaceByte) {
                    hasNonWhitespaceByte = containsNonWhitespaceByte(chunk, read)
                }
            }
        }

        if (total == 0L) return TargetInspectionResult.Empty
        if (streamingDigest != null) {
            if (!hasNonWhitespaceByte) return TargetInspectionResult.Empty
            val hex = streamingDigest.digest().joinToString("") { "%02x".format(it) }
            return TargetInspectionResult.Occupied(digest = "stream-sha256:$hex")
        }

        val bytes = buffer.toByteArray()
        val decoded = decodeLyricBytes(bytes)
        return if (decoded.isBlank()) {
            TargetInspectionResult.Empty
        } else {
            TargetInspectionResult.Occupied(digest = LyricDocumentLoader.sha256Hex(decoded))
        }
    }

    private fun containsNonWhitespaceByte(bytes: ByteArray, length: Int): Boolean {
        for (i in 0 until length) {
            val b = bytes[i].toInt() and 0xFF
            if (b != 0x20 && b != 0x09 && b != 0x0D && b != 0x0A) {
                return true
            }
        }
        return false
    }

    fun inspectExisting(
        context: Context,
        song: Song,
        format: LyricsSidecarFormat
    ): ExistingSidecarInspection? {
        val path = song.path.trim()
        if (path.isBlank() || path.isHttpAudioSource()) return null
        val localPath = when {
            path.isContentAudioSource() -> {
                val uri = Uri.parse(path)
                treeDocumentLocation(uri)?.let { location ->
                    val name = LyricsSidecarPaths.sidecarFileName(location.audioName, format) ?: return null
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(
                        location.treeUri,
                        LyricsSidecarPaths.childDocumentId(location.parentDocumentId, name)
                    )
                    return ExistingSidecarInspection(
                        fileName = name,
                        state = inspectDocumentTarget(context, docUri)
                    )
                }
                mediaStoreDataPath(context, uri) ?: return null
            }
            path.isFileUriAudioSource() -> Uri.parse(path).path ?: return null
            else -> path
        }
        val audioFile = File(localPath)
        val parent = audioFile.parentFile ?: return null
        val name = LyricsSidecarPaths.sidecarFileName(audioFile.name, format) ?: return null
        val target = File(parent, name)

        // Check direct filesystem first. If the file exists (even if unreadable or >8 MiB),
        // never silently treat it as missing.
        val directState = inspectFileTarget(target)
        if (directState !is TargetInspectionResult.NotFound) {
            return ExistingSidecarInspection(fileName = name, state = directState)
        }

        // Fall back to persisted SAF tree grants covering the parent directory.
        val parentDocumentId = LyricsSidecarPaths.storagePathToDocumentId(parent.absolutePath)
        if (parentDocumentId != null) {
            grantedTreesCovering(context, parentDocumentId, requireWrite = false).forEach { treeUri ->
                val docUri = DocumentsContract.buildDocumentUriUsingTree(
                    treeUri,
                    LyricsSidecarPaths.childDocumentId(parentDocumentId, name)
                )
                val docState = inspectDocumentTarget(context, docUri)
                if (docState !is TargetInspectionResult.NotFound) {
                    return ExistingSidecarInspection(fileName = name, state = docState)
                }
            }
        }

        return ExistingSidecarInspection(
            fileName = name,
            state = TargetInspectionResult.NotFound
        )
    }

    private fun inspectDocumentTarget(context: Context, docUri: Uri): TargetInspectionResult {
        if (!documentExists(context, docUri)) return TargetInspectionResult.NotFound
        return runCatching {
            val stream = context.contentResolver.openInputStream(docUri)
                ?: return@runCatching TargetInspectionResult.Unreadable("Unable to open SAF document")
            stream.use { inspectInputStream(it) }
        }.getOrElse { err ->
            TargetInspectionResult.Unreadable(err.message)
        }
    }

    fun save(context: Context, song: Song, format: LyricsSidecarFormat, content: String): LyricsSidecarSaveResult =
        saveInternal(context, song, format, content).also { result ->
            if (result is LyricsSidecarSaveResult.Saved) markPreferred(context, song)
        }

    private fun saveInternal(context: Context, song: Song, format: LyricsSidecarFormat, content: String): LyricsSidecarSaveResult {
        val path = song.path.trim()
        if (path.isBlank() || path.isHttpAudioSource()) return LyricsSidecarSaveResult.RemoteUnsupported
        val bytes = content.toByteArray(Charsets.UTF_8)

        val localPath = when {
            path.isContentAudioSource() -> {
                val uri = Uri.parse(path)
                treeDocumentLocation(uri)?.let { location ->
                    val name = LyricsSidecarPaths.sidecarFileName(location.audioName, format)
                        ?: return LyricsSidecarSaveResult.NoWriteAccess
                    val written = writeViaTree(context, location.treeUri, location.parentDocumentId, name, bytes)
                    return if (written != null) {
                        LyricsSidecarSaveResult.Saved(name, written.toString())
                    } else {
                        LyricsSidecarSaveResult.NoWriteAccess
                    }
                }
                mediaStoreDataPath(context, uri) ?: return LyricsSidecarSaveResult.NoWriteAccess
            }
            path.isFileUriAudioSource() -> Uri.parse(path).path ?: return LyricsSidecarSaveResult.NoWriteAccess
            else -> path
        }

        val audioFile = File(localPath)
        val parent = audioFile.parentFile ?: return LyricsSidecarSaveResult.NoWriteAccess
        val name = LyricsSidecarPaths.sidecarFileName(audioFile.name, format)
            ?: return LyricsSidecarSaveResult.NoWriteAccess
        val target = File(parent, name)
        if (writeViaFile(target, bytes)) {
            return LyricsSidecarSaveResult.Saved(name, target.absolutePath)
        }
        val parentDocumentId = LyricsSidecarPaths.storagePathToDocumentId(parent.absolutePath)
            ?: return LyricsSidecarSaveResult.NoWriteAccess
        grantedTreesCovering(context, parentDocumentId, requireWrite = true).forEach { treeUri ->
            if (writeViaTree(context, treeUri, parentDocumentId, name, bytes) != null) {
                return LyricsSidecarSaveResult.Saved(name, target.absolutePath)
            }
        }
        return LyricsSidecarSaveResult.NoWriteAccess
    }

    /**
     * Reads an exact-basename sidecar through SAF when a plain [File] lookup cannot see it:
     * `content://` tree documents (USB folders) and, without all-files access, folders the user
     * granted through the document picker (SAF-created files are hidden from raw paths).
     */
    internal data class SidecarDocumentRead(
        val uri: String,
        val displayName: String,
        val content: String
    )

    // Open the next document only if the previous candidate could not be played.
    fun readCandidatesViaDocuments(
        context: Context,
        songPath: String,
        preferTtml: Boolean
    ): Sequence<SidecarDocumentRead> = sequence {
        val path = songPath.trim()
        if (path.isBlank() || path.isHttpAudioSource()) return@sequence
        val locations = if (path.isContentAudioSource()) {
            listOf(treeDocumentLocation(Uri.parse(path)) ?: return@sequence)
        } else {
            if (AllFilesAccess.isGranted(context)) return@sequence
            val localPath = if (path.isFileUriAudioSource()) Uri.parse(path).path ?: return@sequence else path
            val file = File(localPath)
            val parent = file.parentFile ?: return@sequence
            val parentId = LyricsSidecarPaths.storagePathToDocumentId(parent.absolutePath) ?: return@sequence
            grantedTreesCovering(context, parentId, requireWrite = false).map { tree ->
                TreeDocumentLocation(tree, parentId, file.name)
            }
        }
        for (location in locations) {
            for (name in LyricsSidecarPaths.candidateNames(location.audioName, preferTtml)) {
                val uri = DocumentsContract.buildDocumentUriUsingTree(
                    location.treeUri,
                    LyricsSidecarPaths.childDocumentId(location.parentDocumentId, name)
                )
                val content = readDocument(context, uri) ?: continue
                yield(SidecarDocumentRead(uri.toString(), name, content))
            }
        }
    }

    private data class TreeDocumentLocation(
        val treeUri: Uri,
        val parentDocumentId: String,
        val audioName: String
    )

    /** For `content://…externalstorage…/tree/<tree>/document/<doc>` song uris (USB/SAF scans). */
    private fun treeDocumentLocation(uri: Uri): TreeDocumentLocation? {
        if (uri.authority != EXTERNAL_STORAGE_AUTHORITY) return null
        val treeId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        val documentId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
        val parentDocumentId = LyricsSidecarPaths.parentDocumentId(documentId) ?: return null
        val audioName = documentId.substringAfter(':').substringAfterLast('/')
        if (audioName.isBlank()) return null
        return TreeDocumentLocation(
            treeUri = DocumentsContract.buildTreeDocumentUri(EXTERNAL_STORAGE_AUTHORITY, treeId),
            parentDocumentId = parentDocumentId,
            audioName = audioName
        )
    }

    private fun mediaStoreDataPath(context: Context, uri: Uri): String? {
        if (uri.authority != MediaStore.AUTHORITY) return null
        return runCatching {
            @Suppress("DEPRECATION")
            val column = MediaStore.MediaColumns.DATA
            context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun grantedTreesCovering(context: Context, documentId: String, requireWrite: Boolean): List<Uri> =
        runCatching {
            context.contentResolver.persistedUriPermissions
                .asSequence()
                .filter { permission -> if (requireWrite) permission.isWritePermission else permission.isReadPermission }
                .map { it.uri }
                .filter { it.authority == EXTERNAL_STORAGE_AUTHORITY }
                .filter { uri ->
                    val treeId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
                    treeId != null && LyricsSidecarPaths.treeCovers(treeId, documentId)
                }
                .distinctBy { it.toString() }
                .toList()
        }.getOrDefault(emptyList())

    private fun writeViaFile(target: File, bytes: ByteArray): Boolean = runCatching {
        val parent = target.parentFile
        if (parent == null || !parent.isDirectory) return false
        target.writeBytes(bytes)
        target.isFile && target.length() == bytes.size.toLong()
    }.getOrElse { error ->
        Log.d(TAG, "Direct sidecar write failed for ${target.absolutePath}: ${error.message}")
        false
    }

    /** Overwrites `<parent>/<displayName>` or creates it; returns the written document uri. */
    private fun writeViaTree(
        context: Context,
        treeUri: Uri,
        parentDocumentId: String,
        displayName: String,
        bytes: ByteArray
    ): Uri? {
        val resolver = context.contentResolver
        val existing = runCatching {
            DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                LyricsSidecarPaths.childDocumentId(parentDocumentId, displayName)
            )
        }.getOrNull()
        if (existing != null && documentExists(context, existing) && writeDocument(context, existing, bytes)) {
            return existing
        }
        val parentUri = runCatching {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocumentId)
        }.getOrNull() ?: return null
        val created = runCatching {
            DocumentsContract.createDocument(resolver, parentUri, SIDECAR_MIME_TYPE, displayName)
        }.onFailure { Log.d(TAG, "SAF sidecar create failed in $parentUri: ${it.message}") }
            .getOrNull() ?: return null
        // Providers de-duplicate clashing names ("x (1).lrc"); the loader only matches the exact name.
        val createdName = queryDisplayName(context, created)
        if (createdName != null && createdName != displayName) {
            runCatching { DocumentsContract.deleteDocument(resolver, created) }
            return null
        }
        return created.takeIf { writeDocument(context, it, bytes) }
    }

    private fun documentExists(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
            null,
            null,
            null
        )?.use { it.moveToFirst() } == true
    }.getOrDefault(false)

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()

    private fun writeDocument(context: Context, uri: Uri, bytes: ByteArray): Boolean = runCatching {
        context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
            output.write(bytes)
            output.flush()
            true
        } == true
    }.getOrElse { error ->
        Log.d(TAG, "SAF sidecar write failed for $uri: ${error.message}")
        false
    }

    private fun readDocument(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(chunk)
                if (read < 0) break
                total += read
                if (total > MAX_SIDECAR_BYTES) return null
                buffer.write(chunk, 0, read)
            }
            buffer.toByteArray().takeIf { it.isNotEmpty() }?.let(::decodeLyricBytes)
        }
    }.getOrNull()

    private fun decodeLyricBytes(bytes: ByteArray): String {
        val hasUtf8Bom = bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        val payload = if (hasUtf8Bom) bytes.copyOfRange(3, bytes.size) else bytes
        for (charsetName in listOf("UTF-8", "GB18030")) {
            try {
                return Charset.forName(charsetName).newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(payload))
                    .toString()
            } catch (_: CharacterCodingException) {
            }
        }
        return String(payload, Charsets.UTF_8)
    }
}
