package com.chikika.ultrasend.core.http

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserLocaleTest {
    @Test
    fun defaultsToEnglish() {
        assertEquals("en", selectBrowserLanguage(null))
        assertEquals("en", selectBrowserLanguage(""))
        assertEquals("en", selectBrowserLanguage("fr-FR,fr;q=0.9"))
    }

    @Test
    fun allChineseVariantsMapToSimplifiedChinese() {
        assertEquals("zh-CN", selectBrowserLanguage("zh-CN"))
        assertEquals("zh-CN", selectBrowserLanguage("zh-TW,zh;q=0.9"))
        assertEquals("zh-CN", selectBrowserLanguage("zh-HK"))
        assertEquals("zh-CN", selectBrowserLanguage("zh"))
    }

    @Test
    fun qualityValuesDecideTheLanguage() {
        assertEquals("zh-CN", selectBrowserLanguage("en;q=0.5,zh-CN;q=0.9"))
        assertEquals("en", selectBrowserLanguage("zh-CN;q=0.2,en-US;q=0.8"))
    }

    @Test
    fun wildcardAndZeroQualityFallBackToEnglish() {
        assertEquals("en", selectBrowserLanguage("*"))
        assertEquals("en", selectBrowserLanguage("zh;q=0"))
    }
}
