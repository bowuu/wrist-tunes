package io.github.wristtunes.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.wristtunes.data.update.UpdateState

internal fun shouldShowUpdateHelpCard(updateState: UpdateState): Boolean = false

@Composable
internal fun UpdateHelpCardSlot(
    updateState: UpdateState,
    modifier: Modifier = Modifier
) = Unit
