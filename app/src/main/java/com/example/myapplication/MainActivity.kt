// Autor: Diego Arriagada
package com.example.myapplication

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var securityManager: SecurityManager
    private lateinit var bluetoothManager: BluetoothAccessManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        securityManager = SecurityManager(this)

        val btService = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val btAdapter = btService.adapter

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    var currentRole by remember { mutableStateOf<UserRole?>(null) }
                    var connectionState by remember { mutableStateOf(ConnectionState.DESCONECTADO) }
                    var statusMessage by remember { mutableStateOf("Sistema listo. Inicie sesión.") }
                    var alertLogs by remember { mutableStateOf(securityManager.getAlertLogs()) }

                    val btController = remember {
                        BluetoothAccessManager(
                            adapter = btAdapter,
                            onStateChanged = { state ->
                                runOnUiThread { connectionState = state }
                            },
                            onMessageReceived = { encryptedMsg ->
                                runOnUiThread {
                                    try {
                                        val decrypted = securityManager.decryptPayload(encryptedMsg)
                                        val entry = "[${timestamp()}] RX: $decrypted"
                                        securityManager.addAlertLog(entry)
                                        alertLogs = securityManager.getAlertLogs()
                                        statusMessage = "Telemetría recibida: $decrypted"
                                    } catch (e: Exception) {
                                        val entry = "[${timestamp()}] ALERTA: Paquete corrupto o no autorizado"
                                        securityManager.addAlertLog(entry)
                                        alertLogs = securityManager.getAlertLogs()
                                        statusMessage = "Error al descifrar telemetría"
                                    }
                                }
                            }
                        ).also { bluetoothManager = it }
                    }

                    val permissionLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.RequestMultiplePermissions()
                    ) { results ->
                        val allGranted = results.values.all { it }
                        statusMessage = if (allGranted) {
                            "Permisos Bluetooth concedidos."
                        } else {
                            "Faltan permisos de Bluetooth."
                        }
                    }

                    LaunchedEffect(Unit) {
                        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            arrayOf(
                                Manifest.permission.BLUETOOTH_CONNECT,
                                Manifest.permission.BLUETOOTH_SCAN
                            )
                        } else {
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
                        }
                        permissionLauncher.launch(perms)
                    }

                    if (currentRole == null) {
                        LoginScreen(
                            securityManager = securityManager,
                            onLoginSuccess = { role ->
                                currentRole = role
                                val entry = "[${timestamp()}] Sesión iniciada como $role"
                                securityManager.addAlertLog(entry)
                                alertLogs = securityManager.getAlertLogs()
                                statusMessage = "Bienvenido ($role)"
                            }
                        )
                    } else {
                        ControlDashboardScreen(
                            role = currentRole!!,
                            connectionState = connectionState,
                            statusMessage = statusMessage,
                            alertLogs = alertLogs,
                            securityManager = securityManager,
                            btController = btController,
                            onStatusUpdate = { msg ->
                                statusMessage = msg
                                alertLogs = securityManager.getAlertLogs()
                            },
                            onLogout = {
                                btController.disconnect()
                                currentRole = null
                                statusMessage = "Sesión cerrada."
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::bluetoothManager.isInitialized) {
            bluetoothManager.disconnect()
        }
    }

    private fun timestamp(): String =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
}

@Composable
fun LoginScreen(
    securityManager: SecurityManager,
    onLoginSuccess: (UserRole) -> Unit
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "Acceso Seguro IoT",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "ISO/IEC 27400 - Control Bluetooth AES-256",
            fontSize = 13.sp,
            color = Color.Gray
        )
        Spacer(modifier = Modifier.height(24.dp))

        OutlinedTextField(
            value = username,
            onValueChange = { username = it.trim() },
            label = { Text("Usuario (admin / usuario)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Contraseña") },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(modifier = Modifier.height(16.dp))

        if (errorMsg.isNotEmpty()) {
            Text(text = errorMsg, color = MaterialTheme.colorScheme.error)
            Spacer(modifier = Modifier.height(12.dp))
        }

        Button(
            onClick = {
                if (securityManager.isAccountLocked()) {
                    errorMsg = "Cuenta bloqueada por exceso de intentos."
                } else {
                    val role = securityManager.authenticate(username, password)
                    if (role != null) {
                        errorMsg = ""
                        onLoginSuccess(role)
                    } else {
                        val rem = securityManager.getRemainingAttempts()
                        errorMsg = if (rem > 0) {
                            "Credenciales inválidas. Intentos restantes: $rem"
                        } else {
                            "Cuenta bloqueada tras 3 intentos fallidos."
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Iniciar Sesión")
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun ControlDashboardScreen(
    role: UserRole,
    connectionState: ConnectionState,
    statusMessage: String,
    alertLogs: String,
    securityManager: SecurityManager,
    btController: BluetoothAccessManager,
    onStatusUpdate: (String) -> Unit,
    onLogout: () -> Unit
) {
    var doorPinInput by remember { mutableStateOf("") }
    var newPinInput by remember { mutableStateOf("") }
    var pairedDevices by remember { mutableStateOf(btController.getPairedDevices()) }

    fun sendCommand(action: String) {
        if (!securityManager.verifyDoorPin(doorPinInput)) {
            securityManager.addAlertLog("ALERTA: PIN de puerta incorrecto ($role)")
            onStatusUpdate("PIN de puerta incorrecto.")
            return
        }
        val payload = JSONObject().apply {
            put("cmd", action)
            put("role", role.name)
            put("ts", System.currentTimeMillis())
        }.toString()

        val encrypted = securityManager.encryptPayload(payload)
        if (btController.isConnected()) {
            val sent = btController.sendEncryptedCommand(encrypted)
            securityManager.addAlertLog("TX [$action] cifrado enviado: $sent")
            onStatusUpdate(if (sent) "Comando $action enviado cifrado." else "Error al enviar comando.")
        } else {
            securityManager.addAlertLog("SIMULACIÓN [$action] AES: ${encrypted.take(18)}...")
            onStatusUpdate("Sin Bluetooth: comando $action cifrado localmente.")
        }
        doorPinInput = ""
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Panel de Control IoT", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Rol: $role | Estado: $connectionState", fontSize = 12.sp, color = Color.Gray)
            }
            TextButton(onClick = onLogout) {
                Text("Salir")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Card(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = statusMessage,
                modifier = Modifier.padding(12.dp),
                fontSize = 14.sp
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text("Conexión Bluetooth (SPP)", fontWeight = FontWeight.SemiBold)
        Spacer(modifier = Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { pairedDevices = btController.getPairedDevices() }) {
                Text("Actualizar Lista")
            }
            OutlinedButton(onClick = {
                btController.startDoorSimulatorServer { deviceName ->
                    onStatusUpdate("Conectado en modo Puerta con $deviceName")
                }
            }) {
                Text("Modo Puerta")
            }
            if (btController.isConnected()) {
                OutlinedButton(onClick = {
                    btController.disconnect()
                    onStatusUpdate("Desconectado.")
                }) {
                    Text("Desconectar")
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        if (pairedDevices.isEmpty()) {
            Text("No hay dispositivos emparejados.", fontSize = 12.sp, color = Color.Gray)
        } else {
            pairedDevices.forEach { device ->
                TextButton(
                    onClick = {
                        btController.connectToDevice(device) { ok ->
                            onStatusUpdate(
                                if (ok) "Conectado a ${device.name ?: device.address}"
                                else "No se pudo conectar a ${device.name ?: device.address}"
                            )
                        }
                    }
                ) {
                    Text("Conectar a: ${device.name ?: "Desconocido"} (${device.address})")
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text("Control de Acceso Seguro", fontWeight = FontWeight.SemiBold)
        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = doorPinInput,
            onValueChange = { doorPinInput = it },
            label = { Text("PIN de Puerta (por defecto: 4321)") },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { sendCommand("OPEN_DOOR") },
                modifier = Modifier.weight(1f)
            ) {
                Text("Abrir Puerta")
            }
            Button(
                onClick = { sendCommand("LOCK_DOOR") },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
            ) {
                Text("Cerrar Puerta")
            }
        }

        if (role == UserRole.ADMIN) {
            Spacer(modifier = Modifier.height(20.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(12.dp))
            Text("Administración (Solo ADMIN)", fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newPinInput,
                    onValueChange = { newPinInput = it },
                    label = { Text("Nuevo PIN") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Button(
                    onClick = {
                        if (newPinInput.length >= 4) {
                            securityManager.updateDoorPin(newPinInput)
                            securityManager.addAlertLog("ADMIN actualizó el PIN de la puerta.")
                            newPinInput = ""
                            onStatusUpdate("PIN de puerta actualizado correctamente.")
                        } else {
                            onStatusUpdate("El PIN debe tener al menos 4 dígitos.")
                        }
                    }
                ) {
                    Text("Cambiar")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text("Registro de Auditoría y Alertas", fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(6.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = alertLogs,
                    modifier = Modifier.padding(12.dp),
                    fontSize = 12.sp
                )
            }
        }
    }
}

