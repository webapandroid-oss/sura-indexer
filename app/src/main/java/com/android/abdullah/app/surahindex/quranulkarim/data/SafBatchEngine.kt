package com.android.abdullah.app.surahindex.quranulkarim.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.android.abdullah.app.surahindex.quranulkarim.domain.BatchFileItem
import com.android.abdullah.app.surahindex.quranulkarim.domain.IndexerConfig
import com.android.abdullah.app.surahindex.quranulkarim.domain.OperationMode
import com.android.abdullah.app.surahindex.quranulkarim.domain.PathScriptParser
import com.android.abdullah.app.surahindex.quranulkarim.domain.SurahMatcher

object SafBatchEngine {

    private val audioExtensions = setOf(
        "mp3", "m4a", "wav", "ogg", "aac", "flac", "opus", "amr", "3gp", "wma"
    )

    private data class SafDoc(
        val documentId: String,
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val documentUri: Uri
    )

    fun describeTreeUri(uriString: String?): String {
        if (uriString.isNullOrBlank()) return "Not selected"
        return runCatching {
            val uri = Uri.parse(uriString)
            val docId = DocumentsContract.getTreeDocumentId(uri)
            docId.ifBlank { uri.lastPathSegment ?: uriString }
        }.getOrDefault(uriString)
    }

    fun scanSourceFolder(
        context: Context,
        treeUriString: String,
        config: IndexerConfig,
        onScannedCount: (Int) -> Unit
    ): List<BatchFileItem> {
        val treeUri = Uri.parse(treeUriString)
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val resolver = context.contentResolver
        val children = queryChildDocuments(resolver, treeUri, rootDocId)

        val fileDocs = children.filter { it.mimeType != DocumentsContract.Document.MIME_TYPE_DIR }
        val audioDocs = fileDocs.filter { doc ->
            val ext = doc.displayName.substringAfterLast('.', "").lowercase()
            ext in audioExtensions || doc.mimeType.startsWith("audio/")
        }
        val candidates = if (audioDocs.isNotEmpty()) audioDocs else fileDocs

        val items = mutableListOf<BatchFileItem>()
        candidates.forEachIndexed { index, doc ->
            val match = SurahMatcher.match(doc.displayName, config.customAliases)
            val inRange = match != null && match.surah.number in config.startSurah..config.endSurah
            items.add(
                BatchFileItem(
                    uriString = doc.documentUri.toString(),
                    fileName = doc.displayName,
                    sizeBytes = doc.sizeBytes,
                    matchedSurah = match?.surah,
                    matchConfidence = match?.confidence ?: 0f,
                    matchedVia = match?.matchedVia ?: "Unmatched",
                    selectedForTransfer = inRange
                )
            )
            if ((index + 1) % 10 == 0 || index == candidates.lastIndex) {
                onScannedCount(index + 1)
            }
        }

        return items.sortedWith(
            compareBy<BatchFileItem>(
                { it.matchedSurah == null },
                { it.matchedSurah?.number ?: Int.MAX_VALUE },
                { it.fileName.lowercase() }
            )
        )
    }

    fun executeBatchTransfer(
        context: Context,
        items: List<BatchFileItem>,
        destRootTreeUriString: String,
        config: IndexerConfig,
        onProgress: (index: Int, total: Int, surahLabel: String, fileName: String) -> Unit
    ): Pair<Int, Int> {
        val resolver = context.contentResolver
        val destTreeUri = Uri.parse(destRootTreeUriString)
        val parsedScript = PathScriptParser.parse(config.destinationScript)
        val targetFolderUri = resolveOrCreateSubfolders(
            resolver = resolver,
            rootTreeUri = destTreeUri,
            segments = if (parsedScript.isValid) parsedScript.folderSegments else emptyList()
        )

        val selected = items.filter { it.selectedForTransfer }
            .sortedWith(
                compareBy<BatchFileItem>(
                    { it.matchedSurah == null },
                    { it.matchedSurah?.number ?: Int.MAX_VALUE },
                    { it.fileName.lowercase() }
                )
            )

        var processed = 0
        var failed = 0
        val total = selected.size

        selected.forEachIndexed { idx, item ->
            val surahLabel = item.matchedSurah?.let {
                "${it.number.toString().padStart(3, '0')} - ${it.name}"
            } ?: "Unindexed"
            val targetName = buildTargetFileName(item, config.prefixWithIndex)
            onProgress(idx + 1, total, surahLabel, targetName)

            val ok = copyOrMoveSingleFile(
                resolver = resolver,
                sourceUri = Uri.parse(item.uriString),
                destTreeUri = destTreeUri,
                targetParentDocUri = targetFolderUri,
                targetFileName = targetName,
                mode = config.operationMode
            )
            if (ok) processed++ else failed++
        }

        return processed to failed
    }

    private fun buildTargetFileName(item: BatchFileItem, prefixWithIndex: Boolean): String {
        val surah = item.matchedSurah ?: return item.fileName
        if (!prefixWithIndex) return item.fileName
        val prefix = surah.number.toString().padStart(3, '0')
        val cleanOriginal = item.fileName
            .replace(Regex("""^\s*0*\d{1,3}[\s._\-]+"""), "")
            .ifBlank { item.fileName }
        return "${prefix}_$cleanOriginal"
    }

    private fun resolveOrCreateSubfolders(
        resolver: ContentResolver,
        rootTreeUri: Uri,
        segments: List<String>
    ): Uri {
        var currentDocId = DocumentsContract.getTreeDocumentId(rootTreeUri)
        var currentDocUri = DocumentsContract.buildDocumentUriUsingTree(rootTreeUri, currentDocId)

        for (segment in segments) {
            val children = queryChildDocuments(resolver, rootTreeUri, currentDocId)
            val existing = children.firstOrNull {
                it.mimeType == DocumentsContract.Document.MIME_TYPE_DIR &&
                    it.displayName.equals(segment, ignoreCase = true)
            }
            if (existing != null) {
                currentDocId = existing.documentId
                currentDocUri = existing.documentUri
            } else {
                val createdUri = DocumentsContract.createDocument(
                    resolver,
                    currentDocUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    segment
                ) ?: break
                currentDocId = DocumentsContract.getDocumentId(createdUri)
                currentDocUri = createdUri
            }
        }
        return currentDocUri
    }

    private fun copyOrMoveSingleFile(
        resolver: ContentResolver,
        sourceUri: Uri,
        destTreeUri: Uri,
        targetParentDocUri: Uri,
        targetFileName: String,
        mode: OperationMode
    ): Boolean {
        return runCatching {
            val mime = resolver.getType(sourceUri) ?: guessAudioMime(targetFileName)
            val parentDocId = DocumentsContract.getDocumentId(targetParentDocUri)
            val existingChildren = queryChildDocuments(resolver, destTreeUri, parentDocId)
            val existingTarget = existingChildren.firstOrNull {
                it.mimeType != DocumentsContract.Document.MIME_TYPE_DIR &&
                    it.displayName == targetFileName
            }
            if (existingTarget != null) {
                DocumentsContract.deleteDocument(resolver, existingTarget.documentUri)
            }

            val createdDocUri = DocumentsContract.createDocument(
                resolver,
                targetParentDocUri,
                mime,
                targetFileName
            ) ?: return false

            resolver.openInputStream(sourceUri)?.use { input ->
                resolver.openOutputStream(createdDocUri)?.use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                } ?: return false
            } ?: return false

            if (mode == OperationMode.MOVE) {
                DocumentsContract.deleteDocument(resolver, sourceUri)
            }
            true
        }.getOrDefault(false)
    }

    private fun queryChildDocuments(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocId: String
    ): List<SafDoc> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        val result = mutableListOf<SafDoc>()
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            while (cursor.moveToNext()) {
                val docId = if (idCol >= 0) cursor.getString(idCol) ?: continue else continue
                val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                result.add(SafDoc(docId, name, mime, size, docUri))
            }
        }
        return result
    }

    private fun guessAudioMime(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4a", "aac" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "flac" -> "audio/flac"
            else -> "application/octet-stream"
        }
    }
}
