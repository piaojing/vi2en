package com.example.translator

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import android.util.Base64
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.session.MediaSession
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import okhttp3.*
import okio.ByteString
import org.json.JSONObject

class TranslatorService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient()
    private var socket: WebSocket? = null
    private var recorder: AudioRecord? = null
    private var speaker: AudioTrack? = null
    private lateinit var player: TapPlayer
    private lateinit var session: MediaSession

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("t", "Translator", NotificationManager.IMPORTANCE_LOW))
        val note = Notification.Builder(this, "t")
            .setContentTitle("Translator ready. Tap earphone to start/stop.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
        startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)

        player = TapPlayer()
        session = MediaSession.Builder(this, player).build()
        claimMediaButton()
    }

    // Android sends earphone taps to the app that played audio last, so play silence once.
    private fun claimMediaButton() {
        val track = newTrack()
        track.play()
        track.write(ByteArray(12000), 0, 12000)
        main.postDelayed({ track.release() }, 1000)
    }

    private fun newTrack() = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(AudioFormat.Builder()
            .setSampleRate(24000)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setBufferSizeInBytes(48000)
        .build()

    private fun startTranslation() {
        speaker = newTrack().apply { play() }
        val url = "wss://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent" +
            "?key=${BuildConfig.GEMINI_API_KEY}"

        socket = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                ws.send("""{"setup":{"model":"models/gemini-4-live-translate",
                  "generationConfig":{"responseModalities":["AUDIO"],
                  "translationConfig":{"targetLanguageCode":"en","echoTargetLanguage":false}}}}""")
            }
            override fun onMessage(ws: WebSocket, text: String) = handle(ws, text)
            override fun onMessage(ws: WebSocket, bytes: ByteString) = handle(ws, bytes.utf8())
            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                Log.e("Translator", "Connection failed", t)
                lost(ws)
            }
            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                Log.w("Translator", "Closed: $code $reason")
                lost(ws)
            }
        })
    }

    private fun handle(ws: WebSocket, text: String) {
        if (ws !== socket) return
        val msg = JSONObject(text)
        if (msg.has("setupComplete")) main.post { if (ws === socket) startMic(ws) }

        val parts = msg.optJSONObject("serverContent")
            ?.optJSONObject("modelTurn")?.optJSONArray("parts") ?: return
        for (i in 0 until parts.length()) {
            val data = parts.getJSONObject(i).optJSONObject("inlineData")?.optString("data") ?: continue
            val pcm = Base64.decode(data, Base64.DEFAULT)
            runCatching { speaker?.write(pcm, 0, pcm.size) }
        }
    }

    @SuppressLint("MissingPermission") // MainActivity asks first
    private fun startMic(ws: WebSocket) {
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 32000)
        // Use the phone's mic, not the earphone mic
        getSystemService(AudioManager::class.java)
            .getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            ?.let { rec.setPreferredDevice(it) }
        recorder = rec
        rec.startRecording()

        Thread {
            val buf = ByteArray(3200) // 100 ms
            while (recorder === rec) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) break
                val b64 = Base64.encodeToString(buf, 0, n, Base64.NO_WRAP)
                ws.send("""{"realtimeInput":{"audio":{"data":"$b64","mimeType":"audio/pcm;rate=16000"}}}""")
            }
            rec.release()
        }.start()
    }

    private fun stopTranslation() {
        recorder?.let { recorder = null; it.stop() }
        socket?.close(1000, null); socket = null
        speaker?.let { speaker = null; it.pause(); it.flush(); it.release() }
    }

    private fun lost(ws: WebSocket) {
        main.post { if (ws === socket) { stopTranslation(); player.reset() } }
    }

    override fun onDestroy() {
        stopTranslation()
        session.release()
        super.onDestroy()
    }

    // Turns earphone play/pause taps into start/stop
    private inner class TapPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        private var active = false

        override fun getState(): State = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().add(Player.COMMAND_PLAY_PAUSE).build())
            .setPlayWhenReady(active, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaylist(listOf(MediaItemData.Builder("translator").build()))
            .setPlaybackState(Player.STATE_READY)
            .build()

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            active = playWhenReady
            if (active) startTranslation() else stopTranslation()
            return Futures.immediateVoidFuture()
        }

        fun reset() { active = false; invalidateState() }
    }
}
