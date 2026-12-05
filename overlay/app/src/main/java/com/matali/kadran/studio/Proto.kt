package com.matali.kadran.studio

import java.io.ByteArrayOutputStream

/**
 * Çok basit protobuf ağacı. Bilinmeyen alanlar olduğu gibi korunur; sadece açtığımız
 * (mesaj olarak çözdüğümüz) alanlar yeniden yazılır.
 */
class PField(val field: Int, val wire: Int) {
    /** wire 0 için değer */
    var num: Long = 0
    /** wire 1/2/5 için ham bayt */
    var raw: ByteArray = EMPTY
    /** wire 2 alan mesaj olarak açıldıysa alt alanlar */
    var children: MutableList<PField>? = null

    val isMessage get() = children != null

    /** Ham baytı mesaj olarak açar (bir kez). */
    fun msg(): MutableList<PField> {
        children?.let { return it }
        val c = Proto.parse(raw)
        children = c
        return c
    }

    fun bytes(): ByteArray = children?.let { Proto.encode(it) } ?: raw

    fun text(): String = String(bytes(), Charsets.UTF_8)

    fun deepCopy(): PField {
        val n = PField(field, wire)
        n.num = num
        n.raw = bytes()
        children?.let { n.children = it.mapTo(mutableListOf()) { c -> c.deepCopy() } }
        return n
    }

    companion object {
        val EMPTY = ByteArray(0)
        fun int(field: Int, v: Long) = PField(field, 0).apply { num = if (v < 0) v and 0xFFFFFFFFL else v }
        fun bytes(field: Int, d: ByteArray) = PField(field, 2).apply { raw = d }
        fun message(field: Int, vararg c: PField) = PField(field, 2).apply { children = c.toMutableList() }
        fun text(field: Int, s: String) = bytes(field, s.toByteArray(Charsets.UTF_8))
    }
}

object Proto {
    class BadData : Exception("bad protobuf")

    fun parse(b: ByteArray): MutableList<PField> {
        val out = mutableListOf<PField>()
        var i = 0
        fun varint(): Long {
            var v = 0L; var s = 0
            while (true) {
                if (i >= b.size || s > 63) throw BadData()
                val c = b[i++].toInt() and 0xFF
                v = v or ((c and 0x7F).toLong() shl s)
                s += 7
                if (c and 0x80 == 0) return v
            }
        }
        while (i < b.size) {
            val key = varint()
            val f = (key ushr 3).toInt()
            val w = (key and 7).toInt()
            if (f <= 0) throw BadData()
            val p = PField(f, w)
            when (w) {
                0 -> p.num = varint()
                2 -> {
                    val n = varint()
                    if (n < 0 || i + n > b.size) throw BadData()
                    p.raw = b.copyOfRange(i, i + n.toInt()); i += n.toInt()
                }
                5 -> { if (i + 4 > b.size) throw BadData(); p.raw = b.copyOfRange(i, i + 4); i += 4 }
                1 -> { if (i + 8 > b.size) throw BadData(); p.raw = b.copyOfRange(i, i + 8); i += 8 }
                else -> throw BadData()
            }
            out.add(p)
        }
        return out
    }

    fun encode(list: List<PField>): ByteArray {
        val o = ByteArrayOutputStream()
        for (p in list) {
            writeVarint(o, (p.field.toLong() shl 3) or p.wire.toLong())
            when (p.wire) {
                0 -> writeVarint(o, p.num)
                2 -> { val d = p.bytes(); writeVarint(o, d.size.toLong()); o.write(d) }
                else -> o.write(p.raw)
            }
        }
        return o.toByteArray()
    }

    private fun writeVarint(o: ByteArrayOutputStream, v0: Long) {
        var v = v0
        while (true) {
            val b = (v and 0x7F).toInt()
            v = v ushr 7
            if (v == 0L) { o.write(b); return }
            o.write(b or 0x80)
        }
    }

    // --------- küçük yardımcılar ---------

    fun first(list: List<PField>, field: Int): PField? = list.firstOrNull { it.field == field }
    fun all(list: List<PField>, field: Int): List<PField> = list.filter { it.field == field }

    /** int32 olarak okur (eksi sayılar uint32 ya da int64 olarak yazılmış olabilir). */
    fun int(list: List<PField>, field: Int, def: Int = 0): Int = first(list, field)?.takeIf { it.wire == 0 }?.num?.toInt() ?: def

    /** Alanı yazar; yoksa ekler. Eksi sayılar uint32 biçiminde (örnek kadranlardaki gibi). */
    fun setInt(list: MutableList<PField>, field: Int, v: Int) {
        val p = first(list, field)
        val stored = v.toLong() and 0xFFFFFFFFL
        if (p != null && p.wire == 0) p.num = stored
        else {
            val n = PField(field, 0).apply { num = stored }
            // alan sırasını korumak için doğru yere ekle
            val idx = list.indexOfFirst { it.field > field }
            if (idx < 0) list.add(n) else list.add(idx, n)
        }
    }

    fun sub(list: List<PField>, field: Int): MutableList<PField>? = first(list, field)?.takeIf { it.wire == 2 }?.let {
        runCatching { it.msg() }.getOrNull()
    }
}
