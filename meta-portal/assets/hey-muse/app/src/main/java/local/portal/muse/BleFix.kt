package local.portal.muse

import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

/**
 * The Portal+ can do Bluetooth Low Energy, but Meta left out the feature flag, so Android never hands
 * its running GATT service to apps. This connects to that service directly, for this app only.
 */
class BleFix(private val context: Context) : ServiceConnection {
    private var original: Any? = null
    private var ready: ((Boolean) -> Unit)? = null
    private val field = BluetoothAdapter::class.java.getDeclaredField("mManagerService").apply { isAccessible = true }

    fun open(done: (Boolean) -> Unit) {
        if (context.packageManager.hasSystemFeature("android.hardware.bluetooth_le")) return done(true)
        ready = done
        val gatt = Intent("android.bluetooth.IBluetoothGatt")
            .setClassName("com.android.bluetooth", "com.android.bluetooth.gatt.GattService")
        if (!context.bindService(gatt, this, Context.BIND_AUTO_CREATE)) answer(false)
    }

    override fun onServiceConnected(name: ComponentName, binder: IBinder) = answer(runCatching {
        val gatt = Class.forName("android.bluetooth.IBluetoothGatt\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        val adapter = BluetoothAdapter.getDefaultAdapter()
        val real = field.get(adapter)!!
        original = real
        field.set(adapter, Proxy.newProxyInstance(javaClass.classLoader,
            arrayOf(Class.forName("android.bluetooth.IBluetoothManager"))) { _, method, args ->
            if (method.name == "getBluetoothGatt") gatt
            else try { method.invoke(real, *(args ?: emptyArray())) } catch (e: InvocationTargetException) { throw e.targetException }
        })
    }.isSuccess)

    override fun onServiceDisconnected(name: ComponentName) = Unit

    fun close() {
        original?.let { field.set(BluetoothAdapter.getDefaultAdapter(), it) }
        original = null
        runCatching { context.unbindService(this) }
    }

    private fun answer(ok: Boolean) { ready?.also { ready = null }?.invoke(ok) }
}
