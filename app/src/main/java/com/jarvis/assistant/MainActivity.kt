package com.jarvis.assistant

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {

    private lateinit var chatBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendBtn: Button
    private lateinit var micBtn: Button
    private lateinit var settingsBtn: Button

    private lateinit var prefs: android.content.SharedPreferences
    private val history = ArrayList<Pair<String, String>>() // role ("user"/"model") to text
    private var player: MediaPlayer? = null
    private var recognizer: SpeechRecognizer? = null
    private var busy = false

    private val systemPrompt = "You are Jarvis, a friendly personal AI assistant. Reply in the same language the user speaks (Hindi, Hinglish or English). Keep answers short and conversational, because they will be spoken aloud."

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("jarvis", Context.MODE_PRIVATE)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#0B0F14"))
        root.setPadding(dp(12), dp(12), dp(12), dp(12))

        // Header row
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        val title = TextView(this)
        title.text = "JARVIS"
        title.setTextColor(Color.parseColor("#4FD1FF"))
        title.textSize = 20f
        title.setTypeface(null, Typeface.BOLD)
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        settingsBtn = Button(this)
        settingsBtn.text = "⚙"
        settingsBtn.setTextColor(Color.WHITE)
        settingsBtn.setBackgroundColor(Color.parseColor("#1C2A38"))
        settingsBtn.setOnClickListener { showSettings() }
        header.addView(title)
        header.addView(settingsBtn)
        root.addView(header)

        // Chat area
        scroll = ScrollView(this)
        scroll.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        chatBox = LinearLayout(this)
        chatBox.orientation = LinearLayout.VERTICAL
        chatBox.setPadding(dp(4), dp(8), dp(4), dp(8))
        scroll.addView(chatBox)
        root.addView(scroll)

        // Input row
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        micBtn = Button(this)
        micBtn.text = "🎤"
        micBtn.setTextColor(Color.WHITE)
        micBtn.setBackgroundColor(Color.parseColor("#1C2A38"))
        micBtn.setOnClickListener { startListening() }
        input = EditText(this)
        input.hint = "Type a message..."
        input.setTextColor(Color.WHITE)
        input.setHintTextColor(Color.parseColor("#7A8A99"))
        input.setBackgroundColor(Color.parseColor("#16202B"))
        input.setPadding(dp(12), dp(8), dp(12), dp(8))
        input.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        input.setSingleLine(false)
        input.maxLines = 4
        input.imeOptions = EditorInfo.IME_ACTION_SEND
        sendBtn = Button(this)
        sendBtn.text = "Send"
        sendBtn.setTextColor(Color.WHITE)
        sendBtn.setBackgroundColor(Color.parseColor("#2563EB"))
        sendBtn.setOnClickListener { sendFromInput() }
        row.addView(micBtn)
        row.addView(input)
        row.addView(sendBtn)
        root.addView(row)

        setContentView(root)

        addBubble("Hi, I am Jarvis. Say something or type below.", false)
        if (prefs.getString("gemini_key", "").isNullOrBlank()) {
            showSettings()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun addBubble(text: String, isUser: Boolean) {
        val tv = TextView(this)
        tv.text = text
        tv.setTextColor(Color.WHITE)
        tv.textSize = 16f
        tv.setPadding(dp(12), dp(8), dp(12), dp(8))
        tv.setBackgroundColor(if (isUser) Color.parseColor("#2563EB") else Color.parseColor("#1C2A38"))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.gravity = if (isUser) Gravity.END else Gravity.START
        lp.setMargins(dp(4), dp(4), dp(4), dp(4))
        lp.width = (resources.displayMetrics.widthPixels * 0.82).toInt()
        tv.layoutParams = lp
        chatBox.addView(tv)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun sendFromInput() {
        val text = input.text.toString().trim()
        if (text.isEmpty() || busy) return
        input.setText("")
        sendToJarvis(text)
    }

    private fun sendToJarvis(userText: String) {
        busy = true
        addBubble(userText, true)
        val thinking = addLoadingBubble()
        Thread {
            var replyText: String? = null
            var err: String? = null
            try {
                replyText = callGemini(userText)
            } catch (e: Exception) {
                err = e.message ?: e.toString()
            }
            runOnUiThread {
                thinking.visibility = View.GONE
                busy = false
                if (replyText != null) {
                    addBubble(replyText, false)
                    speak(replyText)
                } else {
                    addBubble("Error: $err", false)
                }
            }
        }.start()
    }

    private fun addLoadingBubble(): TextView {
        val tv = TextView(this)
        tv.text = "..."
        tv.setTextColor(Color.parseColor("#7A8A99"))
        tv.setPadding(dp(12), dp(8), dp(12), dp(8))
        chatBox.addView(tv)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return tv
    }

    // ---------- Gemini ----------
    private fun callGemini(prompt: String): String {
        val key = prefs.getString("gemini_key", "") ?: ""
        if (key.isBlank()) throw RuntimeException("Gemini API key not set. Open settings.")

        val curl = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"
        val conn = URL(curl).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 30000
        conn.readTimeout = 60000
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("x-goog-api-key", key)
        conn.doOutput = true

        val contents = JSONArray()
        for (m in history) {
            val c = JSONObject()
            val parts = JSONArray()
            parts.put(JSONObject().put("text", m.second))
            c.put("parts", parts)
            c.put("role", m.first)
            contents.put(c)
        }
        val c = JSONObject()
        c.put("parts", JSONArray().put(JSONObject().put("text", prompt)))
        c.put("role", "user")
        contents.put(c)

        val body = JSONObject()
        body.put("contents", contents)
        body.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))

        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val resp = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) throw RuntimeException("Gemini error $code: $resp")

        val json = JSONObject(resp)
        val text = json.getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")

        history.add(Pair("user", prompt))
        history.add(Pair("model", text))
        if (history.size > 20) {
            history.removeAt(0)
            history.removeAt(0)
        }
        return text
    }

    // ---------- ElevenLabs ----------
    private fun speak(text: String) {
        val key = prefs.getString("eleven_key", "") ?: ""
        val voice = prefs.getString("voice_id", "") ?: ""
        if (key.isBlank() || voice.isBlank()) return
        Thread {
            try {
                val url = URL("https://api.elevenlabs.io/v1/text-to-speech/$voice")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 30000
                conn.readTimeout = 60000
                conn.setRequestProperty("xi-api-key", key)
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept", "audio/mpeg")
                conn.doOutput = true
                val body = JSONObject()
                    .put("text", text)
                    .put("model_id", "eleven_multilingual_v2")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code !in 200..299) return@Thread
                val f = File(cacheDir, "tts.mp3")
                conn.inputStream.use { inp -> f.outputStream().use { out -> inp.copyTo(out) } }
                runOnUiThread {
                    try {
                        player?.release()
                        player = MediaPlayer().apply {
                            setDataSource(f.absolutePath)
                            setOnCompletionListener {
                                it.release()
                                player = null
                            }
                            prepare()
                            start()
                        }
                    } catch (e: Exception) {
                        toast("Audio play error")
                    }
                }
            } catch (e: Exception) {
                // ignore tts errors, text is still shown
            }
        }.start()
    }

    // ---------- Speech recognition ----------
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startListening()
        } else {
            toast("Mic permission needed")
        }
    }

    private fun startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("Speech recognition not available on this phone")
            return
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        }
        micBtn.text = "🔴"
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                runOnUiThread {
                    micBtn.text = "🎤"
                    toast("Could not hear that (error $error)")
                }
            }

            override fun onResults(results: Bundle?) {
                runOnUiThread { micBtn.text = "🎤" }
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = list?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    runOnUiThread {
                        input.setText("")
                        sendToJarvis(text)
                    }
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Bolo...")
        }
        recognizer?.startListening(intent)
    }

    // ---------- Settings ----------
    private fun showSettings() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(10), dp(20), dp(10))

        val gem = EditText(this)
        gem.hint = "Gemini API key"
        gem.setText(prefs.getString("gemini_key", ""))
        gem.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

        val el = EditText(this)
        el.hint = "ElevenLabs API key"
        el.setText(prefs.getString("eleven_key", ""))
        el.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

        val vid = EditText(this)
        vid.hint = "ElevenLabs voice ID"
        vid.setText(prefs.getString("voice_id", ""))
        vid.inputType = InputType.TYPE_CLASS_TEXT

        box.addView(gem)
        box.addView(el)
        box.addView(vid)

        AlertDialog.Builder(this)
            .setTitle("Jarvis settings")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit()
                    .putString("gemini_key", gem.text.toString().trim())
                    .putString("eleven_key", el.text.toString().trim())
                    .putString("voice_id", vid.text.toString().trim())
                    .apply()
                toast("Saved")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        recognizer?.destroy()
        player?.release()
    }
}
