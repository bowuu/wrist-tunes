package io.github.wristtunes.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import io.github.wristtunes.data.update.UpdateState
import io.github.wristtunes.ui.theme.WristTunesPalette

internal fun shouldShowUpdateHelpCard(updateState: UpdateState): Boolean =
    updateState is UpdateState.RequiresPermission ||
        (updateState is UpdateState.Error && updateState.isSignatureMismatch)

@Composable
internal fun UpdateHelpCardSlot(
    updateState: UpdateState,
    modifier: Modifier = Modifier
) {
    when {
        updateState is UpdateState.RequiresPermission -> UpdateHelperCard(
            title = "Allow Self-Updates",
            body = "Run once via ADB:",
            command = "adb shell appops set io.github.wristtunes REQUEST_INSTALL_PACKAGES allow",
            modifier = modifier
        )

        updateState is UpdateState.Error && updateState.isSignatureMismatch -> UpdateHelperCard(
            title = "Key Mismatch",
            body = "Uninstall once, then install:",
            command = "adb install -r wrist-tunes-vX.Y.Z.apk",
            modifier = modifier
        )
    }
}

@Composable
private fun UpdateHelperCard(
    title: String,
    body: String,
    command: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(WristTunesPalette.SurfaceElevated, RoundedCornerShape(16.dp))
            .border(
                1.dp,
                WristTunesPalette.Primary.copy(alpha = 0.5f),
                RoundedCornerShape(16.dp)
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = WristTunesPalette.Primary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyExtraSmall,
            color = WristTunesPalette.OnSurfaceMuted,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = command,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            lineHeight = 13.sp,
            color = WristTunesPalette.OnSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
