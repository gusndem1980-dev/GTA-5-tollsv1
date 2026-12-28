package com.gusndem.gta5tools.rpfeditor

import org.junit.Assert.*
import org.junit.Test

class ModelQuickSearchTest {
    @Test fun caseInsensitiveSubstringAndPathMatching() {
        assertTrue(ModelQuickSearch.matches("  LIVERy1 ", "rsv8_livery1.yft", "android/rsv8_livery1.yft"))
        assertTrue(ModelQuickSearch.matches(".YDD", "outfit.ydd", "peds/outfit.ydd"))
        assertTrue(ModelQuickSearch.matches("vehiclemods", "mods.rpf", "android/vehiclemods/mods.rpf"))
        assertTrue(ModelQuickSearch.matches("  ", "any.ydr", "any.ydr"))
        assertFalse(ModelQuickSearch.matches("unrelated", "model.yft", "model.yft"))
    }
}
