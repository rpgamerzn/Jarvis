# J.A.R.V.I.S. for Android

A standalone, on-device voice assistant for Android — a practical JARVIS-style companion
that listens for **“Hey Jarvis”**, talks back, runs your phone, controls FlixPlay, and
answers questions.

No API key and no cloud account are needed. Speech recognition and text-to-speech use
the engines already on your phone; general knowledge answers come from Wikipedia and
weather from wttr.in when you ask for them.

## Download

Grab the latest APK from the rolling release:

**https://github.com/rpgamerzn/Jarvis/releases/tag/latest**

- `Jarvis-debug.apk` — signed with the Android debug key, installs directly.

Requires **Android 8.0 (API 26)** or newer. You may need to allow “install unknown apps”
for your browser or file manager the first time.

## What it does

### Voice

- Say **“Hey Jarvis”** (or “OK Jarvis”) at any time while the listening service is on.
- A short chime confirms the wake word, then JARVIS listens for your command.
- Replies are spoken with Android text-to-speech in a dry, British-ish JARVIS tone.
- Works with the built-in speech recogniser; typed commands also work with the
  microphone off.
- Runs as a low-priority foreground service with a persistent notification so Android
  keeps the microphone alive.

### Phone control

| Say | What happens |
| --- | --- |
| “Open YouTube”, “Launch WhatsApp”, “Start Camera” | Opens any installed app, with fuzzy name matching and common aliases |
| “Pause”, “Resume”, “Next”, “Previous” | Sends Android media keys |
| “Volume up / down”, “Set volume to 60”, “Mute” | Controls media volume |
| “Set an alarm for 7:30 am” | Creates an alarm in your clock app |
| “Set a timer for 10 minutes” | Creates a timer |
| “Remind me to call Mum at 5 pm” | Creates a labelled alarm |
| “Call 555 0123” | Opens the dialler with the number |
| “Message 555 0123 saying I’m late” | Opens your SMS app with the body filled in |
| “Navigate to the nearest petrol station” | Opens Google Maps directions |
| “Turn on the torch”, “Torch off” | Toggles the camera flash |
| “Wi-Fi status”, “Bluetooth”, “Open display settings” | Device status and Android settings panels |
| “Battery”, “Storage”, “RAM”, “What phone is this?” | Reads device status |
| “Open FlixPlay” | Launches FlixPlay |

### FlixPlay control

If FlixPlay is installed and you enable **JARVIS FlixPlay control** in Android
Accessibility settings, JARVIS can actually press FlixPlay's own buttons:

- “Search FlixPlay for Inception”
- “Play Inception on FlixPlay” / “Watch The Dark Knight”
- “Pause” / “Resume” while the player is on screen
- “Forward”, “Rewind”, “Fullscreen”, “Subtitles”, “Picture in picture”

Without Accessibility access, JARVIS still launches FlixPlay and uses Android media keys
where the app supports them. Accessibility is optional and JARVIS only inspects
`com.flixplay.app` (see `res/xml/accessibility_service.xml`).

### Answers and memory

- Maths: “What is 15% of 240?”, “Calculate 2^10”, “What's 18 times 7?”
- Units: “Convert 10 km to miles”, “5 kg in pounds”, “72 F to C”
- Time/date, battery, storage, RAM, network status, phone model
- Weather: “Weather in London” (no API key)
- Questions: “Who was Ada Lovelace?”, “What is a black hole?”, “Tell me about the Moon”
  (Wikipedia summary, with a web-search fallback)
- Definitions: “Define serendipity”
- Notes: “Remember that I parked in B2”, “What do you remember?”, “Forget everything”
- Conversation history: “What did I ask you?”
- Small talk, jokes, facts, coin flips, dice rolls
- Set your name: “Call me Tony”, then JARVIS uses it

## Voice commands at a glance

```
Hey Jarvis, open FlixPlay
Hey Jarvis, search FlixPlay for Inception
Hey Jarvis, pause
Hey Jarvis, set a timer for five minutes
Hey Jarvis, what's the weather in Tokyo
Hey Jarvis, who is Nikola Tesla
Hey Jarvis, call me Tony
Hey Jarvis, stop listening
```

## Permissions

| Permission | Why |
| --- | --- |
| Microphone | Wake word and voice commands |
| Notifications | Required for the always-listening foreground service (Android 13+) |
| Internet | Wikipedia, weather and web-search fallbacks |
| Accessibility (optional, manual) | Press FlixPlay's search and player controls |

No contacts, location, storage or overlay permissions are requested. Notes and settings
stay in the app's private storage.

## Tips for reliable always-on listening

1. Grant the microphone permission on first launch.
2. Tap the microphone button once so the notification says **Listening for “Hey Jarvis”**.
3. In Settings → Battery, allow JARVIS to ignore battery optimisation.
4. Some phones (Xiaomi, Samsung, Oppo, Vivo) additionally need “Autostart” or
   “Unrestricted” battery usage enabled in the system app settings.
5. If your phone has no speech recognition service (rare on stock Android), typed
   commands still work; install/enable Google's speech service for voice.

## How it works

```
app/src/main/java/com/jarvis/assistant/
  MainActivity.kt              Compose host
  ui/JarvisScreen.kt           Arc-reactor UI, chat, permissions, settings
  ui/ArcReactor.kt             Animated canvas reactor
  core/JarvisEngine.kt         Wake word loop, speech recognition, TTS, command queue
  core/CommandProcessor.kt     Intent parsing and Android actions
  core/WebAnswers.kt           Wikipedia, dictionary, weather (no keys)
  core/MathEval.kt             Safe arithmetic parser (no eval)
  core/FlixAccessibilityService.kt  Optional FlixPlay button automation
  core/FlixController.kt       FlixPlay launch/search/playback helpers
  service/JarvisService.kt     Microphone foreground service + notification
```

The wake-word loop listens with Android's `SpeechRecognizer`, checks partial results for
“Jarvis”, chimes, then opens a second recognition session for the command. Text-to-speech
is paused/restarted around the microphone so JARVIS does not wake itself up.

## Build locally

Requirements: JDK 17 and Android SDK platform 35.

```bash
./gradlew assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

On Termux/Android, point Gradle at the Termux-patched AAPT2:

```bash
./gradlew assembleDebug \
  -Pandroid.aapt2FromMavenOverride="$PREFIX/bin/aapt2"
```

## CI

Every push to `main` builds the debug APK and updates the rolling
[`latest` release](https://github.com/rpgamerzn/Jarvis/releases/tag/latest).
`.github/workflows/build.yml` can also be run manually from the Actions tab.

## Notes

- This is a fan-made, JARVIS-inspired assistant. It is not affiliated with Marvel or
  Disney.
- FlixPlay is a separate project. JARVIS only automates its UI when you explicitly grant
  Accessibility access.
- Weather and Wikipedia lookups require internet; everything else runs on-device.

## License

MIT
