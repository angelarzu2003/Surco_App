package dev.angel.sonora.engine.playback.route

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.BluetoothCodec
import dev.angel.sonora.core.domain.model.BluetoothCodecKind
import dev.angel.sonora.core.domain.model.Headphones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HeadphonesStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun headphones(id: String, seen: Long, name: String? = "Audífonos $id") = Headphones(
        id = id,
        name = name,
        inUse = BluetoothCodec(BluetoothCodecKind.AAC, 44_100, 16),
        capabilities = listOf(BluetoothCodec(BluetoothCodecKind.LDAC, 96_000, 24, 990), BluetoothCodec(BluetoothCodecKind.AAC, 44_100, 16)),
        seenAtMs = seen,
    )

    @Test
    fun `what Android said survives a new store (the app was closed)`() {
        HeadphonesStore(context).save(headphones("a", seen = 1))
        assertEquals(headphones("a", seen = 1), HeadphonesStore(context).get("a"))
    }

    @Test
    fun `the same headphones are replaced, not repeated, and the latest goes first`() {
        val store = HeadphonesStore(context)
        store.save(headphones("a", seen = 1))
        store.save(headphones("b", seen = 2))
        store.save(headphones("a", seen = 3, name = "Nuevo nombre"))
        assertEquals(listOf("a", "b"), store.all().map { it.id })
        assertEquals("Nuevo nombre", store.get("a")?.name)
    }

    @Test
    fun `only the ten most recent are kept`() {
        val store = HeadphonesStore(context)
        (1..12).forEach { store.save(headphones("h$it", seen = it.toLong())) }
        assertEquals(10, store.all().size)
        assertNull(store.get("h1"))
    }

    @Test
    fun `the address is not stored, only a stable fingerprint`() {
        val id = HeadphonesStore.idFor("AA:BB:CC:DD:EE:FF")
        assertEquals(id, HeadphonesStore.idFor("aa:bb:cc:dd:ee:ff"))
        assertNotEquals(id, HeadphonesStore.idFor("AA:BB:CC:DD:EE:00"))
        assertFalse(id.contains(":"))
        assertEquals(16, id.length)
    }
}
