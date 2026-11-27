package com.holyvideo.app.ui.compose

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import com.holyvideo.app.shell.MotionPace

/**
 * Catalog pager spring. Same damping ratio as the 1.10 clock, stiffness
 * divided again by 2.25 so a page change takes 1.5 times as long. Compose
 * still applies the system animator duration scale on top of this spec.
 * The selection pill does not use this spring.
 */
internal fun pacedCatalogSpring(): SpringSpec<Float> = spring(
    dampingRatio = MotionPace.CATALOG_DAMPING_RATIO,
    stiffness = MotionPace.pageStiffness(),
    visibilityThreshold = MotionPace.CATALOG_VISIBILITY_PX,
)
