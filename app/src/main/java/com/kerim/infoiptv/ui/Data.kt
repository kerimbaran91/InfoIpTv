package com.kerim.infoiptv.ui

import com.kerim.infoiptv.data.Xtream

/** Lists shared by the start screen and the Filme/Serien screens */
object Data {
    var lists: Xtream.Lists? = null
        set(v) { field = v; listeners.toList().forEach { it() } }
    var loading = false
        set(v) { field = v; listeners.toList().forEach { it() } }
    var error: String? = null
    val listeners = LinkedHashSet<() -> Unit>()
}
