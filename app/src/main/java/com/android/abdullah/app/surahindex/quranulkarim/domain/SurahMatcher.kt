package com.android.abdullah.app.surahindex.quranulkarim.domain

object SurahMatcher {

    private val extensionRegex = Regex("""\.[a-zA-Z0-9]{2,5}$""")
    private val prefixNoiseRegex = Regex("""^(surah|sura|surat|sora|chapter|সূরা|সুরা)\s*[-_.:]*\s*""", RegexOption.IGNORE_CASE)
    private val arabicPrefixRegex = Regex("""^(al|ar|as|ash|at|az|an|ad|adh)[-_\s]+""", RegexOption.IGNORE_CASE)
    private val separatorRegex = Regex("""[_\-.\[\]()]+""")
    private val leadingNumberRegex = Regex("""^\s*0*(\d{1,3})(?=\D|$)""")
    private val embeddedSurahNumberRegex = Regex("""(?:surah|sura|surat|no|#)?\s*0*(\d{1,3})\b""", RegexOption.IGNORE_CASE)

    fun normalizeForMatch(input: String): String {
        val noExt = input.trim().replace(extensionRegex, "")
        val separated = noExt
            .replace("'", "")
            .replace("’", "")
            .replace("`", "")
            .replace(separatorRegex, " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .lowercase()
        return separated
            .replace(prefixNoiseRegex, "")
            .trim()
    }

    fun stripArabicArticle(input: String): String {
        return input.replace(arabicPrefixRegex, "").trim()
    }

    fun match(
        rawText: String,
        customAliases: Map<Int, List<String>> = emptyMap()
    ): SurahMatchResult? {
        if (rawText.isBlank()) return null

        val cleanedFull = normalizeForMatch(rawText)
        val withoutNumberPrefix = cleanedFull.replace(Regex("""^\d{1,3}\s+"""), "").trim()
        val strippedArticle = stripArabicArticle(withoutNumberPrefix)
        val tokens = withoutNumberPrefix.split(" ").filter { it.isNotBlank() }
        val strippedTokens = strippedArticle.split(" ").filter { it.isNotBlank() }

        for (surah in SurahCatalog.allSurahs) {
            if (rawText.contains(surah.arabicName)) {
                return SurahMatchResult(surah, rawText, 1.0f, "Arabic title")
            }
        }

        var bestMatch: SurahMatchResult? = null
        var bestScore = 0f

        for (surah in SurahCatalog.allSurahs) {
            val allAliases = buildList {
                add(normalizeForMatch(surah.name))
                add(stripArabicArticle(normalizeForMatch(surah.name)))
                addAll(surah.aliases.map { normalizeForMatch(it) })
                customAliases[surah.number]?.let { extras ->
                    addAll(extras.map { normalizeForMatch(it) })
                }
            }.filter { it.isNotBlank() }.distinct()

            for (alias in allAliases) {
                val aliasNoArticle = stripArabicArticle(alias)
                val score = when {
                    withoutNumberPrefix == alias || strippedArticle == aliasNoArticle -> 1.0f
                    tokens.contains(alias) || strippedTokens.contains(aliasNoArticle) -> {
                        0.86f + (alias.length.coerceAtMost(12) * 0.01f)
                    }
                    alias.length >= 4 && withoutNumberPrefix.contains(Regex("""\b${Regex.escape(alias)}\b""")) -> {
                        0.82f + (alias.length.coerceAtMost(10) * 0.01f)
                    }
                    else -> 0f
                }

                if (score > bestScore) {
                    bestScore = score
                    bestMatch = SurahMatchResult(
                        surah = surah,
                        rawText = rawText,
                        confidence = score.coerceAtMost(1.0f),
                        matchedVia = "Name ($alias)"
                    )
                }
            }
        }

        if (bestMatch != null && bestScore >= 0.80f) {
            return bestMatch
        }

        val leadingNumMatch = leadingNumberRegex.find(rawText.trim())
        if (leadingNumMatch != null) {
            val num = leadingNumMatch.groupValues[1].toIntOrNull()
            if (num != null && num in 1..114) {
                SurahCatalog.byNumber(num)?.let { surah ->
                    return SurahMatchResult(
                        surah = surah,
                        rawText = rawText,
                        confidence = 0.85f,
                        matchedVia = "Index #${num.toString().padStart(3, '0')}"
                    )
                }
            }
        }

        var bestFuzzy: SurahMatchResult? = null
        var bestDistance = Int.MAX_VALUE
        for (surah in SurahCatalog.allSurahs) {
            val candidates = (listOf(stripArabicArticle(normalizeForMatch(surah.name))) + surah.aliases.map { normalizeForMatch(it) })
                .filter { it.length >= 4 }
            for (token in strippedTokens) {
                if (token.length < 4) continue
                for (candidate in candidates) {
                    val dist = levenshtein(token, candidate)
                    val maxAllowed = if (candidate.length >= 6) 2 else 1
                    if (dist <= maxAllowed && dist < bestDistance) {
                        bestDistance = dist
                        bestFuzzy = SurahMatchResult(
                            surah = surah,
                            rawText = rawText,
                            confidence = if (dist == 1) 0.76f else 0.68f,
                            matchedVia = "Fuzzy ($token ~ $candidate)"
                        )
                    }
                }
            }
        }
        if (bestFuzzy != null) return bestFuzzy

        val embedded = embeddedSurahNumberRegex.find(cleanedFull)
        if (embedded != null) {
            val num = embedded.groupValues[1].toIntOrNull()
            if (num != null && num in 1..114) {
                SurahCatalog.byNumber(num)?.let { surah ->
                    return SurahMatchResult(surah, rawText, 0.72f, "Number #$num")
                }
            }
        }

        return null
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
            }
            System.arraycopy(curr, 0, prev, 0, prev.size)
        }
        return prev[b.length]
    }
}
