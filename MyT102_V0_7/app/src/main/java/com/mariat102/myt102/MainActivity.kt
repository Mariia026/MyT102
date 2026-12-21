package com.mariat102.myt102

import android.Manifest
import android.app.Activity
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {
    private var adapter: BluetoothAdapter? = null
    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private lateinit var status: TextView
    private lateinit var results: LinearLayout
    private lateinit var log: TextView
    private lateinit var batteryValue: TextView
    private lateinit var reconnectButton: Button
    private lateinit var copyGattButton: Button
    private val prefs by lazy { getSharedPreferences("myt102_device", Context.MODE_PRIVATE) }
    private var connected = false
    private var batteryCharacteristic: BluetoothGattCharacteristic? = null
    private val found = linkedMapOf<String, Button>()
    private val targetAddress = "41:42:F7:71:A6:87"
    private val handler = Handler(Looper.getMainLooper())
    private var isScanning = false
    private val batteryPoll = object : Runnable {
        override fun run() {
            val currentGatt = gatt
            val characteristic = batteryCharacteristic
            if (connected && currentGatt != null && characteristic != null) {
                try {
                    if (readQueue.isEmpty()) {
                        readQueue.add(characteristic)
                        readNextCharacteristic(currentGatt)
                    }
                } catch (_: Exception) { }
            }
            if (connected) handler.postDelayed(this, 10 * 60 * 1000L)
        }
    }
    private val readQueue = java.util.ArrayDeque<BluetoothGattCharacteristic>()
    private val readableNames = mapOf(
        "00002a19-0000-1000-8000-00805f9b34fb" to "Batería",
        "00002a27-0000-1000-8000-00805f9b34fb" to "Revisión de hardware",
        "00002a26-0000-1000-8000-00805f9b34fb" to "Revisión de firmware",
        "00002a28-0000-1000-8000-00805f9b34fb" to "Revisión de software"
    )

    private val scanTimeout = Runnable {
        if (isScanning) {
            stopScan(updateStatus = false)
            status.text = if (found.containsKey(targetAddress)) {
                "Búsqueda finalizada: IT-T102 detectado."
            } else {
                "Búsqueda finalizada: ${found.size} dispositivo(s). No apareció el IT-T102."
            }
            log.text = "Escaneo BLE finalizado después de 15 segundos.\n${diagnosticInfo()}"
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            showResult(result)
        }

        override fun onBatchScanResults(resultsBatch: MutableList<ScanResult>) {
            resultsBatch.forEach { showResult(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            runOnUiThread {
                isScanning = false
                handler.removeCallbacks(scanTimeout)
                status.text = "Android rechazó el escaneo. Código: $errorCode"
                log.text = scanErrorDescription(errorCode) + "\n\n" + diagnosticInfo()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        adapter = manager.adapter

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 24)
        }
        root.addView(TextView(this).apply {
            text = "MyT102"
            textSize = 30f
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "Conexión y diagnóstico BLE · versión 0.7"
            textSize = 14f
            gravity = Gravity.CENTER
        })
        status = TextView(this).apply {
            text = "Preparado para buscar tu IT-T102"
            textSize = 16f
            setPadding(0, 24, 0, 16)
        }
        root.addView(status)
        root.addView(TextView(this).apply {
            text = "Batería del reloj"
            textSize = 16f
            setPadding(0, 8, 0, 4)
        })
        batteryValue = TextView(this).apply {
            val savedBattery = prefs.getInt("battery", -1)
            text = if (savedBattery in 0..100) "$savedBattery% · Última lectura guardada" else "— % · Sin lectura"
            textSize = 28f
            setPadding(0, 0, 0, 12)
        }
        root.addView(batteryValue)
        reconnectButton = Button(this).apply {
            text = "Reconectar IT-T102 guardado"
            setOnClickListener { reconnectSavedDevice() }
        }
        root.addView(reconnectButton)
        if (prefs.getString("address", null).isNullOrBlank()) reconnectButton.isEnabled = false
        root.addView(Button(this).apply {
            text = "Buscar relojes BLE"
            setOnClickListener { ensurePermissionsAndScan() }
        })
        root.addView(Button(this).apply {
            text = "Detener búsqueda"
            setOnClickListener { stopScan() }
        })
        root.addView(TextView(this).apply {
            text = "Dispositivos encontrados (toca uno para conectar):"
            textSize = 15f
            setPadding(0, 18, 0, 8)
        })
        val scroll = ScrollView(this)
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(results)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(TextView(this).apply {
            text = "Servicios GATT:"
            textSize = 16f
            setPadding(0, 12, 0, 4)
        })
        copyGattButton = Button(this).apply {
            text = "Copiar todos los datos GATT"
            isEnabled = false
            setOnClickListener { copyGattLog() }
        }
        root.addView(copyGattButton)
        log = TextView(this).apply { textSize = 12f; text = "Aún no hay conexión." }
        val logScroll = ScrollView(this)
        logScroll.addView(log)
        root.addView(logScroll, LinearLayout.LayoutParams(-1, 180))
        setContentView(root)
    }

    private fun copyGattLog() {
        val content = log.text?.toString().orEmpty()
        if (content.isBlank() || content == "Aún no hay conexión.") {
            Toast.makeText(this, "Todavía no hay datos GATT para copiar.", Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("MyT102 · Datos GATT", content))
        Toast.makeText(this, "Datos GATT copiados. Ya puedes pegarlos aquí.", Toast.LENGTH_LONG).show()
    }

    private fun diagnosticInfo(): String {
        val scanGranted = if (Build.VERSION.SDK_INT >= 31)
            checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        else checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val connectGranted = Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val enabled = try { adapter?.isEnabled?.toString() ?: "desconocido" }
            catch (_: SecurityException) { "sin permiso" }
        val scannerAvailable = try { adapter?.bluetoothLeScanner != null }
            catch (_: SecurityException) { false }
        return "Diagnóstico: Android ${Build.VERSION.SDK_INT}" +
            "\nPermiso de escaneo: $scanGranted" +
            "\nPermiso de conexión: $connectGranted" +
            "\nBluetooth encendido: $enabled" +
            "\nEscáner BLE disponible: $scannerAvailable" +
            "\nUbicación: no se utiliza para esta búsqueda."
    }

    private fun hasPermissions(): Boolean {
        val needed = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return needed.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    private fun ensurePermissionsAndScan() {
        if (!hasPermissions()) {
            val needed = if (Build.VERSION.SDK_INT >= 31) {
                arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            requestPermissions(needed, 10)
        } else {
            startScan()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 10 && grantResults.isNotEmpty() && grantResults.all {
                it == PackageManager.PERMISSION_GRANTED
            }) {
            startScan()
        } else if (requestCode == 10) {
            status.text = "Faltan permisos Bluetooth para buscar."
            log.text = "Revisa el permiso Dispositivos cercanos en Ajustes de Android."
        }
    }

    private fun startScan() {
        stopScan(updateStatus = false)
        val btAdapter = adapter
        if (btAdapter == null) {
            status.text = "Este teléfono no informa un adaptador Bluetooth."
            log.text = "No se pudo obtener BluetoothManager.adapter."
            return
        }
        try {
            if (!btAdapter.isEnabled) {
                status.text = "Bluetooth está apagado. Actívalo y vuelve a buscar."
                return
            }
            val bleScanner = btAdapter.bluetoothLeScanner
            if (bleScanner == null) {
                status.text = "El escáner BLE no está disponible."
                log.text = "Android devolvió bluetoothLeScanner = null. Apaga y enciende Bluetooth, cierra MyT102 y vuelve a probar."
                return
            }

            scanner = bleScanner
            found.clear()
            results.removeAllViews()
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                .build()

            bleScanner.startScan(null, settings, scanCallback)
            isScanning = true
            status.text = "Escaneo BLE iniciado. Buscando durante 15 segundos..."
            log.text = "Escaneo activo. Esperando anuncios BLE.\n${diagnosticInfo()}"
            handler.removeCallbacks(scanTimeout)
            handler.postDelayed(scanTimeout, 15_000L)
        } catch (e: SecurityException) {
            isScanning = false
            status.text = "Permiso Bluetooth denegado."
            log.text = e.message ?: "Android denegó el acceso Bluetooth."
        } catch (e: Exception) {
            isScanning = false
            status.text = "No se pudo iniciar el escaneo."
            log.text = "${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun showResult(result: ScanResult) {
        try {
            val device = result.device
            val address = device.address ?: "Dirección desconocida"
            val name = device.name ?: result.scanRecord?.deviceName ?: "Dispositivo sin nombre"
            runOnUiThread {
                val existing = found[address]
                val label = "$name\n$address  ·  ${result.rssi} dBm"
                if (existing == null) {
                    val button = Button(this).apply {
                        text = label
                        setOnClickListener { connect(device, name) }
                    }
                    found[address] = button
                    results.addView(button)
                } else {
                    existing.text = label
                }
                if (address.equals(targetAddress, ignoreCase = true)) {
                    status.text = "¡IT-T102 detectado! Señal: ${result.rssi} dBm"
                } else if (isScanning) {
                    status.text = "Escaneando... ${found.size} dispositivo(s) encontrado(s)."
                }
            }
        } catch (e: SecurityException) {
            runOnUiThread {
                status.text = "No se pudo leer la información del dispositivo."
                log.text = e.message ?: "Permiso Bluetooth insuficiente."
            }
        }
    }


    private fun queueStandardReads(g: BluetoothGatt) {
        readQueue.clear()
        val wanted = readableNames.keys
        g.services.forEach { service ->
            service.characteristics.forEach { characteristic ->
                val id = characteristic.uuid.toString().lowercase()
                if (id in wanted && characteristic.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0) {
                    readQueue.add(characteristic)
                }
            }
        }
        readNextCharacteristic(g)
    }

    @Suppress("MissingPermission")
    private fun readNextCharacteristic(g: BluetoothGatt) {
        if (readQueue.isEmpty()) {
            runOnUiThread {
                status.text = "Conectado · lecturas finalizadas"
                log.append("\n\nLecturas finalizadas. Próxima consulta de batería en 10 minutos.")
            }
            if (connected) {
                handler.removeCallbacks(batteryPoll)
                handler.postDelayed(batteryPoll, 10 * 60 * 1000L)
            }
            return
        }
        val characteristic = readQueue.removeFirst()
        try {
            val started = g.readCharacteristic(characteristic)
            if (!started) {
                val name = readableNames[characteristic.uuid.toString().lowercase()] ?: characteristic.uuid.toString()
                runOnUiThread { log.append("\n$name: Android no pudo iniciar la lectura.") }
                readNextCharacteristic(g)
            }
        } catch (e: SecurityException) {
            runOnUiThread { log.append("\nPermiso insuficiente para leer: ${e.message}") }
        }
    }

    private fun handleReadResult(
        g: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        readStatus: Int
    ) {
        val uuid = characteristic.uuid.toString().lowercase()
        val name = readableNames[uuid] ?: uuid
        val rendered = if (readStatus != BluetoothGatt.GATT_SUCCESS) {
            "error GATT $readStatus"
        } else if (uuid == "00002a19-0000-1000-8000-00805f9b34fb" && value.isNotEmpty()) {
            "${value[0].toInt() and 0xFF}%"
        } else {
            val hex = value.joinToString(" ") { byte ->
                "%02X".format(byte.toInt() and 0xFF)
            }.ifEmpty { "(sin bytes)" }
            val decoded = value.toString(Charsets.UTF_8)
                .map { char -> if (char.isISOControl() && char !in '\t'..'\r') '·' else char }
                .joinToString("")
                .trim()
                .ifEmpty { "(sin texto legible)" }
            "\n  Bytes: ${value.size}\n  HEX: $hex\n  Texto UTF-8: $decoded"
        }
        runOnUiThread {
            log.append("\n$name: $rendered")
            if (uuid == "00002a19-0000-1000-8000-00805f9b34fb" && readStatus == BluetoothGatt.GATT_SUCCESS && value.isNotEmpty()) {
                val percent = value[0].toInt() and 0xFF
                prefs.edit().putInt("battery", percent).apply()
                batteryValue.text = "$percent% · ${if (connected) "Conectado" else "Última lectura"}"
            }
        }
        readNextCharacteristic(g)
    }

    private fun scanErrorDescription(code: Int): String = when (code) {
        ScanCallback.SCAN_FAILED_ALREADY_STARTED -> "Android indica que ya había un escaneo iniciado."
        ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "Android no pudo registrar esta aplicación para escanear."
        ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED -> "El teléfono no admite esta función de escaneo."
        ScanCallback.SCAN_FAILED_INTERNAL_ERROR -> "Android informó un error interno del escáner BLE."
        ScanCallback.SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES -> "No hay recursos Bluetooth disponibles en este momento."
        else -> "Código de error BLE no reconocido: $code"
    }

    private fun stopScan(updateStatus: Boolean = true) {
        handler.removeCallbacks(scanTimeout)
        if (isScanning) {
            try {
                scanner?.stopScan(scanCallback)
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }
        isScanning = false
        if (updateStatus && ::status.isInitialized) status.text = "Búsqueda detenida."
    }

    private fun reconnectSavedDevice() {
        val address = prefs.getString("address", null) ?: return
        val name = prefs.getString("name", "IT-T102") ?: "IT-T102"
        try {
            val device = adapter?.getRemoteDevice(address)
            if (device == null) {
                status.text = "No se encontró el dispositivo guardado. Busca el reloj nuevamente."
            } else connect(device, name)
        } catch (e: Exception) {
            status.text = "No se pudo recuperar el dispositivo guardado. Busca el reloj nuevamente."
            log.text = e.message ?: "Dirección Bluetooth no disponible."
        }
    }

    private fun connect(device: BluetoothDevice, name: String) {
        stopScan(updateStatus = false)
        prefs.edit().putString("address", device.address).putString("name", name).apply()
        runOnUiThread { reconnectButton.isEnabled = true }
        try {
            status.text = "Conectando con $name..."
            log.text = "Solicitando conexión GATT..."
            gatt?.close()
            gatt = device.connectGatt(this, false, object : BluetoothGattCallback() {
                override fun onConnectionStateChange(g: BluetoothGatt, statusCode: Int, newState: Int) {
                    runOnUiThread {
                        if (newState == BluetoothProfile.STATE_CONNECTED) {
                            connected = true
                            status.text = "Conectado por BLE · descubriendo servicios..."
                            g.discoverServices()
                        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                            connected = false
                            batteryCharacteristic = null
                            handler.removeCallbacks(batteryPoll)
                            status.text = "Desconectado (código $statusCode)"
                            log.append("\nConexión cerrada.")
                        }
                    }
                }

                override fun onServicesDiscovered(g: BluetoothGatt, statusCode: Int) {
                    if (statusCode != BluetoothGatt.GATT_SUCCESS) {
                        runOnUiThread {
                            log.text = "No se pudieron leer servicios. Código: $statusCode"
                            copyGattButton.isEnabled = true
                        }
                        return
                    }
                    val lines = g.services.flatMap { service ->
                        listOf("SERVICIO: ${service.uuid}") + service.characteristics.map { c ->
                            val props = mutableListOf<String>()
                            if (c.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0) props.add("READ")
                            if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) props.add("WRITE")
                            if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) props.add("WRITE NO RESPONSE")
                            if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) props.add("NOTIFY")
                            if (c.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) props.add("INDICATE")
                            "  Característica: ${c.uuid} [${props.joinToString(", ")}]"
                        }
                    }
                    runOnUiThread {
                        log.text = (if (lines.isEmpty()) "Conectado, pero no se anunciaron servicios." else lines.joinToString("\n")) +
                            "\n\nLecturas automáticas: batería e información del dispositivo..."
                        copyGattButton.isEnabled = true
                        status.text = "Servicios encontrados: ${g.services.size} · leyendo datos..."
                    }
                    batteryCharacteristic = g.getService(java.util.UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb"))
                        ?.getCharacteristic(java.util.UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb"))
                    queueStandardReads(g)
                }

                @Deprecated("Deprecated in Android 13; kept for older devices")
                override fun onCharacteristicRead(
                    g: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    readStatus: Int
                ) {
                    val value = characteristic.value?.clone() ?: byteArrayOf()
                    handleReadResult(g, characteristic, value, readStatus)
                }

                override fun onCharacteristicRead(
                    g: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    value: ByteArray,
                    readStatus: Int
                ) {
                    handleReadResult(g, characteristic, value, readStatus)
                }
            }, BluetoothDevice.TRANSPORT_LE)
        } catch (e: SecurityException) {
            status.text = "Permiso Bluetooth denegado: ${e.message}"
        } catch (e: Exception) {
            status.text = "Error de conexión: ${e.message}"
        }
    }

    override fun onDestroy() {
        stopScan(updateStatus = false)
        handler.removeCallbacks(batteryPoll)
        connected = false
        try { gatt?.disconnect() } catch (_: Exception) {}
        try { gatt?.close() } catch (_: Exception) {}
        super.onDestroy()
    }
}
