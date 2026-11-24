package com.holyvideo.app.ui.compose

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import com.holyvideo.app.shell.MotionPace

/**
 * Catalog pager spring. Same damping ratio as Miuix 0.9.4, stiffness divided
 * by 1.21 so the timeline is 10% longer. Compose still applies the system
 * animator duration scale on top of this spec.
 */
internal fun pacedCatalogSpring(): SpringSpec<Float> = spring(
    dampingRatio = MotionPace.CATALOG_DAMPING_RATIO,
    stiffness = MotionPace.pacedStiffness(),
    visibilityThreshold = MotionPace.CATALOG_VISIBILITY_PX,
)
