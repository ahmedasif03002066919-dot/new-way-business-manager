# Offline voice engine

The Android build installs Sherpa-ONNX 1.13.5 and the native Capacitor plugin from `SherpaVoicePlugin.kt`.

On first use, the plugin downloads the multilingual Whisper Tiny int8 model and the Urdu Piper Fasih medium model into the app's private files directory. After setup, recognition and speech generation run locally without an online speech service.

The assistant's answer generation still uses the configured online AI service; only speech recognition and speech synthesis are offline.

## First-run and device requirements

- The first model setup needs an internet connection and roughly 180 MB of download data. Keep the app open until the download completes; the files are stored in app-private storage.
- Microphone permission is requested when the user starts offline voice input.
- Subsequent Whisper transcription and Urdu Fasih speech playback are local. AI response generation remains online and still requires the configured AI service.
- The generated Android project must use the repositories declared in `android/settings.gradle`. The installer removes Capacitor's conflicting generated root-level `allprojects.repositories` block before Gradle runs.

## Build verification

The GitHub Actions workflow runs `npx cap add android`, installs this native plugin, synchronizes Capacitor, and builds `assembleDebug`. A successful Gradle build proves compilation and packaging only; microphone capture, Urdu recognition quality, audio playback, and first-run model download still require a real Android-device test.
