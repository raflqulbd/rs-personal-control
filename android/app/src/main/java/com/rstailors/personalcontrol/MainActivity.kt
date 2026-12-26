package com.rstailors.personalcontrol

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import org.json.JSONObject
import org.webrtc.Camera1Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
 private lateinit var status: TextView
 private lateinit var cameraState: TextView
 private lateinit var micState: TextView
 private lateinit var locationState: TextView
 private lateinit var codeState: TextView
 private lateinit var startCameraButton: Button
 private lateinit var stopCameraButton: Button
 private val worker = Executors.newSingleThreadExecutor()
 private val handler = Handler(Looper.getMainLooper())
 private val prefs by lazy { getSharedPreferences("rs_control", MODE_PRIVATE) }
 private val apiUrl = "https://xgvwsrvitzbpdzmoovda.supabase.co/functions/v1/rs-control-signal"
 private val publishableKey = "sb_publishable_qE8IKfUUUc8slit20lLL_Q_Vee_Qcvq"
 private var lastSignalId = 0L
 private var polling = false
 private var cameraRequested = false
 private var startAfterCameraPermission = false
 private var egl: EglBase? = null
 private var factory: PeerConnectionFactory? = null
 private var capturer: CameraVideoCapturer? = null
 private var textureHelper: SurfaceTextureHelper? = null
 private var videoSource: VideoSource? = null
 private var videoTrack: VideoTrack? = null
 private var peer: PeerConnection? = null
 private val pendingIce = mutableListOf<IceCandidate>()
 private fun recordCameraStage(stage: String) { prefs.edit().putString("last_camera_stage", stage).commit() }

 private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
  refreshStates()
  if (granted && startAfterCameraPermission) { startAfterCameraPermission = false; startCameraStream() }
  else if (granted) status.text = "ক্যামেরার অনুমতি দেওয়া আছে। আপনি চাইলে iPhone-এর অনুরোধের পর Start Camera চাপুন।"
  else { startAfterCameraPermission = false; status.text = "ক্যামেরার অনুমতি দেওয়া হয়নি। ভিডিও পাঠানো বন্ধ আছে।" }
 }
 private val locationRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshStates() }

 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  installCrashRecorder()
  val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(28,42,28,28); setBackgroundColor(0xFF0B1220.toInt()) }
  fun text(value:String,size:Float,color:Int)=TextView(this).apply { text=value; textSize=size; setTextColor(color); setPadding(0,10,0,10) }
  fun button(value:String,action:()->Unit)=Button(this).apply { text=value; setOnClickListener{action()}; layoutParams=LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT).apply{topMargin=7} }
  root.addView(text("RS Companion",26f,0xFFFFFFFF.toInt()))
  root.addView(text("Samsung Galaxy A01 · নিরাপদ সংযোগ",16f,0xFFB8C8DC.toInt()))
  status=text("আপনার অনুমতি ও নিয়ন্ত্রণে সংযোগ হবে।",13f,0xFF8FC4FF.toInt()); root.addView(status)
  cameraState=text("",14f,0xFFFFFFFF.toInt()); root.addView(cameraState)
  micState=text("",14f,0xFFFFFFFF.toInt()); root.addView(micState)
  locationState=text("",14f,0xFFFFFFFF.toInt()); root.addView(locationState)
  root.addView(text("iPhone-এ এই কোডটি লিখুন:",14f,0xFFFFFFFF.toInt()))
  codeState=text("সংযোগ কোড তৈরি হচ্ছে…",25f,0xFF8DF0C2.toInt()); root.addView(codeState)
  root.addView(button("নতুন সংযোগ কোড তৈরি করুন"){createPairingCode(true)})
  root.addView(button("শুধু ক্যামেরার অনুমতি দিন"){cameraPermission.launch(Manifest.permission.CAMERA)})
  root.addView(button("লোকেশনের অনুমতি দিন"){locationRequest.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION))})
  root.addView(button("অনুমতির অবস্থা আবার দেখুন"){refreshStates()})
  startCameraButton=button("ক্যামেরা চালু করে iPhone-এ পাঠান"){requestCameraStart()}
  startCameraButton.isEnabled=false
  root.addView(startCameraButton)
  stopCameraButton=button("ক্যামেরা বন্ধ করুন"){stopCameraStream("আপনি ক্যামেরা বন্ধ করেছেন।")}
  stopCameraButton.isEnabled=false
  root.addView(stopCameraButton)
  root.addView(text("নিরাপত্তা: iPhone থেকে অনুরোধ এলেও আপনার এই বাটনে চাপ ও Android ক্যামেরা অনুমতি ছাড়া ক্যামেরা চালু হবে না। চালু থাকলে এই অ্যাপ খোলা রাখুন।",12f,0xFFF2D9A2.toInt()))
  setContentView(root); refreshStates()
  prefs.getString("last_java_crash", null)?.let { crash ->
   status.text = "আগেরবারের ত্রুটি: " + crash.take(500)
  }
  prefs.getString("last_camera_stage", null)?.let { stage ->
   status.text = "আগেরবার ক্যামেরা চালুর সময় অ্যাপ বন্ধ হয়েছিল। শেষ ধাপ: $stage"
  }
  val savedSession=prefs.getString("session_id",null)
  val savedToken=prefs.getString("device_token",null)
  if(savedSession!=null && savedToken!=null){
   codeState.text="আগের সংযোগ সংরক্ষিত"
   status.text="আগের iPhone সংযোগ পুনরায় চালু হচ্ছে…"
   startPolling()
  } else createPairingCode()
  prefs.getString("last_camera_stage", null)?.let { stage ->
   status.text = "আগেরবার ক্যামেরা চালুর সময় অ্যাপ বন্ধ হয়েছিল। শেষ ধাপ: $stage"
  }
 }
 private fun installCrashRecorder() {
  val previous = Thread.getDefaultUncaughtExceptionHandler()
  Thread.setDefaultUncaughtExceptionHandler { thread, error ->
   val details = buildString {
    append(error.javaClass.name)
    append(": ")
    append(error.message ?: "no message")
    append("\\nThread: ")
    append(thread.name)
    append("\\n")
    append(android.util.Log.getStackTraceString(error))
   }
   getSharedPreferences("rs_control", MODE_PRIVATE).edit()
    .putString("last_java_crash", details.take(4000))
    .apply()
   previous?.uncaughtException(thread, error)
  }
 }
 private fun granted(permission:String)=ContextCompat.checkSelfPermission(this,permission)==PackageManager.PERMISSION_GRANTED
 private fun refreshStates(){
  cameraState.text="ক্যামেরা: "+if(granted(Manifest.permission.CAMERA))"অনুমতি দেওয়া আছে" else "অনুমতি দেওয়া হয়নি"
  micState.text="মাইক্রোফোন: "+if(granted(Manifest.permission.RECORD_AUDIO))"অনুমতি দেওয়া আছে" else "অনুমতি দেওয়া হয়নি"
  val loc=granted(Manifest.permission.ACCESS_FINE_LOCATION)||granted(Manifest.permission.ACCESS_COARSE_LOCATION)
  locationState.text="লোকেশন: "+if(loc)"অনুমতি দেওয়া আছে" else "অনুমতি দেওয়া হয়নি"
 }
 private fun post(body:JSONObject):JSONObject{
  val c=URL(apiUrl).openConnection() as HttpURLConnection
  c.requestMethod="POST"; c.connectTimeout=15000; c.readTimeout=15000; c.doOutput=true
  c.setRequestProperty("apikey",publishableKey); c.setRequestProperty("Content-Type","application/json")
  c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}
  val stream=if(c.responseCode in 200..299)c.inputStream else c.errorStream
  val response=stream.bufferedReader().use{it.readText()}; c.disconnect()
  val j=JSONObject(response); if(j.has("error"))throw IllegalStateException(j.getString("error")); return j
 }
 private fun createPairingCode(forceNew:Boolean=false){
  if(forceNew){
   polling=false
   handler.removeCallbacksAndMessages(null)
   prefs.edit().remove("session_id").remove("device_token").apply()
  }
  status.text="নিরাপদ সংযোগ কোড তৈরি করা হচ্ছে…"
  worker.execute{
   try{
    val r=post(JSONObject().put("action","create-device"))
    prefs.edit().putString("session_id",r.getString("session_id")).putString("device_token",r.getString("device_token")).apply()
    lastSignalId=0L
    runOnUiThread{codeState.text=r.getString("pairing_code");status.text="কোড তৈরি হয়েছে। iPhone-এ ৩ মিনিটের মধ্যে লিখুন।"}
    startPolling()
   }catch(e:Exception){runOnUiThread{status.text="কোড তৈরি হয়নি: ${e.message ?: "নেটওয়ার্ক সমস্যা"}"}}
  }
 }
 private fun startPolling(){
  if(polling)return
  polling=true
  val task=object:Runnable{
   override fun run(){
    if(!polling)return
    if(isFinishing){polling=false;return}
    val session=prefs.getString("session_id",null); val token=prefs.getString("device_token",null)
    if(session!=null&&token!=null)worker.execute{
     try{
      val r=post(JSONObject().put("action","poll").put("session_id",session).put("role","device").put("token",token).put("after_id",lastSignalId))
      val signals=r.optJSONArray("signals")
      if(signals!=null)for(i in 0 until signals.length()){
       val s=signals.getJSONObject(i);lastSignalId=maxOf(lastSignalId,s.getLong("id"))
       val payload=s.optJSONObject("payload") ?: continue
       when(payload.optString("type")){
        "ping" -> { sendSignal(JSONObject().put("type","pong").put("message","Samsung Galaxy A01 connected")); runOnUiThread{status.text="iPhone-এর সঙ্গে সংযোগ পরীক্ষা সফল হয়েছে।"} }
        "camera_request" -> runOnUiThread{
         cameraRequested=true
         startCameraButton.isEnabled=true
         status.text="iPhone ক্যামেরা দেখতে চায়। আপনি চাইলে নিচের বাটনে চাপুন।"
        }
        "answer" -> {
         val sdp=payload.optJSONObject("sdp")
         if(sdp!=null)runOnUiThread{setRemoteAnswer(sdp)}
        }
        "ice" -> {
         val c=payload.optJSONObject("candidate")
         if(c!=null){
          val candidate=IceCandidate(c.optString("sdpMid"),c.optInt("sdpMLineIndex"),c.optString("candidate"))
          runOnUiThread{addRemoteIce(candidate)}
         }
        }
       }
      }
     }catch(e:Exception){
      val message=e.message ?: "অপেক্ষা করছে"
      if(message.contains("Session expired or revoked",true)){
       prefs.edit().remove("session_id").remove("device_token").apply()
       polling=false
       runOnUiThread{if(!isFinishing)createPairingCode()}
      } else runOnUiThread{if(!isFinishing)status.text="সংযোগ পরীক্ষা: $message"}
     }
    }
    handler.postDelayed(this,1500)
   }
  }
  handler.post(task)
 }
 private fun sendSignal(payload:JSONObject){
  val session=prefs.getString("session_id",null) ?: return
  val token=prefs.getString("device_token",null) ?: return
  post(JSONObject().put("action","send").put("session_id",session).put("role","device").put("token",token).put("payload",payload))
 }
 private fun requestCameraStart(){
  if(!cameraRequested){status.text="আগে iPhone থেকে ক্যামেরা দেখার অনুরোধ আসতে হবে।";return}
  if(!granted(Manifest.permission.CAMERA)){startAfterCameraPermission=true;cameraPermission.launch(Manifest.permission.CAMERA);return}
  startCameraStream()
 }
 private fun startCameraStream(){
  if(peer!=null)return
  recordCameraStage("ক্যামেরা সংযোগ শুরু")
  startCameraButton.isEnabled=false
  status.text="ক্যামেরা সংযোগ তৈরি হচ্ছে…"
  try{
   PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions())
   recordCameraStage("EGL তৈরি")
   egl=EglBase.create()
   val e=egl!!
   factory=PeerConnectionFactory.builder()
    .setVideoEncoderFactory(DefaultVideoEncoderFactory(e.eglBaseContext,true,true))
    .setVideoDecoderFactory(DefaultVideoDecoderFactory(e.eglBaseContext))
    .createPeerConnectionFactory()
   recordCameraStage("Camera1 ক্যামেরা তালিকা পড়া")
   val enumerator=Camera1Enumerator(true) // Galaxy A01-এ Camera2 HAL ক্র্যাশ এড়াতে Camera1 ব্যবহার
   val cameraName=enumerator.deviceNames.firstOrNull{enumerator.isFrontFacing(it)}
    ?: enumerator.deviceNames.firstOrNull{enumerator.isBackFacing(it)}
    ?: throw IllegalStateException("ক্যামেরা পাওয়া যায়নি")
   recordCameraStage("ক্যামেরা capturer তৈরি")
   capturer=enumerator.createCapturer(cameraName,null) as? CameraVideoCapturer
    ?: throw IllegalStateException("ক্যামেরা চালু করা যায়নি")
   recordCameraStage("Texture helper তৈরি")
   textureHelper=SurfaceTextureHelper.create("RSCameraThread",e.eglBaseContext)
   videoSource=factory!!.createVideoSource(false)
   recordCameraStage("ক্যামেরা initialize")
   capturer!!.initialize(textureHelper, this, videoSource!!.capturerObserver)
   recordCameraStage("ক্যামেরা startCapture")
   capturer!!.startCapture(640,480,15)
   recordCameraStage("ভিডিও ট্র্যাক তৈরি")
   videoTrack=factory!!.createVideoTrack("rs-camera-track",videoSource)
   val config=PeerConnection.RTCConfiguration(listOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()))
   peer=factory!!.createPeerConnection(config,object:PeerConnection.Observer{
    override fun onSignalingChange(state:PeerConnection.SignalingState) {}
    override fun onIceConnectionChange(state:PeerConnection.IceConnectionState){runOnUiThread{status.text="ভিডিও সংযোগ: $state"}}
    override fun onIceConnectionReceivingChange(receiving:Boolean) {}
    override fun onIceGatheringChange(state:PeerConnection.IceGatheringState) {}
    override fun onIceCandidate(candidate:IceCandidate){
     worker.execute{try{sendSignal(JSONObject().put("type","ice").put("candidate",JSONObject().put("sdpMid",candidate.sdpMid).put("sdpMLineIndex",candidate.sdpMLineIndex).put("candidate",candidate.sdp)))}catch(e:Exception){runOnUiThread{status.text="ICE পাঠানো যায়নি: ${e.message}"}}}
    }
    override fun onIceCandidatesRemoved(candidates:Array<IceCandidate>) {}
    override fun onAddStream(stream:org.webrtc.MediaStream) {}
    override fun onRemoveStream(stream:org.webrtc.MediaStream) {}
    override fun onDataChannel(channel:org.webrtc.DataChannel) {}
    override fun onRenegotiationNeeded() {}
    override fun onAddTrack(receiver:org.webrtc.RtpReceiver, streams:Array<out org.webrtc.MediaStream>) {}
   }) ?: throw IllegalStateException("ভিডিও পিয়ার তৈরি হয়নি")
   peer!!.addTrack(videoTrack, listOf("rs-camera-stream"))
   peer!!.createOffer(object:SdpObserver{
    override fun onCreateSuccess(desc:SessionDescription){
     peer?.setLocalDescription(object:SdpObserver{
      override fun onCreateSuccess(d:SessionDescription){
       worker.execute{try{sendSignal(JSONObject().put("type","offer").put("sdp",JSONObject().put("type",d.type.canonicalForm()).put("sdp",d.description)))}catch(e:Exception){runOnUiThread{status.text="Offer পাঠানো যায়নি: ${e.message}"}}}
      }
      override fun onSetSuccess(){ }
      override fun onCreateFailure(error:String){runOnUiThread{status.text="SDP তৈরি হয়নি: $error"}}
      override fun onSetFailure(error:String){runOnUiThread{status.text="SDP সেট হয়নি: $error"}}
     },desc)
    }
    override fun onSetSuccess(){}
    override fun onCreateFailure(error:String){runOnUiThread{status.text="ভিডিও Offer তৈরি হয়নি: $error";stopCameraStream("ক্যামেরা চালু করা যায়নি।")}}
    override fun onSetFailure(error:String){}
   },MediaConstraints())
   prefs.edit().remove("last_camera_stage").commit()
   stopCameraButton.isEnabled=true
   status.text="ক্যামেরা চালু। iPhone-এ ভিডিও সংযোগের অপেক্ষা…"
  }catch(e:Throwable){
   recordCameraStage("ত্রুটি: ${e.javaClass.simpleName}: ${e.message ?: "বিস্তারিত নেই"}")
   stopCameraStream("ক্যামেরা চালু হয়নি: ${e.javaClass.simpleName}: ${e.message ?: "অজানা সমস্যা"}")
  }
 }
 private fun setRemoteAnswer(sdp:JSONObject){
  val type=if(sdp.optString("type")=="answer")SessionDescription.Type.ANSWER else return
  val description=SessionDescription(type,sdp.optString("sdp"))
  peer?.setRemoteDescription(object:SdpObserver{
   override fun onSetSuccess(){
    synchronized(pendingIce){pendingIce.forEach{peer?.addIceCandidate(it)};pendingIce.clear()}
    runOnUiThread{status.text="iPhone-এর সঙ্গে ভিডিও সংযোগ স্থাপন হচ্ছে…"}
   }
   override fun onSetFailure(error:String){runOnUiThread{status.text="উত্তর গ্রহণ হয়নি: $error"}}
   override fun onCreateSuccess(d:SessionDescription){}
   override fun onCreateFailure(error:String){}
  },description)
 }
 private fun addRemoteIce(candidate:IceCandidate){
  val p=peer ?: return
  if(p.remoteDescription==null)synchronized(pendingIce){pendingIce.add(candidate)} else p.addIceCandidate(candidate)
 }
 private fun stopCameraStream(message:String){
  try{capturer?.stopCapture()}catch(_:Exception){}
  try{capturer?.dispose()}catch(_:Exception){}
  capturer=null
  peer?.close();peer?.dispose();peer=null
  videoTrack?.dispose();videoTrack=null
  videoSource?.dispose();videoSource=null
  textureHelper?.dispose();textureHelper=null
  factory?.dispose();factory=null
  egl?.release();egl=null
  synchronized(pendingIce){pendingIce.clear()}
  runOnUiThread{
   stopCameraButton.isEnabled=false
   startCameraButton.isEnabled=cameraRequested
   status.text=message
  }
 }
 override fun onDestroy(){
  handler.removeCallbacksAndMessages(null)
  stopCameraStream("অ্যাপ বন্ধ হয়েছে।")
  worker.shutdown()
  super.onDestroy()
 }
}
