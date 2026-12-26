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
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
 private lateinit var status: TextView
 private lateinit var cameraState: TextView
 private lateinit var micState: TextView
 private lateinit var locationState: TextView
 private lateinit var codeState: TextView
 private val worker = Executors.newSingleThreadExecutor()
 private val handler = Handler(Looper.getMainLooper())
 private val prefs by lazy { getSharedPreferences("rs_control", MODE_PRIVATE) }
 private val apiUrl = "https://xgvwsrvitzbpdzmoovda.supabase.co/functions/v1/rs-control-signal"
 private val publishableKey = "sb_publishable_qE8IKfUUUc8slit20lLL_Q_Vee_Qcvq"
 private var lastSignalId = 0L
 private var polling = false
 private val cameraMicRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshStates() }
 private val locationRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshStates() }

 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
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
  root.addView(button("নতুন সংযোগ কোড তৈরি করুন"){createPairingCode()})
  root.addView(button("ক্যামেরা ও মাইক্রোফোনের অনুমতি দিন"){cameraMicRequest.launch(arrayOf(Manifest.permission.CAMERA,Manifest.permission.RECORD_AUDIO))})
  root.addView(button("লোকেশনের অনুমতি দিন"){locationRequest.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION))})
  root.addView(button("অনুমতির অবস্থা আবার দেখুন"){refreshStates()})
  root.addView(text("নিরাপত্তা: কোড ৩ মিনিটের জন্য কার্যকর এবং একবারই ব্যবহার করা যাবে। এই সংস্করণে সংযোগ পরীক্ষা আছে; লাইভ ক্যামেরা, অডিও বা স্ক্রিন শেয়ারিং এখনো চালু হয়নি।",12f,0xFFF2D9A2.toInt()))
  setContentView(root); refreshStates(); createPairingCode()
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
 private fun createPairingCode(){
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
    if(isFinishing){polling=false;return}
    val session=prefs.getString("session_id",null); val token=prefs.getString("device_token",null)
    if(session!=null&&token!=null)worker.execute{
     try{
      val r=post(JSONObject().put("action","poll").put("session_id",session).put("role","device").put("token",token).put("after_id",lastSignalId))
      val signals=r.optJSONArray("signals")
      if(signals!=null)for(i in 0 until signals.length()){
       val s=signals.getJSONObject(i);lastSignalId=maxOf(lastSignalId,s.getLong("id"))
       if(s.optJSONObject("payload")?.optString("type")=="ping"){
        post(JSONObject().put("action","send").put("session_id",session).put("role","device").put("token",token).put("payload",JSONObject().put("type","pong").put("message","Samsung Galaxy A01 connected")))
        runOnUiThread{status.text="iPhone-এর সঙ্গে সংযোগ পরীক্ষা সফল হয়েছে।"}
       }
      }
     }catch(_:Exception){}
    }
    handler.postDelayed(this,3000)
   }
  }
  handler.post(task)
 }
 override fun onDestroy(){handler.removeCallbacksAndMessages(null);worker.shutdown();super.onDestroy()}
}