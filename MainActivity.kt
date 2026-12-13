package com.jarvis.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity(), RecognitionListener {
    private lateinit var orb: OrbView
    private lateinit var log: TextView
    private var tts: TextToSpeech? = null
    private var rec: SpeechRecognizer? = null
    private val ui = Handler(Looper.getMainLooper())
    private val lines = ArrayList<String>()
    private val history = ArrayList<Pair<String, String>>()
    private var busy = false
    private var listening = false
    private var awakeUntil = 0L
    private val prefs by lazy { getSharedPreferences("jarvis", MODE_PRIVATE) }
    private val wake = Regex("(?i)\\b(j|y|h|g|ch)?[aá]r[vb]i[sz]\\b[,.]?")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.rgb(2, 6, 12)
        window.navigationBarColor = Color.rgb(2, 6, 12)
        orb = OrbView(this)
        log = TextView(this).apply {
            setTextColor(Color.rgb(143, 184, 200))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(48, 0, 48, 80)
            setOnLongClickListener { askKey(); true }
        }
        val root = FrameLayout(this)
        root.addView(orb, FrameLayout.LayoutParams(-1, -1))
        root.addView(log, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
        else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            start()
            listen()
        } else add("Sin permiso de micrófono no puedo escucharte.")
    }

    private fun start() {
        if (prefs.getString("key", "").isNullOrBlank()) askKey()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("es", "ES")
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { ui.post { finishSpeaking() } }
                    override fun onError(utteranceId: String?) { ui.post { finishSpeaking() } }
                })
            }
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            add("Este móvil no tiene reconocimiento de voz.")
            return
        }
        rec = SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(this) }
        add("Listo. Di: Jarvis, y tu pregunta.")
    }

    private fun askKey() {
        val et = EditText(this).apply { hint = "Clave de la API (Groq)"; setSingleLine() }
        AlertDialog.Builder(this)
            .setTitle("Clave de la API")
            .setView(et)
            .setCancelable(false)
            .setPositiveButton("Guardar") { _, _ ->
                prefs.edit().putString("key", et.text.toString().trim()).apply()
            }
            .show()
    }

    private fun add(s: String) {
        lines.add(s)
        while (lines.size > 4) lines.removeAt(0)
        log.text = lines.joinToString("\n")
    }

    private fun listen() {
        if (busy || listening || rec == null) return
        listening = true
        orb.targetEnergy = 0.5f
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
        rec?.startListening(i)
    }

    private fun finishSpeaking() {
        busy = false
        awakeUntil = System.currentTimeMillis() + 15000
        orb.targetEnergy = 0.5f
        listen()
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {
        if (!busy) orb.targetEnergy = 0.5f + rmsdB.coerceIn(0f, 10f) / 12f
    }
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}

    override fun onError(error: Int) {
        listening = false
        rec?.cancel()
        if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
            add("Micro: error $error")
        }
        ui.postDelayed({ listen() }, 400)
    }

    override fun onResults(results: Bundle?) {
        listening = false
        val said = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()?.trim().orEmpty()
        val awake = System.currentTimeMillis() < awakeUntil
        if (said.isEmpty() || (!awake && !wake.containsMatchIn(said))) {
            if (said.isNotEmpty()) add("Oí: $said (empieza diciendo Jarvis)")
            ui.postDelayed({ listen() }, 150)
            return
        }
        val q = wake.replace(said, "").trim().ifEmpty { "hola" }
        busy = true
        add("Tú: $said")
        orb.targetEnergy = 1.3f
        thread {
            val reply = try { chat(q) } catch (e: Exception) { "No he podido conectar con el cerebro." }
            ui.post {
                add("Jarvis: $reply")
                orb.targetEnergy = 1.0f
                val ok = tts?.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "u")
                if (ok != TextToSpeech.SUCCESS) finishSpeaking()
            }
        }
    }

    private fun chat(q: String): String {
        val key = prefs.getString("key", "") ?: ""
        if (key.isBlank()) return "Falta la clave de la API. Mantén pulsado el texto de abajo para ponerla."
        val groq = key.startsWith("gsk_")
        val url = if (groq) "https://api.groq.com/openai/v1/chat/completions" else "https://api.mistral.ai/v1/chat/completions"
        history.add("user" to q)
        while (history.size > 12) history.removeAt(0)
        val msgs = JSONArray().put(
            JSONObject().put("role", "system").put(
                "content",
                "Eres Jarvis, un asistente de voz en español. Responde de forma breve y natural, sin markdown ni listas, como si hablaras."
            )
        )
        history.forEach { msgs.put(JSONObject().put("role", it.first).put("content", it.second)) }
        val model = if (groq) "llama-3.3-70b-versatile" else "mistral-small-latest"
        val body = JSONObject()
            .put("model", model)
            .put("messages", msgs)
            .put("max_tokens", 300)
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", "Jarvis/0.1")
        c.setRequestProperty("Authorization", "Bearer $key")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        if (code !in 200..299) {
            return when (code) {
                401 -> "La clave de la API no es válida. Mantén pulsado el texto de abajo para cambiarla."
                402 -> "Ese proveedor pide pago. Usa una clave gratuita de Groq."
                429 -> "Demasiadas peticiones, espera un momento."
                else -> "Error $code del servidor."
            }
        }
        val txt = c.inputStream.bufferedReader().readText()
        val a = JSONObject(txt).getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content").trim()
        history.add("assistant" to a)
        return a
    }

    override fun onResume() {
        super.onResume()
        listen()
    }

    override fun onPause() {
        super.onPause()
        rec?.cancel()
        listening = false
    }

    override fun onDestroy() {
        super.onDestroy()
        rec?.destroy()
        tts?.shutdown()
    }
}
