package com.android.abdullah.app.surahindex.quranulkarim.domain

object PathScriptParser {

    val presetScripts: List<String> = listOf(
        "%SDCARD%/Music",
        "%SDCARD%/Quran",
        "%SDCARD%/Audio/Surah",
        "%INTERNAL%/Music",
        "%INTERNAL%/Quran/Tilawat"
    )

    fun parse(rawInput: String): ParsedPathScript {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return ParsedPathScript(
                rawScript = rawInput,
                rootType = StorageRootType.SD_CARD,
                folderSegments = emptyList(),
                isValid = false,
                validationMessage = "Enter a target script such as %SDCARD%/Music"
            )
        }

        val normalizedSlashes = trimmed.replace("\\", "/")
        val parts = normalizedSlashes.split("/").filter { it.isNotBlank() }
        if (parts.isEmpty()) {
            return ParsedPathScript(
                rawScript = rawInput,
                rootType = StorageRootType.SD_CARD,
                folderSegments = emptyList(),
                isValid = false,
                validationMessage = "Invalid path syntax"
            )
        }

        val firstToken = parts.first().uppercase()
        val (rootType, remaining) = when {
            firstToken == "%SDCARD%" || firstToken == "SDCARD" || firstToken == "%EXTSD%" -> {
                StorageRootType.SD_CARD to parts.drop(1)
            }
            firstToken == "%INTERNAL%" || firstToken == "INTERNAL" -> {
                StorageRootType.INTERNAL to parts.drop(1)
            }
            else -> {
                StorageRootType.SD_CARD to parts
            }
        }

        val invalidSegment = remaining.any { seg ->
            seg == "." || seg == ".." || seg.contains(":") || seg.contains("*") || seg.contains("?")
        }
        if (invalidSegment) {
            return ParsedPathScript(
                rawScript = rawInput,
                rootType = rootType,
                folderSegments = remaining,
                isValid = false,
                validationMessage = "Folder names cannot contain '.', '..', ':', '*', or '?'"
            )
        }

        val message = if (remaining.isEmpty()) {
            "Targets root of ${rootType.displayLabel}"
        } else {
            "Targets ${rootType.displayLabel} -> ${remaining.joinToString(" / ")}"
        }

        return ParsedPathScript(
            rawScript = rawInput,
            rootType = rootType,
            folderSegments = remaining,
            isValid = true,
            validationMessage = message
        )
    }
}
