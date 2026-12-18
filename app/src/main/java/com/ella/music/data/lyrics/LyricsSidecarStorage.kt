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
import com.ella.music.data.lyrics.edit.WriteIntent
import com.ella.music.data.lyrics.edit.WriteTargetIdentity
import com.ella.music.data.lyrics.edit.WriteTargetSnapshot
import com.ella.music.data.model.Song
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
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
    /** Target changed concurrently (e.g. file appeared before exclusive create or SAF auto-renamed). */
    data object Conflict : LyricsSidecarSaveResult
}

internal enum class SafDocumentExistence {
    EXISTS,
    NOT_FOUND,
    QUERY_FAILED
}

/**
 * Abstraction over Android [DocumentsContract] / [android.content.ContentResolver] calls
 * so SAF query failures, auto-rename, permission loss, and output stream counts can be
 * exhaustively tested on JVM.
 */
internal interface SidecarSafClient {
    fun buildDocumentUriUsingTree(treeUri: String, documentId: String): String?
    fun queryExistence(documentUri: String): SafDocumentExistence
    fun openInputStream(documentUri: String): InputStream?
    fun createDocument(parentDocumentUri: String, mimeType: String, displayName: String): String?
    fun queryDisplayName(documentUri: String): String?
    fun deleteDocument(documentUri: String): Boolean
    fun openOutputStream(documentUri: String): OutputStream?
}

internal class AndroidSidecarSafClient(
    private val context: Context
) : SidecarSafClient {
    override fun buildDocumentUriUsingTree(treeUri: String, documentId: String): String? =
        runCatching {
            DocumentsContract.buildDocumentUriUsingTree(Uri.parse(treeUri), documentId).toString()
        }.getOrNull()

    override fun queryExistence(documentUri: String): SafDocumentExistence =
        runCatching {
            val uri = Uri.parse(documentUri)
            val cursor = context.contentResolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null
            ) ?: return@runCatching SafDocumentExistence.QUERY_FAILED
            cursor.use {
                if (it.moveToFirst()) SafDocumentExistence.EXISTS else SafDocumentExistence.NOT_FOUND
            }
        }.getOrDefault(SafDocumentExistence.QUERY_FAILED)

    override fun openInputStream(documentUri: String): InputStream? =
        context.contentResolver.openInputStream(Uri.parse(documentUri))

    override fun createDocument(parentDocumentUri: String, mimeType: String, displayName: String): String? =
        runCatching {
            DocumentsContract.createDocument(
                context.contentResolver,
                Uri.parse(parentDocumentUri),
                mimeType,
                displayName
            )?.toString()
        }.getOrNull()

    override fun queryDisplayName(documentUri: String): String? =
        runCatching {
            context.contentResolver.query(
                Uri.parse(documentUri),
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()

    override fun deleteDocument(documentUri: String): Boolean =
        runCatching {
            DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(documentUri))
        }.getOrDefault(false)

    override fun openOutputStream(documentUri: String): OutputStream? =
        context.contentResolver.openOutputStream(Uri.parse(documentUri), "wt")
}

/**
 * Writes/reads external lyric files (`<song basename>.lrc|.ttml`) in the song's own folder.
 *
 * Resolution order for inspection & verified write:
 *  1. direct [File] next to the audio file (all-files access, legacy storage, app dirs);
 *  2. a persisted SAF tree grant covering that folder, via [DocumentsContract] on
 *     ExternalStorageProvider;
 *  3. otherwise [LyricsSidecarSaveResult.NoWriteAccess]. The audio file itself is never opened.
 */
internal object LyricsSidecarStorage {
    private const val TAG = "LyricsSidecar"
    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

    // Generic binary type: ExternalStorageProvider keeps the display name verbatim instead of
    // appending a MIME-derived extension (e.g. "song.lrc.txt").
    internal const val SIDECAR_MIME_TYPE = "application/octet-stream"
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
        val snapshot: WriteTargetSnapshot
    ) {
        val state: TargetInspectionResult get() = snapshot.inspection
    }

    internal data class DecodedBytesWithDigest(
        val content: String,
        val rawBytesDigest: String
    )

    internal fun sha256HexBytes(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Decodes [bytes] and computes its raw-byte SHA-256 from the exact same byte array so the
     * returned text and digest always come from a single read. Returns null for empty input.
     */
    internal fun decodeBytesWithDigest(
        bytes: ByteArray,
        decode: (ByteArray) -> String = ::decodeLyricBytes
    ): DecodedBytesWithDigest? {
        if (bytes.isEmpty()) return null
        return DecodedBytesWithDigest(
            content = decode(bytes),
            rawBytesDigest = sha256HexBytes(bytes)
        )
    }

    /**
     * Opens a local file once, reads all bytes without applying the SAF 8 MiB limit, and returns
     * both the decoded text and raw-byte SHA-256. Skips directories without a pre-open `isFile`
     * check so there is no stat-to-open window and non-regular readable streams (e.g. FIFOs) work.
     */
    internal fun readFileWithDigest(
        file: File,
        decode: (ByteArray) -> String = { it.toString(Charsets.UTF_8) },
        openStream: (File) -> InputStream = { it.inputStream() }
    ): DecodedBytesWithDigest? = runCatching {
        if (file.isDirectory) return null
        val bytes = openStream(file).use { it.readBytes() }
        decodeBytesWithDigest(bytes, decode)
    }.getOrNull()

    /**
     * Pure JVM-testable file inspection honoring [TargetInspectionResult].
     *
     * Distinguishes truly missing files ([TargetInspectionResult.NotFound]) from inaccessible
     * parent directories, non-regular files, or unreadable files ([TargetInspectionResult.Unreadable]).
     */
    internal fun inspectFileTarget(target: File): TargetInspectionResult {
        val parent = target.parentFile
        if (parent != null && parent.exists() && (!parent.isDirectory || !parent.canRead())) {
            return TargetInspectionResult.Unreadable("Sidecar parent directory is not readable")
        }
        if (!target.exists()) return TargetInspectionResult.NotFound
        if (!target.isFile || !target.canRead()) {
            return TargetInspectionResult.Unreadable("Sidecar file is not readable")
        }
        return runCatching {
            if (target.length() == 0L) return@runCatching TargetInspectionResult.Empty
            target.inputStream().use { input ->
                inspectInputStream(input)
            }
        }.getOrElse { err ->
            TargetInspectionResult.Unreadable(err.message)
        }
    }

    /**
     * Unified streaming raw-byte SHA-256 + whitespace byte scan for all file sizes (no 8 MiB split).
     */
    internal fun inspectInputStream(input: InputStream): TargetInspectionResult {
        val md = MessageDigest.getInstance("SHA-256")
        val chunk = ByteArray(16 * 1024)
        var total = 0L
        var hasNonWhitespaceByte = false

        while (true) {
            val read = input.read(chunk)
            if (read < 0) break
            if (read == 0) continue
            total += read
            md.update(chunk, 0, read)
            if (!hasNonWhitespaceByte) {
                hasNonWhitespaceByte = containsNonWhitespaceByte(chunk, read)
            }
        }

        if (total == 0L || !hasNonWhitespaceByte) return TargetInspectionResult.Empty
        val hex = md.digest().joinToString("") { "%02x".format(it) }
        return TargetInspectionResult.Occupied(digest = hex)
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

    /**
     * Pure JVM-testable SAF document inspection.
     *
     * Only [SafDocumentExistence.NOT_FOUND] (a successful query returning 0 rows) maps to
     * [TargetInspectionResult.NotFound] with [WriteIntent.CREATE]. Query exceptions, null
     * cursors, or unreadable streams always return [TargetInspectionResult.Unreadable].
     */
    internal fun inspectSafDocumentTarget(
        safClient: SidecarSafClient,
        treeUri: String,
        parentDocumentId: String,
        displayName: String
    ): WriteTargetSnapshot {
        val docUri = safClient.buildDocumentUriUsingTree(
            treeUri,
            LyricsSidecarPaths.childDocumentId(parentDocumentId, displayName)
        ) ?: return WriteTargetSnapshot(
            target = WriteTargetIdentity.NewSafDocument(treeUri, parentDocumentId, displayName),
            intent = WriteIntent.CREATE,
            inspection = TargetInspectionResult.Unreadable("Unable to build SAF document URI")
        )
        return when (safClient.queryExistence(docUri)) {
            SafDocumentExistence.QUERY_FAILED -> WriteTargetSnapshot(
                target = WriteTargetIdentity.ExistingDocumentUri(docUri),
                intent = WriteIntent.OVERWRITE,
                inspection = TargetInspectionResult.Unreadable("SAF query failed")
            )
            SafDocumentExistence.NOT_FOUND -> WriteTargetSnapshot(
                target = WriteTargetIdentity.NewSafDocument(treeUri, parentDocumentId, displayName),
                intent = WriteIntent.CREATE,
                inspection = TargetInspectionResult.NotFound
            )
            SafDocumentExistence.EXISTS -> {
                val state = runCatching {
                    val stream = safClient.openInputStream(docUri)
                        ?: return@runCatching TargetInspectionResult.Unreadable("Unable to open SAF document")
                    stream.use { inspectInputStream(it) }
                }.getOrElse { err ->
                    TargetInspectionResult.Unreadable(err.message)
                }
                WriteTargetSnapshot(
                    target = WriteTargetIdentity.ExistingDocumentUri(docUri),
                    intent = WriteIntent.OVERWRITE,
                    inspection = state
                )
            }
        }
    }

    /**
     * Pure JVM-testable inspection of an already-resolved [WriteTargetIdentity] for pre-write
     * re-verification. Never switches to a different target.
     */
    internal fun reinspectTarget(
        target: WriteTargetIdentity,
        safClient: SidecarSafClient?
    ): WriteTargetSnapshot = when (target) {
        is WriteTargetIdentity.DirectFile -> {
            val state = inspectFileTarget(File(target.filePath))
            WriteTargetSnapshot(
                target = target,
                intent = if (state is TargetInspectionResult.NotFound) WriteIntent.CREATE else WriteIntent.OVERWRITE,
                inspection = state
            )
        }
        is WriteTargetIdentity.NewSafDocument -> {
            if (safClient == null) {
                WriteTargetSnapshot(
                    target = target,
                    intent = WriteIntent.CREATE,
                    inspection = TargetInspectionResult.Unreadable("Missing SAF client")
                )
            } else {
                inspectSafDocumentTarget(
                    safClient = safClient,
                    treeUri = target.treeUri,
                    parentDocumentId = target.parentDocumentId,
                    displayName = target.displayName
                )
            }
        }
        is WriteTargetIdentity.ExistingDocumentUri -> {
            if (safClient == null) {
                WriteTargetSnapshot(
                    target = target,
                    intent = WriteIntent.OVERWRITE,
                    inspection = TargetInspectionResult.Unreadable("Missing SAF client")
                )
            } else {
                val state = when (safClient.queryExistence(target.documentUri)) {
                    SafDocumentExistence.QUERY_FAILED -> TargetInspectionResult.Unreadable("SAF query failed")
                    SafDocumentExistence.NOT_FOUND -> TargetInspectionResult.NotFound
                    SafDocumentExistence.EXISTS -> runCatching {
                        val stream = safClient.openInputStream(target.documentUri)
                            ?: return@runCatching TargetInspectionResult.Unreadable("Unable to open SAF document")
                        stream.use { inspectInputStream(it) }
                    }.getOrElse { err ->
                        TargetInspectionResult.Unreadable(err.message)
                    }
                }
                WriteTargetSnapshot(
                    target = target,
                    intent = WriteIntent.OVERWRITE,
                    inspection = state
                )
            }
        }
        is WriteTargetIdentity.AudioTag -> WriteTargetSnapshot(
            target = target,
            intent = WriteIntent.OVERWRITE,
            inspection = TargetInspectionResult.Unreadable("AudioTag is not a sidecar target")
        )
    }

    fun inspectExisting(
        context: Context,
        song: Song,
        format: LyricsSidecarFormat,
        preferSafOnly: Boolean = false
    ): ExistingSidecarInspection? {
        val path = song.path.trim()
        if (path.isBlank() || path.isHttpAudioSource()) return null
        val safClient = AndroidSidecarSafClient(context)
        val localPath = when {
            path.isContentAudioSource() -> {
                val uri = Uri.parse(path)
                treeDocumentLocation(uri)?.let { location ->
                    val name = LyricsSidecarPaths.sidecarFileName(location.audioName, format) ?: return null
                    val snapshot = inspectSafDocumentTarget(
                        safClient = safClient,
                        treeUri = location.treeUri.toString(),
                        parentDocumentId = location.parentDocumentId,
                        displayName = name
                    )
                    return ExistingSidecarInspection(fileName = name, snapshot = snapshot)
                }
                mediaStoreDataPath(context, uri) ?: return null
            }
            path.isFileUriAudioSource() -> Uri.parse(path).path ?: return null
            else -> path
        }
        val audioFile = File(localPath)
        val parent = audioFile.parentFile ?: return null
        val name = LyricsSidecarPaths.sidecarFileName(audioFile.name, format) ?: return null
        val targetFile = File(parent, name)

        if (!preferSafOnly) {
            val directState = inspectFileTarget(targetFile)
            if (directState !is TargetInspectionResult.NotFound) {
                return ExistingSidecarInspection(
                    fileName = name,
                    snapshot = WriteTargetSnapshot(
                        target = WriteTargetIdentity.DirectFile(targetFile.absolutePath),
                        intent = WriteIntent.OVERWRITE,
                        inspection = directState
                    )
                )
            }
        }

        // Check persisted writable SAF trees first so inspection and write resolve to the same tree.
        val parentDocumentId = LyricsSidecarPaths.storagePathToDocumentId(parent.absolutePath)
        if (parentDocumentId != null) {
            val writableTrees = grantedTreesCovering(context, parentDocumentId, requireWrite = true)
            for (treeUri in writableTrees) {
                val safSnapshot = inspectSafDocumentTarget(
                    safClient = safClient,
                    treeUri = treeUri.toString(),
                    parentDocumentId = parentDocumentId,
                    displayName = name
                )
                if (safSnapshot.inspection !is TargetInspectionResult.NotFound) {
                    return ExistingSidecarInspection(fileName = name, snapshot = safSnapshot)
                }
            }
            if (preferSafOnly) {
                val firstWritableTree = writableTrees.firstOrNull() ?: return null
                return ExistingSidecarInspection(
                    fileName = name,
                    snapshot = WriteTargetSnapshot(
                        target = WriteTargetIdentity.NewSafDocument(
                            treeUri = firstWritableTree.toString(),
                            parentDocumentId = parentDocumentId,
                            displayName = name
                        ),
                        intent = WriteIntent.CREATE,
                        inspection = TargetInspectionResult.NotFound
                    )
                )
            }
            // Also check read-only trees so an existing SAF sidecar is never silently missed.
            val readOnlyTrees = grantedTreesCovering(context, parentDocumentId, requireWrite = false)
                .filterNot { ro -> writableTrees.any { it.toString() == ro.toString() } }
            for (treeUri in readOnlyTrees) {
                val safSnapshot = inspectSafDocumentTarget(
                    safClient = safClient,
                    treeUri = treeUri.toString(),
                    parentDocumentId = parentDocumentId,
                    displayName = name
                )
                if (safSnapshot.inspection !is TargetInspectionResult.NotFound) {
                    return ExistingSidecarInspection(fileName = name, snapshot = safSnapshot)
                }
            }
            // If direct filesystem is not writable (e.g. scoped storage) and a writable SAF tree exists,
            // bind the snapshot directly to the SAF target so inspection and write use the same target.
            val canDirectWrite = parent.isDirectory && parent.canWrite()
            if (!canDirectWrite && writableTrees.isNotEmpty()) {
                return ExistingSidecarInspection(
                    fileName = name,
                    snapshot = WriteTargetSnapshot(
                        target = WriteTargetIdentity.NewSafDocument(
                            treeUri = writableTrees.first().toString(),
                            parentDocumentId = parentDocumentId,
                            displayName = name
                        ),
                        intent = WriteIntent.CREATE,
                        inspection = TargetInspectionResult.NotFound
                    )
                )
            }
        } else if (preferSafOnly) {
            return null
        }

        return ExistingSidecarInspection(
            fileName = name,
            snapshot = WriteTargetSnapshot(
                target = WriteTargetIdentity.DirectFile(targetFile.absolutePath),
                intent = WriteIntent.CREATE,
                inspection = TargetInspectionResult.NotFound
            )
        )
    }

    fun reinspectForCommit(
        context: Context,
        target: WriteTargetIdentity
    ): WriteTargetSnapshot = reinspectTarget(target, AndroidSidecarSafClient(context))

    /**
     * Executes a write strictly according to a verified [WriteTargetSnapshot].
     *
     * - [WriteTargetIdentity.DirectFile] + [WriteIntent.CREATE]: uses [File.createNewFile]
     *   exclusive creation; returns [LyricsSidecarSaveResult.Conflict] if a file already exists.
     * - [WriteTargetIdentity.DirectFile] + [WriteIntent.OVERWRITE]: writes only to that file.
     * - [WriteTargetIdentity.NewSafDocument] + [WriteIntent.CREATE]: creates via SAF and verifies
     *   `createdName == displayName` (non-null exact match); deletes the newly created empty doc
     *   on mismatch or null display name and returns [LyricsSidecarSaveResult.Conflict].
     * - [WriteTargetIdentity.ExistingDocumentUri] + [WriteIntent.OVERWRITE]: opens only that URI.
     */
    internal fun executeVerifiedWrite(
        snapshot: WriteTargetSnapshot,
        fileName: String,
        content: String,
        safClient: SidecarSafClient?
    ): LyricsSidecarSaveResult {
        val bytes = content.toByteArray(Charsets.UTF_8)
        return when (val target = snapshot.target) {
            is WriteTargetIdentity.DirectFile -> {
                val file = File(target.filePath)
                when (snapshot.intent) {
                    WriteIntent.CREATE -> writeViaFileExclusiveCreate(file, bytes, fileName)
                    WriteIntent.OVERWRITE -> if (writeViaFileOverwrite(file, bytes)) {
                        LyricsSidecarSaveResult.Saved(fileName, file.absolutePath)
                    } else {
                        LyricsSidecarSaveResult.NoWriteAccess
                    }
                }
            }
            is WriteTargetIdentity.NewSafDocument -> {
                if (snapshot.intent != WriteIntent.CREATE || safClient == null) {
                    return LyricsSidecarSaveResult.NoWriteAccess
                }
                writeViaSafCreateExclusive(
                    safClient = safClient,
                    treeUri = target.treeUri,
                    parentDocumentId = target.parentDocumentId,
                    displayName = target.displayName,
                    bytes = bytes
                )
            }
            is WriteTargetIdentity.ExistingDocumentUri -> {
                if (snapshot.intent != WriteIntent.OVERWRITE || safClient == null) {
                    return LyricsSidecarSaveResult.NoWriteAccess
                }
                if (writeViaSafOverwrite(safClient, target.documentUri, bytes)) {
                    LyricsSidecarSaveResult.Saved(fileName, target.documentUri)
                } else {
                    LyricsSidecarSaveResult.NoWriteAccess
                }
            }
            is WriteTargetIdentity.AudioTag -> LyricsSidecarSaveResult.NoWriteAccess
        }
    }

    fun saveVerified(
        context: Context,
        song: Song,
        snapshot: WriteTargetSnapshot,
        fileName: String,
        content: String
    ): LyricsSidecarSaveResult {
        val path = song.path.trim()
        if (path.isBlank() || path.isHttpAudioSource()) return LyricsSidecarSaveResult.RemoteUnsupported
        val result = executeVerifiedWrite(
            snapshot = snapshot,
            fileName = fileName,
            content = content,
            safClient = AndroidSidecarSafClient(context)
        )
        if (result is LyricsSidecarSaveResult.Saved) {
            markPreferred(context, song)
        }
        return result
    }

    /**
     * Reads an exact-basename sidecar through SAF when a plain [File] lookup cannot see it:
     * `content://` tree documents (USB folders) and, without all-files access, folders the user
     * granted through the document picker (SAF-created files are hidden from raw paths).
     */
    internal data class SidecarDocumentRead(
        val uri: String,
        val displayName: String,
        val content: String,
        val rawBytesDigest: String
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
                val (content, rawDigest) = readDocumentWithDigest(context, uri) ?: continue
                yield(SidecarDocumentRead(uri.toString(), name, content, rawDigest))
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

    private fun writeViaFileExclusiveCreate(
        target: File,
        bytes: ByteArray,
        fileName: String
    ): LyricsSidecarSaveResult = runCatching {
        val parent = target.parentFile
        if (parent == null || !parent.isDirectory) return LyricsSidecarSaveResult.NoWriteAccess
        val created = target.createNewFile()
        if (!created) {
            return LyricsSidecarSaveResult.Conflict
        }
        try {
            FileOutputStream(target, false).use { out ->
                out.write(bytes)
                out.flush()
            }
            if (target.isFile && target.length() == bytes.size.toLong()) {
                LyricsSidecarSaveResult.Saved(fileName, target.absolutePath)
            } else {
                runCatching { target.delete() }
                LyricsSidecarSaveResult.NoWriteAccess
            }
        } catch (err: Throwable) {
            runCatching { target.delete() }
            throw err
        }
    }.getOrElse { error ->
        Log.d(TAG, "Direct sidecar exclusive create failed for ${target.absolutePath}: ${error.message}")
        LyricsSidecarSaveResult.NoWriteAccess
    }

    private fun writeViaFileOverwrite(target: File, bytes: ByteArray): Boolean = runCatching {
        val parent = target.parentFile
        if (parent == null || !parent.isDirectory || !target.isFile) return false
        target.writeBytes(bytes)
        target.isFile && target.length() == bytes.size.toLong()
    }.getOrElse { error ->
        Log.d(TAG, "Direct sidecar overwrite failed for ${target.absolutePath}: ${error.message}")
        false
    }

    private fun writeViaSafCreateExclusive(
        safClient: SidecarSafClient,
        treeUri: String,
        parentDocumentId: String,
        displayName: String,
        bytes: ByteArray
    ): LyricsSidecarSaveResult {
        val parentUri = safClient.buildDocumentUriUsingTree(treeUri, parentDocumentId)
            ?: return LyricsSidecarSaveResult.NoWriteAccess
        val createdUri = safClient.createDocument(parentUri, SIDECAR_MIME_TYPE, displayName)
            ?: return LyricsSidecarSaveResult.NoWriteAccess
        // Providers de-duplicate clashing names ("x (1).lrc") or may fail to report the display name;
        // tighten to strict equality so any rename or null displayName deletes the empty doc and stops.
        val createdName = safClient.queryDisplayName(createdUri)
        if (createdName != displayName) {
            safClient.deleteDocument(createdUri)
            return LyricsSidecarSaveResult.Conflict
        }
        return if (writeViaSafOverwrite(safClient, createdUri, bytes)) {
            LyricsSidecarSaveResult.Saved(displayName, createdUri)
        } else {
            safClient.deleteDocument(createdUri)
            LyricsSidecarSaveResult.NoWriteAccess
        }
    }

    private fun writeViaSafOverwrite(
        safClient: SidecarSafClient,
        documentUri: String,
        bytes: ByteArray
    ): Boolean = runCatching {
        safClient.openOutputStream(documentUri)?.use { output ->
            output.write(bytes)
            output.flush()
            true
        } == true
    }.getOrElse { error ->
        Log.d(TAG, "SAF sidecar write failed for $documentUri: ${error.message}")
        false
    }

    private fun readDocumentWithDigest(context: Context, uri: Uri): Pair<String, String>? = runCatching {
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
            val decoded = decodeBytesWithDigest(buffer.toByteArray(), ::decodeLyricBytes) ?: return null
            decoded.content to decoded.rawBytesDigest
        }
    }.getOrNull()

    internal fun decodeLyricBytes(bytes: ByteArray): String {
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
