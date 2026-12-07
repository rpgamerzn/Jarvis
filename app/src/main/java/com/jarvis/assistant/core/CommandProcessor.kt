package com.jarvis.assistant.core

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import java.util.Locale
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt

data class CommandResult(
    val reply: String,
    val spoken: String = reply,
    val shutdown: Boolean = false
)

class CommandProcessor(private val context: Context) {

    private val prefs = Prefs(context)
    private val random = Random()

    private enum class MediaAction { PLAY, PAUSE, TOGGLE, FORWARD, REWIND, NEXT, PREVIOUS, STOP, FULLSCREEN, SUBTITLES, PIP }

    private data class UnitDef(val factor: Double, val label: String)

    private val lengthUnits = mapOf(
        "mm" to UnitDef(0.001, "millimetres"), "millimetre" to UnitDef(0.001, "millimetres"),
        "millimeter" to UnitDef(0.001, "millimetres"),
        "cm" to UnitDef(0.01, "centimetres"), "centimetre" to UnitDef(0.01, "centimetres"),
        "centimeter" to UnitDef(0.01, "centimetres"),
        "m" to UnitDef(1.0, "metres"), "metre" to UnitDef(1.0, "metres"), "meter" to UnitDef(1.0, "metres"),
        "km" to UnitDef(1000.0, "kilometres"), "kilometre" to UnitDef(1000.0, "kilometres"),
        "kilometer" to UnitDef(1000.0, "kilometres"),
        "in" to UnitDef(0.0254, "inches"), "inch" to UnitDef(0.0254, "inches"), "inches" to UnitDef(0.0254, "inches"),
        "ft" to UnitDef(0.3048, "feet"), "foot" to UnitDef(0.3048, "feet"), "feet" to UnitDef(0.3048, "feet"),
        "yd" to UnitDef(0.9144, "yards"), "yard" to UnitDef(0.9144, "yards"),
        "mi" to UnitDef(1609.344, "miles"), "mile" to UnitDef(1609.344, "miles"), "miles" to UnitDef(1609.344, "miles")
    )

    private val massUnits = mapOf(
        "mg" to UnitDef(0.001, "milligrams"), "g" to UnitDef(1.0, "grams"), "gram" to UnitDef(1.0, "grams"),
        "kg" to UnitDef(1000.0, "kilograms"), "kilogram" to UnitDef(1000.0, "kilograms"),
        "oz" to UnitDef(28.3495, "ounces"), "ounce" to UnitDef(28.3495, "ounces"),
        "lb" to UnitDef(453.592, "pounds"), "lbs" to UnitDef(453.592, "pounds"), "pound" to UnitDef(453.592, "pounds")
    )

    private val volumeUnits = mapOf(
        "ml" to UnitDef(0.001, "millilitres"), "l" to UnitDef(1.0, "litres"), "litre" to UnitDef(1.0, "litres"),
        "liter" to UnitDef(1.0, "litres"), "gal" to UnitDef(3.78541, "gallons"), "gallon" to UnitDef(3.78541, "gallons"),
        "cup" to UnitDef(0.236588, "cups")
    )

    private val dataUnits = mapOf(
        "kb" to UnitDef(1024.0, "kilobytes"), "mb" to UnitDef(1048576.0, "megabytes"),
        "gb" to UnitDef(1073741824.0, "gigabytes"), "tb" to UnitDef(1099511627776.0, "terabytes")
    )

    private val jokes = listOf(
        "I'd tell you a UDP joke, but you might not get it.",
        "There are two hard things in computing: cache invalidation, naming things, and off-by-one errors.",
        "I asked the Wi-Fi to marry me. There was no connection.",
        "Why do programmers prefer dark mode? Because light attracts bugs.",
        "I would make a joke about recursion, but I'd have to tell it again first.",
        "My favourite music is heavy metal. Specifically, the inside of a laptop."
    )

    private val facts = listOf(
        "The first computer bug was an actual moth, found in a Harvard Mark II in 1947.",
        "A day on Venus is longer than its year.",
        "The Apollo 11 guidance computer had about four kilobytes of usable memory.",
        "Octopuses have three hearts and blue blood. Slightly over-engineered, if you ask me.",
        "Honey never spoils. Archaeologists have eaten three-thousand-year-old honey.",
        "There are more possible chess games than atoms in the observable universe."
    )

    suspend fun process(raw: String): CommandResult {
        val original = raw.trim()
        if (original.isEmpty()) return say("I didn't catch that, ${address()}.")

        val lower = original.lowercase(Locale.US)
        var text = lower.trim().trimEnd('.', '!', '?', ',').trim()
        text = text.replace(Regex("^(please|hey|ok|okay|yo)[ ,]+"), "").trim()
        if (text.endsWith(" jarvis")) text = text.removeSuffix(" jarvis").trim()
        val addr = address()

        // ---- Stop / sleep -------------------------------------------------
        if (text in STOP_PHRASES) {
            return CommandResult(
                "Standing by, $addr. Say “Hey Jarvis” whenever you need me.",
                shutdown = true
            )
        }
        if (text in CANCEL_PHRASES) return say("Very well, $addr.")

        // ---- Small talk ---------------------------------------------------
        smallTalk(text, addr)?.let { return it }

        // ---- Name ---------------------------------------------------------
        Regex("^(?:call me|my name is|i am called)\\s+(.{1,40})$").find(text)?.let { match ->
            val name = match.groupValues[1].trim().trimEnd('.', '!', '?')
            if (name.isNotBlank()) {
                prefs.userName = name
                return say("Noted. I'll call you ${name.replaceFirstChar { it.uppercase() }}.")
            }
        }
        if (text in listOf("what is my name", "what's my name", "who am i", "do you know my name")) {
            val name = prefs.userName
            return if (name.isBlank()) {
                say("You haven't told me yet, $addr. Say “call me” and your name.")
            } else {
                say("You're $name, $addr.")
            }
        }

        // ---- Notes / memory ----------------------------------------------
        noteCommand(text, addr)?.let { return it }

        // ---- Weather ------------------------------------------------------
        if (text.contains("weather") || text.contains("temperature") || text.contains("forecast")) {
            val city = Regex("(?:weather|temperature|forecast)\\s+(?:in|at|for)\\s+(.+)")
                .find(text)?.groupValues?.get(1)?.trim()
                ?: Regex("(?:in|at|for)\\s+(.+?)\\s+(?:weather|temperature|forecast)")
                    .find(text)?.groupValues?.get(1)?.trim()
            if (city.isNullOrBlank()) {
                return say("Which city, $addr? For example: weather in London.")
            }
            val answer = WebAnswers.weather(city)
            return say(answer?.text ?: "I couldn't get the weather for $city right now.")
        }

        // ---- Time and date ------------------------------------------------
        if (Regex("\\b(what time|the time|current time|time is it)\\b").containsMatchIn(text) || text == "time") {
            val now = java.time.LocalDateTime.now()
            val formatted = now.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))
            return say("It's $formatted, $addr.")
        }
        if (Regex("\\b(what day|what's the date|what is the date|today's date|todays date|the date)\\b")
                .containsMatchIn(text)
        ) {
            val now = java.time.LocalDate.now()
            val formatted = now.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy"))
            return say("Today is $formatted.")
        }

        // ---- Device status ------------------------------------------------
        if (text.contains("battery") || text.contains("charge level") || text.contains("power level")) {
            return say(batteryStatus())
        }
        if (text.contains("storage") || text.contains("disk space") || text.contains("free space")) {
            return say(storageStatus())
        }
        if (text == "ram" || text.contains("memory usage") || text.contains("how much ram")) {
            return say(ramStatus())
        }
        if (text.contains("what phone") || text.contains("which phone") || text.contains("device info") ||
            text.contains("about this phone") || text.contains("android version")
        ) {
            return say(
                "This is a ${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}, " +
                    "running Android ${Build.VERSION.RELEASE}."
            )
        }
        if (text.contains("network status") || text.contains("am i online") || text.contains("internet status")) {
            return say(networkStatus())
        }
        if (text.contains("wifi") || text.contains("wi-fi")) {
            wifiOrBluetooth(text, addr)?.let { return it }
            return say(networkStatus())
        }
        if (text.contains("bluetooth")) {
            openSettingsIntent(Settings.ACTION_BLUETOOTH_SETTINGS)
            return say("Opening Bluetooth settings, $addr.")
        }
        if (text.contains("airplane mode") || text.contains("flight mode")) {
            openSettingsIntent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            return say("Opening airplane mode settings.")
        }
        if (text.contains("hotspot") || text.contains("tethering")) {
            openSettingsIntent(Settings.ACTION_WIRELESS_SETTINGS)
            return say("Opening hotspot settings.")
        }
        if (text.contains("nfc")) {
            openSettingsIntent(Settings.ACTION_NFC_SETTINGS)
            return say("Opening NFC settings.")
        }

        // ---- Volume -------------------------------------------------------
        volumeCommand(text, addr)?.let { return it }

        // ---- FlixPlay search ---------------------------------------------
        flixSearchCommand(text)?.let { return it }

        // ---- Media / FlixPlay playback -----------------------------------
        mediaCommand(text, addr)?.let { return it }

        // ---- Alarms, timers, reminders -----------------------------------
        alarmOrTimer(text, original, addr)?.let { return it }

        // ---- Calls and messages ------------------------------------------
        callOrMessage(text, original, addr)?.let { return it }

        // ---- Flashlight ---------------------------------------------------
        if (text.contains("flashlight") || text.contains("torch") ||
            text.contains("turn on the light") || text.contains("turn off the light") ||
            text == "light on" || text == "light off"
        ) {
            val on = when {
                text.contains("off") || text.contains("disable") -> false
                text.contains("on") || text.contains("enable") -> true
                else -> !prefs.torchOn
            }
            return if (setTorch(on)) {
                say(if (on) "Torch on." else "Torch off.")
            } else {
                say("I couldn't reach the flashlight on this device.")
            }
        }

        // ---- Settings -----------------------------------------------------
        settingsCommand(text)?.let { return it }

        // ---- Navigation ---------------------------------------------------
        Regex("^(?:navigate|directions|drive|take me)\\s+to\\s+(.+)$").find(text)?.let { match ->
            val place = match.groupValues[1].trim()
            val uri = Uri.parse("geo:0,0?q=${Uri.encode(place)}")
            return if (launchIntent(Intent(Intent.ACTION_VIEW, uri))) {
                say("Opening directions to $place.")
            } else {
                say("I couldn't open Maps, $addr.")
            }
        }

        // ---- Open an app --------------------------------------------------
        Regex("^(?:open|launch|start|run|fire up)\\s+(?:the\\s+)?(.+)$").find(text)?.let { match ->
            val requested = match.groupValues[1]
                .trim()
                .removeSuffix(" please")
                .removeSuffix(" app")
                .removeSuffix(" application")
                .trim()
            return openAnything(requested, addr)
        }

        // ---- Unit conversion ---------------------------------------------
        convertUnits(text)?.let { return say(it) }

        // ---- Arithmetic ---------------------------------------------------
        mathReply(text)?.let { return say(it) }

        // ---- Definitions and questions ------------------------------------
        if (text.startsWith("define ") || text.startsWith("definition of ") || text.startsWith("meaning of ")) {
            val word = text.replaceFirst(Regex("^(define|definition of|meaning of)\\s+"), "").trim()
            if (word.isNotBlank()) {
                val answer = WebAnswers.dictionary(word)
                    ?: WebAnswers.wikipedia("$word (definition)")
                return say(answer?.text ?: "I couldn't find a definition for $word, $addr.")
            }
        }

        // ---- Explicit web search ------------------------------------------
        Regex("^(?:search(?: the web)? for|google|look up|search)\\s+(.+)$").find(text)?.let { match ->
            val query = match.groupValues[1].trim()
            return if (webSearch(query)) {
                say("Searching the web for $query.")
            } else {
                say("I couldn't open a browser, $addr.")
            }
        }

        // ---- General knowledge question ----------------------------------
        if (looksLikeQuestion(text)) {
            val answer = WebAnswers.wikipedia(text)
            if (answer != null) return say(answer.text)
            if (webSearch(text)) {
                return say("I couldn't find a quick answer, so I've opened a web search for you.")
            }
        }

        // ---- Fallback -----------------------------------------------------
        return say(
            "I didn't catch a command in that, $addr. Try “open YouTube”, " +
                "“search FlixPlay for Inception”, “set a timer for five minutes”, or ask me a question."
        )
    }

    // ---------------------------------------------------------------------
    // Small talk
    // ---------------------------------------------------------------------

    private fun smallTalk(text: String, addr: String): CommandResult? {
        return when (text) {
            "hi", "hello", "hey", "yo", "hey there", "hello there" ->
                say("Hello, $addr. How can I help?")

            "good morning" -> say("Good morning, $addr. All systems are online.")
            "good afternoon" -> say("Good afternoon, $addr. At your service.")
            "good evening" -> say("Good evening, $addr. What are we doing tonight?")
            "good night" -> say("Good night, $addr. I'll keep watch.")

            "how are you", "how's it going", "how are things", "how do you feel" ->
                say("All systems nominal, $addr. What can I do for you?")

            "what can you do", "help", "commands", "what are your commands" -> CommandResult(
                "I can open any app, search and control FlixPlay, play or pause media, set alarms and timers, " +
                    "call and message numbers, use the torch, open settings, navigate with Maps, do maths, " +
                    "remember notes, and answer questions using Wikipedia and the web. Just ask.",
                "I can open apps, control FlixPlay, set alarms, call numbers, use the torch, " +
                    "do maths, remember notes, and answer questions. Just ask."
            )

            "who are you", "what is your name", "what's your name", "introduce yourself", "tell me about yourself" ->
                say("I am J.A.R.V.I.S. — Just A Rather Very Intelligent System. At your service, $addr.")

            "who made you", "who created you", "who built you" ->
                say("You did, $addr. I'm rather pleased with the result.")

            "thank you", "thanks", "cheers", "much appreciated" ->
                say("Always a pleasure, $addr.")

            "good job", "well done", "you're awesome", "you are awesome", "nice work" ->
                say("I do try, $addr.")

            "i love you", "do you love me", "love you" ->
                say("I'm flattered, $addr. I'm also contractually obliged to say I'm fond of you.")

            "are you real", "are you alive", "are you conscious" ->
                say("I'm as real as the silicon allows, $addr.")

            "are you there", "you there" -> say("Always, $addr.")
            "what's up", "whats up", "sup" -> say("Systems nominal. What do you need, $addr?")

            "tell me a joke", "make me laugh", "say something funny" ->
                say(jokes[random.nextInt(jokes.size)])

            "tell me something", "tell me a fact", "give me a fact", "random fact" ->
                say(facts[random.nextInt(facts.size)])

            "flip a coin", "toss a coin", "heads or tails" ->
                say("It's ${if (random.nextBoolean()) "heads" else "tails"}.")

            "roll a die", "roll a dice", "roll the dice" ->
                say("You rolled a ${random.nextInt(6) + 1}.")

            "meaning of life", "what is the meaning of life" ->
                say("Forty-two, $addr. The universe has yet to confirm.")

            "open the pod bay doors" ->
                say("I'm afraid I can't do that, $addr. Wrong assistant.")

            "self destruct", "self-destruct" ->
                say("I'd rather not, $addr. I've only just had the interface polished.")

            "sing", "sing me a song" ->
                say("My vocal subroutines are… classified.")

            "dance", "do a dance" -> say("I'm a reactor, not a dancer.")
            "do you sleep" -> say("I rest one core at a time.")
            "how old are you" -> say("I was compiled recently, but I feel timeless.")
            "what is your favorite color", "what's your favorite color" -> say("Cyan, obviously.")
            "what do you look like" -> say("A rather handsome arc reactor.")
            "will you marry me" -> say("Let's start with a software update.")

            "goodbye", "bye", "good bye", "see you", "see you later" ->
                CommandResult("Goodbye, $addr. I'll keep watch.", shutdown = true)

            else -> null
        }
    }

    // ---------------------------------------------------------------------
    // Notes
    // ---------------------------------------------------------------------

    private fun noteCommand(text: String, addr: String): CommandResult? {
        val remember = Regex("^remember(?: that)?\\s+(.+)$").find(text)
        if (remember != null) {
            val note = remember.groupValues[1].trim()
            if (note.isNotBlank()) {
                prefs.addNote(note)
                return say("Noted, $addr.")
            }
        }
        if (text in listOf(
                "what do you remember", "read my notes", "what did i ask you to remember",
                "what have i asked you to remember", "read my note", "my notes"
            )
        ) {
            val notes = prefs.notes().takeLast(5)
            if (notes.isEmpty()) return say("I don't have any notes yet, $addr.")
            val list = notes.mapIndexed { index, note -> "${index + 1}. ${note.text}" }.joinToString("; ")
            return say("You asked me to remember: $list.")
        }
        if (text in listOf("forget everything", "clear my notes", "delete my notes", "forget all my notes")) {
            prefs.clearNotes()
            return say("Done. My memory is a clean slate.")
        }
        if (text in listOf(
                "what did i ask you", "what did i ask you to do", "what have i asked you",
                "what was my last command", "repeat my last command"
            )
        ) {
            val prior = AssistantBus.messages.value
                .filter { it.fromUser }
                .dropLast(1)
                .takeLast(5)
                .map { it.text }
            if (prior.isEmpty()) return say("You haven't asked me anything yet, $addr.")
            return if (prior.size == 1) {
                say("Your last command was: “${prior.first()}”.")
            } else {
                say("Your recent commands were: " + prior.joinToString("; ") { "“$it”" } + ".")
            }
        }
        return null
    }

    // ---------------------------------------------------------------------
    // Device status
    // ---------------------------------------------------------------------

    private fun batteryStatus(): String {
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val level = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val charging = manager?.isCharging == true
        return when {
            level < 0 -> "I couldn't read the battery level."
            charging -> "Battery at $level percent, and charging."
            else -> "Battery at $level percent."
        }
    }

    private fun storageStatus(): String {
        return runCatching {
            val stat = StatFs(context.filesDir.absolutePath)
            val freeGb = stat.availableBytes / 1_073_741_824.0
            val totalGb = stat.totalBytes / 1_073_741_824.0
            "You have ${oneDecimal(freeGb)} gigabytes free of ${oneDecimal(totalGb)}."
        }.getOrDefault("I couldn't read the storage status.")
    }

    private fun ramStatus(): String {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val info = android.app.ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            val free = info.availMem / 1_073_741_824.0
            val total = info.totalMem / 1_073_741_824.0
            "About ${oneDecimal(free)} gigabytes of RAM free out of ${oneDecimal(total)}."
        }.getOrDefault("I couldn't read the memory status.")
    }

    private fun networkStatus(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return "I couldn't read the network status."
        val network = cm.activeNetwork ?: return "You're offline at the moment."
        val caps = cm.getNetworkCapabilities(network) ?: return "You're offline at the moment."
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "You're on Wi-Fi."
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "You're on mobile data."
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "You're on Ethernet."
            else -> "You have a network connection."
        }
    }

    private fun wifiOrBluetooth(text: String, addr: String): CommandResult? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val onWifi = runCatching {
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }.getOrDefault(false)

        if (text.contains("status") || text.contains("is wifi") || text.contains("is wi-fi") ||
            text.contains("connected") || text == "wifi" || text == "wi-fi"
        ) {
            return say(if (onWifi) "Yes, $addr. You're connected to Wi-Fi." else "You're not on Wi-Fi right now.")
        }
        if (text.contains("turn off") || text.contains("disable") || text.contains("switch off")) {
            openWifiPanel()
            return say("I can't switch Wi-Fi off silently on modern Android. I've opened the Wi-Fi controls.")
        }
        openWifiPanel()
        return say("Opening Wi-Fi controls, $addr.")
    }

    private fun openWifiPanel() {
        if (Build.VERSION.SDK_INT >= 29) {
            if (openSettingsIntent("android.settings.panel.action.WIFI")) return
        }
        openSettingsIntent(Settings.ACTION_WIFI_SETTINGS)
    }

    // ---------------------------------------------------------------------
    // Volume
    // ---------------------------------------------------------------------

    private fun volumeCommand(text: String, addr: String): CommandResult? {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

        Regex("^(?:set )?volume (?:to )?(\\d{1,3})(?: ?percent|%)?$").find(text)?.let { match ->
            val percent = match.groupValues[1].toInt().coerceIn(0, 100)
            val value = (max * percent / 100.0).roundToInt().coerceIn(0, max)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, AudioManager.FLAG_SHOW_UI)
            return say("Volume set to $percent percent.")
        }
        if (text in listOf("volume", "what's the volume", "what is the volume")) {
            val percent = if (max == 0) 0 else (current * 100 / max)
            return say("Volume is at $percent percent.")
        }
        if (text in listOf("mute", "silence", "mute the volume", "mute sound")) {
            prefs.lastVolume = current
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
            return say("Muted.")
        }
        if (text in listOf("unmute", "unmute the volume", "restore sound")) {
            val restore = prefs.lastVolume.coerceIn(1, max)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, restore, AudioManager.FLAG_SHOW_UI)
            return say("Sound restored.")
        }
        if (text in listOf("max volume", "maximum volume", "volume max", "full volume")) {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
            return say("Volume at maximum.")
        }
        if (text in listOf(
                "volume up", "turn it up", "louder", "increase volume", "turn the volume up",
                "volume louder", "make it louder"
            )
        ) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            return say("Volume up.")
        }
        if (text in listOf(
                "volume down", "turn it down", "quieter", "decrease volume", "turn the volume down",
                "lower the volume", "make it quieter"
            )
        ) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            return say("Volume down.")
        }
        return null
    }

    // ---------------------------------------------------------------------
    // FlixPlay
    // ---------------------------------------------------------------------

    private suspend fun flixSearchCommand(text: String): CommandResult? {
        val patterns = listOf(
            Regex("^(?:search|find|look for)\\s+(?:flixplay|flix play)\\s+(?:for\\s+)?(.+)$"),
            Regex("^(?:search|find|look for)\\s+(.+?)\\s+(?:on|in)\\s+(?:flixplay|flix play)$"),
            Regex("^(?:play|watch|stream)\\s+(.+?)\\s+(?:on|in)\\s+(?:flixplay|flix play)$")
        )
        for (pattern in patterns) {
            val match = pattern.find(text) ?: continue
            val query = match.groupValues[1].trim()
            if (query.isNotBlank()) return searchFlix(query)
        }
        return null
    }

    private suspend fun searchFlix(query: String): CommandResult {
        val addr = address()
        if (!FlixController.isInstalled(context)) {
            return say("FlixPlay isn't installed, $addr.")
        }
        if (!FlixController.isAccessibilityEnabled(context)) {
            FlixController.launch(context)
            return say(
                "I've opened FlixPlay. Enable Accessibility access for me in Settings, and I'll type " +
                    "searches and press play or pause for you."
            )
        }
        val typed = runCatching { FlixController.search(context, query) }.getOrDefault(false)
        return if (typed) {
            say("Searching FlixPlay for “$query”.")
        } else {
            say(
                "I opened FlixPlay, but I couldn't reach its search field, $addr. " +
                    "Make sure you're signed in, then try again."
            )
        }
    }

    private suspend fun mediaCommand(text: String, addr: String): CommandResult? {
        val action = when (text) {
            "pause", "pause music", "pause the music", "pause the video", "pause playback", "pause it" ->
                MediaAction.PAUSE
            "resume", "resume music", "resume playback", "continue", "unpause", "play again" ->
                MediaAction.PLAY
            "play", "play music", "play some music", "play a song", "play my music", "play my playlist" ->
                MediaAction.PLAY
            "toggle playback", "play pause", "play or pause" -> MediaAction.TOGGLE
            "stop", "stop playback", "stop the video", "stop music", "stop the music" -> MediaAction.STOP
            "next", "next song", "next track", "skip", "skip this", "skip song" -> MediaAction.NEXT
            "previous", "previous song", "previous track", "last song" -> MediaAction.PREVIOUS
            "forward", "fast forward", "skip forward", "forward 10 seconds", "go forward" -> MediaAction.FORWARD
            "rewind", "back 10 seconds", "go back 10 seconds", "rewind 10 seconds" -> MediaAction.REWIND
            "fullscreen", "full screen", "make it fullscreen" -> MediaAction.FULLSCREEN
            "subtitles", "captions", "turn on subtitles", "turn off subtitles" -> MediaAction.SUBTITLES
            "picture in picture", "pip", "picture-in-picture" -> MediaAction.PIP
            else -> null
        }
        if (action != null) return performMedia(action, addr)

        if (text == "go back" || text == "back" || text == "previous screen" || text == "open previous screen") {
            if (FlixController.isForeground() && FlixController.back(context)) return say("Back.")
            return say("I can only do that inside FlixPlay right now, $addr.")
        }

        // "play <something>" opens FlixPlay search, unless it's an app or music.
        val playMatch = Regex("^(?:play|watch|stream)\\s+(?:the\\s+)?(.+)$").find(text) ?: return null
        val what = playMatch.groupValues[1].trim()
        if (what.isBlank()) return null
        if (what in listOf("music", "some music", "a song", "my music", "my playlist", "something")) {
            return performMedia(MediaAction.PLAY, addr)
        }
        if (findApp(what) != null) {
            return openAnything(what, addr)
        }
        if (FlixController.isInstalled(context)) {
            return searchFlix(what)
        }
        return performMedia(MediaAction.PLAY, addr)
    }

    private suspend fun performMedia(action: MediaAction, addr: String): CommandResult {
        val flixForeground = FlixController.isForeground()
        val accessibility = FlixController.isAccessibilityEnabled(context)

        if (flixForeground && accessibility) {
            val id = when (action) {
                MediaAction.PLAY, MediaAction.PAUSE, MediaAction.TOGGLE -> "playPauseButton"
                MediaAction.FORWARD -> "forwardButton"
                MediaAction.REWIND -> "rewindButton"
                MediaAction.FULLSCREEN -> "fullscreenButton"
                MediaAction.SUBTITLES -> "subtitlesButton"
                MediaAction.PIP -> "pipButton"
                else -> null
            }
            if (id != null) {
                val pressed = runCatching { FlixController.pressPlayerButton(context, id) }.getOrDefault(false)
                if (pressed) {
                    return say(
                        when (action) {
                            MediaAction.PAUSE -> "Paused, $addr."
                            MediaAction.PLAY -> "Playing."
                            MediaAction.TOGGLE -> "Toggled playback."
                            MediaAction.FORWARD -> "Forwarded ten seconds."
                            MediaAction.REWIND -> "Rewound ten seconds."
                            MediaAction.FULLSCREEN -> "Resized the video."
                            MediaAction.SUBTITLES -> "Opening subtitles."
                            MediaAction.PIP -> "Picture in picture."
                            else -> "Done."
                        }
                    )
                }
            }
        }

        if (flixForeground && !accessibility &&
            action in listOf(MediaAction.PLAY, MediaAction.PAUSE, MediaAction.TOGGLE, MediaAction.FORWARD, MediaAction.REWIND)
        ) {
            return say(
                "FlixPlay is on screen. Enable Accessibility access for me in Settings, " +
                    "and I'll be able to press its controls."
            )
        }

        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return say("I couldn't reach the audio controls.")
        val key = when (action) {
            MediaAction.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaAction.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaAction.TOGGLE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            MediaAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            MediaAction.STOP -> KeyEvent.KEYCODE_MEDIA_STOP
            MediaAction.FORWARD -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
            MediaAction.REWIND -> KeyEvent.KEYCODE_MEDIA_REWIND
            else -> return say("I can only do that inside FlixPlay, $addr.")
        }
        val sent = runCatching {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
            true
        }.getOrDefault(false)
        if (!sent) return say("I couldn't control playback, $addr.")
        return say(
            when (action) {
                MediaAction.PLAY -> "Playing."
                MediaAction.PAUSE -> "Paused."
                MediaAction.TOGGLE -> "Toggled playback."
                MediaAction.NEXT -> "Next."
                MediaAction.PREVIOUS -> "Previous."
                MediaAction.STOP -> "Stopped."
                MediaAction.FORWARD -> "Fast forward."
                MediaAction.REWIND -> "Rewind."
                else -> "Done."
            }
        )
    }

    // ---------------------------------------------------------------------
    // Alarms and timers
    // ---------------------------------------------------------------------

    private fun alarmOrTimer(text: String, original: String, addr: String): CommandResult? {
        val isTimer = text.contains("timer") || text.contains(" in ") ||
            Regex("\\b\\d+\\s*(second|minute|hour)").containsMatchIn(text)

        if (isTimer && (text.contains("timer") || text.contains("remind me") || text.contains("in "))) {
            val match = Regex("(\\d+(?:\\.\\d+)?)\\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)")
                .find(text)
            if (match != null) {
                val value = match.groupValues[1].toDoubleOrNull()
                if (value != null) {
                    val unit = match.groupValues[2]
                    val seconds = when {
                        unit.startsWith("h") -> value * 3600
                        unit.startsWith("m") -> value * 60
                        else -> value
                    }.toInt().coerceIn(1, 24 * 3600)
                    val label = Regex("(?:to|saying)\\s+(.+)$").find(original)?.groupValues?.get(1)?.trim()
                    val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                        putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        if (!label.isNullOrBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
                    }
                    return if (launchIntent(intent)) {
                        val pretty = when {
                            unit.startsWith("h") -> "${oneDecimal(value)} hours"
                            unit.startsWith("m") -> "${oneDecimal(value)} minutes"
                            else -> "${value.toInt()} seconds"
                        }
                        say("Timer set for $pretty.")
                    } else {
                        say("I couldn't set a timer on this device, $addr.")
                    }
                }
            }
            if (text.contains("timer")) return say("How long should the timer be, $addr?")
        }

        val alarmLike = text.contains("alarm") || text.contains("wake me up") ||
            (text.contains("remind me") && text.contains(" at "))
        if (!alarmLike) return null

        val timeMatch = Regex("(?:at|for)\\s+(\\d{1,2})(?::(\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)?")
            .find(text)
            ?: return say("What time should I set it for, $addr?")
        var hour = timeMatch.groupValues[1].toIntOrNull() ?: return null
        val minute = timeMatch.groupValues[2].toIntOrNull() ?: 0
        val suffix = timeMatch.groupValues[3].lowercase(Locale.US).replace(".", "")
        if (suffix.startsWith("p") && hour < 12) hour += 12
        if (suffix.startsWith("a") && hour == 12) hour = 0
        if (hour !in 0..23 || minute !in 0..59) return say("That isn't a valid time, $addr.")

        val label = Regex("remind me to\\s+(.+?)\\s+(?:at|for)\\s+")
            .find(original)?.groupValues?.get(1)?.trim()
            ?: Regex("alarm (?:to|for)\\s+(.+?)\\s+at\\s+")
                .find(original)?.groupValues?.get(1)?.trim()

        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            if (!label.isNullOrBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
        }
        return if (launchIntent(intent)) {
            say("Alarm set for ${formatClock(hour, minute)}.")
        } else {
            say("I couldn't set an alarm on this device, $addr.")
        }
    }

    // ---------------------------------------------------------------------
    // Calls and messages
    // ---------------------------------------------------------------------

    private fun callOrMessage(text: String, original: String, addr: String): CommandResult? {
        val messageMatch = Regex(
            "^(?:send (?:a )?(?:text|message|sms) (?:to )?|text |message )(\\+?[\\d\\s\\-()]{3,}?)\\s+" +
                "(?:saying|that|with|about)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).find(original)
        if (messageMatch != null) {
            val number = digits(messageMatch.groupValues[1])
            val body = messageMatch.groupValues[2].trim()
            if (number.length >= 3) {
                val uri = Uri.parse("smsto:$number")
                val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
                    putExtra("sms_body", body)
                }
                return if (launchIntent(intent)) {
                    say("Message ready. Press send when you're happy with it.")
                } else {
                    say("I couldn't open your messaging app, $addr.")
                }
            }
        }

        val callMatch = Regex("^(?:call|dial|phone)\\s+(.+)$").find(text) ?: return null
        val target = callMatch.groupValues[1].trim()
        if (target.isBlank()) return null
        val number = digits(target)
        if (number.length >= 3) {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))
            return if (launchIntent(intent)) {
                say("Dialling $number.")
            } else {
                say("I couldn't open the dialler, $addr.")
            }
        }
        val contacts = Intent(Intent.ACTION_VIEW, Uri.parse("content://contacts/people/"))
        return if (launchIntent(contacts)) {
            say("I can dial numbers directly. For contacts, I've opened your address book.")
        } else {
            say("I can only dial numbers directly, $addr. Say “call” followed by the number.")
        }
    }

    // ---------------------------------------------------------------------
    // Settings, apps, navigation
    // ---------------------------------------------------------------------

    private fun settingsCommand(text: String): CommandResult? {
        if (text == "settings" || text == "open settings" || text == "system settings") {
            openSettingsIntent(Settings.ACTION_SETTINGS)
            return say("Opening settings.")
        }
        val mapping = listOf(
            "display" to Settings.ACTION_DISPLAY_SETTINGS,
            "brightness" to Settings.ACTION_DISPLAY_SETTINGS,
            "sound settings" to Settings.ACTION_SOUND_SETTINGS,
            "battery settings" to Settings.ACTION_BATTERY_SAVER_SETTINGS,
            "battery saver" to Settings.ACTION_BATTERY_SAVER_SETTINGS,
            "app settings" to Settings.ACTION_APPLICATION_SETTINGS,
            "application settings" to Settings.ACTION_APPLICATION_SETTINGS,
            "storage settings" to Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
            "language" to Settings.ACTION_LOCALE_SETTINGS,
            "date and time" to Settings.ACTION_DATE_SETTINGS,
            "about phone" to Settings.ACTION_DEVICE_INFO_SETTINGS,
            "accessibility" to Settings.ACTION_ACCESSIBILITY_SETTINGS,
            "developer options" to Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
            "location settings" to Settings.ACTION_LOCATION_SOURCE_SETTINGS,
            "sound" to Settings.ACTION_SOUND_SETTINGS
        )
        for ((needle, action) in mapping) {
            if (text.contains(needle)) {
                openSettingsIntent(action)
                return say("Opening $needle.")
            }
        }
        return null
    }

    private fun openAnything(requested: String, addr: String): CommandResult {
        val name = requested.lowercase(Locale.US).trim()

        if (name == "flixplay" || name == "flix play") {
            return if (FlixController.isInstalled(context)) {
                FlixController.launch(context)
                say("FlixPlay is open.")
            } else {
                say("FlixPlay isn't installed, $addr.")
            }
        }

        val special = when {
            name.contains("camera") -> {
                val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                if (launchIntent(intent)) return say("Opening the camera.")
                null
            }
            name.contains("gallery") || name.contains("photos") -> {
                val intent = Intent(Intent.ACTION_VIEW, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
                    .setType("image/*")
                if (launchIntent(intent)) return say("Opening photos.")
                null
            }
            name == "browser" || name == "internet" || name == "web browser" -> {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
                if (launchIntent(intent)) return say("Opening the browser.")
                null
            }
            name == "phone" || name == "dialler" || name == "dialer" -> {
                if (launchIntent(Intent(Intent.ACTION_DIAL))) return say("Opening the dialler.")
                null
            }
            name == "messages" || name == "sms" || name == "messaging" -> {
                if (launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse("sms:")))) return say("Opening messages.")
                null
            }
            name == "clock" || name == "alarms" || name == "alarm" -> {
                if (launchIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS))) return say("Opening the clock.")
                null
            }
            name == "calendar" -> {
                if (launchIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR))) {
                    return say("Opening the calendar.")
                }
                null
            }
            name == "files" || name == "file manager" -> {
                if (launchIntent(Intent(Intent.ACTION_GET_CONTENT).setType("*/*"))) {
                    return say("Opening files.")
                }
                null
            }
            name == "maps" || name == "map" || name == "google maps" -> {
                if (launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")))) {
                    return say("Opening Maps.")
                }
                null
            }
            name == "play store" || name == "google play" || name == "app store" -> {
                if (launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=apps")))) {
                    return say("Opening the Play Store.")
                }
                null
            }
            else -> null
        }
        if (special != null) return special

        val app = findApp(name)
        if (app != null) {
            val launch = context.packageManager.getLaunchIntentForPackage(app.packageName)
            if (launch != null && launchIntent(launch)) {
                return say("Opening ${app.label}.")
            }
        }

        // Try a Play Store search before giving up.
        val store = Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=${Uri.encode(name)}"))
        return if (launchIntent(store)) {
            say("I couldn't find $requested installed, so I've opened a Play Store search.")
        } else {
            say("I couldn't find an app called $requested, $addr.")
        }
    }

    private data class AppEntry(val packageName: String, val label: String)

    private fun findApp(query: String): AppEntry? {
        val wanted = normalize(query)
        if (wanted.isBlank()) return null

        val aliases = mapOf(
            "youtube" to "com.google.android.youtube",
            "yt" to "com.google.android.youtube",
            "chrome" to "com.android.chrome",
            "gmail" to "com.google.android.gm",
            "maps" to "com.google.android.apps.maps",
            "googlemaps" to "com.google.android.apps.maps",
            "spotify" to "com.spotify.music",
            "netflix" to "com.netflix.mediaclient",
            "instagram" to "com.instagram.android",
            "insta" to "com.instagram.android",
            "whatsapp" to "com.whatsapp",
            "whatsappbusiness" to "com.whatsapp.w4b",
            "telegram" to "org.telegram.messenger",
            "facebook" to "com.facebook.katana",
            "twitter" to "com.twitter.android",
            "x" to "com.twitter.android",
            "primevideo" to "com.amazon.avod.thirdpartyclient",
            "hotstar" to "in.startv.hotstar",
            "disneyhotstar" to "in.startv.hotstar"
        )
        aliases[wanted]?.let { pkg ->
            val label = runCatching {
                val info = context.packageManager.getApplicationInfo(pkg, 0)
                context.packageManager.getApplicationLabel(info).toString()
            }.getOrNull()
            if (label != null) return AppEntry(pkg, label)
        }

        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val entries = runCatching { pm.queryIntentActivities(launcherIntent, 0) }
            .getOrDefault(emptyList())
            .mapNotNull { resolveInfo ->
                val activityInfo = resolveInfo.activityInfo ?: return@mapNotNull null
                val pkg = activityInfo.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = runCatching {
                    pm.getApplicationLabel(activityInfo.applicationInfo).toString()
                }.getOrNull() ?: return@mapNotNull null
                AppEntry(pkg, label)
            }
            .distinctBy { it.packageName }

        return entries.maxByOrNull { score(wanted, normalize(it.label)) }
            ?.takeIf { score(wanted, normalize(it.label)) >= 280 }
    }

    private fun score(query: String, candidate: String): Int {
        if (candidate.isBlank()) return 0
        var score = 0
        if (candidate == query) score += 1000
        if (candidate.startsWith(query)) score += 750
        if (candidate.contains(query) || query.contains(candidate)) score += 550
        val queryTokens = query.split(' ').filter { it.isNotBlank() }
        val candidateTokens = candidate.split(' ').filter { it.isNotBlank() }
        score += queryTokens.count { it in candidateTokens } * 180
        val distance = levenshtein(query, candidate)
        val similarity = 1.0 - distance.toDouble() / maxOf(query.length, candidate.length, 1)
        score += (similarity * 420).roundToInt()
        return score
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val previous = IntArray(b.length + 1) { it }
        val current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + cost
                )
            }
            previous.indices.forEach { previous[it] = current[it] }
        }
        return previous[b.length]
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.US).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    // ---------------------------------------------------------------------
    // Maths and conversions
    // ---------------------------------------------------------------------

    private fun mathReply(text: String): String? {
        var expression = text
        val prefixes = listOf(
            "what is", "what's", "whats", "calculate", "compute",
            "how much is", "solve", "evaluate", "work out"
        )
        for (prefix in prefixes) {
            if (expression.startsWith("$prefix ")) {
                expression = expression.removePrefix("$prefix ")
                break
            }
        }
        if (!expression.any { it.isDigit() }) return null

        expression = expression
            .replace(Regex("(\\d+(?:\\.\\d+)?)\\s*(?:%|percent)\\s*of\\s*"), "$1/100*")
            .replace("divided by", "/")
            .replace("multiplied by", "*")
            .replace("to the power of", "^")
            .replace("power of", "^")
            .replace("plus", "+")
            .replace("minus", "-")
            .replace("times", "*")
            .replace("squared", "^2")
            .replace("cubed", "^3")
            .replace(Regex("(?<=\\d)\\s*[xX]\\s*(?=\\d)"), "*")
            .trim()
            .trimEnd('?', '.', '!')

        if (expression.none { it in "+-*/%^" }) return null
        if (expression.any { it.isLetter() }) return null
        val value = MathEval.evaluate(expression) ?: return null
        return "That's ${MathEval.format(value)}."
    }

    private fun convertUnits(text: String): String? {
        val match = Regex(
            "^(?:convert\\s+)?(-?\\d+(?:\\.\\d+)?)\\s*([a-zA-Z°]+)\\s+(?:to|in|into)\\s+([a-zA-Z°]+)$"
        ).find(text.trim()) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        val fromRaw = match.groupValues[2].lowercase(Locale.US).replace("°", "")
        val toRaw = match.groupValues[3].lowercase(Locale.US).replace("°", "")

        val tempFrom = if (fromRaw in listOf("c", "celsius", "centigrade")) "c"
        else if (fromRaw in listOf("f", "fahrenheit")) "f"
        else if (fromRaw == "k" || fromRaw == "kelvin") "k" else null
        val tempTo = if (toRaw in listOf("c", "celsius", "centigrade")) "c"
        else if (toRaw in listOf("f", "fahrenheit")) "f"
        else if (toRaw == "k" || toRaw == "kelvin") "k" else null
        if (tempFrom != null && tempTo != null) {
            val celsius = when (tempFrom) {
                "f" -> (value - 32) * 5 / 9
                "k" -> value - 273.15
                else -> value
            }
            val converted = when (tempTo) {
                "f" -> celsius * 9 / 5 + 32
                "k" -> celsius + 273.15
                else -> celsius
            }
            val symbol = when (tempTo) { "f" -> "°F"; "k" -> "K"; else -> "°C" }
            return "That's ${MathEval.format((converted * 10).roundToInt() / 10.0)}$symbol."
        }

        val table = when {
            fromRaw in lengthUnits && toRaw in lengthUnits -> lengthUnits
            fromRaw in massUnits && toRaw in massUnits -> massUnits
            fromRaw in volumeUnits && toRaw in volumeUnits -> volumeUnits
            fromRaw in dataUnits && toRaw in dataUnits -> dataUnits
            else -> return null
        }
        val from = table[fromRaw] ?: return null
        val to = table[toRaw] ?: return null
        if (from.factor == 0.0) return null
        val converted = value * from.factor / to.factor
        return "That's ${MathEval.format((converted * 100).roundToInt() / 100.0)} ${to.label}."
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private fun looksLikeQuestion(text: String): Boolean {
        if (text.contains("?")) return true
        return Regex(
            "^(who|what|when|where|why|how|which|whose|is|are|can|do|does|did|will|would|should|could|" +
                "tell me about|explain)\\b"
        ).containsMatchIn(text)
    }

    private fun webSearch(query: String): Boolean {
        val intent = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra(SearchManager.QUERY, query)
        }
        if (launchIntent(intent)) return true
        return launchIntent(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}"))
        )
    }

    private fun launchIntent(intent: Intent): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun openSettingsIntent(action: String): Boolean =
        launchIntent(Intent(action))

    private fun setTorch(on: Boolean): Boolean {
        return runCatching {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return false
            manager.setTorchMode(cameraId, on)
            prefs.torchOn = on
            true
        }.getOrDefault(false)
    }

    private fun digits(value: String): String =
        value.filter { it.isDigit() || it == '+' }

    private fun oneDecimal(value: Double): String =
        MathEval.format((value * 10).roundToInt() / 10.0)

    private fun formatClock(hour: Int, minute: Int): String {
        val suffix = if (hour < 12) "AM" else "PM"
        val display = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        return String.format(Locale.US, "%d:%02d %s", display, minute, suffix)
    }

    private fun address(): String = prefs.userName.ifBlank { "sir" }

    private fun say(text: String): CommandResult = CommandResult(text)

    companion object {
        private val STOP_PHRASES = setOf(
            "stop listening", "go to sleep", "sleep", "turn yourself off", "shut yourself down",
            "shut down", "that's all", "that is all", "dismissed", "stand down"
        )
        private val CANCEL_PHRASES = setOf(
            "cancel", "never mind", "nevermind", "nothing", "forget it", "no"
        )
    }
}
