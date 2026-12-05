package com.matali.kadran

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity

/**
 * Huawei Cloud'a giriş yapınca hesap kimliğini (userId çerezi) okur.
 * Gadgetbridge belgesindeki yöntemin telefondan yapılanı: cloud.huawei.com → çerezler → userId.
 * Çıkarken Huawei oturumu uygulamadan silinir.
 */
class HuaweiIdActivity : AbstractGBActivity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var web: WebView
    private lateinit var result: View
    private lateinit var idText: TextView
    private var found: String? = null

    private val poll = object : Runnable {
        override fun run() {
            check()
            if (found == null) main.postDelayed(this, 1500)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.kadran_huawei_id)
        title = getString(R.string.hid_title)
        web = findViewById(R.id.hid_web)
        result = findViewById(R.id.hid_result)
        idText = findViewById(R.id.hid_value)
        val progress = findViewById<ProgressBar>(R.id.hid_progress)

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        // Masaüstü sitesi: mobil site girişten sonra Huawei Cloud uygulamasını açmaya çalışıyor (hicloud://)
        web.settings.userAgentString = DESKTOP_UA
        web.settings.useWideViewPort = true
        web.settings.loadWithOverviewMode = true
        web.settings.builtInZoomControls = true
        web.settings.displayZoomControls = false
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) = check()

            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                val scheme = request?.url?.scheme?.lowercase()
                if (scheme == "http" || scheme == "https") return false
                // hicloud:// gibi uygulama adresleri: açma, girişten sonra çerezlere bak
                check()
                if (found == null && request?.isForMainFrame == true) view?.loadUrl(URL)
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, p: Int) {
                progress.visibility = if (p < 100) View.VISIBLE else View.GONE
                progress.progress = p
            }
        }
        web.loadUrl(URL)

        findViewById<MaterialButton>(R.id.hid_copy).setOnClickListener {
            val id = found ?: return@setOnClickListener
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Huawei ID", id))
            Toast.makeText(this, R.string.hid_copied, Toast.LENGTH_SHORT).show()
        }
        val save = findViewById<MaterialButton>(R.id.hid_save)
        save.visibility = if (Watch.current() != null) View.VISIBLE else View.GONE
        save.setOnClickListener {
            val id = found ?: return@setOnClickListener
            val device = Watch.current() ?: return@setOnClickListener
            GBApplication.app().scopedPrefs.getDeviceSpecificSharedPrefs(device.address)
                .edit().putString(HUAWEI_ACCOUNT_PREF, id).apply()
            Toast.makeText(this, R.string.hid_saved, Toast.LENGTH_LONG).show()
        }
        main.postDelayed(poll, 1500)
    }

    private fun check() {
        if (found != null) return
        val cm = CookieManager.getInstance()
        val all = listOf(
            "https://cloud.huawei.com", "https://cloud.huawei.com/", "https://huawei.com",
            "https://id.cloud.huawei.com", "https://id5.cloud.huawei.com", "https://id1.cloud.huawei.com",
            "https://id7.cloud.huawei.com", "https://id8.cloud.huawei.com",
        )
            .mapNotNull { cm.getCookie(it) }.joinToString("; ")
        val id = Regex("(?:^|;\\s*)userId=(\\d{12,20})").find(all)?.groupValues?.get(1) ?: return
        found = id
        idText.text = id
        result.visibility = View.VISIBLE
    }

    override fun onDestroy() {
        main.removeCallbacks(poll)
        // Huawei oturumu uygulamada kalmasın
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        web.clearCache(true)
        web.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack() && found == null) web.goBack() else super.onBackPressed()
    }

    companion object {
        private const val URL = "https://cloud.huawei.com/"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        /** Gadgetbridge HuaweiConstants.PREF_HUAWEI_ACCOUNT */
        private const val HUAWEI_ACCOUNT_PREF = "huawei_account"
    }
}
