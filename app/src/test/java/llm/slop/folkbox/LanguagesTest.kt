/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package llm.slop.folkbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class LanguagesTest {
    // A few rows of Rockbox Utility's table (rbutil.ini [languages]).
    private val all = listOf(
        Languages.Lang("deutsch", "de", "Deutsch"),
        Languages.Lang("english", "en", "English (UK)"),
        Languages.Lang("english-us", "en_US", "English (US)"),
        Languages.Lang("portugues", "pt", "Português"),
        Languages.Lang("portugues-brasileiro", "pt_BR", "Português (Brasileiro)"),
        Languages.Lang("chinese-simp", "zh_CN", "简体中文"),
        Languages.Lang("chinese-trad", "zh_TW", "正體中文"),
        Languages.Lang("hebrew", "he", "עברית"),
        Languages.Lang("norsk", "nb", "Norsk"),
    )

    private fun match(tag: String) = Languages.match(all, Locale.forLanguageTag(tag))

    @Test fun languageAndRegionFirst() {
        assertEquals("portugues-brasileiro", match("pt-BR"))
        assertEquals("portugues", match("pt-PT"))
        assertEquals("english-us", match("en-US"))
        assertEquals("english", match("en-GB"))
        assertEquals("deutsch", match("de-AT"))
    }

    @Test fun chineseByScriptOrRegion() {
        assertEquals("chinese-simp", match("zh-Hans-CN"))
        assertEquals("chinese-trad", match("zh-Hant-TW"))
        assertEquals("chinese-trad", match("zh-HK"))
        assertEquals("chinese-simp", match("zh"))
    }

    @Test fun oldLanguageCodes() {
        assertEquals("hebrew", Languages.match(all, Locale("iw", "IL")))
        assertEquals("norsk", match("no-NO"))
    }

    @Test fun noRockboxLanguage() = assertNull(match("sw-KE"))

    @Test fun cfgValues() {
        assertEquals("/.rockbox/langs/deutsch.lng", Languages.cfgValue("deutsch"))
        assertEquals("deutsch", Languages.fileOf("/.rockbox/langs/deutsch.lng"))
        assertNull(Languages.fileOf(""))
    }
}
