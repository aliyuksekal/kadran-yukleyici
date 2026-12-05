package com.matali.kadran

import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.IdentityHashMap
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * [FaceSpec] tarifinden Huawei .hwt dosyası üretir (466×466, ekran kodu HWHD09).
 *
 * Biçim, topluluğun tersine mühendislik notlarına dayanır:
 * github.com/404foundOwO/huawei-watchface-editor (MIT lisansı) — FORMAT.md ve editor/core.js.
 */
object HwtBuilder {
    private const val SCREEN = "HWHD09"
    private const val VERSION = "2.1.1"
    private const val ARGB8888 = 0x8888
    private const val MARKER = 0x23456789

    private val DRAW = mapOf("text" to 0, "image" to 1, "digit" to 2, "hand" to 5)
    private val BODY = mapOf("text" to 3, "image" to 4, "digit" to 5, "hand" to 8)

    /** .hwt dosyasını yazar ve döndürür. */
    fun write(spec: FaceSpec, title: String, out: File): File {
        val preview = FaceRenderer.preview(spec)
        // Gerçek bir GT 5 kadranındaki gibi: com.huawei.watchface doğrudan ikili dosya
        val bin = buildBin(spec, title, FaceRenderer.preview(spec, 250), FaceRenderer.preview(spec, round = false))
        val description = descriptionXml(title).toByteArray(Charsets.UTF_8)
        val cover = jpeg(preview, 960)
        val icon = jpeg(preview, 390)
        out.parentFile?.mkdirs()
        out.writeBytes(
            zip(
                listOf(
                    "description.xml" to description,
                    "com.huawei.watchface" to bin,
                    "preview/cover.jpg" to cover,
                    "preview/icon_small.jpg" to icon,
                ),
            ),
        )
        return out
    }

    private fun descriptionXml(title: String): String {
        val t = xmlEscape(title)
        return """<?xml version="1.0" encoding="UTF-8"?>
<HwTheme>
  <title>$t</title>
  <title-cn>$t</title-cn>
  <author>matali</author>
  <designer>Kadran Yukleyici</designer>
  <screen>$SCREEN</screen>
  <version>$VERSION</version>
  <font>Default</font>
  <font-cn>默认</font-cn>
  <briefinfo>{}</briefinfo>
</HwTheme>
"""
    }

    // ---------------- watchface.bin ----------------

    fun buildBin(spec: FaceSpec, title: String, thumbnail: Bitmap, fullPreview: Bitmap): ByteArray {
        // Resim 001 her zaman küçük önizleme (250×250).
        val images = mutableListOf(thumbnail)
        val index = IdentityHashMap<Bitmap, Int>()
        fun ref(b: Bitmap): Int = index.getOrPut(b) { images.add(b); images.size - 1 }
        // Arka plan grubunun tam ekran önizlemesi (gerçek kadranlarda da var)
        val previewIndex = ref(fullPreview)

        val groups = sortedMapOf<Int, MutableList<ByteArray>>()
        for (l in spec.layers) {
            val list = groups.getOrPut(l.group) { mutableListOf() }
            val i = list.size
            val layer = when (l) {
                is FaceSpec.ImageLayer -> layer(i, "image", msg(imageRef(1, ref(l.image)), blob(2, point(l.x, l.y)), int(5, 0)))
                is FaceSpec.DigitLayer -> layer(
                    i, "digit",
                    msg(*l.images.map { imageRef(1, ref(it)) }.toTypedArray(), blob(2, point(l.x, l.y)), int(3, l.source), int(6, 0)),
                )
                is FaceSpec.HandLayer -> {
                    val side = 2 * maxOf(l.pivotX, l.pivotY)
                    val x = FaceSpec.CENTER - side / 2
                    layer(
                        i, "hand",
                        msg(
                            imageRef(1, ref(l.image)), blob(2, rect(x, x, side, side)), blob(3, point(l.pivotX, l.pivotY)),
                            int(4, 0), int(5, 360), int(6, l.source), int(9, 0),
                        ),
                    )
                }
                is FaceSpec.TextLayer -> layer(
                    i, "text",
                    msg(
                        blob(1, rect(l.rect.left, l.rect.top, l.rect.width(), l.rect.height())),
                        blob(2, msg(int(1, Color.red(l.color)), int(2, Color.green(l.color)), int(3, Color.blue(l.color)), int(4, Color.alpha(l.color)))),
                        int(3, l.font), int(4, 1), int(5, l.source), int(7, 0),
                    ),
                )
            }
            list.add(layer)
        }

        val parts = mutableListOf<ByteArray>()
        val order = groups.keys.sortedBy { if (it == 0) -1 else -it } // 0, sonra 2, sonra 1 (örnek kadrandaki sıra)
        for (label in order) {
            val layers = groups.getValue(label)
            val preview = if (label == 0) imageRef(4, previewIndex) else blob(4, ByteArray(0))
            val g = msg(int(1, label), int(2, 0), preview, *layers.map { blob(5, it) }.toTypedArray())
            parts.add(blob(1, g))
        }
        val titleBytes = title.toByteArray(Charsets.UTF_8)
        parts.add(blob(2, titleBytes))
        parts.add(blob(3, titleBytes))
        val layout = msg(*parts.toTypedArray())
        check(layout.size <= 0xFFFF) { "layout too big" }

        // resim verisi
        val data = ByteArrayOutputStream()
        data.write(byteArrayOf(0x55, 0x55, 0x55, 0x55, 1, 0, 0, 1))
        val table = ByteBuffer.allocate(images.size * 8).order(ByteOrder.LITTLE_ENDIAN)
        for (img in images) {
            val body = rle(bgra(img))
            val head = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0x2345.toShort()).putShort(ARGB8888.toShort())
                .putShort(img.width.toShort()).putShort(img.height.toShort()).array()
            table.putInt(data.size()).putInt(8 + body.size)
            data.write(head)
            data.write(body)
        }
        val dataBytes = data.toByteArray()
        val header = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(2).putShort(layout.size.toShort()).putInt(table.capacity()).putInt(dataBytes.size).putInt(0).array()
        return msg(header, layout, table.array(), dataBytes)
    }

    private fun layer(index: Int, kind: String, body: ByteArray) =
        msg(int(1, index), int(2, DRAW.getValue(kind)), blob(BODY.getValue(kind), body))

    /** Pikselleri BGRA (düz alfa) olarak verir. */
    private fun bgra(b: Bitmap): ByteArray {
        val w = b.width; val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        val out = ByteArray(w * h * 4)
        for (i in px.indices) {
            val c = px[i]
            val a = c ushr 24
            if (a == 0) continue
            out[i * 4] = (c and 0xFF).toByte()
            out[i * 4 + 1] = ((c shr 8) and 0xFF).toByte()
            out[i * 4 + 2] = ((c shr 16) and 0xFF).toByte()
            out[i * 4 + 3] = a.toByte()
        }
        return out
    }

    /** 32 bitlik kelimelerde tekrar sıkıştırması: MARKER, değer, adet. */
    private fun rle(raw: ByteArray): ByteArray {
        val src = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        val words = src.remaining()
        val out = ByteArrayOutputStream(raw.size / 2)
        val buf = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        var i = 0
        while (i < words) {
            val w = src.get(i)
            var j = i
            while (j < words && src.get(j) == w) j++
            val n = j - i
            if (n >= 4 || w == MARKER) {
                buf.clear(); buf.putInt(MARKER).putInt(w).putInt(n)
                out.write(buf.array(), 0, 12)
            } else {
                repeat(n) { buf.clear(); buf.putInt(w); out.write(buf.array(), 0, 4) }
            }
            i = j
        }
        return out.toByteArray()
    }

    // ---------------- protobuf yardımcıları ----------------

    private fun varint(v0: Int): ByteArray {
        var v = v0.toLong() and 0xFFFFFFFFL
        if (v0 < 0) v = v0.toLong() // eksi sayılar 10 baytlık ikiye tümleyen
        val out = ByteArrayOutputStream()
        var x = v
        while (true) {
            val b = (x and 0x7F).toInt()
            x = x ushr 7
            if (x == 0L) { out.write(b); break }
            out.write(b or 0x80)
        }
        return out.toByteArray()
    }

    private fun msg(vararg parts: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        parts.forEach { o.write(it) }
        return o.toByteArray()
    }

    private fun int(field: Int, v: Int) = msg(varint(field * 8), varint(v))
    private fun blob(field: Int, d: ByteArray) = msg(varint(field * 8 + 2), varint(d.size), d)
    private fun point(x: Int, y: Int) = msg(int(1, x), int(2, y))
    private fun rect(x: Int, y: Int, w: Int, h: Int) = msg(int(1, x), int(2, y), int(3, w), int(4, h))
    private fun imageRef(field: Int, index: Int) = blob(field, String.format("%03d", index + 1).toByteArray(Charsets.US_ASCII))

    // ---------------- zip, jpeg, sha ----------------

    private fun zip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            for ((name, data) in entries) {
                val e = ZipEntry(name)
                if (data.isEmpty()) {
                    e.method = ZipEntry.STORED; e.size = 0; e.compressedSize = 0; e.crc = CRC32().value
                }
                z.putNextEntry(e)
                z.write(data)
                z.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    private fun jpeg(b: Bitmap, size: Int): ByteArray {
        val flat = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(flat).apply {
            drawColor(Color.BLACK)
            drawBitmap(Bitmap.createScaledBitmap(b, size, size, true), 0f, 0f, null)
        }
        val o = ByteArrayOutputStream()
        flat.compress(Bitmap.CompressFormat.JPEG, 90, o)
        return o.toByteArray()
    }

    private fun xmlEscape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
