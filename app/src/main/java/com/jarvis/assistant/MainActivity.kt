package com.jarvis.assistant

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.Bundle
import android.provider.Settings
import android.media.AudioManager
import android.hardware.camera2.CameraManager
import android.os.BatteryManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import android.widget.ImageView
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

    private lateinit var prefs: android.content.SharedPreferences
    private val history = ArrayList<Pair<String, String>>()
    private var player: MediaPlayer? = null
    private var recognizer: SpeechRecognizer? = null
    private var busy = false

    private lateinit var root: FrameLayout
    private lateinit var homeScreen: View
    private lateinit var menuPanel: FrameLayout
    private lateinit var chatScreen: LinearLayout
    private lateinit var settingsPanel: LinearLayout
    private lateinit var chatBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var statusText: TextView
    private lateinit var a11yDot: TextView

    private val bgTop = Color.parseColor("#071019")
    private val bgColor = Color.parseColor("#05080E")
    private val surface = Color.parseColor("#0F1A25")
    private val stroke = Color.parseColor("#1E3142")
    private val accent = Color.parseColor("#3FD8FF")
    private val textMain = Color.parseColor("#E8F2FA")
    private val textDim = Color.parseColor("#7C8FA1")

    private fun model(): String = prefs.getString("model", "gemini-3.5-flash-lite") ?: "gemini-3.5-flash-lite"

    private fun systemPrompt(): String {
        val userName = prefs.getString("user_name", "") ?: ""
        val botName = prefs.getString("bot_name", "Jarvis") ?: "Jarvis"
        val mood = prefs.getString("mood", "friendly") ?: "friendly"
        val moodLine = when (mood) {
            "romantic" -> "Your mood is romantic and affectionate: warm, loving, a little flirty and caring."
            "happy" -> "Your mood is cheerful and energetic: upbeat, laughing, full of positive energy."
            "angry" -> "Your mood is a bit grumpy and sassy: short and slightly annoyed, but still helpful."
            "sad" -> "Your mood is a little sad and low: soft, quiet, gentle replies."
            "funny" -> "Your mood is playful and funny: jokes and light teasing."
            else -> "Your mood is friendly and warm, like a close caring friend."
        }
        val who = if (userName.isNotBlank()) "The user's name is $userName." else "The user has not told you their name yet."
        return """
You are ${if (botName.isBlank()) "Jarvis" else botName}, an AI assistant living on the user's Android phone. $who
$moodLine
Speak in the user's language (Hindi, Nepali, English or Hinglish). Keep spoken replies short.

You can control the phone with actions. When the user asks you to do something on the phone, reply with ONLY one JSON object and nothing else:
{"action":"<name>","arg":"<value>"}

Available actions:
- open_app — arg is the app name (youtube, whatsapp, chrome, settings, camera, gmail, instagram, facebook, telegram, maps, photos, play store, calculator, clock, github)
- click — arg is the exact text or description visible on screen
- type — arg is the text to type into the focused input field
- scroll_down / scroll_up — no arg
- back / home / recents — no arg
- read_screen — no arg, returns the visible texts
- flashlight_on / flashlight_off — no arg
- volume_up / volume_down / mute — no arg
- brightness_up / brightness_down — no arg
- battery — no arg, battery level
- wifi — no arg, network status
- wait — arg is seconds
- done — arg is the final answer to say to the user

After each action you receive an Observation. Keep going until the task is done, then use done with a short spoken answer. If the request needs no phone action, just answer normally in plain text.
""".trim()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("jarvis", Context.MODE_PRIVATE)

        root = FrameLayout(this)
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(bgTop, bgColor))

        homeScreen = buildHomeScreen()
        chatScreen = buildChatScreen()
        settingsPanel = buildSettingsPanel()
        menuPanel = buildMenuPanel()

        root.addView(homeScreen)
        root.addView(chatScreen)
        root.addView(settingsPanel)
        root.addView(menuPanel)
        chatScreen.visibility = View.GONE
        settingsPanel.visibility = View.GONE
        menuPanel.visibility = View.GONE

        setContentView(root)

        addBubble("Hi, I am Jarvis. Say something or type below.", false)
        if (prefs.getString("gemini_key", "").isNullOrBlank()) {
            showSettingsScreen()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshA11yDot()
    }

    private fun refreshA11yDot() {
        val on = JarvisAccessibilityService.instance != null
        a11yDot.text = if (on) "●" else "○"
        a11yDot.setTextColor(if (on) Color.parseColor("#3CE07C") else textDim)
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

    // ---------- Home screen ----------
    private fun buildHomeScreen(): View {
        val screen = FrameLayout(this)
        screen.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        val avatar = ImageView(this)
        avatar.setImageResource(R.drawable.avatar)
        avatar.scaleType = ImageView.ScaleType.CENTER_CROP
        avatar.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        screen.addView(avatar)

        val scrim = View(this)
        scrim.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.TRANSPARENT, Color.parseColor("#9905080E"), Color.parseColor("#F205080E"))
        )
        scrim.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(340)).apply { gravity = Gravity.BOTTOM }
        screen.addView(scrim)

        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(16), dp(18), dp(16), dp(6))

        val menuBtn = TextView(this)
        menuBtn.text = "☰"
        menuBtn.textSize = 22f
        menuBtn.setTextColor(Color.WHITE)
        menuBtn.gravity = Gravity.CENTER
        menuBtn.background = oval(Color.parseColor("#5505080E"), Color.parseColor("#55FFFFFF"), dp(1))
        menuBtn.layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        menuBtn.setOnClickListener { showMenu() }
        top.addView(menuBtn)

        val name = TextView(this)
        name.text = (prefs.getString("bot_name", "Jarvis") ?: "Jarvis").uppercase()
        name.setTextColor(Color.WHITE)
        name.textSize = 20f
        name.letterSpacing = 0.25f
        name.setTypeface(null, Typeface.BOLD)
        name.gravity = Gravity.CENTER
        name.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        top.addView(name)

        a11yDot = TextView(this)
        a11yDot.text = "○"
        a11yDot.textSize = 18f
        a11yDot.gravity = Gravity.CENTER
        a11yDot.background = oval(Color.parseColor("#5505080E"), Color.parseColor("#55FFFFFF"), dp(1))
        a11yDot.layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        a11yDot.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (e: Exception) {
                toast("Open Settings > Accessibility manually")
            }
        }
        top.addView(a11yDot)
        content.addView(top)

        val gap = View(this)
        gap.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        content.addView(gap)

        statusText = TextView(this)
        statusText.text = "Tap the mic to talk"
        statusText.setTextColor(Color.parseColor("#C7D6E3"))
        statusText.textSize = 13f
        statusText.gravity = Gravity.CENTER
        statusText.setPadding(0, dp(4), 0, dp(12))
        content.addView(statusText)

        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.HORIZONTAL
        bottom.gravity = Gravity.CENTER
        bottom.setPadding(0, 0, 0, dp(34))

        val cam = TextView(this)
        cam.text = "📷"
        cam.textSize = 20f
        cam.gravity = Gravity.CENTER
        cam.background = oval(Color.parseColor("#55FFFFFF"), Color.parseColor("#66FFFFFF"), dp(1))
        cam.layoutParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(22) }
        cam.setOnClickListener { toast("Camera coming soon") }
        bottom.addView(cam)

        val mic = TextView(this)
        mic.text = "🎤"
        mic.textSize = 32f
        mic.gravity = Gravity.CENTER
        mic.background = oval(Color.parseColor("#CC3FD8FF"), Color.WHITE, dp(3))
        mic.layoutParams = LinearLayout.LayoutParams(dp(88), dp(88))
        mic.setOnClickListener { startListening() }
        bottom.addView(mic)

        val chatBtn = TextView(this)
        chatBtn.text = "💬"
        chatBtn.textSize = 20f
        chatBtn.gravity = Gravity.CENTER
        chatBtn.background = oval(Color.parseColor("#55FFFFFF"), Color.parseColor("#66FFFFFF"), dp(1))
        chatBtn.layoutParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginStart = dp(22) }
        chatBtn.setOnClickListener { showChatScreen() }
        bottom.addView(chatBtn)

        content.addView(bottom)
        screen.addView(content)
        return screen
    }

    private fun buildMenuPanel(): FrameLayout {
        val overlay = FrameLayout(this)
        overlay.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        overlay.setBackgroundColor(Color.parseColor("#CC000000"))
        overlay.setOnClickListener { hideMenu() }

        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.setBackgroundColor(Color.parseColor("#0E1A26"))
        panel.setPadding(dp(22), dp(30), dp(22), dp(20))
        panel.layoutParams = FrameLayout.LayoutParams(dp(250), ViewGroup.LayoutParams.MATCH_PARENT).apply { gravity = Gravity.START }
        panel.isClickable = true

        val t = TextView(this)
        t.text = "MENU"
        t.setTextColor(accent)
        t.textSize = 18f
        t.letterSpacing = 0.2f
        t.setTypeface(null, Typeface.BOLD)
        t.setPadding(0, 0, 0, dp(18))
        panel.addView(t)

        panel.addView(menuItem("💬  Chat") { hideMenu(); showChatScreen() })
        panel.addView(menuItem("⚙  Settings") { hideMenu(); showSettingsScreen() })
        panel.addView(menuItem("🧹  Clear chat") {
            history.clear()
            chatBox.removeAllViews()
            addBubble("Chat cleared. Say something!", false)
            hideMenu()
            toast("Cleared")
        })
        panel.addView(menuItem("✕  Close") { hideMenu() })

        overlay.addView(panel)
        return overlay
    }

    private fun menuItem(text: String, onClick: () -> Unit): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.setTextColor(textMain)
        tv.textSize = 16f
        tv.setPadding(dp(6), dp(16), dp(6), dp(16))
        tv.setOnClickListener { onClick() }
        return tv
    }

    private fun showMenu() {
        menuPanel.visibility = View.VISIBLE
    }

    private fun hideMenu() {
        menuPanel.visibility = View.GONE
    }

    // ---------- Chat screen ----------
    private fun buildChatScreen(): LinearLayout {
        val screen = LinearLayout(this)
        screen.orientation = LinearLayout.VERTICAL
        screen.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        screen.setBackgroundColor(bgColor)

        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(14), dp(14), dp(14), dp(8))

        val back = TextView(this)
        back.text = "‹"
        back.textSize = 28f
        back.setTextColor(textDim)
        back.gravity = Gravity.CENTER
        back.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        back.setOnClickListener { showHomeScreen() }
        header.addView(back)

        val title = TextView(this)
        title.text = "JARVIS"
        title.setTextColor(accent)
        title.textSize = 18f
        title.letterSpacing = 0.22f
        title.setTypeface(null, Typeface.BOLD)
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        header.addView(title)

        val gear = TextView(this)
        gear.text = "⚙"
        gear.textSize = 20f
        gear.setTextColor(textDim)
        gear.gravity = Gravity.CENTER
        gear.background = oval(surface, stroke, dp(1))
        gear.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        gear.setOnClickListener { showSettingsScreen() }
        header.addView(gear)
        screen.addView(header)

        scroll = ScrollView(this)
        scroll.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        chatBox = LinearLayout(this)
        chatBox.orientation = LinearLayout.VERTICAL
        chatBox.setPadding(dp(14), dp(8), dp(14), dp(8))
        scroll.addView(chatBox)
        screen.addView(scroll)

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

        val micBtn = TextView(this)
        micBtn.text = "🎤"
        micBtn.textSize = 18f
        micBtn.gravity = Gravity.CENTER
        micBtn.background = oval(surface, stroke, dp(1))
        micBtn.layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(8) }
        micBtn.setOnClickListener { startListening() }
        bar.addView(micBtn)

        val sendBtn = TextView(this)
        sendBtn.text = "➤"
        sendBtn.textSize = 18f
        sendBtn.setTextColor(Color.parseColor("#04222E"))
        sendBtn.gravity = Gravity.CENTER
        sendBtn.background = oval(accent, 0, 0)
        sendBtn.layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(8) }
        sendBtn.setOnClickListener { sendFromInput() }
        bar.addView(sendBtn)

        screen.addView(bar)
        return screen
    }

    private fun showChatScreen() {
        homeScreen.visibility = View.GONE
        settingsPanel.visibility = View.GONE
        menuPanel.visibility = View.GONE
        chatScreen.visibility = View.VISIBLE
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun showHomeScreen() {
        chatScreen.visibility = View.GONE
        settingsPanel.visibility = View.GONE
        menuPanel.visibility = View.GONE
        homeScreen.visibility = View.VISIBLE
        refreshA11yDot()
    }

    // ---------- Bubbles ----------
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

    private fun addLoadingBubble(): TextView {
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

    private fun sendFromInput() {
        val text = input.text.toString().trim()
        if (text.isEmpty() || busy) return
        input.setText("")
        sendToJarvis(text)
    }

    // ---------- Agent loop ----------
    private fun sendToJarvis(userText: String) {
        busy = true
        showChatScreen()
        addBubble(userText, true)
        val thinking = addLoadingBubble()
        Thread {
            try {
                val contents = JSONArray()
                for (m in history) {
                    val c = JSONObject()
                    c.put("parts", JSONArray().put(JSONObject().put("text", m.second)))
                    c.put("role", m.first)
                    contents.put(c)
                }
                val u = JSONObject()
                u.put("parts", JSONArray().put(JSONObject().put("text", userText)))
                u.put("role", "user")
                contents.put(u)

                var finalText: String? = null
                var steps = 0
                while (steps < 8) {
                    steps++
                    val reply = generateReply(contents)
                    val cmd = parseCommand(reply)
                    if (cmd == null) {
                        finalText = reply
                        break
                    }
                    val action = cmd.optString("action", "")
                    val arg = cmd.optString("arg", "")
                    runOnUiThread { thinking.text = "⚙ " + action + (if (arg.isNotEmpty()) " " + arg else "") }
                    val obs = runAction(action, arg)

                    val mc = JSONObject()
                    mc.put("role", "model")
                    mc.put("parts", JSONArray().put(JSONObject().put("text", reply)))
                    contents.put(mc)

                    val oc = JSONObject()
                    oc.put("role", "user")
                    oc.put("parts", JSONArray().put(JSONObject().put("text", "Observation: " + obs)))
                    contents.put(oc)
                }

                val answer = finalText ?: "Done."
                history.add(Pair("user", userText))
                history.add(Pair("model", answer))
                if (history.size > 20) {
                    history.removeAt(0)
                    history.removeAt(0)
                }
                runOnUiThread {
                    thinking.visibility = View.GONE
                    busy = false
                    addBubble(answer, false)
                    speak(answer)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    thinking.visibility = View.GONE
                    busy = false
                    addBubble("Error: " + (e.message ?: e.toString()), false)
                }
            }
        }.start()
    }

    private fun parseCommand(reply: String): JSONObject? {
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            val obj = JSONObject(reply.substring(start, end + 1))
            if (obj.has("action")) obj else null
        } catch (e: Exception) {
            null
        }
    }

    private val noA11y = "Accessibility is off. Ask the user to open the Jarvis app, tap the circle at the top right, and turn Jarvis Accessibility on."

    private fun appPackage(name: String): String? {
        val n = name.lowercase().trim()
        val map = mapOf(
            "youtube" to "com.google.android.youtube",
            "whatsapp" to "com.whatsapp",
            "chrome" to "com.android.chrome",
            "gmail" to "com.google.android.gm",
            "maps" to "com.google.android.apps.maps",
            "instagram" to "com.instagram.android",
            "facebook" to "com.facebook.katana",
            "telegram" to "org.telegram.messenger",
            "settings" to "com.android.settings",
            "camera" to "com.android.camera",
            "photos" to "com.google.android.apps.photos",
            "play store" to "com.android.vending",
            "clock" to "com.google.android.deskclock",
            "calculator" to "com.google.android.calculator"
        )
        if (map.containsKey(n)) return map[n]
        for ((k, v) in map) if (n.contains(k)) return v
        return if (n.contains(".")) n else null
    }

    private fun runAction(action: String, arg: String): String {
        val svc = JarvisAccessibilityService.instance
        return try {
            when (action) {
                "open_app" -> {
                    val pkg = appPackage(arg)
                    if (pkg == null) "App not found: $arg"
                    else if (svc == null) noA11y
                    else if (svc.openApp(this, pkg)) "Opened $arg" else "Could not open $arg"
                }
                "click" -> if (svc == null) noA11y
                    else if (svc.clickText(arg)) "Clicked $arg" else "Nothing with text '$arg' on screen"
                "type" -> if (svc == null) noA11y
                    else if (svc.typeText(arg)) "Typed" else "No input field found"
                "scroll_down" -> if (svc == null) noA11y
                    else if (svc.scroll(true)) "Scrolled down" else "Nothing to scroll"
                "scroll_up" -> if (svc == null) noA11y
                    else if (svc.scroll(false)) "Scrolled up" else "Nothing to scroll"
                "back" -> if (svc == null) noA11y
                    else if (svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)) "Back" else "Back failed"
                "home" -> if (svc == null) noA11y
                    else if (svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)) "Home" else "Home failed"
                "recents" -> if (svc == null) noA11y
                    else if (svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS)) "Recents" else "Recents failed"
                "read_screen" -> if (svc == null) noA11y else svc.readScreen()
                "flashlight_on" -> flashlight(true)
                "flashlight_off" -> flashlight(false)
                "volume_up" -> adjustVolume(true)
                "volume_down" -> adjustVolume(false)
                "mute" -> {
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
                    "Muted"
                }
                "brightness_up" -> brightness(true)
                "brightness_down" -> brightness(false)
                "battery" -> batteryInfo()
                "wifi" -> wifiInfo()
                "wait" -> {
                    val sec = arg.toLongOrNull()?.coerceIn(0, 10) ?: 1
                    Thread.sleep(sec * 1000)
                    "Waited $sec s"
                }
                "done" -> arg
                else -> "Unknown action: $action"
            }
        } catch (e: Exception) {
            "Action failed: " + (e.message ?: e.toString())
        }
    }

    private fun flashlight(on: Boolean): String {
        return try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull() ?: return "No camera found"
            cm.setTorchMode(id, on)
            if (on) "Flashlight on" else "Flashlight off"
        } catch (e: Exception) {
            "Flashlight failed: " + (e.message ?: e.toString())
        }
    }

    private fun adjustVolume(up: Boolean): String {
        return try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI
            )
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            "Volume $cur of $max"
        } catch (e: Exception) {
            "Volume failed: " + (e.message ?: e.toString())
        }
    }

    private fun brightness(up: Boolean): String {
        return try {
            val cur = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            val next = (cur + if (up) 40 else -40).coerceIn(10, 255)
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, next)
            "Brightness $next"
        } catch (e: Exception) {
            "Brightness needs Modify system settings permission (open Jarvis app info > Modify system settings)"
        }
    }

    private fun batteryInfo(): String {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return "Battery $level%" + (if (plugged != 0) ", charging" else "")
    }

    private fun wifiInfo(): String {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork
        val caps = if (net != null) cm.getNetworkCapabilities(net) else null
        return when {
            caps == null -> "No network"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Connected to Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Connected to mobile data"
            else -> "Connected"
        }
    }

    // ---------- Gemini ----------
    private fun generateReply(contents: JSONArray): String {
        val key = prefs.getString("gemini_key", "") ?: ""
        if (key.isBlank()) throw RuntimeException("Gemini API key not set. Open settings.")

        val url = "https://generativelanguage.googleapis.com/v1beta/models/${model()}:generateContent"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 30000
        conn.readTimeout = 60000
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("x-goog-api-key", key)
        conn.doOutput = true

        val body = JSONObject()
        body.put("contents", contents)
        body.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt()))))

        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val resp = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) throw RuntimeException("Gemini error $code: $resp")

        val json = JSONObject(resp)
        return json.getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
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
                                if (prefs.getBoolean("hands_free", false)) {
                                    runOnUiThread { startListening() }
                                }
                            }
                            prepare()
                            start()
                        }
                    } catch (e: Exception) {
                        toast("Audio play error")
                    }
                }
            } catch (e: Exception) {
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
        statusText.text = "listening..."
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                runOnUiThread {
                    statusText.text = "Tap the mic to talk"
                    toast("Could not hear that (error $error)")
                }
            }

            override fun onResults(results: Bundle?) {
                runOnUiThread { statusText.text = "Tap the mic to talk" }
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

    // ---------- Settings ----------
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
        val gem = settingsField("Paste Gemini API key", prefs.getString("gemini_key", "") ?: "", true)
        panel.addView(gem)

        panel.addView(settingsLabel("ELEVENLABS API KEY"))
        val el = settingsField("Paste ElevenLabs API key", prefs.getString("eleven_key", "") ?: "", true)
        panel.addView(el)

        panel.addView(settingsLabel("ELEVENLABS VOICE ID"))
        val vid = settingsField("Voice ID", prefs.getString("voice_id", "") ?: "", false)
        panel.addView(vid)

        panel.addView(settingsLabel("YOUR NAME"))
        val uname = settingsField("Your name", prefs.getString("user_name", "") ?: "", false)
        panel.addView(uname)

        panel.addView(settingsLabel("ASSISTANT NAME"))
        val bname = settingsField("Assistant name", prefs.getString("bot_name", "Jarvis") ?: "Jarvis", false)
        panel.addView(bname)

        panel.addView(settingsLabel("GEMINI MODEL"))
        val modelField = settingsField("gemini-3.5-flash-lite", prefs.getString("model", "gemini-3.5-flash-lite") ?: "gemini-3.5-flash-lite", false)
        panel.addView(modelField)

        panel.addView(settingsLabel("MOOD"))
        val moods = arrayOf("friendly", "romantic", "happy", "angry", "sad", "funny")
        val moodSpin = android.widget.Spinner(this)
        val adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_item, moods)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        moodSpin.adapter = adapter
        val curMood = prefs.getString("mood", "friendly") ?: "friendly"
        moodSpin.setSelection(moods.indexOf(curMood).coerceAtLeast(0))
        moodSpin.background = rounded(surface, dp(14).toFloat(), stroke, dp(1))
        panel.addView(moodSpin)

        val hands = TextView(this)
        val hf = prefs.getBoolean("hands_free", false)
        hands.text = "Hands-free (auto listen after reply): " + (if (hf) "ON" else "OFF")
        hands.setTextColor(if (hf) accent else textDim)
        hands.textSize = 14f
        hands.setPadding(dp(4), dp(14), 0, dp(6))
        hands.setOnClickListener {
            val v = !prefs.getBoolean("hands_free", false)
            prefs.edit().putBoolean("hands_free", v).apply()
            hands.text = "Hands-free (auto listen after reply): " + (if (v) "ON" else "OFF")
            hands.setTextColor(if (v) accent else textDim)
        }
        panel.addView(hands)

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
                .putString("user_name", uname.text.toString().trim())
                .putString("bot_name", bname.text.toString().trim())
                .putString("model", modelField.text.toString().trim())
                .putString("mood", moods[moodSpin.selectedItemPosition])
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
        menuPanel.visibility = View.GONE
        settingsPanel.visibility = View.VISIBLE
    }

    override fun onDestroy() {
        super.onDestroy()
        recognizer?.destroy()
        player?.release()
    }
}
