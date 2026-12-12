package com.erikraft.tool.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shared "Conexão silenciosa" (silent pairing) engine.
 *
 * This is the same behaviour the HID keyboard uses for its Blue Ducky flow, extracted so the
 * Bluetooth jammer, bond spam and any other Bluetooth feature can offer it too:
 *
 *  - registers a high-priority [BluetoothDevice.ACTION_PAIRING_REQUEST] receiver and answers it
 *    automatically (passkey confirmation, legacy PIN, numeric comparison), aborting the system
 *    dialog whenever the platform allows it;
 *  - optionally drives [BluetoothDevice.createBond] on the target until the bond completes,
 *    cancelling a stuck bonding process first;
 *  - reports progress through [onLog] and completion through [onBonded].
 *
 * All callbacks are delivered on the main thread.
 */
class SilentBondController(
    context: Context,
    private val logTag: String = TAG,
) {

    enum class Mode {
        /** Only answers pairing requests; the caller is responsible for calling createBond(). */
        AutoConfirm,

        /** Answers pairing requests and retries createBond() until the target is bonded. */
        SilentConnect,
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val receiverRegistered = AtomicBoolean(false)

    /** Progress/diagnostic messages, always on the main thread. */
    var onLog: ((String) -> Unit)? = null

    /** Called once the target reports [BluetoothDevice.BOND_BONDED]. */
    var onBonded: ((BluetoothDevice) -> Unit)? = null

    @Volatile
    private var active = false

    @Volatile
    private var mode = Mode.SilentConnect

    private var targetAddress: String? = null
    private var attempts = 0

    val isActive: Boolean get() = active

    private val retryRunnable = object : Runnable {
        override fun run() {
            if (!active || mode != Mode.SilentConnect) return
            val address = targetAddress ?: return
            val device = resolve(address) ?: return

            if (isBonded(device)) {
                notifyBonded(device)
                return
            }
            if (attempts >= MAX_ATTEMPTS) {
                log("Limite de $MAX_ATTEMPTS tentativas de pareamento atingido")
                return
            }
            attempts++
            if (bondState(device) == BluetoothDevice.BOND_BONDING) {
                log("Pareamento em andamento (#$attempts/$MAX_ATTEMPTS)")
            } else {
                val started = requestBond(device)
                log("createBond silencioso #$attempts/$MAX_ATTEMPTS → $started")
            }
            mainHandler.postDelayed(this, ATTEMPT_INTERVAL_MS)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!active) return
            when (intent.action) {
                BluetoothDevice.ACTION_PAIRING_REQUEST ->
                    if (handlePairingRequest(intent)) {
                        // Only possible for receivers registered with a system priority;
                        // ignore when the platform refuses to let us abort the broadcast.
                        runCatching { abortBroadcast() }
                    }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> handleBondStateChanged(intent)
            }
        }
    }

    /**
     * Starts the controller.
     *
     * @param address target MAC, or `null` to auto-confirm pairing for any device (bond spam).
     * @param mode [Mode.AutoConfirm] or [Mode.SilentConnect].
     * @return `true` when the receiver is registered and the flow is running.
     */
    fun start(address: String?, mode: Mode = Mode.SilentConnect): Boolean {
        if (!hasConnectPermission()) {
            log("Permissão BLUETOOTH_CONNECT ausente — conexão silenciosa indisponível")
            return false
        }
        if (address != null && resolve(address) == null) {
            log("Endereço Bluetooth inválido: $address")
            return false
        }

        stop()

        targetAddress = address
        this.mode = mode
        attempts = 0
        active = true
        registerReceiver()
        if (!active) return false

        if (mode == Mode.SilentConnect) {
            mainHandler.post(retryRunnable)
        } else {
            log(
                if (address == null) "Auto-confirmação de pareamento ativa para qualquer dispositivo"
                else "Auto-confirmação de pareamento ativa para $address",
            )
        }
        return true
    }

    /** Stops retries and unregisters the pairing receiver. Safe to call repeatedly. */
    fun stop() {
        active = false
        mainHandler.removeCallbacks(retryRunnable)
        unregisterReceiver()
    }

    /** Switches the target while the controller is running. */
    fun retarget(address: String) {
        targetAddress = address
        attempts = 0
        if (active && mode == Mode.SilentConnect) {
            mainHandler.removeCallbacks(retryRunnable)
            mainHandler.post(retryRunnable)
        }
    }

    @SuppressLint("MissingPermission")
    private fun handlePairingRequest(intent: Intent): Boolean {
        if (!hasConnectPermission()) return false
        val device = intent.deviceExtra() ?: return false
        if (!matchesTarget(device)) {
            Log.v(logTag, "Ignoring pairing request from ${device.address}")
            return false
        }
        val variant = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, BluetoothDevice.ERROR)
        log("Auto-confirmando pareamento de ${device.address} (variante=$variant)")
        val handled = runCatching {
            when (variant) {
                // Public constants only cover 0-2; 3 is consent, 4 display-passkey and
                // 5 display-PIN on the platform, all answered by confirming the pairing.
                BluetoothDevice.PAIRING_VARIANT_PIN, 7 -> {
                    device.setPin(DEFAULT_PIN.toByteArray(Charsets.UTF_8))
                    runCatching { setPasskeyReflectively(device, 0) }
                }
                BluetoothDevice.PAIRING_VARIANT_PASSKEY_CONFIRMATION, 3, 4, 5 ->
                    device.setPairingConfirmation(true)
                else -> {
                    device.setPairingConfirmation(true)
                    device.setPin(DEFAULT_PIN.toByteArray(Charsets.UTF_8))
                }
            }
        }.onFailure { log("Falha ao auto-confirmar pareamento: ${it.message}") }.isSuccess
        return handled
    }

    @SuppressLint("MissingPermission")
    private fun handleBondStateChanged(intent: Intent) {
        val device = intent.deviceExtra() ?: return
        if (!matchesTarget(device)) return
        when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
            BluetoothDevice.BOND_BONDED -> notifyBonded(device)
            BluetoothDevice.BOND_NONE -> if (active && mode == Mode.SilentConnect) {
                log("Pareamento não concluído com ${device.address}")
            }
        }
    }

    private fun notifyBonded(device: BluetoothDevice) {
        log("Conexão silenciosa concluída com ${device.address}")
        mainHandler.removeCallbacks(retryRunnable)
        val callback = onBonded
        stop()
        callback?.invoke(device)
    }

    @SuppressLint("MissingPermission")
    private fun requestBond(device: BluetoothDevice): Boolean {
        return runCatching {
            val viaTransport = device.javaClass
                .getMethod("createBond", Int::class.javaPrimitiveType)
                .invoke(device, TRANSPORT_BREDR) as? Boolean ?: false
            if (viaTransport) true else device.createBond()
        }.getOrElse {
            log("createBond falhou: ${it.message}")
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun resolve(address: String): BluetoothDevice? = runCatching {
        BluetoothAdapter.getDefaultAdapter()?.getRemoteDevice(address)
    }.getOrNull()

    @SuppressLint("MissingPermission")
    private fun bondState(device: BluetoothDevice): Int =
        runCatching { device.bondState }.getOrDefault(BluetoothDevice.BOND_NONE)

    @SuppressLint("MissingPermission")
    private fun isBonded(device: BluetoothDevice): Boolean =
        bondState(device) == BluetoothDevice.BOND_BONDED

    private fun matchesTarget(device: BluetoothDevice): Boolean {
        val target = targetAddress ?: return true
        return device.address.equals(target, ignoreCase = true)
    }

    @SuppressLint("PrivateApi")
    private fun setPasskeyReflectively(device: BluetoothDevice, passkey: Int) {
        device.javaClass.getMethod("setPasskey", Int::class.javaPrimitiveType).invoke(device, passkey)
    }

    private fun registerReceiver() {
        if (!receiverRegistered.compareAndSet(false, true)) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_PAIRING_REQUEST)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            priority = IntentFilter.SYSTEM_HIGH_PRIORITY
        }
        try {
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
        } catch (t: Throwable) {
            receiverRegistered.set(false)
            active = false
            log("Falha ao registrar receptor de pareamento: ${t.message}")
        }
    }

    private fun unregisterReceiver() {
        if (!receiverRegistered.compareAndSet(true, false)) return
        runCatching { appContext.unregisterReceiver(receiver) }
    }

    private fun hasConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED

    private fun Intent.deviceExtra(): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

    private fun log(message: String) {
        Log.d(logTag, message)
        onLog?.invoke(message)
    }

    companion object {
        private const val TAG = "SilentBond"
        private const val ATTEMPT_INTERVAL_MS = 1_500L
        private const val MAX_ATTEMPTS = 20
        private const val TRANSPORT_BREDR = 1
        private const val DEFAULT_PIN = "0000"
    }
}
