package com.rstailors.personalcontrol

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import org.webrtc.*
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class CameraSessionService : Service() {
    companion object {
        const val ACTION_START = "com.rstailors.personalcontrol.START_CAMERA_SESSION"
        const val ACTION_STOP = "com.rstailors.personalcontrol.STOP_CAMERA_SESSION"
        private const val CHANNEL = "rs_camera_session"
        private const val ID = 721
    }
    private val prefs by lazy { getSharedPreferences("rs_companion_v1", MODE_PRIVATE) }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val api = "https://xgvwsrvitzbpdzmoovda.supabase.co/functions/v1/rs-control-signal"
    private val apiKey = "sb_publishable_qE8IKfUUUc8slit20lLL_Q_Vee_Qcvq"
    private var cursor = 0L
    private var polling = false
    private var lastControllerSignalAt = 0L
    private var egl: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var capturer: CameraVideoCapturer? = null
    private var texture: SurfaceTextureHelper? = null
    private var source: VideoSource? = null
    private var track: VideoTrack? = null
    private var peer: PeerConnection? = null
    private val pendingIce = mutableListOf<IceCandidate>()
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSession()
            return START_NOT_STICKY
        }
        // Android may recreate a sticky foreground service with a null intent after
        // reclaiming the process. Resume only an explicitly active, previously approved
        // camera session; never start the camera from an unrelated/null launch.
        val resumeApprovedSession = intent == null && prefs.getBoolean("camera_session_active", false)
        if (intent?.action != ACTION_START && !resumeApprovedSession) return START_NOT_STICKY
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("camera_session_active", false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        // Ignore duplicate START intents while an existing camera peer is alive.
        if (peer != null) {
            if (!polling) beginPolling()
            return START_STICKY
        }
        createChannel()
        startForeground(ID, buildNotification(if (resumeApprovedSession) "আগের অনুমোদিত ক্যামেরা সেশন পুনরায় চালু হচ্ছে" else "ক্যামেরা সেশন চালু হচ্ছে"))
        prefs.edit().putBoolean("camera_session_active", true).apply()
        cursor = prefs.getLong("signal_cursor", 0L)
        lastControllerSignalAt = System.currentTimeMillis()
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        try {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RSCompanion:CameraSession").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: SecurityException) {
            wakeLock = null
            updateNotification("ব্যাটারি-সেভার সীমাবদ্ধতা — ক্যামেরা চালু রাখার নিশ্চয়তা নেই")
        }
        startApprovedCamera()
        if (peer != null) beginPolling() else return START_NOT_STICKY
        return START_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "RS Companion ক্যামেরা", NotificationManager.IMPORTANCE_LOW)
            channel.description = "ক্যামেরা চালু থাকলে দৃশ্যমান নোটিফিকেশন"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
    private fun buildNotification(message: String): Notification {
        val stop = Intent(this, CameraSessionService::class.java).setAction(ACTION_STOP)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        val pending = PendingIntent.getService(this, ID, stop, flags)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("RS Companion — ক্যামেরা চালু")
            .setContentText(message)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(android.R.drawable.ic_media_pause, "ক্যামেরা বন্ধ", pending)
            .build()
    }
    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(ID, buildNotification(message))
    }
    private fun request(body: JSONObject): JSONObject {
        val c = URL(api).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.connectTimeout = 12000; c.readTimeout = 12000; c.doOutput = true
        c.setRequestProperty("apikey", apiKey); c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
        val raw = stream.bufferedReader().use { it.readText() }
        c.disconnect()
        val result = JSONObject(raw)
        if (result.has("error")) error(result.getString("error"))
        return result
    }
    private fun send(payload: JSONObject) {
        val sid = prefs.getString("session_id", null) ?: return
        val token = prefs.getString("device_token", null) ?: return
        request(JSONObject().put("action", "send").put("session_id", sid).put("role", "device")
            .put("token", token).put("payload", payload))
    }
    private fun beginPolling() {
        if (polling) return
        polling = true
        val loop = object : Runnable {
            override fun run() {
                if (!polling) return
                if (ContextCompat.checkSelfPermission(this@CameraSessionService, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    stopSession(); return
                }
                // Keep the approved camera session alive while the iPhone controller is
                // temporarily closed. A later camera_request creates a fresh WebRTC peer.
                val sid = prefs.getString("session_id", null)
                val token = prefs.getString("device_token", null)
                if (!sid.isNullOrBlank() && !token.isNullOrBlank()) worker.execute {
                    try {
                        val result = request(JSONObject().put("action", "poll").put("session_id", sid)
                            .put("role", "device").put("token", token).put("after_id", cursor))
                        val signals = result.optJSONArray("signals")
                        if (signals != null) for (i in 0 until signals.length()) {
                            lastControllerSignalAt = System.currentTimeMillis()
                            val item = signals.getJSONObject(i)
                            cursor = maxOf(cursor, item.optLong("id"))
                            prefs.edit().putLong("signal_cursor", cursor).apply()
                            val payload = item.optJSONObject("payload") ?: continue
                            when (payload.optString("type")) {
                                "ping" -> send(JSONObject().put("type", "pong").put("message", "Samsung connected"))
                                "camera_request" -> main.post { restartPeerForController() }
                                "answer" -> payload.optJSONObject("sdp")?.let { answer -> main.post { setAnswer(answer) } }
                                "ice" -> payload.optJSONObject("candidate")?.let { obj ->
                                    val candidate = IceCandidate(obj.optString("sdpMid"), obj.optInt("sdpMLineIndex"), obj.optString("candidate"))
                                    main.post { addRemoteIce(candidate) }
                                }
                                "stop_camera" -> main.post { stopSession() }
                            }
                        }
                    } catch (_: Exception) { updateNotification("নেটওয়ার্ক পুনঃসংযোগের অপেক্ষায়") }
                }
                main.postDelayed(this, 1400)
            }
        }
        main.post(loop)
    }
    private fun startApprovedCamera() {
        try {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions())
            egl = EglBase.create()
            val context = egl!!.eglBaseContext
            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(context, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(context)).createPeerConnectionFactory()
            val enumerator = Camera1Enumerator(false)
            val cameraName = enumerator.deviceNames.firstOrNull { enumerator.isBackFacing(it) }
                ?: enumerator.deviceNames.firstOrNull() ?: error("ফোনে ক্যামেরা পাওয়া যায়নি")
            capturer = enumerator.createCapturer(cameraName, null) as? CameraVideoCapturer ?: error("ক্যামেরা তৈরি হয়নি")
            texture = SurfaceTextureHelper.create("RSCompanionCameraService", context)
            source = factory!!.createVideoSource(false)
            capturer!!.initialize(texture, this, source!!.capturerObserver)
            capturer!!.startCapture(640, 480, 15)
            track = factory!!.createVideoTrack("rs-camera-track", source)
            val config = PeerConnection.RTCConfiguration(listOf(
                PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()))
            peer = factory!!.createPeerConnection(config, object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) { updateNotification("ভিডিও সংযোগ: $state") }
                override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
                override fun onIceCandidate(candidate: IceCandidate) {
                    worker.execute { try { send(JSONObject().put("type", "ice").put("candidate",
                        JSONObject().put("sdpMid", candidate.sdpMid).put("sdpMLineIndex", candidate.sdpMLineIndex)
                            .put("candidate", candidate.sdp))) } catch (_: Exception) {} }
                }
                override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) {}
                override fun onAddStream(stream: MediaStream) {}
                override fun onRemoveStream(stream: MediaStream) {}
                override fun onDataChannel(channel: DataChannel) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {}
            }) ?: error("ভিডিও সংযোগ তৈরি হয়নি")
            peer!!.addTrack(track, listOf("rs-camera-stream"))
            peer!!.createOffer(object : SdpObserver {
                override fun onCreateSuccess(description: SessionDescription) {
                    peer?.setLocalDescription(object : SdpObserver {
                        override fun onSetSuccess() {
                            worker.execute { try { send(JSONObject().put("type", "offer").put("sdp",
                                JSONObject().put("type", description.type.canonicalForm()).put("sdp", description.description)))
                                updateNotification("iPhone-এ ভিডিও সংযোগের অপেক্ষা") } catch (_: Exception) {
                                updateNotification("ভিডিও সংযোগ পাঠানো যায়নি")
                            } }
                        }
                        override fun onSetFailure(error: String) { updateNotification("ভিডিও সেট করা যায়নি") }
                        override fun onCreateSuccess(d: SessionDescription) {}
                        override fun onCreateFailure(error: String) { updateNotification("ভিডিও তৈরি হয়নি") }
                    }, description)
                }
                override fun onSetSuccess() {}
                override fun onCreateFailure(error: String) { updateNotification("ভিডিও অফার ব্যর্থ") }
                override fun onSetFailure(error: String) {}
            }, MediaConstraints())
        } catch (_: Throwable) {
            updateNotification("ক্যামেরা চালু হয়নি — Stop চাপুন")
            stopSession()
        }
    }
    // Recreate only the WebRTC peer when the iPhone opens the controller again.
    // Keep the already-approved camera capture and foreground notification running.
    private fun restartPeerForController() {
        val videoTrack = track ?: return
        try {
            peer?.close()
            peer?.dispose()
            peer = null
            synchronized(pendingIce) { pendingIce.clear() }
            val config = PeerConnection.RTCConfiguration(listOf(
                PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()))
            peer = factory?.createPeerConnection(config, object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                    updateNotification("ভিডিও সংযোগ: $state")
                }
                override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
                override fun onIceCandidate(candidate: IceCandidate) {
                    worker.execute {
                        try {
                            send(JSONObject().put("type", "ice").put("candidate",
                                JSONObject().put("sdpMid", candidate.sdpMid)
                                    .put("sdpMLineIndex", candidate.sdpMLineIndex)
                                    .put("candidate", candidate.sdp)))
                        } catch (_: Exception) {}
                    }
                }
                override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) {}
                override fun onAddStream(stream: MediaStream) {}
                override fun onRemoveStream(stream: MediaStream) {}
                override fun onDataChannel(channel: DataChannel) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {}
            }) ?: error("নতুন ভিডিও সংযোগ তৈরি হয়নি")
            peer!!.addTrack(videoTrack, listOf("rs-camera-stream"))
            peer!!.createOffer(object : SdpObserver {
                override fun onCreateSuccess(description: SessionDescription) {
                    peer?.setLocalDescription(object : SdpObserver {
                        override fun onSetSuccess() {
                            worker.execute {
                                try {
                                    send(JSONObject().put("type", "offer").put("sdp",
                                        JSONObject().put("type", description.type.canonicalForm())
                                            .put("sdp", description.description)))
                                    updateNotification("iPhone পুনরায় সংযোগের অপেক্ষা")
                                } catch (_: Exception) {
                                    updateNotification("পুনরায় সংযোগ পাঠানো যায়নি")
                                }
                            }
                        }
                        override fun onSetFailure(error: String) {
                            updateNotification("নতুন ভিডিও সংযোগ সেট করা যায়নি")
                        }
                        override fun onCreateSuccess(d: SessionDescription) {}
                        override fun onCreateFailure(error: String) {
                            updateNotification("নতুন ভিডিও অফার তৈরি হয়নি")
                        }
                    }, description)
                }
                override fun onSetSuccess() {}
                override fun onCreateFailure(error: String) {
                    updateNotification("পুনরায় ভিডিও সংযোগ ব্যর্থ")
                }
                override fun onSetFailure(error: String) {}
            }, MediaConstraints())
        } catch (_: Throwable) {
            updateNotification("পুনরায় সংযোগ হয়নি — ক্যামেরা সেশন চালু আছে")
        }
    }

    private fun addRemoteIce(candidate: IceCandidate) {
        val current = peer ?: return
        if (current.remoteDescription == null) synchronized(pendingIce) { pendingIce.add(candidate) }
        else current.addIceCandidate(candidate)
    }
    private fun setAnswer(sdp: JSONObject) {
        if (sdp.optString("type") != "answer") return
        peer?.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                synchronized(pendingIce) { pendingIce.forEach { peer?.addIceCandidate(it) }; pendingIce.clear() }
                updateNotification("iPhone-এর সঙ্গে ভিডিও সংযুক্ত")
            }
            override fun onSetFailure(error: String) { updateNotification("iPhone-এর উত্তর গ্রহণ হয়নি") }
            override fun onCreateSuccess(d: SessionDescription) {}
            override fun onCreateFailure(error: String) {}
        }, SessionDescription(SessionDescription.Type.ANSWER, sdp.optString("sdp")))
    }
    private fun stopSession() {
        polling = false
        main.removeCallbacksAndMessages(null)
        try { capturer?.stopCapture() } catch (_: Exception) {}
        try { capturer?.dispose() } catch (_: Exception) {}
        capturer = null
        peer?.close(); peer?.dispose(); peer = null
        track?.dispose(); track = null
        source?.dispose(); source = null
        texture?.dispose(); texture = null
        factory?.dispose(); factory = null
        egl?.release(); egl = null
        synchronized(pendingIce) { pendingIce.clear() }
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        wakeLock = null
        prefs.edit().putBoolean("camera_session_active", false).apply()
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }
    override fun onDestroy() {
        stopSession()
        worker.shutdownNow()
        super.onDestroy()
    }
}