package com.example.ostapreverse

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.*

data class ScannedDevice(
    val name: String,
    val address: String,
    val rssi: Int,
    val device: BluetoothDevice
)

data class WriteCharInfo(
    val serviceUuid: UUID,
    val charUuid: UUID,
    val propertiesText: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF0F172A)
                ) {
                    OstaReverseScreen()
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun OstaReverseScreen() {
    val context = LocalContext.current
    val bluetoothManager = remember {
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    }
    val bluetoothAdapter = bluetoothManager.adapter

    var hasPermissions by remember { mutableStateOf(checkBlePermissions(context)) }
    var isScanning by remember { mutableStateOf(false) }
    var isSimulationMode by remember { mutableStateOf(false) }
    var connectionState by remember { mutableStateOf("Chưa kết nối") }
    var connectedGatt by remember { mutableStateOf<BluetoothGatt?>(null) }

    val scannedDevices = remember { mutableStateListOf<ScannedDevice>() }
    val writableCharacteristics = remember { mutableStateListOf<WriteCharInfo>() }
    var selectedChar by remember { mutableStateOf<WriteCharInfo?>(null) }

    var isReverseEnabled by remember { mutableStateOf(false) }
    var enableHexInput by remember { mutableStateOf("AA 55 01 01 01") }
    var disableHexInput by remember { mutableStateOf("AA 55 01 01 00") }
    val logs = remember { mutableStateListOf<String>() }

    fun addLog(msg: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        logs.add(0, "[$time] $msg")
        if (logs.size > 80) logs.removeAt(logs.lastIndex)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasPermissions = results.values.all { it }
        if (hasPermissions) {
            addLog("Đã cấp đủ quyền Bluetooth.")
        } else {
            addLog("LỖI: Bạn chưa cấp quyền Bluetooth/Vị trí.")
        }
    }

    val scanCallback = remember {
        object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device
                val devName = dev.name ?: result.scanRecord?.deviceName ?: "Thiết bị ẩn tên"
                val idx = scannedDevices.indexOfFirst { it.address == dev.address }
                val item = ScannedDevice(devName, dev.address, result.rssi, dev)
                if (idx >= 0) {
                    scannedDevices[idx] = item
                } else {
                    scannedDevices.add(item)
                }
                scannedDevices.sortWith(
                    compareByDescending<ScannedDevice> {
                        it.name.contains("YADEA", ignoreCase = true) ||
                        it.name.contains("OSTA", ignoreCase = true)
                    }.thenByDescending { it.rssi }
                )
            }

            override fun onScanFailed(errorCode: Int) {
                isScanning = false
                addLog("Quét BLE thất bại (Mã lỗi: $errorCode)")
            }
        }
    }

    val gattCallback = remember {
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    connectionState = "Đã kết nối: ${gatt.device.name ?: gatt.device.address}"
                    addLog("Kết nối GATT thành công. Đang đọc danh sách UUID...")
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    connectionState = "Đã ngắt kết nối"
                    connectedGatt = null
                    writableCharacteristics.clear()
                    selectedChar = null
                    addLog("Đã ngắt kết nối khỏi xe (status=$status).")
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    writableCharacteristics.clear()
                    gatt.services.forEach { service ->
                        addLog("Service: ${service.uuid}")
                        service.characteristics.forEach { char ->
                            val props = char.properties
                            val canWrite = (props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                                    (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                            val canNotify = (props and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0

                            if (canNotify) {
                                gatt.setCharacteristicNotification(char, true)
                                val desc = char.getDescriptor(
                                    UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
                                )
                                if (desc != null) {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        gatt.writeDescriptor(desc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                                    } else {
                                        @Suppress("DEPRECATION")
                                        desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                                        @Suppress("DEPRECATION")
                                        gatt.writeDescriptor(desc)
                                    }
                                }
                            }

                            if (canWrite) {
                                val info = WriteCharInfo(
                                    serviceUuid = service.uuid,
                                    charUuid = char.uuid,
                                    propertiesText = if ((props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)
                                        "WRITE_NO_RESPONSE" else "WRITE"
                                )
                                writableCharacteristics.add(info)
                                if (selectedChar == null) selectedChar = info
                                addLog("  -> Kênh ghi lệnh: ${char.uuid}")
                            }
                        }
                    }
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                addLog("RX [${characteristic.uuid.toString().take(8)}]: ${value.toHexString()}")
            }

            @Deprecated("Deprecated in Java")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                @Suppress("DEPRECATION")
                val data = characteristic.value ?: return
                addLog("RX [${characteristic.uuid.toString().take(8)}]: ${data.toHexString()}")
            }
        }
    }

    fun sendHexCommand(hexString: String, targetReverseState: Boolean) {
        val bytes = parseHexString(hexString)
        if (bytes == null) {
            addLog("LỖI: Chuỗi Hex không hợp lệ ($hexString)")
            return
        }

        if (isSimulationMode) {
            isReverseEnabled = targetReverseState
            addLog("[MÔ PHỎNG] TX: ${bytes.toHexString()} -> Số lùi: ${if (targetReverseState) "BẬT" else "TẮT"}")
            return
        }

        val gatt = connectedGatt
        val target = selectedChar
        if (gatt == null || target == null) {
            addLog("LỖI: Chưa kết nối xe hoặc chưa chọn Characteristic ghi lệnh.")
            return
        }

        val characteristic = gatt.getService(target.serviceUuid)?.getCharacteristic(target.charUuid)
        if (characteristic == null) {
            addLog("LỖI: Không tìm thấy Characteristic trên VCU.")
            return
        }

        val writeType = if ((characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }

        val success = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(characteristic, bytes, writeType) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            characteristic.writeType = writeType
            @Suppress("DEPRECATION")
            characteristic.value = bytes
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(characteristic)
        }

        if (success) {
            isReverseEnabled = targetReverseState
            addLog("TX [${target.charUuid.toString().take(8)}]: ${bytes.toHexString()}")
        } else {
            addLog("LỖI: Gửi gói tin BLE thất bại.")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    "YADEA OSTA P — VCU TOOL",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF38BDF8)
                )
                Text(
                    text = if (isSimulationMode) "Chế độ: Giả lập VCU" else connectionState,
                    fontSize = 12.sp,
                    color = Color(0xFF94A3B8)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Giả lập", fontSize = 12.sp, color = Color.LightGray)
                Spacer(Modifier.width(6.dp))
                Switch(
                    checked = isSimulationMode,
                    onCheckedChange = { isSimulationMode = it }
                )
            }
        }

        if (!hasPermissions && !isSimulationMode) {
            Button(
                onClick = { permissionLauncher.launch(requiredBlePermissions()) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
            ) {
                Text("Cấp quyền Bluetooth & Vị trí", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        } else if (!isSimulationMode) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
                            addLog("Vui lòng bật Bluetooth trên điện thoại.")
                            return@Button
                        }
                        if (!isScanning) {
                            scannedDevices.clear()
                            bluetoothAdapter.bluetoothLeScanner?.startScan(scanCallback)
                            isScanning = true
                            addLog("Đang quét tìm xe Yadea Osta P...")
                        } else {
                            bluetoothAdapter.bluetoothLeScanner?.stopScan(scanCallback)
                            isScanning = false
                            addLog("Đã dừng quét.")
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isScanning) "Dừng quét" else "Quét tìm xe BLE")
                }

                if (connectedGatt != null) {
                    OutlinedButton(
                        onClick = {
                            connectedGatt?.disconnect()
                            connectedGatt?.close()
                            connectedGatt = null
                        }
                    ) {
                        Text("Ngắt kết nối", color = Color(0xFFF87171))
                    }
                }
            }
        }

        if (!isSimulationMode && connectedGatt == null && scannedDevices.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                modifier = Modifier.fillMaxWidth().heightIn(max = 150.dp)
            ) {
                LazyColumn(modifier = Modifier.padding(8.dp)) {
                    items(scannedDevices) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
                                    isScanning = false
                                    addLog("Đang kết nối tới ${item.name} (${item.address})...")
                                    connectedGatt = item.device.connectGatt(
                                        context, false, gattCallback, BluetoothDevice.TRANSPORT_LE
                                    )
                                }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(item.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(item.address, fontSize = 11.sp, color = Color.Gray)
                            }
                            Text("${item.rssi} dBm", color = Color(0xFF34D399), fontSize = 13.sp)
                        }
                        HorizontalDivider(color = Color(0xFF334155))
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("CHỨC NĂNG SỐ LÙI (R)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Badge(
                        containerColor = if (isReverseEnabled) Color(0xFF10B981) else Color(0xFF475569)
                    ) {
                        Text(
                            if (isReverseEnabled) "ĐANG BẬT" else "ĐANG TẮT",
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            color = Color.White
                        )
                    }
                }

                if (writableCharacteristics.isNotEmpty()) {
                    Text(
                        "Kênh ghi lệnh: ${selectedChar?.charUuid ?: "Chưa chọn"}",
                        fontSize = 11.sp,
                        color = Color(0xFF38BDF8),
                        modifier = Modifier.clickable {
                            val idx = writableCharacteristics.indexOf(selectedChar)
                            selectedChar = writableCharacteristics[(idx + 1) % writableCharacteristics.size]
                            addLog("Đổi kênh ghi sang: ${selectedChar?.charUuid}")
                        }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = enableHexInput,
                        onValueChange = { enableHexInput = it },
                        label = { Text("Hex Bật Số Lùi", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = disableHexInput,
                        onValueChange = { disableHexInput = it },
                        label = { Text("Hex Tắt Số Lùi", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { sendHexCommand(enableHexInput, true) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
                    ) {
                        Text("MỞ SỐ LÙI", fontWeight = FontWeight.Bold, color = Color.Black)
                    }
                    Button(
                        onClick = { sendHexCommand(disableHexInput, false) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                    ) {
                        Text("TẮT SỐ LÙI", fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }
        }

        Text("Console VCU (UUID & Gói tin Hex):", fontSize = 12.sp, color = Color(0xFF94A3B8))
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFF020617), RoundedCornerShape(8.dp))
                .padding(8.dp)
        ) {
            items(logs) { line ->
                Text(
                    text = line,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = if (line.contains("LỖI")) Color(0xFFF87171)
                    else if (line.contains("RX")) Color(0xFF34D399)
                    else Color(0xFFE2E8F0),
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
        }
    }
}

private fun requiredBlePermissions(): Array<String> {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
    } else {
        arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
    }
}

private fun checkBlePermissions(context: Context): Boolean {
    return requiredBlePermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
}

private fun parseHexString(input: String): ByteArray? {
    val clean = input.replace("0x", "", ignoreCase = true)
        .replace(" ", "")
        .replace("-", "")
        .trim()
    if (clean.isEmpty() || clean.length % 2 != 0) return null
    return try {
        ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    } catch (e: NumberFormatException) {
        null
    }
}

private fun ByteArray.toHexString(): String =
    joinToString(" ") { "%02X".format(it) }
