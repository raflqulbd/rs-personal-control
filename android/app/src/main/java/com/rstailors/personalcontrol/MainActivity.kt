package com.rstailors.personalcontrol

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private lateinit var status: TextView
    private lateinit var cameraState: TextView
    private lateinit var micState: TextView
    private lateinit var locationState: TextView

    private val cameraMicRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshStates() }

    private val locationRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshStates() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 42, 28, 28)
            setBackgroundColor(0xFF0B1220.toInt())
        }
        fun text(value: String, size: Float, color: Int): TextView =
            TextView(this).apply {
                text = value; textSize = size; setTextColor(color)
                setPadding(0, 12, 0, 12)
            }
        fun button(value: String, action: () -> Unit) =
            Button(this).apply {
                text = value; setOnClickListener { action() }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = 8 }
            }

        root.addView(text("RS Companion", 26f, 0xFFFFFFFF.toInt()))
        root.addView(text("Redmi Note 7 Pro-এর অনুমতি ও সংযোগ প্রস্তুতি", 15f, 0xFFB8C8DC.toInt()))
        status = text("এই অ্যাপ শুধু আপনার স্পষ্ট অনুমতিতে কাজ করবে।", 13f, 0xFF8FC4FF.toInt())
        root.addView(status)
        cameraState = text("", 14f, 0xFFFFFFFF.toInt()); root.addView(cameraState)
        micState = text("", 14f, 0xFFFFFFFF.toInt()); root.addView(micState)
        locationState = text("", 14f, 0xFFFFFFFF.toInt()); root.addView(locationState)
        root.addView(button("ক্যামেরা ও মাইক্রোফোনের অনুমতি দিন") {
            cameraMicRequest.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        })
        root.addView(button("লোকেশনের অনুমতি দিন") {
            locationRequest.launch(arrayOf(
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION
            ))
        })
        root.addView(button("অনুমতির অবস্থা আবার দেখুন") { refreshStates() })
        root.addView(text(
            "নিরাপত্তা: কোনো অনুমতি গোপনে নেওয়া হয় না। এই প্রাথমিক সংস্করণ অনুমতি যাচাই করে; দূর থেকে লাইভ ক্যামেরা/অডিও/স্ক্রিন দেখা এখনো সংযুক্ত হয়নি।",
            12f, 0xFFF2D9A2.toInt()
        ))
        setContentView(root)
        refreshStates()
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun refreshStates() {
        cameraState.text = "ক্যামেরা: " + if (granted(Manifest.permission.CAMERA)) "অনুমতি দেওয়া আছে" else "অনুমতি দেওয়া হয়নি"
        micState.text = "মাইক্রোফোন: " + if (granted(Manifest.permission.RECORD_AUDIO)) "অনুমতি দেওয়া আছে" else "অনুমতি দেওয়া হয়নি"
        val loc = granted(Manifest.permission.ACCESS_FINE_LOCATION) ||
            granted(Manifest.permission.ACCESS_COARSE_LOCATION)
        locationState.text = "লোকেশন: " + if (loc) "অনুমতি দেওয়া আছে" else "অনুমতি দেওয়া হয়নি"
        status.text = "অনুমতি আপনার নিয়ন্ত্রণে — প্রয়োজন হলে পরে Settings থেকে বন্ধ করতে পারবেন।"
    }
}
