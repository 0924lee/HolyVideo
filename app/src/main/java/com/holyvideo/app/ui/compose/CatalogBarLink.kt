package com.holyvideo.app.ui.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Pager page 0 is resources and page 1 is settings.
 * The bar's cells are play 0, resources 1, settings 2.
 * A spring that steps past either page stays inside that pair of cells.
 */
internal object CatalogBarLinkMath {
    fun barIndex(pagerPosition: Float): Float = (pagerPosition + 1f).coerceIn(1f, 2f)
}

/**
 * The catalog pager writes this while a finger owns the page.
 * The resident bar reads the same instance from the other Compose view.
 * [handedOff] means the page just stopped, so the pill snaps to the cell
 * instead of starting another slide.
 */
class CatalogBarLink {
    var tracking by mutableStateOf(false)
        private set
    var index by mutableFloatStateOf(1f)
        private set
    var handedOff by mutableStateOf(false)
        private set

    fun track(pagerPosition: Float) {
        index = CatalogBarLinkMath.barIndex(pagerPosition)
        tracking = true
        handedOff = false
    }

    fun rest() {
        if (!tracking) return
        tracking = false
        handedOff = true
    }

    fun abandon() {
        tracking = false
        handedOff = false
    }

    fun takeHandoff(): Boolean {
        if (!handedOff) return false
        handedOff = false
        return true
    }
}
