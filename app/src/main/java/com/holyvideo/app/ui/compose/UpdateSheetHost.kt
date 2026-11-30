package com.holyvideo.app.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.holyvideo.app.shell.Appearance
import com.holyvideo.app.update.UpdateUiState

/**
 * Shows [UpdateSheet] and tells the caller when its full-screen host must stay up.
 *
 * The glass sheet draws into the scaffold's dialog slot. With window dimming off,
 * that slot keeps a full-screen pointer catcher that has no scrim and no semantics.
 * The sheet's hide animation reports [UpdateSheet]'s dismiss callback while that
 * catcher is still attached, so the host has to leave the composition afterwards.
 * Otherwise the catcher stays above the activity and every later touch hits it.
 *
 * [onHostOpen] is true while the sheet is visible or still animating out.
 */
@Composable
internal fun UpdateSheetHost(
    state: UpdateUiState,
    appearance: Appearance,
    wash: CatalogWashPaint = CatalogWashPaint(),
    onLater: () -> Unit,
    onAction: () -> Unit,
    onHostOpen: (Boolean) -> Unit,
) {
    var held by remember { mutableStateOf(false) }
    val present by rememberUpdatedState(state.showSheet)
    if (present && !held) held = true
    val open = present || held
    SideEffect { onHostOpen(open) }
    if (!open) return
    UpdateSheet(
        state = state,
        appearance = appearance,
        wash = wash,
        onLater = onLater,
        onAction = onAction,
        onDismissFinished = {
            if (!present) {
                held = false
                onHostOpen(false)
            }
        },
    )
}
