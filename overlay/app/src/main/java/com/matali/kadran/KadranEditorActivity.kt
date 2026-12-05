package com.matali.kadran

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Kadran düzenleyici: renkler, arka plan, yazı tipi, tarih; anında önizleme. */
class KadranEditorActivity : AbstractGBActivity() {
    companion object {
        const val EXTRA_ID = "face_id"

        private val PALETTE = intArrayOf(
            0xFFFFFFFF.toInt(), 0xFFB0BEC5.toInt(), 0xFF607D8B.toInt(), 0xFF000000.toInt(),
            0xFF101830.toInt(), 0xFF141E46.toInt(), 0xFF1E2A2A.toInt(), 0xFF3A1C71.toInt(),
            0xFF4FD1C5.toInt(), 0xFF00B0FF.toInt(), 0xFF2979FF.toInt(), 0xFF7C4DFF.toInt(),
            0xFFE040FB.toInt(), 0xFFFF4081.toInt(), 0xFFE53935.toInt(), 0xFFFF8A3D.toInt(),
            0xFFFFC107.toInt(), 0xFFFFEB3B.toInt(), 0xFF76FF03.toInt(), 0xFF00C853.toInt(),
            0xFF795548.toInt(), 0xFFD7B98E.toInt(),
        )
        private val FONTS = intArrayOf(
            R.string.kadran_font_modern, R.string.kadran_font_narrow, R.string.kadran_font_digital,
            R.string.kadran_font_classic, R.string.kadran_font_thin,
        )
    }

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val renderTicket = AtomicInteger()

    private lateinit var style: FaceStyle
    private lateinit var preview: ImageView

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) copyPhoto(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.kadran_editor)
        title = getString(R.string.kadran_editor_title)
        val id = intent.getStringExtra(EXTRA_ID)
        style = id?.let { FaceStore.get(this, it) } ?: run { finish(); return }
        preview = findViewById(R.id.kadran_ed_preview)
        bindAll()
        render()
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun update(change: (FaceStyle) -> FaceStyle) {
        style = change(style)
        render()
    }

    private fun bindAll() {
        val name = findViewById<TextInputEditText>(R.id.kadran_ed_name)
        name.setText(style.name)
        name.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val v = s?.toString()?.trim().orEmpty()
                if (v.isNotEmpty()) style = style.copy(name = v)
            }
        })

        val bgType = findViewById<ChipGroup>(R.id.kadran_ed_bg_type)
        bgType.check(
            when (style.bgType) {
                BackgroundType.SOLID -> R.id.kadran_ed_bg_solid
                BackgroundType.GRADIENT -> R.id.kadran_ed_bg_gradient
                BackgroundType.PHOTO -> R.id.kadran_ed_bg_photo
            },
        )
        bgType.setOnCheckedStateChangeListener { _, ids ->
            val t = when (ids.firstOrNull()) {
                R.id.kadran_ed_bg_gradient -> BackgroundType.GRADIENT
                R.id.kadran_ed_bg_photo -> BackgroundType.PHOTO
                else -> BackgroundType.SOLID
            }
            update { it.copy(bgType = t) }
            updateVisibility()
            if (t == BackgroundType.PHOTO && style.photoPath == null) launchPhoto()
        }
        findViewById<MaterialButton>(R.id.kadran_ed_photo).setOnClickListener { launchPhoto() }
        findViewById<MaterialButton>(R.id.kadran_ed_auto).setOnClickListener { autoColors(usePhotoAccent = false, announce = true) }

        swatches(R.id.kadran_ed_bg1, { style.bgColor1 }) { c -> update { it.copy(bgColor1 = c) } }
        swatches(R.id.kadran_ed_bg2, { style.bgColor2 }) { c -> update { it.copy(bgColor2 = c) } }
        swatches(R.id.kadran_ed_main, { style.mainColor }) { c -> update { it.copy(mainColor = c) } }
        swatches(R.id.kadran_ed_accent, { style.accentColor }) { c -> update { it.copy(accentColor = c) } }

        val fonts = findViewById<ChipGroup>(R.id.kadran_ed_font)
        FONTS.forEachIndexed { i, label ->
            val chip = Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                id = View.generateViewId()
                setText(label)
                isCheckable = true
                isChecked = style.font == i
                typeface = FaceRenderer.typeface(i)
                setOnClickListener { update { it.copy(font = i) } }
            }
            fonts.addView(chip)
        }

        val date = findViewById<MaterialSwitch>(R.id.kadran_ed_date)
        date.isChecked = style.showDate
        date.setOnCheckedChangeListener { _, v -> update { it.copy(showDate = v) } }
        date.visibility = if (style.template == FaceTemplate.PROBE) View.GONE else View.VISIBLE

        val seconds = findViewById<MaterialSwitch>(R.id.kadran_ed_seconds)
        seconds.isChecked = style.showSeconds
        seconds.setOnCheckedChangeListener { _, v -> update { it.copy(showSeconds = v) } }
        seconds.visibility = if (style.template == FaceTemplate.ANALOG) View.VISIBLE else View.GONE

        findViewById<MaterialButton>(R.id.kadran_ed_save).setOnClickListener {
            save()
            Toast.makeText(this, R.string.kadran_saved, Toast.LENGTH_SHORT).show()
            finish()
        }
        findViewById<MaterialButton>(R.id.kadran_ed_save_send).setOnClickListener {
            save()
            if (!Watch.ready(Watch.current())) {
                Toast.makeText(this, R.string.kadran_install_need_connection, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            KadranActivity.sendFace(this, io, main, style)
        }
        findViewById<MaterialButton>(R.id.kadran_ed_reset).setOnClickListener {
            FaceStore.reset(this, style.id)?.let { style = it }
            recreate()
        }
        updateVisibility()
    }

    private fun save() {
        style = style.copy(revision = style.revision + 1)
        FaceStore.put(this, style)
    }

    private fun updateVisibility() {
        val t = style.bgType
        findViewById<View>(R.id.kadran_ed_color1_box).visibility = if (t == BackgroundType.PHOTO) View.GONE else View.VISIBLE
        findViewById<View>(R.id.kadran_ed_color2_box).visibility = if (t == BackgroundType.GRADIENT) View.VISIBLE else View.GONE
        findViewById<View>(R.id.kadran_ed_photo).visibility = if (t == BackgroundType.PHOTO) View.VISIBLE else View.GONE
    }

    /** Yuvarlak renk düğmeleri. Seçili olan kalın çerçeveli. */
    private fun swatches(containerId: Int, selected: () -> Int, onPick: (Int) -> Unit) {
        val box = findViewById<LinearLayout>(containerId)
        val d = resources.displayMetrics.density
        val size = (40 * d).toInt()
        val margin = (6 * d).toInt()
        fun redraw() {
            for (i in 0 until box.childCount) {
                val v = box.getChildAt(i)
                val color = v.tag as Int
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    val sel = (color or 0xFF000000.toInt()) == (selected() or 0xFF000000.toInt())
                    setStroke(((if (sel) 4 else 1) * d).toInt(), if (sel) Color.rgb(0x4F, 0xD1, 0xC5) else Color.GRAY)
                }
            }
        }
        for (c in PALETTE) {
            val v = View(this).apply {
                tag = c
                layoutParams = LinearLayout.LayoutParams(size, size).apply { setMargins(margin, margin, margin, margin) }
                setOnClickListener { onPick(c); redraw() }
                contentDescription = String.format("#%06X", c and 0xFFFFFF)
            }
            box.addView(v)
        }
        redraw()
    }

    private fun launchPhoto() {
        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun copyPhoto(uri: Uri) {
        io.execute {
            val dest = File(File(filesDir, "kadran_foto").apply { mkdirs() }, "${style.id}.jpg")
            val ok = runCatching {
                contentResolver.openInputStream(uri)!!.use { input -> dest.outputStream().use { input.copyTo(it) } }
            }.isSuccess
            main.post {
                if (ok) {
                    update { it.copy(bgType = BackgroundType.PHOTO, photoPath = dest.path) }
                    autoColors(usePhotoAccent = true, announce = true)
                }
            }
        }
    }

    /** Rakam ve vurgu rengini arka plan üstünde okunur yapar. */
    private fun autoColors(usePhotoAccent: Boolean, announce: Boolean) {
        val snapshot = style
        io.execute {
            val photo = if (snapshot.bgType == BackgroundType.PHOTO) snapshot.photoPath?.let { path ->
                runCatching {
                    val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }
                    android.graphics.BitmapFactory.decodeFile(path, o)
                }.getOrNull()
            } else null
            val bg = when (snapshot.bgType) {
                BackgroundType.SOLID -> snapshot.bgColor1
                BackgroundType.GRADIENT -> blend(snapshot.bgColor1, snapshot.bgColor2, 0.5f)
                BackgroundType.PHOTO -> photo?.let { ColorTools.average(it) }?.let { blend(it, 0xFF000000.toInt(), 0.3f) } ?: 0xFF000000.toInt()
            }
            val main = ColorTools.readableOn(bg, snapshot.mainColor, 4.5)
            val wantAccent = (if (usePhotoAccent) photo?.let { ColorTools.vivid(it) } else null) ?: snapshot.accentColor
            val accent = ColorTools.readableOn(bg, wantAccent, 3.0)
            this.main.post {
                if (main != style.mainColor || accent != style.accentColor) {
                    update { it.copy(mainColor = main, accentColor = accent) }
                    if (announce) Toast.makeText(this, R.string.kadran_auto_done, Toast.LENGTH_SHORT).show()
                    recreateSwatches()
                } else if (announce && !usePhotoAccent) Toast.makeText(this, R.string.studio_auto_none, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun blend(a: Int, b: Int, t: Float): Int = android.graphics.Color.rgb(
        (android.graphics.Color.red(a) * (1 - t) + android.graphics.Color.red(b) * t).toInt(),
        (android.graphics.Color.green(a) * (1 - t) + android.graphics.Color.green(b) * t).toInt(),
        (android.graphics.Color.blue(a) * (1 - t) + android.graphics.Color.blue(b) * t).toInt(),
    )

    /** Renk düğmelerindeki seçim çerçevesini yeniler. */
    private fun recreateSwatches() {
        for (id in intArrayOf(R.id.kadran_ed_main, R.id.kadran_ed_accent)) {
            val box = findViewById<LinearLayout>(id)
            val sel = if (id == R.id.kadran_ed_main) style.mainColor else style.accentColor
            val d = resources.displayMetrics.density
            for (i in 0 until box.childCount) {
                val v = box.getChildAt(i)
                val c = v.tag as Int
                val on = (c or 0xFF000000.toInt()) == (sel or 0xFF000000.toInt())
                (v.background as? GradientDrawable)?.setStroke(((if (on) 4 else 1) * d).toInt(), if (on) Color.rgb(0x4F, 0xD1, 0xC5) else Color.GRAY)
            }
        }
    }

    private fun render() {
        val ticket = renderTicket.incrementAndGet()
        val snapshot = style
        io.execute {
            if (ticket != renderTicket.get()) return@execute
            val bmp = runCatching { FaceRenderer.preview(FaceRenderer.build(this, snapshot), 520) }.getOrNull()
            main.post { if (bmp != null && ticket == renderTicket.get()) preview.setImageBitmap(bmp) }
        }
    }
}
