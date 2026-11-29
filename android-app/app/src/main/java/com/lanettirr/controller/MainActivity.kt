package com.lanettirr.controller

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val prefs by lazy { getSharedPreferences("lanettirr_ctrl", Context.MODE_PRIVATE) }
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var dashboardScroll: View
    private lateinit var webViewContainer: View
    private lateinit var configWebView: WebView
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var linksContainer: LinearLayout
    private lateinit var editPort: EditText

    private val pollRunnable = object : Runnable {
        override fun run() {
            checkHealth()
            mainHandler.postDelayed(this, 2000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        dashboardScroll = findViewById(R.id.dashboardScroll)
        webViewContainer = findViewById(R.id.webViewContainer)
        configWebView = findViewById(R.id.configWebView)
        statusDot = findViewById(R.id.statusDot)
        statusText = findViewById(R.id.statusText)
        logText = findViewById(R.id.logText)
        linksContainer = findViewById(R.id.linksContainer)
        editPort = findViewById(R.id.editPort)

        editPort.setText(getPort().toString())
        setupWebView()
        renderLinks()
        requestNotificationPermissionIfNeeded()

        findViewById<MaterialButton>(R.id.btnStart).setOnClickListener { startEmbeddedServer() }
        findViewById<MaterialButton>(R.id.btnStop).setOnClickListener { stopEmbeddedServer() }
        findViewById<MaterialButton>(R.id.btnRefresh).setOnClickListener { checkHealth() }
        findViewById<MaterialButton>(R.id.btnOpenConfig).setOnClickListener { openConfigPanel() }
        findViewById<MaterialButton>(R.id.btnCloseConfig).setOnClickListener { closeConfigPanel() }

        findViewById<MaterialButton>(R.id.btnSavePort).setOnClickListener {
            val parsed = editPort.text.toString().trim().toIntOrNull()
            if (parsed == null || parsed !in 1..65535) {
                toast(getString(R.string.port_invalid))
                return@setOnClickListener
            }
            prefs.edit().putInt("port", parsed).apply()
            renderLinks()
            checkHealth()
            toast(getString(R.string.port_saved, parsed))
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webViewContainer.visibility == View.VISIBLE) {
                    if (configWebView.canGoBack()) {
                        configWebView.goBack()
                    } else {
                        closeConfigPanel()
                    }
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        mainHandler.post(pollRunnable)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(pollRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
            }
        }
    }

    private fun getPort(): Int = prefs.getInt("port", 17410)

    private fun startEmbeddedServer() {
        statusDot.setBackgroundColor(Color.parseColor("#F59E0B"))
        statusText.text = getString(R.string.status_starting)
        val intent = Intent(this, LanettirrNodeService::class.java).apply {
            action = LanettirrNodeService.ACTION_START
            putExtra(LanettirrNodeService.EXTRA_PORT, getPort())
        }
        ContextCompat.startForegroundService(this, intent)
        mainHandler.postDelayed({ checkHealth() }, 1000L)
    }

    private fun stopEmbeddedServer() {
        val intent = Intent(this, LanettirrNodeService::class.java).apply {
            action = LanettirrNodeService.ACTION_STOP
        }
        startService(intent)
        statusDot.setBackgroundColor(Color.parseColor("#EF4444"))
        statusText.text = getString(R.string.status_offline)
    }

    private fun readTail(file: File, maxLines: Int = 8): List<String> {
        return try {
            if (!file.exists()) emptyList()
            else file.readLines().takeLast(maxLines)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun checkHealth() {
        val port = getPort()
        executor.execute {
            val online = try {
                val conn = (URL("http://127.0.0.1:$port/health").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 1000
                    readTimeout = 1000
                    requestMethod = "GET"
                }
                val code = conn.responseCode
                conn.disconnect()
                code in 200..299
            } catch (_: Exception) {
                false
            }

            val svcState = try {
                val f = File(filesDir, "service-state.txt")
                if (f.exists()) f.readText().trim() else ""
            } catch (_: Exception) {
                ""
            }

            val logs = (readTail(File(filesDir, "service.log"), 6) +
                readTail(File(filesDir, "lanettirr/.runtime/logs/android-node.log"), 6))
                .joinToString("\n")

            mainHandler.post {
                logText.text = logs.ifBlank { getString(R.string.logs_empty) }
                if (online) {
                    statusDot.setBackgroundColor(Color.parseColor("#22C55E"))
                    statusText.text = getString(R.string.status_online, port)
                } else if (svcState == "EXTRACTING") {
                    statusDot.setBackgroundColor(Color.parseColor("#F59E0B"))
                    statusText.text = getString(R.string.status_extracting)
                } else if (svcState == "STARTING_CSHOST") {
                    statusDot.setBackgroundColor(Color.parseColor("#F59E0B"))
                    statusText.text = getString(R.string.status_starting_cshost)
                } else if (svcState == "STARTING_NODE") {
                    statusDot.setBackgroundColor(Color.parseColor("#F59E0B"))
                    statusText.text = getString(R.string.status_starting_node)
                } else if (svcState.startsWith("ERROR:")) {
                    statusDot.setBackgroundColor(Color.parseColor("#EF4444"))
                    statusText.text = svcState.removePrefix("ERROR:")
                } else {
                    statusDot.setBackgroundColor(Color.parseColor("#EF4444"))
                    statusText.text = getString(R.string.status_offline)
                }
            }
        }
    }

    private fun renderLinks() {
        linksContainer.removeAllViews()
        val port = getPort()
        val items = listOf(
            getString(R.string.link_nuvio) to "http://127.0.0.1:$port/saved/nuvio-repo/manifest.json",
            getString(R.string.link_badges) to "http://127.0.0.1:$port/badges.json",
            getString(R.string.link_stremio) to "http://127.0.0.1:$port/saved/manifest.json",
            getString(R.string.link_cs3) to "http://127.0.0.1:$port/saved/cs3/repo.json"
        )
        val inflater = LayoutInflater.from(this)
        for ((title, url) in items) {
            val row = inflater.inflate(android.R.layout.simple_list_item_2, linksContainer, false)
            row.findViewById<TextView>(android.R.id.text1).apply {
                text = title
                setTextColor(Color.parseColor("#F8FAFC"))
                textSize = 14f
            }
            row.findViewById<TextView>(android.R.id.text2).apply {
                text = url
                setTextColor(Color.parseColor("#38BDF8"))
                textSize = 12f
            }
            row.setOnClickListener { copyToClipboard(title, url) }
            linksContainer.addView(row)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        configWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
        }
        configWebView.webViewClient = WebViewClient()
        configWebView.webChromeClient = WebChromeClient()
    }

    private fun openConfigPanel() {
        val url = "http://127.0.0.1:${getPort()}/configure"
        configWebView.loadUrl(url)
        dashboardScroll.visibility = View.GONE
        webViewContainer.visibility = View.VISIBLE
    }

    private fun closeConfigPanel() {
        webViewContainer.visibility = View.GONE
        dashboardScroll.visibility = View.VISIBLE
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        toast(getString(R.string.copied_toast, label))
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
