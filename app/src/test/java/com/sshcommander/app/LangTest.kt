package com.sshcommander.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LangTest {
    @Test
    fun system_russianIsRussian_anyOtherIsEnglish() {
        L.apply(AppLanguage.SYSTEM, systemLanguage = "ru")
        assertTrue(L.isRu)
        assertEquals("Выключить", tr("Выключить", "Shut down"))
        listOf("en", "de", "uk", "zh").forEach {
            L.apply(AppLanguage.SYSTEM, systemLanguage = it)
            assertFalse(it, L.isRu)
        }
        assertEquals("Shut down", tr("Выключить", "Shut down"))
    }

    @Test
    fun explicitChoice_ignoresSystem() {
        L.apply(AppLanguage.RU, systemLanguage = "en")
        assertTrue(L.isRu)
        L.apply(AppLanguage.EN, systemLanguage = "ru")
        assertFalse(L.isRu)
    }
}
