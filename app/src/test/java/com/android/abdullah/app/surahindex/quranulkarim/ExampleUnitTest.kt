package com.android.abdullah.app.surahindex.quranulkarim

import com.android.abdullah.app.surahindex.quranulkarim.domain.PathScriptParser
import com.android.abdullah.app.surahindex.quranulkarim.domain.StorageRootType
import com.android.abdullah.app.surahindex.quranulkarim.domain.SurahCatalog
import com.android.abdullah.app.surahindex.quranulkarim.domain.SurahMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun catalogHasAll114SurahsInOrder() {
        assertEquals(114, SurahCatalog.allSurahs.size)
        assertEquals(1, SurahCatalog.allSurahs.first().number)
        assertEquals(114, SurahCatalog.allSurahs.last().number)
    }

    @Test
    fun surahMatcherRecognizesDiverseFileNames() {
        val m1 = SurahMatcher.match("001_Al_Fatihah.mp3")
        assertNotNull(m1)
        assertEquals(1, m1?.surah?.number)

        val m36 = SurahMatcher.match("Surah Yaseen Tilawat.mp3")
        assertNotNull(m36)
        assertEquals(36, m36?.surah?.number)

        val m114 = SurahMatcher.match("الناس.mp3")
        assertNotNull(m114)
        assertEquals(114, m114?.surah?.number)
    }

    @Test
    fun pathScriptParserParsesSdCardAndInternalTargets() {
        val sd = PathScriptParser.parse("%SDCARD%/Music/Quran")
        assertTrue(sd.isValid)
        assertEquals(StorageRootType.SD_CARD, sd.rootType)
        assertEquals(listOf("Music", "Quran"), sd.folderSegments)

        val internal = PathScriptParser.parse("%INTERNAL%/Tilawat")
        assertTrue(internal.isValid)
        assertEquals(StorageRootType.INTERNAL, internal.rootType)
        assertEquals(listOf("Tilawat"), internal.folderSegments)
    }
}
