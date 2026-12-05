package com.matali.kadran.studio

import android.graphics.Bitmap
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Kadrandaki bir resim. Değiştirilmemiş resimler kendi ham baytlarıyla geri yazılır. */
class HImage(val format: Int, val width: Int, val height: Int, private val original: ByteArray?, bitmap: Bitmap?) {
    private var cached: Bitmap? = bitmap

    /** Saate yazılacak baytlar (8 baytlık başlık dahil). */
    val encoded: ByteArray by lazy { original ?: encode(cached!!) }

    val supported get() = format == ARGB8888

    fun bitmap(): Bitmap {
        cached?.let { return it }
        val b = if (supported) decode(original!!, width, height) else placeholder(width, height)
        cached = b
        return b
    }

    companion object {
        const val ARGB8888 = 0x8888
        private const val MARKER = 0x23456789

        fun of(bitmap: Bitmap) = HImage(ARGB8888, bitmap.width, bitmap.height, null, bitmap)

        private fun decode(data: ByteArray, w: Int, h: Int): Bitmap {
            val px = IntArray(w * h)
            val buf = ByteBuffer.wrap(data, 8, data.size - 8).order(ByteOrder.LITTLE_ENDIAN)
            var o = 0
            while (buf.remaining() >= 4 && o < px.size) {
                val word = buf.int
                if (word == MARKER && buf.remaining() >= 8) {
                    val value = buf.int
                    val count = buf.int
                    val end = minOf(px.size, o + count)
                    while (o < end) px[o++] = value
                } else px[o++] = word
            }
            // BGRA (küçük uç) kelimesi = Android'in ARGB tamsayısı (önçarpımsız)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.setPixels(px, 0, w, 0, 0, w, h)
            return bmp
        }

        fun encode(b: Bitmap): ByteArray {
            val w = b.width; val h = b.height
            val px = IntArray(w * h)
            b.getPixels(px, 0, w, 0, 0, w, h)
            for (i in px.indices) if (px[i] ushr 24 == 0) px[i] = 0
            val out = ByteArrayOutputStream(px.size)
            val head = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0x2345.toShort()).putShort(ARGB8888.toShort()).putShort(w.toShort()).putShort(h.toShort())
            out.write(head.array())
            val word = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            var i = 0
            while (i < px.size) {
                val v = px[i]
                var j = i
                while (j < px.size && px[j] == v) j++
                val n = j - i
                if (n >= 4 || v == MARKER) {
                    word.clear(); word.putInt(MARKER).putInt(v).putInt(n); out.write(word.array(), 0, 12)
                } else repeat(n) { word.clear(); word.putInt(v); out.write(word.array(), 0, 4) }
                i = j
            }
            return out.toByteArray()
        }

        private fun placeholder(w: Int, h: Int): Bitmap {
            val bmp = Bitmap.createBitmap(maxOf(1, w), maxOf(1, h), Bitmap.Config.ARGB_8888)
            bmp.eraseColor(0x55888888)
            return bmp
        }
    }
}

enum class Kind { TEXT, IMAGE, DIGIT, NUMBER, HAND, BAR, ARC, WIDGET, OTHER }

/**
 * Düzenlenebilir bir parça. [layer] katmanın kendisi, [body] çizim ayarları,
 * [container] katmanın durduğu liste (grup, seçenek ya da widget).
 */
class Element(
    val kind: Kind,
    val layer: PField,
    val body: MutableList<PField>,
    val container: MutableList<PField>,
    val group: Int,
    val widget: Element? = null,
    val widgetNode: PField? = null,
) {
    val children = mutableListOf<Element>()

    /** Konumu tutan alan (nokta ya da dikdörtgen). */
    private val posField: Int
        get() = when (kind) {
            Kind.TEXT -> 1
            Kind.NUMBER -> 3
            Kind.WIDGET -> 5
            else -> 2
        }

    fun pos(): MutableList<PField>? = Proto.sub(body, posField)

    val x get() = pos()?.let { Proto.int(it, 1) } ?: 0
    val y get() = pos()?.let { Proto.int(it, 2) } ?: 0
    val rectW get() = pos()?.let { Proto.int(it, 3) } ?: 0
    val rectH get() = pos()?.let { Proto.int(it, 4) } ?: 0

    val source get() = when (kind) {
        Kind.DIGIT, Kind.BAR -> Proto.int(body, 3)
        Kind.NUMBER, Kind.TEXT -> Proto.int(body, 5)
        Kind.HAND -> Proto.int(body, 6)
        Kind.ARC -> Proto.int(body, 8)
        else -> -1
    }

    /** Resim adları ("001" gibi) → sıra numarası (0'dan). */
    fun imageRefs(): List<Int> = if (kind == Kind.TEXT || kind == Kind.WIDGET || kind == Kind.OTHER) emptyList()
    else Proto.all(body, 1).mapNotNull { HwtDocument.refIndex(it) }

    fun setImageRef(position: Int, index: Int) {
        val refs = Proto.all(body, 1)
        refs.getOrNull(position)?.let { it.raw = HwtDocument.refName(index); it.children = null }
    }

    fun moveBy(dx: Int, dy: Int) {
        if (dx == 0 && dy == 0) return
        if (kind == Kind.WIDGET) {
            children.forEach { it.moveBy(dx, dy) }
        }
        pos()?.let { p ->
            Proto.setInt(p, 1, Proto.int(p, 1) + dx)
            Proto.setInt(p, 2, Proto.int(p, 2) + dy)
        }
        if (kind == Kind.ARC) Proto.sub(body, 3)?.let { c ->
            Proto.setInt(c, 1, Proto.int(c, 1) + dx)
            Proto.setInt(c, 2, Proto.int(c, 2) + dy)
        }
    }

    fun setRect(w: Int, h: Int) {
        pos()?.let { Proto.setInt(it, 3, w); Proto.setInt(it, 4, h) }
    }

    fun pivot(): Pair<Int, Int> = Proto.sub(body, 3)?.let { Proto.int(it, 1) to Proto.int(it, 2) } ?: (0 to 0)

    fun setPivot(px: Int, py: Int) {
        Proto.sub(body, 3)?.let { Proto.setInt(it, 1, px); Proto.setInt(it, 2, py) }
    }

    /** Metin rengi (RGBA). */
    fun textColor(): Int = Proto.sub(body, 2)?.let {
        android.graphics.Color.argb(Proto.int(it, 4, 255), Proto.int(it, 1), Proto.int(it, 2), Proto.int(it, 3))
    } ?: 0xFFFFFFFF.toInt()

    fun setTextColor(c: Int) {
        Proto.sub(body, 2)?.let {
            Proto.setInt(it, 1, android.graphics.Color.red(c)); Proto.setInt(it, 2, android.graphics.Color.green(c))
            Proto.setInt(it, 3, android.graphics.Color.blue(c)); Proto.setInt(it, 4, android.graphics.Color.alpha(c))
        }
    }
}

/** Açılmış bir .hwt dosyası: düzen ağacı + resimler + paket içindeki diğer dosyalar. */
class HwtDocument private constructor(
    private val entries: LinkedHashMap<String, ByteArray>,
    private val innerZip: LinkedHashMap<String, ByteArray>?,
    private val version: Int,
    private val preamble: ByteArray,
    var layout: MutableList<PField>,
    val images: MutableList<HImage>,
) {
    var title: String = descriptionField("title") ?: "Kadran"
    val screen: String = descriptionField("screen") ?: "HWHD09"
    val size: Int = SCREENS[screen] ?: 466

    var elements: List<Element> = emptyList()
        private set

    init { rebuild() }

    private fun descriptionField(tag: String): String? {
        val xml = entries["description.xml"]?.toString(Charsets.UTF_8) ?: return null
        return Regex("<$tag>([^<]*)</$tag>").find(xml)?.groupValues?.get(1)?.let { unescape(it) }
    }

    // ---------------- parçaları çıkar ----------------

    fun groups(): List<PField> = Proto.all(layout, 1)

    /** Düzen ağacından parça listesini yeniden kurar (her değişiklikten sonra). */
    fun rebuild() {
        val out = mutableListOf<Element>()
        for (g in groups()) {
            val gl = runCatching { g.msg() }.getOrNull() ?: continue
            val label = Proto.int(gl, 1)
            for (l in Proto.all(gl, 5)) read(l, gl, label, null)?.let { out += it }
            // seçenekli (stil) kadranlar: seçili stili göster
            val options = Proto.all(gl, 7)
            if (options.isNotEmpty()) {
                val wanted = Proto.int(gl, 3)
                val opt = options.firstOrNull { o -> runCatching { Proto.int(o.msg(), 1) == wanted }.getOrDefault(false) } ?: options[0]
                val ol = runCatching { opt.msg() }.getOrNull()
                if (ol != null) for (l in Proto.all(ol, 2)) read(l, ol, label, null)?.let { out += it }
            }
            for (w in Proto.all(gl, 8)) {
                val wl = runCatching { w.msg() }.getOrNull() ?: continue
                if (Proto.sub(wl, 5) == null) continue
                val widget = Element(Kind.WIDGET, w, wl, gl, label, null, w)
                out += widget
                for (l in Proto.all(wl, 6)) read(l, wl, label, widget)?.let { widget.children += it; out += it }
            }
        }
        elements = out
    }

    private fun read(layer: PField, container: MutableList<PField>, group: Int, widget: Element?): Element? {
        val ll = runCatching { layer.msg() }.getOrNull() ?: return null
        val content = ll.firstOrNull { it.wire == 2 && it.field >= 3 } ?: return null
        val body = runCatching { content.msg() }.getOrNull() ?: return null
        val kind = when (content.field) {
            3 -> Kind.TEXT; 4 -> Kind.IMAGE; 5 -> Kind.DIGIT; 6 -> Kind.NUMBER
            8 -> Kind.HAND; 9 -> Kind.BAR; 10 -> Kind.ARC; else -> Kind.OTHER
        }
        return Element(kind, layer, body, container, group, widget)
    }

    // ---------------- düzenleme ----------------

    /** Yeni resim ekler, sıra numarasını döndürür. */
    fun addImage(b: Bitmap): Int {
        images += HImage.of(b)
        return images.size - 1
    }

    /** Bir resmi değiştirir. Aynı resmi kullanan başka parça varsa yeni kopya eklenir. */
    fun replaceImage(element: Element, position: Int, b: Bitmap) {
        val idx = element.imageRefs().getOrNull(position) ?: return
        val shared = elements.any { it !== element && idx in it.imageRefs() } ||
            element.imageRefs().count { it == idx } > 1 || groupPreviewIndex() == idx
        if (shared) element.setImageRef(position, addImage(b)) else images[idx] = HImage.of(b)
    }

    /** Arka plan grubuna yeni bir resim katmanı ekler (en üste). */
    fun addImageLayer(b: Bitmap, x: Int, y: Int, asBackground: Boolean = false): Element? {
        val g = groups().firstOrNull() ?: return null
        val gl = g.msg()
        val idx = addImage(b)
        val count = Proto.all(gl, 5).size
        val body = PField.message(
            4,
            PField.bytes(1, refName(idx)),
            PField.message(2, PField.int(1, x.toLong()), PField.int(2, y.toLong())),
            PField.int(5, 0),
        )
        val layer = PField.message(5, PField.int(1, count.toLong()), PField.int(2, 1), body)
        if (asBackground) {
            // büyük resim: asıl arka planın hemen üstüne, süslerin ve rakamların altına
            val firstLayer = gl.indexOfFirst { it.field == 5 }
            if (firstLayer >= 0) gl.add(firstLayer + 1, layer) else gl.add(layer)
        } else {
            // katmanlar grup içinde son 5 numaralı alandan sonra gelir
            val lastLayer = gl.indexOfLast { it.field == 5 }
            if (lastLayer >= 0) gl.add(lastLayer + 1, layer) else gl.add(layer)
        }
        renumber(gl, 5)
        rebuild()
        return elements.firstOrNull { it.layer === layer }
    }

    fun delete(e: Element) {
        if (e.kind == Kind.WIDGET) {
            e.widgetNode?.let { e.container.remove(it) }
        } else {
            e.container.remove(e.layer)
            renumber(e.container, e.layer.field)
        }
        rebuild()
    }

    /** Katmanı bir öne (+1) ya da arkaya (-1) taşır (aynı grup içinde). */
    fun reorder(e: Element, delta: Int): Boolean {
        if (e.kind == Kind.WIDGET) return false
        val field = e.layer.field
        val same = e.container.withIndex().filter { it.value.field == field }
        val pos = same.indexOfFirst { it.value === e.layer }
        val target = pos + delta
        if (pos < 0 || target !in same.indices) return false
        val a = same[pos].index; val b = same[target].index
        e.container[a] = same[target].value
        e.container[b] = same[pos].value
        renumber(e.container, field)
        rebuild()
        return true
    }

    /** Katmanların 1 numaralı "sıra" alanını 0,1,2… yapar. */
    private fun renumber(container: MutableList<PField>, field: Int) {
        var i = 0
        for (p in container) if (p.field == field && p.wire == 2) {
            runCatching { Proto.setInt(p.msg(), 1, i++) }
        }
    }

    // ---------------- geri al ----------------

    class Snapshot(val layout: ByteArray, val images: List<HImage>, val title: String)

    fun snapshot() = Snapshot(Proto.encode(layout), images.toList(), title)

    fun restore(s: Snapshot) {
        layout = Proto.parse(s.layout)
        images.clear(); images.addAll(s.images)
        title = s.title
        rebuild()
    }

    // ---------------- kaydet ----------------

    /** Arka plan grubunun tam ekran önizleme resmi (varsa). */
    fun groupPreviewIndex(): Int? = groups().firstOrNull()?.let { g ->
        runCatching { Proto.first(g.msg(), 4)?.let { refIndex(it) } }.getOrNull()
    }

    fun save(preview: (Int) -> Bitmap): ByteArray {
        // önizleme resimlerini güncelle (resim 001 küçük önizleme, grup önizlemesi tam ekran)
        val used = elements.flatMap { it.imageRefs() }.toSet()
        if (images.isNotEmpty() && 0 !in used) {
            val t = images[0]
            images[0] = HImage.of(preview(maxOf(t.width, 1)).let { if (it.width == t.width && it.height == t.height) it else Bitmap.createScaledBitmap(it, t.width, t.height, true) })
        }
        groupPreviewIndex()?.takeIf { it in images.indices && it !in used }?.let { i ->
            val p = images[i]
            images[i] = HImage.of(Bitmap.createScaledBitmap(preview(size), p.width, p.height, true))
        }
        // başlıklar
        for (p in layout) if ((p.field == 2 || p.field == 3) && p.wire == 2 && !p.isMessage) p.raw = title.toByteArray(Charsets.UTF_8)

        val bin = buildBin()
        val watchface = if (innerZip != null) {
            innerZip["watchface.bin"] = bin
            zip(innerZip)
        } else bin
        val out = LinkedHashMap(entries)
        out["com.huawei.watchface"] = watchface
        out["description.xml"] = descriptionWithTitle()
        val big = preview(size)
        out["preview/cover.jpg"] = jpeg(big, 960)
        out["preview/icon_small.jpg"] = jpeg(big, 390)
        out.remove("hashCode")
        return zip(out)
    }

    private fun buildBin(): ByteArray {
        val layoutBytes = Proto.encode(layout)
        require(layoutBytes.size <= 0xFFFF) { "layout too big" }
        val data = ByteArrayOutputStream()
        data.write(preamble)
        val table = ByteBuffer.allocate(images.size * 8).order(ByteOrder.LITTLE_ENDIAN)
        for (img in images) {
            val e = img.encoded
            table.putInt(data.size()).putInt(e.size)
            data.write(e)
        }
        val dataBytes = data.toByteArray()
        val header = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(version.toShort()).putShort(layoutBytes.size.toShort())
            .putInt(table.capacity()).putInt(dataBytes.size).putInt(0)
        val o = ByteArrayOutputStream()
        o.write(header.array()); o.write(layoutBytes); o.write(table.array()); o.write(dataBytes)
        return o.toByteArray()
    }

    private fun descriptionWithTitle(): ByteArray {
        val t = escape(title)
        var xml = entries["description.xml"]?.toString(Charsets.UTF_8)
            ?: "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<HwTheme>\n  <title></title>\n  <title-cn></title-cn>\n  <screen>$screen</screen>\n  <version>2.1.1</version>\n</HwTheme>\n"
        xml = xml.replace(Regex("<title>[^<]*</title>"), "<title>$t</title>")
            .replace(Regex("<title-cn>[^<]*</title-cn>"), "<title-cn>$t</title-cn>")
        return xml.toByteArray(Charsets.UTF_8)
    }

    companion object {
        val SCREENS = mapOf("HWHD09" to 466, "HWHD08" to 466, "HWHD02" to 454, "HWHD01" to 454)

        fun refIndex(p: PField): Int? {
            if (p.wire != 2) return null
            val s = p.bytes()
            if (s.size != 3 || s.any { it < '0'.code.toByte() || it > '9'.code.toByte() }) return null
            return String(s, Charsets.US_ASCII).toInt() - 1
        }

        fun refName(index: Int) = String.format("%03d", index + 1).toByteArray(Charsets.US_ASCII)

        fun open(bytes: ByteArray): HwtDocument {
            val entries = unzip(bytes)
            val wf = entries["com.huawei.watchface"] ?: throw IllegalArgumentException("not a watch face")
            var inner: LinkedHashMap<String, ByteArray>? = null
            val bin = if (wf.size > 2 && wf[0] == 'P'.code.toByte() && wf[1] == 'K'.code.toByte()) {
                inner = unzip(wf)
                inner["watchface.bin"] ?: throw IllegalArgumentException("no watchface.bin")
            } else wf
            val h = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
            val version = h.short.toInt() and 0xFFFF
            val layoutLen = h.short.toInt() and 0xFFFF
            val tableLen = h.int
            val dataLen = h.int
            require(16 + layoutLen + tableLen + dataLen.toLong() <= bin.size) { "bad sizes" }
            val layout = Proto.parse(bin.copyOfRange(16, 16 + layoutLen))
            val table = ByteBuffer.wrap(bin, 16 + layoutLen, tableLen).order(ByteOrder.LITTLE_ENDIAN)
            val dataStart = 16 + layoutLen + tableLen
            val images = mutableListOf<HImage>()
            repeat(tableLen / 8) {
                val off = table.int; val len = table.int
                val start = dataStart + off
                val d = bin.copyOfRange(start, start + len)
                val ih = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)
                ih.short
                val fmt = ih.short.toInt() and 0xFFFF
                val w = ih.short.toInt() and 0xFFFF
                val hh = ih.short.toInt() and 0xFFFF
                images += HImage(fmt, w, hh, d, null)
            }
            val firstOff = if (tableLen >= 8) ByteBuffer.wrap(bin, 16 + layoutLen, 4).order(ByteOrder.LITTLE_ENDIAN).int else 8
            val preamble = bin.copyOfRange(dataStart, dataStart + firstOff.coerceIn(0, 64))
            return HwtDocument(entries, inner, version, preamble, layout, images)
        }

        fun unzip(b: ByteArray): LinkedHashMap<String, ByteArray> {
            val out = LinkedHashMap<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(b)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (!e.isDirectory) out[e.name] = z.readBytes()
                }
            }
            return out
        }

        fun zip(entries: Map<String, ByteArray>): ByteArray {
            val bos = ByteArrayOutputStream()
            ZipOutputStream(bos).use { z ->
                for ((n, d) in entries) { z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() }
            }
            return bos.toByteArray()
        }

        fun jpeg(b: Bitmap, size: Int): ByteArray {
            val flat = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(flat).apply {
                drawColor(android.graphics.Color.BLACK)
                drawBitmap(Bitmap.createScaledBitmap(b, size, size, true), 0f, 0f, null)
            }
            val o = ByteArrayOutputStream()
            flat.compress(Bitmap.CompressFormat.JPEG, 90, o)
            return o.toByteArray()
        }

        private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
    }
}
