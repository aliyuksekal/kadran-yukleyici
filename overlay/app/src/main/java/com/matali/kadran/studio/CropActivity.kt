package com.matali.kadran.studio

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/** Resim kırpma ekranı: yakınlaştır, kaydır, döndür, ayna; çerçeve oranı seçimi. */
class CropActivity : AbstractGBActivity() {
    companion object {
        const val EXTRA_W = "target_w"
        const val EXTRA_H = "target_h"
        const val EXTRA_MAX = "max_side"
        const val RESULT_PATH = "path"

        fun intent(context: Context, uri: Uri, targetW: Int, targetH: Int, maxSide: Int) =
            Intent(context, CropActivity::class.java).setData(uri)
                .putExtra(EXTRA_W, targetW).putExtra(EXTRA_H, targetH).putExtra(EXTRA_MAX, maxSide)
    }

    private lateinit var crop: CropView
    private var targetW = 0
    private var targetH = 0
    private var maxSide = 466
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.kadran_crop)
        title = getString(R.string.kadran_crop_title)
        crop = findViewById(R.id.kadran_crop_view)
        targetW = intent.getIntExtra(EXTRA_W, 0)
        targetH = intent.getIntExtra(EXTRA_H, 0)
        maxSide = intent.getIntExtra(EXTRA_MAX, 466)

        val chips = findViewById<ChipGroup>(R.id.kadran_crop_ratio)
        fun addChip(label: Int, checked: Boolean, apply: () -> Unit) {
            val c = Chip(this).apply {
                id = View.generateViewId(); setText(label); isCheckable = true; isChecked = checked
                setOnClickListener { apply() }
            }
            chips.addView(c)
            if (checked) apply()
        }
        val hasTarget = targetW > 0 && targetH > 0
        if (hasTarget) addChip(R.string.kadran_crop_part, true) { crop.circle = false; crop.aspect = targetW.toFloat() / targetH }
        addChip(R.string.kadran_crop_free, false) { crop.circle = false; crop.aspect = null }
        addChip(R.string.kadran_crop_square, !hasTarget) { crop.circle = false; crop.aspect = 1f }
        addChip(R.string.kadran_crop_circle, false) { crop.circle = true; crop.aspect = 1f }
        addChip(R.string.kadran_crop_wide, false) { crop.circle = false; crop.aspect = 16f / 9f }

        findViewById<MaterialButton>(R.id.kadran_crop_rotate).setOnClickListener { crop.rotate90() }
        findViewById<MaterialButton>(R.id.kadran_crop_flip).setOnClickListener { crop.flip() }
        findViewById<MaterialButton>(R.id.kadran_crop_reset).setOnClickListener { crop.fit() }
        findViewById<MaterialButton>(R.id.kadran_crop_done).setOnClickListener { finishCrop() }

        val uri = intent.data ?: run { finish(); return }
        io.execute {
            val b = runCatching { load(uri) }.getOrNull()
            main.post {
                if (b == null) { Toast.makeText(this, R.string.kadran_crop_failed, Toast.LENGTH_LONG).show(); finish() }
                else crop.bitmap = b
            }
        }
    }

    override fun onDestroy() { io.shutdown(); super.onDestroy() }

    private fun load(uri: Uri): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= 2048) sample *= 2
        val b = contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }!!
        return b.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun finishCrop() {
        val f = crop.frame
        if (f.isEmpty) return
        val a = f.width() / f.height()
        val lockedToTarget = targetW > 0 && targetH > 0 && crop.aspect != null &&
            kotlin.math.abs(crop.aspect!! - targetW.toFloat() / targetH) < 0.01f && !crop.circle
        val (w, h) = if (lockedToTarget) targetW to targetH else {
            // kaynakta ne kadar piksel varsa o kadar, ama en fazla maxSide
            val across = crop.sourcePixelsAcross().coerceAtLeast(8f)
            val longSide = minOf(maxSide.toFloat(), if (a >= 1) across else across / a)
            if (a >= 1) longSide.roundToInt() to (longSide / a).roundToInt().coerceAtLeast(1)
            else (longSide * a).roundToInt().coerceAtLeast(1) to longSide.roundToInt()
        }
        val out = crop.crop(w, h) ?: return
        val file = File(cacheDir, "kadran_crop_${System.currentTimeMillis()}.png")
        file.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        setResult(RESULT_OK, Intent().putExtra(RESULT_PATH, file.path))
        finish()
    }
}
