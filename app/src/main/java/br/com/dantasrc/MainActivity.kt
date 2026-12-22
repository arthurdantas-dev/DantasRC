package br.com.dantasrc

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.input.InputManager
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : Activity(), InputManager.InputDeviceListener {
    private val main = Handler(Looper.getMainLooper())
    private val sender: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var transmitting = false
    @Volatile private var emergency = true
    @Volatile private var axisX = 0f
    @Volatile private var axisY = 0f
    @Volatile private var axisRX = 0f
    @Volatile private var axisRY = 0f
    @Volatile private var leftTrigger = 0f
    @Volatile private var rightTrigger = 0f
    @Volatile private var buttons = 0
    @Volatile private var targetIp = "192.168.4.1"
    private var udp: DatagramSocket? = null

    private lateinit var status: TextView
    private lateinit var values: TextView
    private lateinit var ipField: EditText
    private lateinit var txButton: Button
    private lateinit var emergencyButton: Button
    private var controllerName = "Nenhum controle detectado"

    private val refresh = object : Runnable {
        override fun run() {
            findController()
            values.text = "Analógico esquerdo X: ${fmt(axisX)}   Y: ${fmt(axisY)}\n" +
                "Analógico direito X: ${fmt(axisRX)}   Y: ${fmt(axisRY)}\n" +
                "Gatilho esquerdo: ${fmt(leftTrigger)}   direito: ${fmt(rightTrigger)}\n" +
                "Botões (máscara): $buttons"
            status.text = "Controle: $controllerName\nWi-Fi: ${wifiName()}\n" +
                "Destino UDP: $targetIp:4210\nTransmissão: ${if (transmitting) "ATIVA" else "DESLIGADA"}"
            main.postDelayed(this, 700)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        (getSystemService(Context.INPUT_SERVICE) as InputManager).registerInputDeviceListener(this, main)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 18, 22, 18)
            setBackgroundColor(0xFF10131A.toInt())
            isFocusable = true
            isFocusableInTouchMode = true
        }
        fun text(s: String, size: Float = 17f) = TextView(this).apply {
            text = s; textSize = size; setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 7, 0, 7)
        }
        val title = text("DANTAS RC", 27f)
        title.setTextColor(0xFF9C7BFF.toInt())
        page.addView(title)
        page.addView(text("Controle Bluetooth → Wi-Fi → ESP32"))
        status = text("Procurando controle…")
        page.addView(status)

        ipField = EditText(this).apply {
            setSingleLine(true); setText(targetIp); textSize = 16f
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFFAAAAAA.toInt())
            hint = "IP da ESP32"
        }
        page.addView(ipField)

        val wifiButton = Button(this).apply {
            text = "ABRIR CONFIGURAÇÕES DE WI-FI"
            setOnClickListener { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
        }
        page.addView(wifiButton)

        txButton = Button(this).apply {
            text = "INICIAR TRANSMISSÃO"
            setOnClickListener { toggleTransmission() }
        }
        page.addView(txButton)

        emergencyButton = Button(this).apply {
            text = "EMERGÊNCIA ATIVA — LIBERAR"
            setOnClickListener {
                emergency = !emergency
                text = if (emergency) "EMERGÊNCIA ATIVA — LIBERAR" else "ACIONAR EMERGÊNCIA"
                if (emergency) {
                    axisY = 0f
                    leftTrigger = 0f
                    rightTrigger = 0f
                }
            }
        }
        page.addView(emergencyButton)

        values = text("Aguardando leitura do controle…", 19f)
        page.addView(values)

        page.addView(text(
            "Teste inicial: deixe a emergência ativa. Confira se os eixos mudam ao mover os analógicos. " +
            "A transmissão só envia dados; ainda não aciona motores neste firmware de teste.",
            14f
        ))
        val scroll = ScrollView(this).apply { addView(page) }
        setContentView(scroll)
        page.requestFocus()
        main.post(refresh)
        startSender()
    }

    private fun findController() {
        val found = InputDevice.getDeviceIds().mapNotNull { InputDevice.getDevice(it) }
            .firstOrNull {
                !it.isVirtual && (it.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK ||
                    it.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD)
            }
        controllerName = found?.name ?: "Nenhum controle detectado"
    }

    private fun wifiName(): String {
        return try {
            @Suppress("DEPRECATION")
            val info = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo
            info.ssid?.removeSurrounding("\"")?.takeIf { it.isNotBlank() } ?: "não conectado"
        } catch (_: Exception) { "indisponível" }
    }

    private fun toggleTransmission() {
        if (transmitting) {
            transmitting = false
            txButton.text = "INICIAR TRANSMISSÃO"
            return
        }
        targetIp = ipField.text.toString().trim().ifBlank { "192.168.4.1" }
        try {
            InetAddress.getByName(targetIp)
            transmitting = true
            emergency = true
            emergencyButton.text = "EMERGÊNCIA ATIVA — LIBERAR"
            txButton.text = "PARAR TRANSMISSÃO"
        } catch (_: Exception) {
            status.text = "IP inválido."
        }
    }

    private fun startSender() {
        sender.scheduleAtFixedRate({
            if (!transmitting) return@scheduleAtFixedRate
            try {
                val safeY = if (emergency) 0f else axisY
                val safeRt = if (emergency) 0f else rightTrigger
                val packetText = "DRC1,${axisX.toInt100()},${safeY.toInt100()}," +
                    "${axisRX.toInt100()},${axisRY.toInt100()},${leftTrigger.toInt100()}," +
                    "${safeRt.toInt100()},$buttons,${if (emergency) 1 else 0}"
                val bytes = packetText.toByteArray(Charsets.UTF_8)
                val packet = DatagramPacket(bytes, bytes.size, InetAddress.getByName(targetIp), 4210)
                if (udp == null || udp!!.isClosed) udp = DatagramSocket()
                udp!!.send(packet)
            } catch (_: Exception) {
                // Falha momentânea de rede: o watchdog da ESP32 deve parar a saída.
            }
        }, 0, 50, TimeUnit.MILLISECONDS)
    }

    private fun Float.toInt100(): Int = (coerceIn(-1f, 1f) * 1000).roundToInt()
    private fun fmt(v: Float) = "%.2f".format(v)

    private fun updateFromMotion(e: MotionEvent) {
        if (e.device == null || e.device.isVirtual) return
        val d = e.device
        axisX = e.getAxisValue(MotionEvent.AXIS_X).coerceIn(-1f, 1f)
        axisY = e.getAxisValue(MotionEvent.AXIS_Y).coerceIn(-1f, 1f)
        axisRX = e.getAxisValue(MotionEvent.AXIS_Z).takeIf { abs(it) > 0.001f }
            ?: e.getAxisValue(MotionEvent.AXIS_RX)
        axisRY = e.getAxisValue(MotionEvent.AXIS_RZ).takeIf { abs(it) > 0.001f }
            ?: e.getAxisValue(MotionEvent.AXIS_RY)
        axisRX = axisRX.coerceIn(-1f, 1f)
        axisRY = axisRY.coerceIn(-1f, 1f)
        // Prioriza os gatilhos; alguns controles expõem acelerador/freio em Z/RZ.
        leftTrigger = trigger(e, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE)
        rightTrigger = trigger(e, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS)
        if (abs(axisX) < 0.04f) axisX = 0f
        if (abs(axisY) < 0.04f) axisY = 0f
    }

    private fun trigger(e: MotionEvent, primary: Int, alternate: Int): Float {
        val v = e.getAxisValue(primary)
        val a = e.getAxisValue(alternate)
        val raw = if (abs(v) > 0.001f) v else a
        return if (raw < 0f) ((raw + 1f) / 2f).coerceIn(0f, 1f) else raw.coerceIn(0f, 1f)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_MOVE &&
            (event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK ||
             event.source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD)) {
            updateFromMotion(event)
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val bit = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> 1
            KeyEvent.KEYCODE_BUTTON_B -> 2
            KeyEvent.KEYCODE_BUTTON_X -> 4
            KeyEvent.KEYCODE_BUTTON_Y -> 8
            KeyEvent.KEYCODE_BUTTON_L1 -> 16
            KeyEvent.KEYCODE_BUTTON_R1 -> 32
            KeyEvent.KEYCODE_BUTTON_SELECT -> 64
            KeyEvent.KEYCODE_BUTTON_START -> 128
            KeyEvent.KEYCODE_DPAD_UP -> 256
            KeyEvent.KEYCODE_DPAD_DOWN -> 512
            KeyEvent.KEYCODE_DPAD_LEFT -> 1024
            KeyEvent.KEYCODE_DPAD_RIGHT -> 2048
            else -> 0
        }
        if (bit != 0) {
            buttons = if (event.action == KeyEvent.ACTION_DOWN) buttons or bit else buttons and bit.inv()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onInputDeviceAdded(deviceId: Int) = findController()
    override fun onInputDeviceRemoved(deviceId: Int) = findController()
    override fun onInputDeviceChanged(deviceId: Int) = findController()

    override fun onDestroy() {
        transmitting = false
        sender.shutdownNow()
        try { udp?.close() } catch (_: Exception) {}
        (getSystemService(Context.INPUT_SERVICE) as InputManager).unregisterInputDeviceListener(this)
        main.removeCallbacks(refresh)
        super.onDestroy()
    }
}
