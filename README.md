# Find my phone

Native Android app (Kotlin, Jetpack Compose). Say your word and the phone rings until you press "I found my phone".

- `Voice.kt`: voiceprint features, matching, text normalisation (Arabic and English), sensitivity levels
- `FarField.kt`: boosts quiet distant voices and simulates how a word sounds across a room or through a wall
- `Embedder.kt`: Google speech embedding model (Apache 2.0, ONNX version from openWakeWord), combined with the voiceprint so one distant call is enough
- `Speech.kt`: microphone, speech detection (Silero VAD), on-device transcription (Moonshine tiny ar/en through sherpa-onnx)
- `ListenService.kt`: background listening, ringing, reminder after a reboot
- `MainActivity.kt`: setup and home screens. `RingActivity.kt`: ringing screen. `Clawd.kt`: mascot, fireworks, date rule
- `tools/strings.py`: all translations; run it after editing text

Build: `./gradlew assembleRelease` (needs the Android SDK, platform 36). Tests: `./gradlew testDebugUnitTest`.
Keep `keystore/` private and backed up: updates must be signed with the same key.

The Arabic speech model uses the Moonshine Community License (non-commercial); see `assets/ar/LICENSE.txt`. The English one is MIT.
The botim, John and alarm sounds are not cleared for publishing.
