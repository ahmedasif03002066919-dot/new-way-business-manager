package com.newway.businessmanager

import android.Manifest
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import com.getcapacitor.*
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.annotation.Permission
import com.getcapacitor.annotation.PermissionCallback
import com.k2fsa.sherpa.onnx.*
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

@CapacitorPlugin(
    name = "SherpaVoice",
    permissions = [Permission(alias = "microphone", strings = [Manifest.permission.RECORD_AUDIO])]
)
class SherpaVoicePlugin : Plugin() {
    private val root get() = File(context.filesDir, "sherpa-models")
    private val asrDir get() = File(root, "whisper-tiny")
    private val ttsDir get() = File(root, "vits-piper-ur_PK-fasih-medium")

    @PluginMethod
    fun downloadModels(call: PluginCall) {
        thread {
            try {
                root.mkdirs()
                val files = listOf(
                    Triple("tiny-encoder.int8.onnx", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny/resolve/18e7b4cce9526312a66981ec3af7b9446b70db66/tiny-encoder.int8.onnx", 12937772L),
                    Triple("tiny-decoder.int8.onnx", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny/resolve/18e7b4cce9526312a66981ec3af7b9446b70db66/tiny-decoder.int8.onnx", 89855401L),
                    Triple("tiny-tokens.txt", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny/resolve/18e7b4cce9526312a66981ec3af7b9446b70db66/tiny-tokens.txt", 816730L)
                )
                asrDir.mkdirs()
                for ((name, url, size) in files) {
                    val out = File(asrDir, name)
                    if (!out.exists() || out.length() != size) download(url, out, size)
                }
                val archive = File(root, "urdu-tts.tar.bz2")
                if (!File(ttsDir, "ur_PK-fasih-medium.onnx").exists()) {
                    download("https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-ur_PK-fasih-medium.tar.bz2", archive, -1)
                    extractTarBz2(archive, root)
                    archive.delete()
                }
                call.resolve(JSObject().put("ready", modelsReady()).put("asrBytes", files.sumOf { it.third }).put("ttsReady", File(ttsDir, "ur_PK-fasih-medium.onnx").exists()))
            } catch (e: Exception) {
                call.reject("Offline model download failed: ${e.message}", e)
            }
        }
    }

    private fun download(url: String, target: File, expected: Long) {
        val part = File(target.parentFile, target.name + ".part")
        part.delete()
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30000; readTimeout = 60000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NewWayBusinessManager/1.0")
        }
        try {
            c.connect()
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode} for ${target.name}")
            c.inputStream.use { input -> FileOutputStream(part).use { output -> input.copyTo(output) } }
            if (expected > 0 && part.length() != expected) error("Size check failed for ${target.name}")
            if (!part.renameTo(target)) error("Could not finalize ${target.name}")
        } finally { c.disconnect() }
    }

    private fun extractTarBz2(archive: File, destination: File) {
        TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive)))).use { tar ->
            while (true) {
                val entry = tar.nextTarEntry ?: break
                val out = File(destination, entry.name)
                if (!out.canonicalPath.startsWith(destination.canonicalPath + File.separator)) error("Unsafe archive path")
                if (entry.isDirectory) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { tar.copyTo(it) }
                }
            }
        }
    }

    private fun modelsReady() =
        File(asrDir, "tiny-encoder.int8.onnx").exists() &&
        File(asrDir, "tiny-decoder.int8.onnx").exists() &&
        File(asrDir, "tiny-tokens.txt").exists() &&
        File(ttsDir, "ur_PK-fasih-medium.onnx").exists() &&
        File(ttsDir, "tokens.txt").exists() &&
        File(ttsDir, "espeak-ng-data").isDirectory

    @PluginMethod
    fun isReady(call: PluginCall) {
        call.resolve(JSObject().put("ready", modelsReady()))
    }

    @PluginMethod
    fun requestMicrophonePermission(call: PluginCall) {
        if (getPermissionState("microphone") == PermissionState.GRANTED) {
            call.resolve(JSObject().put("granted", true))
            return
        }
        requestPermissionForAlias("microphone", call, "microphonePermissionCheckResult")
    }

    @PermissionCallback
    private fun microphonePermissionCheckResult(call: PluginCall) {
        if (getPermissionState("microphone") == PermissionState.GRANTED) {
            call.resolve(JSObject().put("granted", true))
        } else {
            call.reject("Microphone permission is required")
        }
    }

    @PluginMethod
    fun listen(call: PluginCall) {
        if (getPermissionState("microphone") != PermissionState.GRANTED) {
            requestPermissionForAlias("microphone", call, "microphonePermissionResult")
            return
        }
        thread {
            var recorder: AudioRecord? = null
            var recognizer: OfflineRecognizer? = null
            var stream: OfflineStream? = null
            try {
                if (!modelsReady()) error("Download offline Urdu voice models first")
                val sampleRate = 16000
                val min = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, sampleRate * 2))
                val pcm = ShortArray(sampleRate * 15)
                recorder.startRecording()
                var count = 0
                val started = System.currentTimeMillis()
                while (count < pcm.size && System.currentTimeMillis() - started < 15000) {
                    val n = recorder.read(pcm, count, minOf(2048, pcm.size - count))
                    if (n > 0) count += n
                }
                recorder.stop()
                if (count == 0) error("No audio captured")
                val floats = FloatArray(count) { pcm[it] / 32768.0f }
                val whisper = OfflineWhisperModelConfig(
                    encoder = File(asrDir, "tiny-encoder.int8.onnx").absolutePath,
                    decoder = File(asrDir, "tiny-decoder.int8.onnx").absolutePath,
                    language = call.getString("language", "ur") ?: "ur",
                    task = "transcribe"
                )
                val model = OfflineModelConfig(whisper = whisper, tokens = File(asrDir, "tiny-tokens.txt").absolutePath, modelType = "whisper", numThreads = 2)
                recognizer = OfflineRecognizer(config = OfflineRecognizerConfig(modelConfig = model))
                stream = recognizer.createStream()
                stream.acceptWaveform(floats, sampleRate)
                recognizer.decode(stream)
                val text = recognizer.getResult(stream).text
                call.resolve(JSObject().put("text", text).put("language", "ur"))
            } catch (e: Exception) { call.reject("Offline speech recognition failed: ${e.message}", e) }
            finally { try { recorder?.release() } catch (_: Exception) {}; stream?.release(); recognizer?.release() }
        }
    }

    @PermissionCallback
    private fun microphonePermissionResult(call: PluginCall) {
        if (getPermissionState("microphone") == PermissionState.GRANTED) listen(call)
        else call.reject("Microphone permission is required")
    }

    @PluginMethod
    fun speak(call: PluginCall) {
        val text = call.getString("text")?.trim().orEmpty()
        if (text.isEmpty()) { call.reject("Text is empty"); return }
        thread {
            var tts: OfflineTts? = null
            try {
                if (!modelsReady()) error("Download offline Urdu voice models first")
                val config = OfflineTtsConfig(model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = File(ttsDir, "ur_PK-fasih-medium.onnx").absolutePath,
                        tokens = File(ttsDir, "tokens.txt").absolutePath,
                        dataDir = File(ttsDir, "espeak-ng-data").absolutePath
                    ), numThreads = 1, provider = "cpu"
                ))
                tts = OfflineTts(config = config)
                val audio = tts.generate(text, 0, 1.0f)
                val shorts = ShortArray(audio.samples.size) { (audio.samples[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(audio.sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(shorts.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
                track.write(shorts, 0, shorts.size)
                track.play()
                while (track.playState == AudioTrack.PLAYSTATE_PLAYING && track.playbackHeadPosition < shorts.size) Thread.sleep(50)
                track.release()
                call.resolve(JSObject().put("spoken", true))
            } catch (e: Exception) { call.reject("Offline Urdu speech failed: ${e.message}", e) }
            finally { tts?.release() }
        }
    }
}
