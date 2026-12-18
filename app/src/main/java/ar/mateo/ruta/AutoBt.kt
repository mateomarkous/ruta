package ar.mateo.ruta

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/** Al conectar el Bluetooth del auto elegido, abre Ruta. Al desconectarlo, termina el viaje. */
class AutoBt : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val mac = Ruta.btAuto(c)
        if (mac.isBlank()) return
        val d: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33)
            i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        else @Suppress("DEPRECATION") i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
        if (d?.address != mac) return
        when (i.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                Ruta.manejando.value = true
                runCatching {
                    c.startActivity(Intent(c, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                        .putExtra("auto", true))
                }
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> Ruta.terminar(c)
        }
    }
}
