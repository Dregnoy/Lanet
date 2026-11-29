package com.lanettirr.controller

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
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
import com.google.android.material.button.MaterialButton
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
    private lateinit var linksContainer: LinearLayout
    private lateinit var editPort: EditText

    private val pollRunnable = object : Runnable {
        override fun run() {
            checkHealth()
            mainHandler.postDelayed(this, 5000L)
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
        linksContainer = findViewById(R.id.linksContainer)
        editPort = findViewById(R.id.editPort)

        editPort.setText(getPort().toString())
        setupWebView()
        renderLinks()

        findViewById<MaterialButton>(R.id.btnStart).setOnClickListener { sendTermuxAction(TermuxBridge.Action.START) }
        findViewById<MaterialButton>(R.id.btnStop).setOnClickListener { sendTermuxAction(TermuxBridge.Action.STOP) }
        findViewById<MaterialButton>(R.id.btnUpdate).setOnClickListener { sendTermuxAction(TermuxBridge.Action.UPDATE) }
        findViewById<MaterialButton>(R.id.btnRefresh).setOnClickListener { checkHealth() }

        findViewById<MaterialButton>(R.id.btnOpenTermux).setOnClickListener {
            if (!TermuxBridge.openTermux(this)) {
                toast(getString(R.string.termux_not_installed))
            }
        }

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

        findViewById<MaterialButton>(R.id.btnCopyProp).setOnClickListener {
            val cmd = "mkdir -p ~/.termux && grep -qxF 'allow-external-apps=true' ~/.termux/termux.properties 2>/dev/null || echo 'allow-external-apps=true' >> ~/.termux/termux.properties && termux-reload-settings"
            copyToClipboard("Termux ayar komutu", cmd)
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

    private fun getPort(): Int = prefs.getInt("port", 17410)

    private fun sendTermuxAction(action: TermuxBridge.Action) {
        if (!TermuxBridge.isTermuxInstalled(this)) {
            toast(getString(R.string.termux_not_installed))
            return
        }
        TermuxBridge.runAction(this, action)
            .onSuccess {
                toast(getString(R.string.cmd_sent, action.label))
                mainHandler.postDelayed({ checkHealth() }, 2500L)
            }
            .onFailure { err ->
                toast(getString(R.string.cmd_failed, err.localizedMessage ?: "bilinmeyen hata"))
            }
    }

    private fun checkHealth() {
        val port = getPort()
        if (!TermuxBridge.isTermuxInstalled(this)) {
            statusDot.setBackgroundColor(Color.parseColor("#EF4444"))
            statusText.text = getString(R.string.status_termux_missing)
            return
        }
        executor.execute {
            val online = try {
                val conn = (URL("http://127.0.0.1:$port/health").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 1500
                    readTimeout = 1500
                    requestMethod = "GET"
                }
                val code = conn.responseCode
                conn.disconnect()
                code in 200..299
            } catch (_: Exception) {
                false
            }
            mainHandler.post {
                if (online) {
                    statusDot.setBackgroundColor(Color.parseColor("#22C55E"))
                    statusText.text = getString(R.string.status_online, port)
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
            getString(R.string.link_cs3) to "http://127.0.0.1:$port/saved/cs3/repo.json",
            getString(R.string.link_stremio) to "http://127.0.0.1:$port/saved/manifest.json"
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
