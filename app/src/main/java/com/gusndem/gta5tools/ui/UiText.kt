package com.gusndem.gta5tools.ui

/** Simple bilingual string selector (Indonesian / English). */
internal fun tr(en: Boolean, id: String, english: String): String = if (en) english else id
