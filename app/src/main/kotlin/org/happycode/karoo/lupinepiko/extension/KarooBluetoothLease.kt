package org.happycode.karoo.lupinepiko.extension

import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.models.ReleaseBluetooth
import io.hammerhead.karooext.models.RequestBluetooth
import timber.log.Timber

internal class KarooBluetoothLease(
    private val karooSystem: KarooSystemService,
    val resourceId: String,
) {
    private val lock = Any()
    private var acquired = false
    private var released = false

    fun acquire() {
        karooSystem.connect { connected ->
            synchronized(lock) {
                if (connected && !released) {
                    Timber.tag(TAG).i("Requesting Bluetooth lease: %s", resourceId)
                    karooSystem.dispatch(RequestBluetooth(resourceId))
                    acquired = true
                }
            }
        }
    }

    fun release() {
        synchronized(lock) {
            if (released) return
            released = true
            if (acquired) {
                Timber.tag(TAG).i("Releasing Bluetooth lease: %s", resourceId)
                karooSystem.dispatch(ReleaseBluetooth(resourceId))
            }
        }
    }

    companion object {
        private const val TAG = "LUPINE_BT_LEASE"
    }
}
