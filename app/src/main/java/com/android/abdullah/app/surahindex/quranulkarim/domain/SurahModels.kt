package com.android.abdullah.app.surahindex.quranulkarim.domain

enum class OperationMode(val label: String, val actionButtonKeywords: List<String>) {
    MOVE("Move", listOf("Move", "Move here", "Paste", "Move to")),
    COPY("Copy", listOf("Copy", "Copy here", "Paste", "Copy to"))
}

enum class StorageRootType(val token: String, val displayLabel: String, val fileManagerKeywords: List<String>) {
    SD_CARD(
        token = "%SDCARD%",
        displayLabel = "SD Card",
        fileManagerKeywords = listOf("SD card", "SD Card", "Memory card", "External", "USB", "Removable")
    ),
    INTERNAL(
        token = "%INTERNAL%",
        displayLabel = "Internal Storage",
        fileManagerKeywords = listOf("Internal storage", "Internal", "Phone", "Device storage")
    )
}

data class SurahEntry(
    val number: Int,
    val name: String,
    val arabicName: String,
    val englishMeaning: String,
    val ayahCount: Int,
    val revelationType: String,
    val aliases: List<String>
)

data class SurahMatchResult(
    val surah: SurahEntry,
    val rawText: String,
    val confidence: Float,
    val matchedVia: String
)

data class ParsedPathScript(
    val rawScript: String,
    val rootType: StorageRootType,
    val folderSegments: List<String>,
    val isValid: Boolean,
    val validationMessage: String
) {
    val normalizedPath: String
        get() = buildString {
            append(rootType.token)
            if (folderSegments.isNotEmpty()) {
                append("/")
                append(folderSegments.joinToString("/"))
            }
        }

    val humanReadableTarget: String
        get() = if (folderSegments.isEmpty()) {
            rootType.displayLabel
        } else {
            "${rootType.displayLabel} -> ${folderSegments.joinToString(" / ")}"
        }
}

data class IndexerConfig(
    val operationMode: OperationMode = OperationMode.MOVE,
    val destinationScript: String = "%SDCARD%/Music",
    val tapDelayMs: Int = 320,
    val longPressMs: Int = 650,
    val scrollWaitMs: Int = 550,
    val startSurah: Int = 1,
    val endSurah: Int = 114,
    val autoScrollToFind: Boolean = true,
    val autoTapActionAfterSelect: Boolean = true,
    val prefixWithIndex: Boolean = true,
    val sourceTreeUri: String? = null,
    val destinationRootUri: String? = null,
    val customAliases: Map<Int, List<String>> = emptyMap()
)

data class BatchFileItem(
    val uriString: String,
    val fileName: String,
    val sizeBytes: Long,
    val matchedSurah: SurahEntry?,
    val matchConfidence: Float,
    val matchedVia: String,
    val selectedForTransfer: Boolean
)

data class AutomationLogEntry(
    val id: Long,
    val timestampFormatted: String,
    val mode: String,
    val summary: String,
    val countProcessed: Int,
    val targetPath: String,
    val isSuccess: Boolean
)

sealed interface BatchProgressState {
    data object Idle : BatchProgressState
    data class Scanning(val scannedCount: Int) : BatchProgressState
    data class Ready(
        val items: List<BatchFileItem>,
        val matchedCount: Int,
        val unmatchedCount: Int
    ) : BatchProgressState
    data class Running(
        val currentIndex: Int,
        val totalToProcess: Int,
        val currentSurahLabel: String,
        val currentFileName: String
    ) : BatchProgressState
    data class Completed(
        val processedCount: Int,
        val failedCount: Int,
        val targetDescription: String,
        val mode: OperationMode
    ) : BatchProgressState
    data class Error(val message: String) : BatchProgressState
}
