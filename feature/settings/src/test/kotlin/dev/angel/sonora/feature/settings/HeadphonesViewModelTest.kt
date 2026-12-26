package dev.angel.sonora.feature.settings

import dev.angel.sonora.core.domain.model.BluetoothQuality
import dev.angel.sonora.core.testing.FakeAudioRouteMonitor
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HeadphonesViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val monitor = FakeAudioRouteMonitor()
    private val settings = FakeSettingsRepository()
    private val model by lazy { HeadphonesViewModel(monitor, settings) }

    @Test
    fun `the best quality is the default and the choice is kept in the settings`() = runTest {
        assertEquals(BluetoothQuality.MAX, model.quality.first())
        model.setQuality(BluetoothQuality.STEADY)
        assertEquals(BluetoothQuality.STEADY, settings.settings.first().audio.bluetoothQuality)
        assertEquals(BluetoothQuality.STEADY, model.quality.first { it != BluetoothQuality.MAX })
    }

    @Test
    fun `linking, unlinking and asking for the codec reach the monitor`() = runTest {
        model.prepareLink()
        model.useBestCodec()
        model.unlink()
        assertEquals(listOf("vincular", "pedir códec", "desvincular"), monitor.calls)
    }
}
