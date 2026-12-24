# Offline voice engine

The Android build installs Sherpa-ONNX 1.13.5 and the native Capacitor plugin from `SherpaVoicePlugin.kt`.

On first use, the plugin downloads the multilingual Whisper Tiny int8 model and the Urdu Piper Fasih medium model into the app's private files directory. After setup, recognition and speech generation run locally without an online speech service.

The assistant's answer generation still uses the configured online AI service; only speech recognition and speech synthesis are offline.


Final build verification is run by the Android GitHub Actions pull-request workflow after native dependency installation.
