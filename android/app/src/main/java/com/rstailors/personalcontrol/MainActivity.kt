package com.rstailors.personalcontrol

import android.Manifest
import android.content.pm.PackageManager
import android.app.ActivityManager
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import org.json.JSONObject
import org.webrtc.*
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("rs_companion_v1", MODE_PRIVATE) }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val api = "https://xgvwsrvitzbpdzmoovda.supabase.co/functions/v1/rs-control-signal"
    private val apiKey = "sb_publishable_qE8IKfUUUc8slit20lLL_Q_Vee_Qcvq"
    private var status: TextView? = null
    private var code: TextView? = null
    private var start: Button? = null
    private var stop: Button? = null
    private var sessionId: String? = null
    private var deviceToken: String? = null
    private var cursor = 0L
    private var polling = false
    private var cameraRequested = false
    private var egl: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var capturer: CameraVideoCapturer? = null
    private var texture: SurfaceTextureHelper? = null
    private var source: VideoSource? = null
    private var track: VideoTrack? = null
    private var peer: PeerConnection? = null
    private val stopping = AtomicBoolean(false)
    private val pendingIce = mutableListOf<IceCandidate>()
    private var diagnostic: TextView? = null

    private fun recordCameraStage(stage: String) {
        prefs.edit().putString("last_camera_stage", stage).commit()
    }

    private fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val details = buildString {
                append(error.javaClass.name); append(": "); append(error.message ?: "no message")
                append("\nThread: "); append(thread.name); append("\n")
                append(android.util.Log.getStackTraceString(error))
            }
            getSharedPreferences("rs_companion_v1", MODE_PRIVATE).edit()
                .putString("last_java_crash", details.take(4000)).commit()
            previous?.uncaughtException(thread, error)
        }
    }

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            // Do not launch a camera foreground service directly from the permission
            // result callback. Keep the Activity visible and require an explicit tap
            // on the Samsung-side start button after permission is granted.
            show(if (cameraRequested || prefs.getBoolean("camera_request_pending", false))
                "ক্যামেরার অনুমতি দেওয়া হয়েছে। এখন Samsung-এর ‘ক্যামেরা চালু করে iPhone-এ পাঠান’ বাটনে চাপ দিন।"
                else "ক্যামেরার অনুমতি দেওয়া আছে। iPhone-এর অনুরোধ এলে চালু করুন।")
        } else show("ক্যামেরার অনুমতি দেওয়া হয়নি।")
        refreshButtons()
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashRecorder()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(26, 34, 26, 28)
            setBackgroundColor(0xFF0B1220.toInt())
        }
        fun label(value: String, size: Float, color: Int) = TextView(this).apply {
            text = value; textSize = size; setTextColor(color); setPadding(0, 9, 0, 9)
        }
        fun action(value: String, fn: () -> Unit) = Button(this).apply {
            text = value
            setOnClickListener { fn() }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = 7 }
        }
        root.addView(label("RS Companion", 26f, 0xFFFFFFFF.toInt()))
        root.addView(label("Samsung Galaxy A01 · নিরাপদ সংযোগ", 15f, 0xFFB8C8DC.toInt()))
        status = label("আপনার অনুমতি ছাড়া ক্যামেরা চালু হবে না।", 14f, 0xFF8FC4FF.toInt())
        root.addView(status)
        diagnostic = label("", 11f, 0xFFFFD18A.toInt())
        root.addView(diagnostic)
        root.addView(label("iPhone-এ এই কোডটি লিখুন:", 14f, 0xFFFFFFFF.toInt()))
        code = label("সংযোগ হচ্ছে…", 25f, 0xFF8DF0C2.toInt())
        root.addView(code)
        root.addView(action("নতুন সংযোগ কোড তৈরি করুন") { createPairing(true) })
        root.addView(action("ক্যামেরার অনুমতি দিন") { cameraPermission.launch(Manifest.permission.CAMERA) })
        start = action("ক্যামেরা চালু করে iPhone-এ পাঠান") { requestCamera() }
        root.addView(start)
        stop = action("ক্যামেরা বন্ধ করুন") { stopForegroundCamera() }
        root.addView(stop)
        root.addView(label("নিরাপত্তা: iPhone অনুরোধ পাঠালেও Samsung ফোনে এই বাটনে চাপ না দিলে ক্যামেরা চালু হবে না। ক্যামেরা চালু থাকলে স্থায়ী নোটিফিকেশন দেখা যাবে। ব্যাকগ্রাউন্ড সার্ভিস দিয়ে স্ক্রিন বন্ধ বা অন্য অ্যাপ ব্যবহারের সময়ও সেশন চালু রাখার চেষ্টা হবে; ফোনের সিস্টেম সীমাবদ্ধতা থাকতে পারে। বন্ধ করতে Stop চাপুন।", 12f, 0xFFF2D9A2.toInt()))
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        cursor = prefs.getLong("signal_cursor", 0L)
        val oldStage = prefs.getString("last_camera_stage", null)
        val oldCrash = prefs.getString("last_java_crash", null)
        diagnostic?.text = when {
            !oldStage.isNullOrBlank() -> "আগের ক্যামেরা চালুর শেষ ধাপ: " + oldStage
            !oldCrash.isNullOrBlank() -> "আগের অ্যাপ ত্রুটি: " + oldCrash.take(220)
            else -> ""
        }
        sessionId = prefs.getString("session_id", null)
        deviceToken = prefs.getString("device_token", null)
        if (sessionId != null && deviceToken != null) {
            code?.text = "আগের সংযোগ সংরক্ষিত"
            show("আগের সংযোগ পুনরায় চালু হচ্ছে…")
            if (!prefs.getBoolean("camera_session_active", false)) beginPolling() else show("ক্যামেরা সেশন ব্যাকগ্রাউন্ডে চালু আছে। নোটিফিকেশন থেকে বন্ধ করতে পারবেন।")
        } else createPairing(false)
        cameraRequested = prefs.getBoolean("camera_request_pending", false)
        if (cameraRequested) show("iPhone-এর ক্যামেরা অনুরোধ অপেক্ষা করছে। চালু করতে নিচের বাটনে চাপ দিন।")
        refreshButtons()
    }

    private fun isCameraServiceRunning(): Boolean {
        val manager = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        return manager.getRunningServices(Int.MAX_VALUE).any {
            it.service.className == CameraSessionService::class.java.name
        }
    }

    override fun onResume() {
        super.onResume()
        if (prefs.getBoolean("camera_session_active", false) && !isCameraServiceRunning()) {
            prefs.edit().putBoolean("camera_session_active", false).apply()
        }
        if (!prefs.getBoolean("camera_session_active", false) && sessionId != null && deviceToken != null && !polling) {
            beginPolling()
        }
        refreshButtons()
    }

    private fun show(message: String) { runOnUiThread { status?.text = message } }
    private fun refreshButtons() {
        runOnUiThread {
            start?.isEnabled = (cameraRequested || prefs.getBoolean("camera_request_pending", false)) && !prefs.getBoolean("camera_session_active", false)
            stop?.isEnabled = prefs.getBoolean("camera_session_active", false)
        }
    }
    private fun hasCamera() = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun request(body: JSONObject): JSONObject {
        val c = URL(api).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.connectTimeout = 12000; c.readTimeout = 12000; c.doOutput = true
        c.setRequestProperty("apikey", apiKey); c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
        val raw = stream.bufferedReader().use { it.readText() }; c.disconnect()
        val result = JSONObject(raw)
        if (result.has("error")) error(result.getString("error"))
        return result
    }

    private fun createPairing(force: Boolean) {
        val previousSessionId = sessionId
        val previousDeviceToken = deviceToken
        if (force) {
            polling = false
            main.removeCallbacksAndMessages(null)
            if (prefs.getBoolean("camera_session_active", false)) {
                val stopIntent = android.content.Intent(this, CameraSessionService::class.java)
                    .setAction(CameraSessionService.ACTION_STOP)
                try { startService(stopIntent) } catch (_: Exception) {}
            }
        }
        show("নিরাপদ সংযোগ তৈরি হচ্ছে…")
        worker.execute {
            var previousSessionRevoked = false
            try {
                if (force && !previousSessionId.isNullOrBlank() && !previousDeviceToken.isNullOrBlank()) {
                    // Revocation is best-effort: an expired/revoked old session may reject
                    // this request. That must not block creation of a fresh pairing session.
                    try {
                        request(JSONObject().put("action", "revoke")
                            .put("session_id", previousSessionId)
                            .put("role", "device")
                            .put("token", previousDeviceToken))
                        previousSessionRevoked = true
                    } catch (_: Exception) {
                        // Continue to create-device below; never keep polling with known-stale credentials.
                    }
                }
                if (force) {
                    prefs.edit().remove("session_id").remove("device_token").remove("signal_cursor").apply()
                    sessionId = null; deviceToken = null; cursor = 0
                }
                val result = request(JSONObject().put("action", "create-device"))
                sessionId = result.getString("session_id")
                deviceToken = result.getString("device_token")
                prefs.edit().putString("session_id", sessionId).putString("device_token", deviceToken).apply()
                cursor = 0
                prefs.edit().putLong("signal_cursor", 0L).apply()
                runOnUiThread { code?.text = result.getString("pairing_code"); show("কোড তৈরি হয়েছে। iPhone-এ লিখুন।") }
                beginPolling()
            } catch (e: Exception) {
                // A forced re-pair means the saved session was already known to be stale.
                // Never restore those credentials after a failed create-device request;
                // doing so traps the app in "আগের সংযোগ সংরক্ষিত" with an expired session.
                if (!force && !previousSessionId.isNullOrBlank() && !previousDeviceToken.isNullOrBlank()) {
                    sessionId = previousSessionId
                    deviceToken = previousDeviceToken
                    prefs.edit().putString("session_id", previousSessionId)
                        .putString("device_token", previousDeviceToken).apply()
                    beginPolling()
                } else if (force) {
                    sessionId = null
                    deviceToken = null
                    prefs.edit().remove("session_id").remove("device_token")
                        .remove("signal_cursor").apply()
                    runOnUiThread { code?.text = "নতুন কোড তৈরি হয়নি" }
                }
                show("সংযোগ তৈরি হয়নি: ${e.message ?: "নেটওয়ার্ক সমস্যা"}")
            }
        }
    }

    private fun beginPolling() {
        if (polling) return
        polling = true
        val loop = object : Runnable {
            override fun run() {
                if (!polling || isFinishing) return
                val sid = sessionId; val token = deviceToken
                if (sid != null && token != null) worker.execute {
                    try {
                        val result = request(JSONObject().put("action", "poll").put("session_id", sid)
                            .put("role", "device").put("token", token).put("after_id", cursor))
                        val signals = result.optJSONArray("signals")
                        if (signals != null) for (i in 0 until signals.length()) {
                            val signal = signals.getJSONObject(i)
                            cursor = maxOf(cursor, signal.optLong("id"))
                            prefs.edit().putLong("signal_cursor", cursor).apply()
                            val payload = signal.optJSONObject("payload") ?: continue
                            when (payload.optString("type")) {
                                "ping" -> send(JSONObject().put("type", "pong").put("message", "Samsung connected"))
                                "camera_request" -> runOnUiThread {
                                    cameraRequested = true
                                    prefs.edit().putBoolean("camera_request_pending", true).commit()
                                    show("iPhone থেকে ক্যামেরা অনুরোধ এসেছে। Samsung-এ ক্যামেরা চালুর বাটনে চাপ দিন।")
                                    refreshButtons()
                                }
                                "answer" -> payload.optJSONObject("sdp")?.let { answer -> runOnUiThread { setAnswer(answer) } }
                                "ice" -> payload.optJSONObject("candidate")?.let { c ->
                                    val candidate = IceCandidate(c.optString("sdpMid"), c.optInt("sdpMLineIndex"), c.optString("candidate"))
                                    runOnUiThread { addRemoteIce(candidate) }
                                }
                            }
                        }
                    } catch (e: Exception) { show("সংযোগ পরীক্ষা: ${e.message ?: "অপেক্ষা করছে"}") }
                }
                main.postDelayed(this, 1400)
            }
        }
        main.post(loop)
    }

    private fun send(payload: JSONObject) {
        val sid = sessionId ?: return
        val token = deviceToken ?: return
        request(JSONObject().put("action", "send").put("session_id", sid).put("role", "device").put("token", token).put("payload", payload))
    }

    private fun requestCamera() {
        if (!cameraRequested && !prefs.getBoolean("camera_request_pending", false)) { show("আগে iPhone থেকে ক্যামেরা দেখার অনুরোধ আসতে হবে। iPhone-এ “ক্যামেরা দেখতে চাই” চাপুন।"); return }
        if (!hasCamera()) { cameraPermission.launch(Manifest.permission.CAMERA); return }
        cameraRequested = false
        prefs.edit().putBoolean("camera_request_pending", false).commit()
        polling = false
        main.removeCallbacksAndMessages(null)
        prefs.edit().putBoolean("camera_session_active", true).apply()
        val intent = android.content.Intent(this, CameraSessionService::class.java).setAction(CameraSessionService.ACTION_START)
        try {
            ContextCompat.startForegroundService(this, intent)
            show("ক্যামেরা সেশন চালু হচ্ছে। নোটিফিকেশন থেকে যেকোনো সময় বন্ধ করতে পারবেন।")
        } catch (e: Exception) {
            prefs.edit().putBoolean("camera_session_active", false).apply()
            show("ক্যামেরা সেশন চালু হয়নি: " + (e.message ?: "সিস্টেম সীমাবদ্ধতা"))
        }
        refreshButtons()
    }

    private fun stopForegroundCamera() {
        val intent = android.content.Intent(this, CameraSessionService::class.java).setAction(CameraSessionService.ACTION_STOP)
        startService(intent)
        prefs.edit().putBoolean("camera_session_active", false).apply()
        show("আপনি ক্যামেরা সেশন বন্ধ করেছেন।")
        refreshButtons()
        if (!polling) beginPolling()
    }

    private fun startCamera() {
        if (peer != null || stopping.get()) return
        cameraRequested = false
        recordCameraStage("ক্যামেরা চালুর প্রস্তুতি")
        show("ক্যামেরা প্রস্তুত করা হচ্ছে…")
        refreshButtons()
        try {
            recordCameraStage("WebRTC initialize")
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions())
            recordCameraStage("EGL create")
            egl = EglBase.create()
            val context = egl!!.eglBaseContext
            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(context, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(context))
                .createPeerConnectionFactory()
            recordCameraStage("Camera1 camera list")
            val enumerator = Camera1Enumerator(false)
            val names = enumerator.deviceNames
            val selected = names.firstOrNull { enumerator.isBackFacing(it) } ?: names.firstOrNull()
                ?: error("ফোনে ক্যামেরা পাওয়া যায়নি")
            recordCameraStage("Camera selected: " + selected)
            capturer = enumerator.createCapturer(selected, null) as? CameraVideoCapturer
                ?: error("ক্যামেরা প্রস্তুত করা যায়নি")
            recordCameraStage("Capturer created")
            texture = SurfaceTextureHelper.create("RSCompanionCamera", context)
            source = factory!!.createVideoSource(false)
            recordCameraStage("Camera initialize")
            capturer!!.initialize(texture, this, source!!.capturerObserver)
            recordCameraStage("Camera startCapture")
            capturer!!.startCapture(640, 480, 15)
            recordCameraStage("Video track create")
            track = factory!!.createVideoTrack("rs-camera-track", source)
            val config = PeerConnection.RTCConfiguration(listOf(
                PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
            ))
            recordCameraStage("PeerConnection create")
            peer = factory!!.createPeerConnection(config, object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) { show("ভিডিও সংযোগ: $state") }
                override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
                override fun onIceCandidate(candidate: IceCandidate) {
                    worker.execute { try { send(JSONObject().put("type", "ice").put("candidate",
                        JSONObject().put("sdpMid", candidate.sdpMid).put("sdpMLineIndex", candidate.sdpMLineIndex).put("candidate", candidate.sdp))) }
                    catch (e: Exception) { show("নেটওয়ার্ক সমস্যা: ${e.message}") } }
                }
                override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) {}
                override fun onAddStream(stream: MediaStream) {}
                override fun onRemoveStream(stream: MediaStream) {}
                override fun onDataChannel(channel: DataChannel) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {}
            }) ?: error("ভিডিও সংযোগ তৈরি হয়নি")
            recordCameraStage("Video track add")
            peer!!.addTrack(track, listOf("rs-camera-stream"))
            recordCameraStage("Create WebRTC offer")
            peer!!.createOffer(object : SdpObserver {
                override fun onCreateSuccess(description: SessionDescription) {
                    peer?.setLocalDescription(object : SdpObserver {
                        override fun onSetSuccess() {
                            recordCameraStage("Local SDP set; sending offer")
                            worker.execute { try { send(JSONObject().put("type", "offer").put("sdp",
                                JSONObject().put("type", description.type.canonicalForm()).put("sdp", description.description)))
                                prefs.edit().remove("last_camera_stage").apply()
                            } catch (e: Exception) {
                                recordCameraStage("Offer send failed: " + e.message)
                                show("ভিডিও অনুরোধ পাঠানো যায়নি: " + e.message)
                            } }
                        }
                        override fun onSetFailure(error: String) { show("ভিডিও সেট করা যায়নি: $error") }
                        override fun onCreateSuccess(d: SessionDescription) {}
                        override fun onCreateFailure(error: String) { show("ভিডিও তৈরি হয়নি: $error") }
                    }, description)
                }
                override fun onSetSuccess() {}
                override fun onCreateFailure(error: String) { show("ভিডিও Offer তৈরি হয়নি: $error") }
                override fun onSetFailure(error: String) { show("ভিডিও Offer সেট হয়নি: $error") }
            }, MediaConstraints())
            show("ক্যামেরা চালু হয়েছে। iPhone-এ ভিডিও সংযোগের অপেক্ষা…")
            refreshButtons()
        } catch (e: Throwable) {
            recordCameraStage("Startup error: " + e.javaClass.simpleName + ": " + (e.message ?: "অজানা সমস্যা"))
            stopCamera("ক্যামেরা চালু হয়নি: " + e.javaClass.simpleName + ": " + (e.message ?: "অজানা সমস্যা"))
        }
    }

    private fun addRemoteIce(candidate: IceCandidate) {
        val current = peer ?: return
        if (current.remoteDescription == null) {
            synchronized(pendingIce) { pendingIce.add(candidate) }
        } else current.addIceCandidate(candidate)
    }

    private fun setAnswer(sdp: JSONObject) {
        if (sdp.optString("type") != "answer") return
        peer?.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                synchronized(pendingIce) {
                    pendingIce.forEach { peer?.addIceCandidate(it) }
                    pendingIce.clear()
                }
                show("iPhone-এর সঙ্গে ভিডিও সংযোগ স্থাপন হচ্ছে…")
            }
            override fun onSetFailure(error: String) { show("iPhone-এর উত্তর গ্রহণ হয়নি: $error") }
            override fun onCreateSuccess(d: SessionDescription) {}
            override fun onCreateFailure(error: String) {}
        }, SessionDescription(SessionDescription.Type.ANSWER, sdp.optString("sdp")))
    }

    private fun stopCamera(message: String) {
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
        show(message)
        refreshButtons()
    }

    override fun onDestroy() {
        polling = false
        main.removeCallbacksAndMessages(null)
        stopCamera("অ্যাপ বন্ধ হয়েছে।")
        status = null; code = null; start = null; stop = null
        worker.shutdown()
        super.onDestroy()
    }
}
