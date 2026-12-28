package io.github.wristtunes.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class NoOpAppUpdaterTest {

    @Test
    fun `play updater disables self updates and stays idle`() {
        val updater = NoOpAppUpdater()
        assertFalse(updater.isSelfUpdateEnabled)
        assertEquals(UpdateState.Idle, updater.state.value)

        updater.checkForUpdates("0.8.0")
        updater.maybeAutoCheckOnForeground(hasValidatedInternet = { true })
        updater.cancelPendingAutoCheck()
        updater.startUpdate(
            AvailableUpdate(
                tagName = "v9.9.9",
                versionName = "9.9.9",
                title = "WristTunes v9.9.9",
                releaseNotes = "",
                publishedAt = "2026-12-28T00:00:00Z",
                apkName = "wrist-tunes-v9.9.9.apk",
                apkUrl = "https://github.com/example/app.apk",
                apkSizeBytes = 1024L,
                sha256Url = null
            )
        )

        assertEquals(UpdateState.Idle, updater.state.value)
    }
}
