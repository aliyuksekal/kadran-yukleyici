package com.matali.kadran

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Kadran şablonları. PROBE: ilk denemede kullanılan en basit kadran. */
enum class FaceTemplate { PROBE, DIGITAL, ANALOG, MINIMAL }

enum class BackgroundType { SOLID, GRADIENT, PHOTO }

/** Kullanıcının düzenlediği bir kadranın bütün ayarları. */
data class FaceStyle(
    val id: String,
    val template: FaceTemplate,
    val name: String,
    val bgType: BackgroundType = BackgroundType.SOLID,
    val bgColor1: Int = 0xFF101830.toInt(),
    val bgColor2: Int = 0xFF3A1C71.toInt(),
    val photoPath: String? = null,
    val mainColor: Int = 0xFFFFFFFF.toInt(),
    val accentColor: Int = 0xFF4FD1C5.toInt(),
    val font: Int = 0,
    val showDate: Boolean = true,
    val showSeconds: Boolean = true,
    /** Her kaydetmede artar; saatte aynı adla çakışmasın diye sürüme eklenir. */
    val revision: Int = 1,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("template", template.name); put("name", name)
        put("bgType", bgType.name); put("bg1", bgColor1); put("bg2", bgColor2)
        put("photo", photoPath ?: ""); put("main", mainColor); put("accent", accentColor)
        put("font", font); put("date", showDate); put("seconds", showSeconds); put("rev", revision)
    }

    companion object {
        fun fromJson(o: JSONObject) = FaceStyle(
            id = o.getString("id"),
            template = FaceTemplate.valueOf(o.getString("template")),
            name = o.getString("name"),
            bgType = runCatching { BackgroundType.valueOf(o.getString("bgType")) }.getOrDefault(BackgroundType.SOLID),
            bgColor1 = o.optInt("bg1", 0xFF101830.toInt()),
            bgColor2 = o.optInt("bg2", 0xFF3A1C71.toInt()),
            photoPath = o.optString("photo").ifEmpty { null },
            mainColor = o.optInt("main", 0xFFFFFFFF.toInt()),
            accentColor = o.optInt("accent", 0xFF4FD1C5.toInt()),
            font = o.optInt("font", 0),
            showDate = o.optBoolean("date", true),
            showSeconds = o.optBoolean("seconds", true),
            revision = o.optInt("rev", 1),
        )
    }
}

/** Kadranları telefonda saklar. İlk açılışta 1 deneme + 3 hazır kadran oluşturur. */
object FaceStore {
    private const val PREFS = "kadran_faces"
    private const val KEY = "faces"

    fun defaults(context: Context): List<FaceStyle> = listOf(
        FaceStyle(
            id = "probe", template = FaceTemplate.PROBE,
            name = context.getString(nodomain.freeyourgadget.gadgetbridge.R.string.kadran_face_probe),
            bgColor1 = 0xFF0B1020.toInt(), mainColor = 0xFFFFFFFF.toInt(), accentColor = 0xFF4FD1C5.toInt(),
        ),
        FaceStyle(
            id = "digital", template = FaceTemplate.DIGITAL,
            name = context.getString(nodomain.freeyourgadget.gadgetbridge.R.string.kadran_face_digital),
            bgType = BackgroundType.GRADIENT, bgColor1 = 0xFF141E46.toInt(), bgColor2 = 0xFF000000.toInt(),
            mainColor = 0xFFFFFFFF.toInt(), accentColor = 0xFFFF8A3D.toInt(), font = 1,
        ),
        FaceStyle(
            id = "analog", template = FaceTemplate.ANALOG,
            name = context.getString(nodomain.freeyourgadget.gadgetbridge.R.string.kadran_face_analog),
            bgType = BackgroundType.GRADIENT, bgColor1 = 0xFF1E2A2A.toInt(), bgColor2 = 0xFF050808.toInt(),
            mainColor = 0xFFF2F2F2.toInt(), accentColor = 0xFFE53935.toInt(), font = 3,
        ),
        FaceStyle(
            id = "minimal", template = FaceTemplate.MINIMAL,
            name = context.getString(nodomain.freeyourgadget.gadgetbridge.R.string.kadran_face_minimal),
            bgColor1 = 0xFF000000.toInt(), mainColor = 0xFFFFFFFF.toInt(), accentColor = 0xFF7C4DFF.toInt(), font = 0,
        ),
    )

    fun load(context: Context): List<FaceStyle> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return defaults(context).also { save(context, it) }
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { FaceStyle.fromJson(arr.getJSONObject(it)) }
        }.getOrElse { defaults(context) }
    }

    fun save(context: Context, faces: List<FaceStyle>) {
        val arr = JSONArray().apply { faces.forEach { put(it.toJson()) } }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun get(context: Context, id: String): FaceStyle? = load(context).firstOrNull { it.id == id }

    fun put(context: Context, face: FaceStyle) {
        val list = load(context).toMutableList()
        val i = list.indexOfFirst { it.id == face.id }
        if (i >= 0) list[i] = face else list.add(face)
        save(context, list)
    }

    /** Fabrika ayarına döndürür (tek kadran). */
    fun reset(context: Context, id: String): FaceStyle? {
        val def = defaults(context).firstOrNull { it.id == id } ?: return null
        val old = get(context, id)
        val fresh = def.copy(revision = (old?.revision ?: 0) + 1)
        put(context, fresh)
        return fresh
    }
}
