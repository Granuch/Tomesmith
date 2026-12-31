package io.github.granuch.tomesmith.translation

import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationCatalogTest {
    @Test
    fun onlyTheFilesOfMozillaAreLoaded() {
        val good = "https://firefox-settings-attachments.cdn.mozilla.net/main-workspace/translations-models/db6b48bb-b563-4ea1-bbf4-b033fa9cc482.bin"
        assertTrue(isMozilla(URL(good), led = false))
        assertFalse("Not when the server leads somewhere", isMozilla(URL(good), led = true))
        for (bad in listOf(
            good.replace("https", "http"),
            good.replace("firefox-settings-attachments.cdn.mozilla.net", "example.com"),
            good.replace("firefox-settings-attachments.cdn.mozilla.net", "firefox-settings-attachments.cdn.mozilla.net.example.com"),
            good.replace("translations-models", "other"),
            good.replace("translations-models/", "translations-models/../../x/"),
            good.replace("translations-models/", "translations-models/%2e%2e/"),
            good.replace("https://", "https://user@"),
            good.replace(".net/", ".net:8443/"),
            "$good?x=1",
        )) assertFalse(bad, isMozilla(URL(bad), led = false))
    }

    @Test
    fun theLanguageOfABook() {
        assertEquals("en", languageOf("en-US"))
        assertEquals("en", languageOf("EN_gb"))
        assertEquals("ru", languageOf(" ru "))
        assertEquals("zh-Hans", languageOf("zh-hans-CN"))
        assertEquals("zh", languageOf("zh-CN"))
        assertNull(languageOf(null))
        assertNull(languageOf(""))
    }

    @Test
    fun theVocabularyOfTheSourceComesFirst() {
        assertEquals(listOf("vocab"), vocabulariesOf(listOf("model", "vocab")))
        assertEquals(listOf("srcvocab", "trgvocab"), vocabulariesOf(listOf("trgvocab", "model", "srcvocab")))
    }
}
