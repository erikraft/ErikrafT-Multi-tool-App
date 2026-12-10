package com.erikraft.tool.sensors

import android.content.Context
import android.hardware.ConsumerIrManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import java.util.Locale
import kotlin.math.sqrt

/**
 * Live readout of the phone's own sensors plus an IR-emitter test. Everything here runs on
 * standard Android APIs; no external accessory is required beyond the hardware itself.
 */
@Composable
fun SignalLabScreen(navController: NavController) {
    val context = LocalContext.current
    val sensorManager = remember(context) {
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }

    val lifecycleOwner = LocalLifecycleOwner.current

    var emf by remember { mutableStateOf<Float?>(null) }
    var vector by remember { mutableStateOf<FloatArray?>(null) }
    var light by remember { mutableStateOf<Float?>(null) }
    var proximity by remember { mutableStateOf<Float?>(null) }
    var heading by remember { mutableStateOf<Float?>(null) }
    var irStatus by remember { mutableStateOf<String?>(null) }

    val listener = remember {
        object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        val v = event.values
                        if (v.size >= 3) {
                            vector = floatArrayOf(v[0], v[1], v[2])
                            emf = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
                        }
                    }
                    Sensor.TYPE_LIGHT -> light = event.values.firstOrNull()
                    Sensor.TYPE_PROXIMITY -> proximity = event.values.firstOrNull()
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        val rotation = FloatArray(9)
                        val orientation = FloatArray(3)
                        SensorManager.getRotationMatrixFromVector(rotation, event.values)
                        SensorManager.getOrientation(rotation, orientation)
                        var degrees = Math.toDegrees(orientation[0].toDouble()).toFloat()
                        if (degrees < 0f) degrees += 360f
                        heading = degrees
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
    }

    DisposableEffect(sensorManager, listener, lifecycleOwner) {
        val manager = sensorManager
        fun register() {
            listOf(
                Sensor.TYPE_MAGNETIC_FIELD,
                Sensor.TYPE_LIGHT,
                Sensor.TYPE_PROXIMITY,
                Sensor.TYPE_ROTATION_VECTOR,
            ).forEach { type ->
                manager?.getDefaultSensor(type)?.let {
                    manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL)
                }
            }
        }
        fun unregister() {
            manager?.unregisterListener(listener)
        }
        // Register only while the screen is resumed; return from another app re-registers.
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> register()
                Lifecycle.Event.ON_PAUSE -> unregister()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            register()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregister()
        }
    }

    fun sendIr() {
        val ir = context.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager
        if (ir == null || !ir.hasIrEmitter()) {
            irStatus = context.getString(R.string.signal_ir_unsupported)
            return
        }
        // Short NEC-style frame at 38 kHz: header + a few mark/space pairs.
        val pattern = intArrayOf(9000, 4500, 560, 560, 560, 1690, 560, 560, 560, 1690, 560, 1690, 560, 560)
        irStatus = runCatching { ir.transmit(38_000, pattern) }
            .fold(
                onSuccess = { context.getString(R.string.signal_ir_sent) },
                onFailure = { it.localizedMessage ?: it.javaClass.simpleName },
            )
    }

    BlurHeaderBox(
        title = stringResource(R.string.signal_lab_title),
        onBack = { navController.popBackStack() },
        accentColor = MaterialTheme.colorScheme.primary,
    ) { headerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .padding(top = headerPadding + 12.dp, bottom = 112.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.signal_emf), fontWeight = FontWeight.Bold)
                    Text(
                        emf?.let { String.format(Locale.US, "%.1f µT", it) }
                            ?: stringResource(R.string.signal_waiting),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    vector?.let { values ->
                        Text(
                            String.format(
                                Locale.US,
                                "X %.1f   Y %.1f   Z %.1f µT",
                                values[0],
                                values[1],
                                values[2],
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } ?: Text(
                        stringResource(R.string.signal_waiting),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(R.string.signal_emf_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.signal_compass), fontWeight = FontWeight.Bold)
                    Text(
                        heading?.let { String.format(Locale.US, "%.0f°", it) }
                            ?: stringResource(R.string.signal_waiting),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.signal_light), fontWeight = FontWeight.Bold)
                    Text(
                        light?.let { String.format(Locale.US, "%.1f lx", it) }
                            ?: stringResource(R.string.signal_waiting),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.signal_proximity), fontWeight = FontWeight.Bold)
                    Text(
                        proximity?.let { String.format(Locale.US, "%.1f cm", it) }
                            ?: stringResource(R.string.signal_waiting),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.signal_ir_title), fontWeight = FontWeight.Bold)
                    Button(onClick = { sendIr() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.signal_ir_test))
                    }
                    irStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}