package com.matali.kadran.studio

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import com.matali.kadran.Watch
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Kadran Stüdyosu: .hwt aç, parçaları seç/taşı, görselleri değiştir, kaydet, saate yükle. */
class StudioActivity : AbstractGBActivity() {
    companion object {
        const val EXTRA_PATH = "path"

        fun dir(context: Context) = File(context.filesDir, "studio").apply { mkdirs() }

        fun open(context: Context, file: File) = Intent(context, StudioActivity::class.java).putExtra(EXTRA_PATH, file.path)
        fun open(context: Context, uri: Uri) = Intent(context, StudioActivity::class.java).setData(uri)

        private val PALETTE = intArrayOf(
            0xFFFFFFFF.toInt(), 0xFFB0BEC5.toInt(), 0xFF607D8B.toInt(), 0xFF212121.toInt(),
            0xFF4FD1C5.toInt(), 0xFF00B0FF.toInt(), 0xFF2979FF.toInt(), 0xFF7C4DFF.toInt(),
            0xFFE040FB.toInt(), 0xFFFF4081.toInt(), 0xFFE53935.toInt(), 0xFFFF8A3D.toInt(),
            0xFFFFC107.toInt(), 0xFFFFEB3B.toInt(), 0xFF76FF03.toInt(), 0xFF00C853.toInt(),
            0xFFD7B98E.toInt(), 0xFF795548.toInt(),
        )
    }

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var doc: HwtDocument? = null
    private var file: File? = null
    private var selected = -1
    private val undo = ArrayDeque<HwtDocument.Snapshot>()
    private var dirty = false

    /** Renk değiştirmeden önceki asıl resimler ("Orijinal renk" için). */
    private val originals = HashMap<Int, Bitmap>()

    private lateinit var canvas: FaceCanvasView
    private lateinit var panel: View
    private lateinit var selName: TextView
    private lateinit var xField: EditText
    private lateinit var yField: EditText
    private lateinit var actions: ChipGroup
    private lateinit var progress: ProgressBar

    /** Görsel değiştir/ekle akışında hangi işlemi yapacağımız. */
    private var pendingCrop: ((Bitmap) -> Unit)? = null
    private var pendingTarget = 0 to 0

    private val pickImage = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) cropLauncher.launch(CropActivity.intent(this, uri, pendingTarget.first, pendingTarget.second, doc?.size ?: 466))
        else pendingCrop = null
    }

    private val cropLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val path = r.data?.getStringExtra(CropActivity.RESULT_PATH)
        val action = pendingCrop
        pendingCrop = null
        if (path != null && action != null) {
            val b = BitmapFactory.decodeFile(path)?.copy(Bitmap.Config.ARGB_8888, false)
            File(path).delete()
            if (b != null) action(b)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.kadran_studio)
        title = getString(R.string.studio_title)
        canvas = findViewById(R.id.studio_canvas)
        panel = findViewById(R.id.studio_panel)
        selName = findViewById(R.id.studio_sel_name)
        xField = findViewById(R.id.studio_x)
        yField = findViewById(R.id.studio_y)
        actions = findViewById(R.id.studio_actions)
        progress = findViewById(R.id.studio_progress)

        canvas.onTap = { x, y -> pick(x, y) }
        canvas.onDragStart = { push() }
        canvas.onDrag = { dx, dy -> current()?.let { it.moveBy(dx, dy); refresh(full = false) } }
        canvas.onDragEnd = { refresh() }

        findViewById<MaterialButton>(R.id.studio_undo).setOnClickListener { undoLast() }
        findViewById<MaterialButton>(R.id.studio_layers).setOnClickListener { showLayers() }
        findViewById<MaterialButton>(R.id.studio_add).setOnClickListener { addImage() }
        findViewById<MaterialButton>(R.id.studio_auto).setOnClickListener {
            push()
            val n = autoColors(force = true)
            Toast.makeText(this, if (n > 0) getString(R.string.studio_auto_done) else getString(R.string.studio_auto_none), Toast.LENGTH_SHORT).show()
            if (n == 0) undo.removeLastOrNull()
            refresh()
        }
        findViewById<MaterialButton>(R.id.studio_save).setOnClickListener { askName { save(send = false) } }
        findViewById<MaterialButton>(R.id.studio_send).setOnClickListener {
            if (!Watch.ready(Watch.current())) Toast.makeText(this, R.string.kadran_install_need_connection, Toast.LENGTH_LONG).show()
            else if (file == null || dirty) askName { save(send = true) } else save(send = true)
        }
        stepper(R.id.studio_x_minus, -1, 0); stepper(R.id.studio_x_plus, 1, 0)
        stepper(R.id.studio_y_minus, 0, -1); stepper(R.id.studio_y_plus, 0, 1)
        listOf(xField, yField).forEach { f ->
            f.setOnEditorActionListener { _, id, _ ->
                if (id == EditorInfo.IME_ACTION_DONE) { applyTyped(); true } else false
            }
            f.setOnFocusChangeListener { _, has -> if (!has) applyTyped() }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!dirty) { finish(); return }
                MaterialAlertDialogBuilder(this@StudioActivity)
                    .setMessage(R.string.studio_unsaved)
                    .setPositiveButton(R.string.studio_exit) { _, _ -> finish() }
                    .setNegativeButton(R.string.studio_cancel, null)
                    .show()
            }
        })
        load()
    }

    override fun onDestroy() { io.shutdown(); super.onDestroy() }

    // ---------------- yükleme ----------------

    private fun load() {
        progress.visibility = View.VISIBLE
        val path = intent.getStringExtra(EXTRA_PATH)
        val uri = intent.data
        io.execute {
            val result = runCatching {
                val bytes = if (path != null) File(path).readBytes() else contentResolver.openInputStream(uri!!)!!.use { it.readBytes() }
                HwtDocument.open(bytes).also { d -> d.images.forEach { if (it.supported) it.bitmap() } }
            }
            main.post {
                progress.visibility = View.GONE
                result.onSuccess { d ->
                    doc = d
                    file = path?.let { File(it) }?.takeIf { it.parentFile == dir(this) }
                    canvas.faceSize = d.size
                    title = d.title
                    refresh()
                }.onFailure {
                    Toast.makeText(this, R.string.studio_open_failed, Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }
    }

    // ---------------- seçim ve çizim ----------------

    private fun current(): Element? = doc?.elements?.getOrNull(selected)

    private fun pick(x: Float, y: Float) {
        val d = doc ?: return
        // en küçük kutu kazanır (üst üste binenlerde küçük parçayı seçmek kolay olsun)
        var best = -1; var bestArea = Float.MAX_VALUE
        d.elements.forEachIndexed { i, e ->
            if (e.kind == Kind.OTHER) return@forEachIndexed
            val r = StudioRenderer.bounds(d, e)
            if (r.contains(x, y)) {
                val area = r.width() * r.height()
                if (area <= bestArea) { bestArea = area; best = i }
            }
        }
        selected = best
        refresh(full = false)
    }

    private fun refresh(full: Boolean = true) {
        val d = doc ?: return
        canvas.image = StudioRenderer.render(d)
        val e = current()
        canvas.selection = e?.let { StudioRenderer.bounds(d, it) }
        if (e == null) { panel.visibility = View.GONE; return }
        panel.visibility = View.VISIBLE
        selName.text = label(e)
        if (!xField.hasFocus()) xField.setText(e.x.toString())
        if (!yField.hasFocus()) yField.setText(e.y.toString())
        if (full) buildActions(e)
    }

    private fun push() {
        doc?.let { undo.addLast(it.snapshot()); if (undo.size > 40) undo.removeFirst() }
        dirty = true
    }

    private fun undoLast() {
        val s = undo.removeLastOrNull() ?: return
        doc?.restore(s)
        if (selected >= (doc?.elements?.size ?: 0)) selected = -1
        refresh()
    }

    private fun stepper(id: Int, dx: Int, dy: Int) {
        val b = findViewById<MaterialButton>(id)
        b.setOnClickListener { current()?.let { push(); it.moveBy(dx, dy); refresh(full = false) } }
        b.setOnLongClickListener { current()?.let { push(); it.moveBy(dx * 10, dy * 10); refresh(full = false) }; true }
    }

    private fun applyTyped() {
        val e = current() ?: return
        val nx = xField.text.toString().toIntOrNull() ?: return
        val ny = yField.text.toString().toIntOrNull() ?: return
        if (nx != e.x || ny != e.y) { push(); e.moveBy(nx - e.x, ny - e.y); refresh(full = false) }
    }

    // ---------------- işlemler ----------------

    private fun buildActions(e: Element) {
        actions.removeAllViews()
        fun chip(label: Int, f: () -> Unit) {
            actions.addView(Chip(this).apply { setText(label); setOnClickListener { f() } })
        }
        val refs = e.imageRefs()
        when (e.kind) {
            Kind.IMAGE, Kind.HAND, Kind.BAR, Kind.ARC -> {
                chip(R.string.studio_replace) { replaceImage(e) }
                if (e.kind == Kind.IMAGE || e.kind == Kind.HAND) chip(R.string.studio_size) { resize(e) }
                chip(R.string.studio_color) { recolor(e) }
            }
            Kind.DIGIT, Kind.NUMBER -> {
                if (refs.size >= 10) chip(R.string.studio_redraw_digits) { redrawDigits(e) }
                chip(R.string.studio_color) { recolor(e) }
            }
            Kind.TEXT -> chip(R.string.studio_color) { recolor(e) }
            else -> {}
        }
        if (e.kind != Kind.WIDGET) {
            chip(R.string.studio_front) { push(); val s = selectedLayer(); if (doc!!.reorder(e, 1)) reselect(s); refresh() }
            chip(R.string.studio_back) { push(); val s = selectedLayer(); if (doc!!.reorder(e, -1)) reselect(s); refresh() }
        }
        chip(R.string.studio_delete) { push(); doc!!.delete(e); selected = -1; refresh() }
    }

    private fun selectedLayer() = current()?.layer
    private fun reselect(layer: PField?) {
        selected = doc?.elements?.indexOfFirst { it.layer === layer } ?: -1
    }

    private fun replaceImage(e: Element) {
        val d = doc ?: return
        val idx = e.imageRefs().firstOrNull() ?: return
        val old = d.images.getOrNull(idx) ?: return
        pendingTarget = old.width to old.height
        pendingCrop = { b ->
            push()
            val layer = e.layer
            if (e.kind == Kind.HAND && (b.width != old.width || b.height != old.height)) {
                val (px, py) = e.pivot()
                e.setPivot((px * b.width / old.width.toFloat()).roundToInt(), (py * b.height / old.height.toFloat()).roundToInt())
            }
            d.replaceImage(e, 0, b)
            d.rebuild(); reselect(layer)
            if (isBackgroundLike(e)) afterBackgroundChange()
            refresh()
        }
        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun addImage() {
        val d = doc ?: return
        pendingTarget = 0 to 0
        pendingCrop = { b ->
            push()
            val scaled = if (b.width > d.size || b.height > d.size) ImageOps.scale(b, d.size.toFloat() / maxOf(b.width, b.height)) else b
            val big = scaled.width * scaled.height >= d.size * d.size * 0.4f
            val e = d.addImageLayer(scaled, (d.size - scaled.width) / 2, (d.size - scaled.height) / 2, asBackground = big)
            reselect(e?.layer)
            if (big) afterBackgroundChange()
            refresh()
        }
        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun resize(e: Element) {
        val d = doc ?: return
        val idx = e.imageRefs().firstOrNull() ?: return
        val base = originals[idx] ?: d.images[idx].bitmap()
        val startW = d.images[idx].width
        val view = layoutInflater.inflate(android.R.layout.simple_list_item_1, null) as TextView
        val slider = Slider(this).apply { valueFrom = 10f; valueTo = 300f; stepSize = 1f; value = (100f * startW / base.width).coerceIn(10f, 300f) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(48, 24, 48, 0)
            addView(view); addView(slider)
        }
        fun label() { view.text = getString(R.string.studio_size_title, slider.value.roundToInt()) }
        label(); slider.addOnChangeListener { _, _, _ -> label() }
        MaterialAlertDialogBuilder(this).setTitle(R.string.studio_size).setView(box)
            .setPositiveButton(R.string.studio_apply) { _, _ ->
                push()
                val layer = e.layer
                val old = d.images[idx]
                val b = ImageOps.scale(base, slider.value / 100f)
                originals.putIfAbsent(idx, base)
                when (e.kind) {
                    Kind.HAND -> {
                        val (px, py) = e.pivot()
                        val nx = (px * b.width / old.width.toFloat()).roundToInt(); val ny = (py * b.height / old.height.toFloat()).roundToInt()
                        e.setPivot(nx, ny)
                        // dönme alanı: ortası aynı kalsın, kenarı pivotun iki katı
                        val cx = e.x + e.rectW / 2; val cy = e.y + e.rectH / 2
                        val side = 2 * maxOf(nx, ny)
                        e.moveBy(cx - side / 2 - e.x, cy - side / 2 - e.y)
                        e.setRect(side, side)
                    }
                    else -> e.moveBy((old.width - b.width) / 2, (old.height - b.height) / 2)
                }
                d.replaceImage(e, 0, b)
                originals[e.imageRefs().first()] = base
                d.rebuild(); reselect(layer); refresh()
            }
            .setNegativeButton(R.string.studio_cancel, null).show()
    }

    private fun recolor(e: Element) {
        val d = doc ?: return
        val d2 = resources.displayMetrics.density
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(24, 24, 24, 0) }
        val scroll = HorizontalScrollView(this).apply { addView(row) }
        var dialog: androidx.appcompat.app.AlertDialog? = null
        fun apply(color: Int?) {
            push()
            val layer = e.layer
            if (e.kind == Kind.TEXT) { if (color != null) e.setTextColor(color) }
            else {
                e.imageRefs().distinct().forEachIndexed { _, idx ->
                    val img = d.images.getOrNull(idx) ?: return@forEachIndexed
                    val base = originals[idx] ?: img.bitmap().also { originals[idx] = it }
                    d.images[idx] = HImage.of(if (color == null) base else ImageOps.tint(base, color))
                }
            }
            d.rebuild(); reselect(layer); refresh()
            dialog?.dismiss()
        }
        for (c in PALETTE) {
            row.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams((44 * d2).toInt(), (44 * d2).toInt()).apply { setMargins(10, 10, 10, 10) }
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c); setStroke(2, 0xFF888888.toInt()) }
                setOnClickListener { apply(c) }
            })
        }
        val b = MaterialAlertDialogBuilder(this).setTitle(R.string.studio_color).setView(scroll)
            .setNegativeButton(R.string.studio_cancel, null)
        if (e.kind != Kind.TEXT) b.setNeutralButton(R.string.studio_original) { _, _ -> apply(null) }
        dialog = b.show()
    }

    private fun redrawDigits(e: Element) {
        val d = doc ?: return
        val refs = e.imageRefs().take(10)
        val first = d.images.getOrNull(refs.first()) ?: return
        val fonts = intArrayOf(R.string.kadran_font_modern, R.string.kadran_font_narrow, R.string.kadran_font_digital, R.string.kadran_font_classic, R.string.kadran_font_thin)
        val names = fonts.map { getString(it) }.toTypedArray()
        var font = 0
        MaterialAlertDialogBuilder(this).setTitle(R.string.studio_font)
            .setSingleChoiceItems(names, 0) { _, w -> font = w }
            .setPositiveButton(R.string.studio_apply) { _, _ ->
                // renk: mevcut rakamın en parlak rengine yakın beyaz; sonra "Renk" ile değiştirilebilir
                push()
                val layer = e.layer
                val pics = ImageOps.digits(first.width, first.height, font, 0xFFFFFFFF.toInt())
                // aynı rakam takımını kullanan diğer parçalar da güncellensin diye resimleri yerinde değiştir
                refs.forEachIndexed { i, idx -> d.images[idx] = HImage.of(pics[i]); originals.remove(idx) }
                d.rebuild(); reselect(layer); refresh()
            }
            .setNegativeButton(R.string.studio_cancel, null).show()
    }

    private fun isBackgroundLike(e: Element): Boolean {
        val d = doc ?: return false
        if (e.kind != Kind.IMAGE || e.group != 0) return false
        val img = e.imageRefs().firstOrNull()?.let { d.images.getOrNull(it) } ?: return false
        return img.width * img.height >= d.size * d.size * 0.4f
    }

    private fun afterBackgroundChange() {
        if (autoColors(force = false) > 0) Toast.makeText(this, R.string.studio_auto_done, Toast.LENGTH_LONG).show()
    }

    /** Ön plandaki parçalar (rakam, ibre, yazı, göstergeler) arka plan üstünde okunur mu? Değilse rengini ayarlar. */
    private fun isForeground(e: Element) = e.kind != Kind.WIDGET && e.kind != Kind.OTHER &&
        (e.group != 0 || e.kind == Kind.DIGIT || e.kind == Kind.NUMBER || e.kind == Kind.HAND || e.kind == Kind.TEXT)

    /** Döner: rengi değişen parça sayısı. */
    @Suppress("UNUSED_PARAMETER")
    private fun autoColors(force: Boolean): Int {
        val d = doc ?: return 0
        val bg = StudioRenderer.render(d, only = { !isForeground(it) })
        // her resim için: üstünde durduğu arka planların ortalaması
        val bgFor = HashMap<Int, MutableList<Int>>()
        var changed = 0
        for (e in d.elements) {
            if (!isForeground(e)) continue
            val r = StudioRenderer.bounds(d, e)
            val under = com.matali.kadran.ColorTools.average(bg, r) ?: continue
            if (e.kind == Kind.TEXT) {
                val c = com.matali.kadran.ColorTools.readableOn(under, e.textColor(), 4.5)
                if (c != e.textColor()) { e.setTextColor(c); changed++ }
                continue
            }
            for (idx in e.imageRefs().distinct()) bgFor.getOrPut(idx) { mutableListOf() } += under
        }
        for ((idx, unders) in bgFor) {
            val img = d.images.getOrNull(idx) ?: continue
            if (!img.supported) continue
            val base = originals[idx] ?: img.bitmap()
            val own = com.matali.kadran.ColorTools.average(base) ?: continue
            val avg = android.graphics.Color.rgb(
                unders.map { android.graphics.Color.red(it) }.average().toInt(),
                unders.map { android.graphics.Color.green(it) }.average().toInt(),
                unders.map { android.graphics.Color.blue(it) }.average().toInt(),
            )
            val lOwn = com.matali.kadran.ColorTools.luminance(own)
            val worst = unders.minOf { com.matali.kadran.ColorTools.contrast(lOwn, com.matali.kadran.ColorTools.luminance(it)) }
            if (worst >= 3.0) continue
            // rengin tonu korunur, sadece açılır/koyulaşır; olmazsa beyaz/siyah
            val target = com.matali.kadran.ColorTools.readableOn(avg, brightest(base, own), 4.5)
            originals.putIfAbsent(idx, base)
            d.images[idx] = HImage.of(ImageOps.tint(base, target))
            changed++
        }
        d.rebuild()
        return changed
    }

    /** Resmin en açık tonu (boyamada beyaz noktaların rengi olur). */
    private fun brightest(b: Bitmap, fallback: Int): Int {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(fallback, hsv)
        hsv[2] = 1f
        return android.graphics.Color.HSVToColor(hsv)
    }

    private fun showLayers() {
        val d = doc ?: return
        val items = d.elements.map { label(it) }.toTypedArray()
        MaterialAlertDialogBuilder(this).setTitle(R.string.studio_layers)
            .setItems(items) { _, i -> selected = i; refresh() }
            .setNegativeButton(R.string.studio_cancel, null).show()
    }

    private fun label(e: Element): String {
        val kind = getString(
            when (e.kind) {
                Kind.IMAGE -> if (doc?.let { d -> e.imageRefs().firstOrNull()?.let { d.images.getOrNull(it)?.width == d.size } } == true) R.string.studio_kind_background else R.string.studio_kind_image
                Kind.DIGIT -> R.string.studio_kind_digit
                Kind.NUMBER -> R.string.studio_kind_number
                Kind.HAND -> R.string.studio_kind_hand
                Kind.TEXT -> R.string.studio_kind_text
                Kind.BAR -> R.string.studio_kind_bar
                Kind.ARC -> R.string.studio_kind_arc
                Kind.WIDGET -> R.string.studio_kind_widget
                Kind.OTHER -> R.string.studio_kind_other
            },
        )
        val src = sourceLabel(e.source)
        val prefix = if (e.widget != null) "  · " else ""
        return prefix + if (src != null) "$kind · $src" else kind
    }

    private fun sourceLabel(s: Int): String? {
        fun g(id: Int) = getString(id)
        val tens = g(R.string.studio_tens); val ones = g(R.string.studio_ones)
        return when (s) {
            59 -> "${g(R.string.studio_src_hour)} ($tens)"; 60 -> "${g(R.string.studio_src_hour)} ($ones)"
            61 -> "${g(R.string.studio_src_minute)} ($tens)"; 62 -> "${g(R.string.studio_src_minute)} ($ones)"
            63 -> "${g(R.string.studio_src_second)} ($tens)"; 64 -> "${g(R.string.studio_src_second)} ($ones)"
            70 -> "${g(R.string.studio_src_day)} ($tens)"; 71 -> "${g(R.string.studio_src_day)} ($ones)"
            51 -> g(R.string.studio_src_month); 52, 231 -> g(R.string.studio_src_weekday)
            150, 151, 12 -> g(R.string.studio_src_hour); 152, 153, 13 -> g(R.string.studio_src_minute); 154, 14 -> g(R.string.studio_src_second)
            0 -> g(R.string.studio_src_steps); 2 -> g(R.string.studio_src_heart); 9 -> g(R.string.studio_src_battery)
            -1 -> null
            else -> "#$s"
        }
    }

    // ---------------- kaydet ----------------

    private fun askName(then: () -> Unit) {
        val d = doc ?: return
        val input = EditText(this).apply {
            setText(d.title); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine(); selectAll()
        }
        val box = LinearLayout(this).apply { setPadding(48, 16, 48, 0); addView(input, LinearLayout.LayoutParams(-1, -2)) }
        MaterialAlertDialogBuilder(this).setTitle(R.string.studio_name_title).setView(box)
            .setPositiveButton(R.string.studio_save) { _, _ ->
                val name = input.text.toString().trim().ifEmpty { d.title }.take(40)
                if (name != d.title) { d.title = name; file = null }
                then()
            }
            .setNegativeButton(R.string.studio_cancel, null).show()
    }

    private fun save(send: Boolean) {
        val d = doc ?: return
        progress.visibility = View.VISIBLE
        val target = file ?: uniqueFile(d.title)
        io.execute {
            val r = runCatching {
                val bytes = d.save { size -> StudioRenderer.render(d, size) }
                target.writeBytes(bytes)
                target
            }
            main.post {
                progress.visibility = View.GONE
                r.onSuccess { f ->
                    file = f; dirty = false
                    title = d.title
                    Toast.makeText(this, getString(R.string.studio_saved, d.title), Toast.LENGTH_SHORT).show()
                    if (send) {
                        val uri = FileProvider.getUriForFile(this, packageName + ".screenshot_provider", f)
                        Watch.install(this, uri)
                    }
                }.onFailure {
                    val msg = if (it is IllegalArgumentException && it.message?.contains("layout") == true) getString(R.string.studio_too_big)
                    else getString(R.string.kadran_build_error, it.message ?: it.javaClass.simpleName)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun uniqueFile(title: String): File {
        val base = title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "kadran" }
        var f = File(dir(this), "$base.hwt")
        var n = 2
        while (f.exists()) { f = File(dir(this), "$base $n.hwt"); n++ }
        return f
    }
}
