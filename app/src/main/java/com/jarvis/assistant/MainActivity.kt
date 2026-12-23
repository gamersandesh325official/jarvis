package com.jarvis.assistant

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class OrbView(context: Context) : View(context) {

    var tint: Int = Color.parseColor("#3FD8FF")
    private var pulse = 0f

    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1800
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
        addUpdateListener {
            pulse = it.animatedValue as Float
            invalidate()
        }
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        anim.start()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy)

        val a = Color.argb(200, Color.red(tint), Color.green(tint), Color.blue(tint))
        val b = Color.argb(70, Color.red(tint), Color.green(tint), Color.blue(tint))
        val c = Color.argb(0, Color.red(tint), Color.green(tint), Color.blue(tint))

        paint.shader = RadialGradient(
            cx, cy, r * (0.85f + 0.15f * pulse),
            intArrayOf(a, b, c), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx, cy, r, paint)

        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.10f
        paint.color = tint
        canvas.drawCircle(cx, cy, r * (0.42f + 0.06f * pulse), paint)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        anim.cancel()
    }
}

class MainActivity : Activity() {

    private lateinit var chatBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var micBtn: TextView
    private lateinit var sendBtn: TextView
    private lateinit var orb: OrbView
    private lateinit var statusText: TextView
    private lateinit var settingsPanel: LinearLayout

    private lateinit var prefs: android.content.SharedPreferences
    private val history = ArrayList<Pair<String, String>>()
    private var player: MediaPlayer? = null
    private var recognizer: SpeechRecognizer? = null
    private var busy = false

    private val bgColor = Color.parseColor("#05080E")
    private val surface = Color.parseColor("#0F1A25")
    private val stroke = Color.parseColor("#1E3142")
    private val accent = Color.parseColor("#3FD8FF")
    private val textMain = Color.parseColor("#E8F2FA")
    private val textDim = Color.parseColor("#7C8FA1")

    private val systemPrompt = "You are Jarvis, a friendly personal AI assistant. Reply in the same language the user speaks (Hindi, Hinglish, Nepali or English). Keep answers short and conversational, because they will be spoken aloud."

    private val MODEL = "gemini-3.5-flash-lite"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("jarvis", Context.MODE_PRIVATE)

        val root = FrameLayout(this)
        val bg = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#071019"), bgColor))
        root.background = bg

        val main = LinearLayout(this)
        main.orientation = LinearLayout.VERTICAL

        // ---- Header ----
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(18), dp(14), dp(14), dp(10))

        orb = OrbView(this)
        orb.layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
        header.addView(orb)

        val titleCol = LinearLayout(this)
        titleCol.orientation = LinearLayout.VERTICAL
        titleCol.setPadding(dp(12), 0, 0, 0)
        val title = TextView(this)
        title.text = "JARVIS"
        title.setTextColor(accent)
        title.textSize = 19f
        title.letterSpacing = 0.22f
        title.setTypeface(null, Typeface.BOLD)
        statusText = TextView(this)
        statusText.text = "online"
        statusText.setTextColor(textDim)
        statusText.textSize = 12f
        titleCol.addView(title)
        titleCol.addView(statusText)
        titleCol.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        header.addView(titleCol)

        val gear = TextView(this)
        gear.text = "⚙"
        gear.textSize = 20f
        gear.setTextColor(textDim)
        gear.gravity = Gravity.CENTER
        gear.background = oval(Color.parseColor("#101C28"), 0, 0)
        gear.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        gear.setOnClickListener { showSettingsScreen() }
        header.addView(gear)
        main.addView(header)

        // ---- Chat ----
        scroll = ScrollView(this)
        scroll.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        chatBox = LinearLayout(this)
        chatBox.orientation = LinearLayout.VERTICAL
        chatBox.setPadding(dp(14), dp(8), dp(14), dp(8))
        scroll.addView(chatBox)
        main.addView(scroll)

        // ---- Input bar ----
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(12), dp(8), dp(12), dp(14))

        input = EditText(this)
        input.hint = "Message Jarvis..."
        input.setTextColor(textMain)
        input.setHintTextColor(textDim)
        input.textSize = 16f
        input.background = rounded(surface, dp(24).toFloat(), stroke, dp(1))
        input.setPadding(dp(18), dp(12), dp(18), dp(12))
        input.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        input.setSingleLine(false)
        input.maxLines = 4
        input.imeOptions = EditorInfo.IME_ACTION_SEND
        bar.addView(input)

        micBtn = TextView(this)
        micBtn.text = "🎤"
        micBtn.textSize = 18f
        micBtn.gravity = Gravity.CENTER
        micBtn.background = oval(surface, stroke, dp(1))
        micBtn.layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(8) }
        micBtn.setOnClickListener { startListening() }
        bar.addView(micBtn)

        sendBtn = TextView(this)
        sendBtn.text = "➤"
        sendBtn.textSize = 18f
        sendBtn.setTextColor(Color.parseColor("#04222E"))
        sendBtn.gravity = Gravity.CENTER
        sendBtn.background = oval(accent, 0, 0)
        sendBtn.layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(8) }
        sendBtn.setOnClickListener { sendFromInput() }
        bar.addView(sendBtn)

        main.addView(bar)

        root.addView(main)
        settingsPanel = buildSettingsPanel()
        root.addView(settingsPanel)

        setContentView(root)

        addBubble("Hi, I am Jarvis. Say something or type below.", false)
        if (prefs.getString("gemini_key", "").isNullOrBlank()) {
            showSettingsScreen()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Float, strokeColor: Int = 0, strokeWidth: Int = 0): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.RECTANGLE
        g.cornerRadius = radius
        g.setColor(color)
        if (strokeWidth > 0) g.setStroke(strokeWidth, strokeColor)
        return g
    }

    private fun oval(color: Int, strokeColor: Int, strokeWidth: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(color)
        if (strokeWidth > 0) g.setStroke(strokeWidth, strokeColor)
        return g
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun addBubble(text: String, isUser: Boolean) {
        val wrapper = LinearLayout(this)
        wrapper.orientation = LinearLayout.HORIZONTAL
        wrapper.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        wrapper.gravity = if (isUser) Gravity.END else Gravity.START
        wrapper.setPadding(dp(4), dp(5), dp(4), dp(5))

        val tv = TextView(this)
        tv.text = text
        tv.textSize = 15.5f
        tv.setTextColor(if (isUser) Color.WHITE else textMain)
        tv.lineSpacingExtra = dp(2).toFloat()
        tv.setPadding(dp(15), dp(11), dp(15), dp(11))
        if (isUser) {
            tv.background = rounded(Color.parseColor("#124B63"), dp(20).toFloat(), Color.parseColor("#1E7FA6"), dp(1))
        } else {
            tv.background = rounded(surface, dp(20).toFloat(), stroke, dp(1))
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.width = (resources.displayMetrics.widthPixels * 0.80).toInt()
        tv.layoutParams = lp
        wrapper.addView(tv)
        chatBox.addView(wrapper)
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

    private fun addLoadingBubble(): View {
        val tv = TextView(this)
        tv.text = "● ● ●"
        tv.setTextColor(accent)
        tv.textSize = 13f
        tv.setPadding(dp(14), dp(10), dp(14), dp(10))
        tv.background = rounded(surface, dp(20).toFloat(), stroke, dp(1))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.setMargins(dp(4), dp(5), dp(4), dp(5))
        tv.layoutParams = lp
        chatBox.addView(tv)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return tv
    }

    // ---------- Gemini ----------
    private fun callGemini(prompt: String): String {
        val key = prefs.getString("gemini_key", "") ?: ""
        if (key.isBlank()) throw RuntimeException("Gemini API key not set. Open settings.")

        val url = "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"
        val conn = URL(url).openConnection() as HttpURLConnection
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
        micBtn.text = "■"
        orb.tint = Color.parseColor("#FF5A6E")
        statusText.text = "listening..."
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                runOnUiThread {
                    micBtn.text = "🎤"
                    orb.tint = accent
                    statusText.text = "online"
                    toast("Could not hear that (error $error)")
                }
            }

            override fun onResults(results: Bundle?) {
                runOnUiThread {
                    micBtn.text = "🎤"
                    orb.tint = accent
                    statusText.text = "online"
                }
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = list?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    runOnUiThread { sendToJarvis(text) }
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

    // ---------- Settings screen ----------
    private fun buildSettingsPanel(): LinearLayout {
        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        panel.setBackgroundColor(bgColor)
        panel.setPadding(dp(22), dp(28), dp(22), dp(22))

        val heading = TextView(this)
        heading.text = "SETTINGS"
        heading.setTextColor(accent)
        heading.textSize = 20f
        heading.letterSpacing = 0.2f
        heading.setTypeface(null, Typeface.BOLD)
        panel.addView(heading)

        val sub = TextView(this)
        sub.text = "Keys stay on this device only"
        sub.setTextColor(textDim)
        sub.textSize = 13f
        sub.setPadding(0, dp(4), 0, dp(20))
        panel.addView(sub)

        panel.addView(settingsLabel("GEMINI API KEY"))
        val gem = settingsField("Paste Gemini API key", prefs.getString("gemini_key", ""), true)
        panel.addView(gem)

        panel.addView(settingsLabel("ELEVENLABS API KEY"))
        val el = settingsField("Paste ElevenLabs API key", prefs.getString("eleven_key", ""), true)
        panel.addView(el)

        panel.addView(settingsLabel("ELEVENLABS VOICE ID"))
        val vid = settingsField("Voice ID", prefs.getString("voice_id", ""), false)
        panel.addView(vid)

        val spacer = View(this)
        spacer.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        panel.addView(spacer)

        val save = TextView(this)
        save.text = "SAVE"
        save.gravity = Gravity.CENTER
        save.setTextColor(Color.parseColor("#04222E"))
        save.textSize = 16f
        save.setTypeface(null, Typeface.BOLD)
        save.background = rounded(accent, dp(26).toFloat())
        save.setPadding(0, dp(14), 0, dp(14))
        save.setOnClickListener {
            prefs.edit()
                .putString("gemini_key", gem.text.toString().trim())
                .putString("eleven_key", el.text.toString().trim())
                .putString("voice_id", vid.text.toString().trim())
                .apply()
            settingsPanel.visibility = View.GONE
            toast("Saved")
        }
        panel.addView(save)

        val back = TextView(this)
        back.text = "BACK"
        back.gravity = Gravity.CENTER
        back.setTextColor(textDim)
        back.textSize = 14f
        back.setPadding(0, dp(14), 0, dp(6))
        back.setOnClickListener { settingsPanel.visibility = View.GONE }
        panel.addView(back)

        panel.visibility = View.GONE
        return panel
    }

    private fun settingsLabel(text: String): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.setTextColor(textDim)
        tv.textSize = 12f
        tv.letterSpacing = 0.12f
        tv.setPadding(dp(4), dp(14), 0, dp(6))
        return tv
    }

    private fun settingsField(hint: String, value: String, secret: Boolean): EditText {
        val et = EditText(this)
        et.hint = hint
        et.setText(value)
        et.setTextColor(textMain)
        et.setHintTextColor(textDim)
        et.textSize = 15f
        et.background = rounded(surface, dp(14).toFloat(), stroke, dp(1))
        et.setPadding(dp(14), dp(12), dp(14), dp(12))
        et.inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        else InputType.TYPE_CLASS_TEXT
        return et
    }

    private fun showSettingsScreen() {
        settingsPanel.visibility = View.VISIBLE
    }

    override fun onDestroy() {
        super.onDestroy()
        recognizer?.destroy()
        player?.release()
    }
}
