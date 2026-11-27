// Autor: Diego Arriagada
package com.example.myapplication

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.UUID
import kotlin.concurrent.thread

enum class ConnectionState {
    DESCONECTADO, CONECTANDO, CONECTADO, PROCESANDO_COMANDO, RECIBIENDO_TELEMETRIA
}

class BluetoothAccessManager(
    private val adapter: BluetoothAdapter?,
    private val onStateChanged: (ConnectionState) -> Unit,
    private val onMessageReceived: (String) -> Unit
) {
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private var socket: BluetoothSocket? = null
    private var serverSocket: BluetoothServerSocket? = null
    @Volatile private var listening = false

    @SuppressLint("MissingPermission")
    fun getPairedDevices(): List<BluetoothDevice> = adapter?.bondedDevices?.toList() ?: emptyList()

    @SuppressLint("MissingPermission")
    fun connectToDevice(device: BluetoothDevice, onResult: (Boolean) -> Unit) {
        onStateChanged(ConnectionState.CONECTANDO)
        thread {
            try {
                disconnect()
                socket = device.createRfcommSocketToServiceRecord(sppUuid)
                adapter?.cancelDiscovery()
                socket?.connect()
                onStateChanged(ConnectionState.CONECTADO)
                startTelemetryListener()
                onResult(true)
            } catch (e: IOException) {
                disconnect()
                onResult(false)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startDoorSimulatorServer(onConnected: (String) -> Unit) {
        onStateChanged(ConnectionState.CONECTANDO)
        thread {
            try {
                disconnect()
                serverSocket = adapter?.listenUsingRfcommWithServiceRecord("PuertaIoT", sppUuid)
                socket = serverSocket?.accept()
                serverSocket?.close()
                onStateChanged(ConnectionState.CONECTADO)
                onConnected(socket?.remoteDevice?.name ?: "Dispositivo Android")
                startTelemetryListener()
            } catch (e: IOException) {
                disconnect()
            }
        }
    }

    fun sendEncryptedCommand(encryptedPayload: String): Boolean {
        return try {
            onStateChanged(ConnectionState.PROCESANDO_COMANDO)
            val out = socket?.outputStream ?: return false
            out.write("$encryptedPayload\n".toByteArray(Charsets.UTF_8))
            out.flush()
            true
        } catch (e: IOException) {
            onStateChanged(ConnectionState.DESCONECTADO)
            false
        }
    }

    private fun startTelemetryListener() {
        listening = true
        thread {
            try {
                val reader = BufferedReader(InputStreamReader(socket?.inputStream))
                while (listening) {
                    val line = reader.readLine() ?: break
                    onStateChanged(ConnectionState.RECIBIENDO_TELEMETRIA)
                    onMessageReceived(line)
                    onStateChanged(ConnectionState.CONECTADO)
                }
            } catch (_: IOException) {
                disconnect()
            }
        }
    }

    fun isConnected(): Boolean = socket?.isConnected == true

    fun disconnect() {
        listening = false
        try { socket?.close() } catch (_: IOException) {}
        try { serverSocket?.close() } catch (_: IOException) {}
        socket = null
        serverSocket = null
        onStateChanged(ConnectionState.DESCONECTADO)
    }
}