package com.matali.kadran

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.preference.PreferenceManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity
import nodomain.freeyourgadget.gadgetbridge.activities.ControlCenterv2
import nodomain.freeyourgadget.gadgetbridge.activities.discovery.DiscoveryActivityV2
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import java.util.concurrent.Executors

/** Ana ekran: saat durumu, kadran listesi, görünüm. */
class KadranActivity : AbstractGBActivity() {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private lateinit var watchName: TextView
    private lateinit var watchState: TextView
    private lateinit var watchButton: MaterialButton
    private lateinit var pairHint: TextView
    private lateinit var faceList: LinearLayout

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshWatch()
    }

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Watch.install(this, uri)
    }

    private val openHwt = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) startActivity(com.matali.kadran.studio.StudioActivity.open(this, uri))
    }

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { !it }) Toast.makeText(this, R.string.kadran_permissions_denied, Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("kadran", MODE_PRIVATE)
        if (!prefs.getBoolean("intro_done", false)) {
            startActivity(Intent(this, KadranIntroActivity::class.java))
        }
        setContentView(R.layout.kadran_activity)
        title = getString(R.string.kadran_app_name)

        watchName = findViewById(R.id.kadran_watch_name)
        watchState = findViewById(R.id.kadran_watch_state)
        watchButton = findViewById(R.id.kadran_watch_button)
        pairHint = findViewById(R.id.kadran_pair_hint)
        faceList = findViewById(R.id.kadran_face_list)

        findViewById<MaterialButton>(R.id.kadran_install_file).setOnClickListener {
            if (Watch.ready(Watch.current())) pickFile.launch(arrayOf("*/*"))
            else Toast.makeText(this, R.string.kadran_install_need_connection, Toast.LENGTH_LONG).show()
        }
        findViewById<MaterialButton>(R.id.kadran_find_id).setOnClickListener {
            startActivity(Intent(this, HuaweiIdActivity::class.java))
        }
        findViewById<MaterialButton>(R.id.studio_open_hwt).setOnClickListener { openHwt.launch(arrayOf("*/*")) }
        findViewById<MaterialButton>(R.id.studio_from_mine).setOnClickListener { startFromMine() }
        findViewById<MaterialButton>(R.id.kadran_advanced).setOnClickListener {
            startActivity(Intent(this, ControlCenterv2::class.java))
        }
        setupTheme()

        val filter = IntentFilter().apply {
            addAction(GBDevice.ACTION_DEVICE_CHANGED)
            addAction(DeviceManager.ACTION_DEVICES_CHANGED)
        }
        LocalBroadcastManager.getInstance(this).registerReceiver(receiver, filter)
    }

    override fun onResume() {
        super.onResume()
        if (getSharedPreferences("kadran", MODE_PRIVATE).getBoolean("intro_done", false)) requestPermissionsIfNeeded()
        refreshWatch()
        refreshFaces()
        refreshProjects()
    }

    override fun onDestroy() {
        LocalBroadcastManager.getInstance(this).unregisterReceiver(receiver)
        io.shutdown()
        super.onDestroy()
    }

    // ---------------- izinler ----------------

    private fun requestPermissionsIfNeeded() {
        val wanted = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            wanted += Manifest.permission.BLUETOOTH_SCAN
            wanted += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            wanted += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) wanted += Manifest.permission.POST_NOTIFICATIONS
        val missing = wanted.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) askPermissions.launch(missing.toTypedArray())
    }

    // ---------------- saat ----------------

    private fun refreshWatch() {
        val device = Watch.current()
        when {
            device == null -> {
                watchName.setText(R.string.kadran_card_watch_title)
                watchState.setText(R.string.kadran_no_watch)
                watchButton.setText(R.string.kadran_btn_add_watch)
                watchButton.isEnabled = true
                watchButton.setOnClickListener { startActivity(Intent(this, DiscoveryActivityV2::class.java)) }
                pairHint.visibility = View.VISIBLE
            }
            device.isInitialized -> {
                watchName.text = device.aliasOrName
                watchState.setText(R.string.kadran_state_ready)
                watchButton.setText(R.string.kadran_btn_disconnect)
                watchButton.isEnabled = true
                watchButton.setOnClickListener { GBApplication.deviceService(device).disconnect() }
                pairHint.visibility = View.GONE
            }
            device.isConnecting || device.isConnected -> {
                watchName.text = device.aliasOrName
                watchState.setText(R.string.kadran_state_connecting)
                watchButton.setText(R.string.kadran_btn_connect)
                watchButton.isEnabled = false
                pairHint.visibility = View.GONE
            }
            else -> {
                watchName.text = device.aliasOrName
                watchState.setText(R.string.kadran_state_disconnected)
                watchButton.setText(R.string.kadran_btn_connect)
                watchButton.isEnabled = true
                watchButton.setOnClickListener { GBApplication.deviceService(device).connect() }
                pairHint.visibility = View.GONE
            }
        }
    }

    // ---------------- kadranlar ----------------

    private fun refreshFaces() {
        faceList.removeAllViews()
        val inflater = LayoutInflater.from(this)
        for (face in FaceStore.load(this)) {
            val item = inflater.inflate(R.layout.kadran_face_item, faceList, false)
            item.findViewById<TextView>(R.id.kadran_item_name).text = face.name
            item.findViewById<TextView>(R.id.kadran_item_kind).setText(kindLabel(face.template))
            val preview = item.findViewById<ImageView>(R.id.kadran_item_preview)
            io.execute {
                val bmp = runCatching { FaceRenderer.preview(FaceRenderer.build(this, face), 240) }.getOrNull()
                main.post { if (bmp != null) preview.setImageBitmap(bmp) }
            }
            item.findViewById<MaterialButton>(R.id.kadran_item_edit).setOnClickListener {
                startActivity(Intent(this, KadranEditorActivity::class.java).putExtra(KadranEditorActivity.EXTRA_ID, face.id))
            }
            item.findViewById<MaterialButton>(R.id.kadran_item_send).setOnClickListener { send(face) }
            faceList.addView(item)
        }
    }

    private fun send(face: FaceStyle) {
        if (!Watch.ready(Watch.current())) {
            Toast.makeText(this, R.string.kadran_install_need_connection, Toast.LENGTH_LONG).show()
            return
        }
        sendFace(this, io, main, face)
    }

    // ---------------- stüdyo ----------------

    /** Uygulamadaki hazır kadranlardan birini stüdyoda açmak için .hwt'ye çevirir. */
    private fun startFromMine() {
        val faces = FaceStore.load(this)
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.studio_from_mine)
            .setItems(faces.map { it.name }.toTypedArray()) { _, i ->
                val face = faces[i]
                io.execute {
                    val f = runCatching {
                        val dir = com.matali.kadran.studio.StudioActivity.dir(this)
                        var out = java.io.File(dir, face.name + ".hwt"); var n = 2
                        while (out.exists()) { out = java.io.File(dir, "${face.name} $n.hwt"); n++ }
                        HwtBuilder.write(FaceRenderer.build(this, face), face.name, out)
                    }.getOrNull()
                    main.post { if (f != null) startActivity(com.matali.kadran.studio.StudioActivity.open(this, f)) }
                }
            }
            .setNegativeButton(R.string.studio_cancel, null).show()
    }

    private fun refreshProjects() {
        val list = findViewById<LinearLayout>(R.id.studio_project_list)
        list.removeAllViews()
        val files = com.matali.kadran.studio.StudioActivity.dir(this).listFiles { f -> f.name.endsWith(".hwt") }
            ?.sortedByDescending { it.lastModified() }.orEmpty()
        if (files.isEmpty()) return
        list.addView(TextView(this).apply {
            setText(R.string.studio_projects)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall)
            setPadding(0, 8, 0, 8)
        })
        val inflater = LayoutInflater.from(this)
        for (f in files) {
            val item = inflater.inflate(R.layout.kadran_face_item, list, false)
            item.findViewById<TextView>(R.id.kadran_item_name).text = f.nameWithoutExtension
            item.findViewById<TextView>(R.id.kadran_item_kind).text =
                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(f.lastModified())) +
                    "\n" + getString(R.string.studio_long_press_delete)
            val preview = item.findViewById<ImageView>(R.id.kadran_item_preview)
            io.execute {
                val bmp = runCatching {
                    java.util.zip.ZipFile(f).use { z ->
                        val e = z.getEntry("preview/icon_small.jpg") ?: z.getEntry("preview/cover.jpg")
                        z.getInputStream(e).use { android.graphics.BitmapFactory.decodeStream(it) }
                    }
                }.getOrNull()
                main.post { if (bmp != null) preview.setImageBitmap(roundBitmap(bmp)) }
            }
            item.findViewById<MaterialButton>(R.id.kadran_item_edit).setOnClickListener {
                startActivity(com.matali.kadran.studio.StudioActivity.open(this, f))
            }
            val send = item.findViewById<MaterialButton>(R.id.kadran_item_send)
            send.setOnClickListener {
                val uri = androidx.core.content.FileProvider.getUriForFile(this, packageName + ".screenshot_provider", f)
                Watch.install(this, uri)
            }
            send.setOnLongClickListener {
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setMessage(getString(R.string.studio_delete_ask, f.nameWithoutExtension))
                    .setPositiveButton(R.string.studio_delete) { _, _ -> f.delete(); refreshProjects() }
                    .setNegativeButton(R.string.studio_cancel, null).show()
                true
            }
            item.setOnLongClickListener { send.performLongClick() }
            list.addView(item)
        }
    }

    private fun roundBitmap(b: android.graphics.Bitmap): android.graphics.Bitmap {
        val s = minOf(b.width, b.height)
        val out = android.graphics.Bitmap.createBitmap(s, s, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        c.drawCircle(s / 2f, s / 2f, s / 2f, p)
        p.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
        c.drawBitmap(b, ((s - b.width) / 2).toFloat(), ((s - b.height) / 2).toFloat(), p)
        return out
    }

    // ---------------- görünüm ----------------

    private fun setupTheme() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val group = findViewById<MaterialButtonToggleGroup>(R.id.kadran_theme_group)
        val current = prefs.getString("pref_key_theme", "system")
        group.check(
            when (current) {
                "light" -> R.id.kadran_theme_light
                "dark" -> R.id.kadran_theme_dark
                else -> R.id.kadran_theme_system
            },
        )
        group.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val value = when (id) {
                R.id.kadran_theme_light -> "light"
                R.id.kadran_theme_dark -> "dark"
                else -> "system"
            }
            if (value != prefs.getString("pref_key_theme", "system")) {
                prefs.edit().putString("pref_key_theme", value).apply()
                recreate()
            }
        }
    }

    companion object {
        fun kindLabel(t: FaceTemplate) = when (t) {
            FaceTemplate.PROBE -> R.string.kadran_tpl_probe
            FaceTemplate.DIGITAL -> R.string.kadran_tpl_digital
            FaceTemplate.ANALOG -> R.string.kadran_tpl_analog
            FaceTemplate.MINIMAL -> R.string.kadran_tpl_minimal
        }

        /** Kadranı arka planda .hwt'ye çevirip saate yükleme ekranını açar. */
        fun sendFace(activity: android.app.Activity, io: java.util.concurrent.Executor, main: Handler, face: FaceStyle) {
            Toast.makeText(activity, R.string.kadran_preparing, Toast.LENGTH_SHORT).show()
            io.execute {
                val result = runCatching { Watch.buildFile(activity, face) }
                main.post {
                    result.onSuccess { Watch.install(activity, it) }
                        .onFailure {
                            Toast.makeText(activity, activity.getString(R.string.kadran_build_error, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
                        }
                }
            }
        }
    }
}
