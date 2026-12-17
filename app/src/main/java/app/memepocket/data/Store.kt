package app.memepocket.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** One clipped meme in the private vault. */
data class MemeItem(
    val id: String,
    val fileName: String,
    val createdAt: Long,
    val sourceApp: String,
    val favorite: Boolean,
    val trashed: Boolean,
    val trashedAt: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
) {
    val isPng: Boolean get() = fileName.endsWith(".png", ignoreCase = true)
    val mimeType: String get() = if (isPng) "image/png" else "image/jpeg"
}

/** User settings + trigger choices, persisted in SharedPreferences. */
data class MemeSettings(
    val autoCopy: Boolean = true,
    val saveToGallery: Boolean = false,
    val floatingPreview: Boolean = true,
    val previewSeconds: Int = 6,
    val imageFormatPng: Boolean = true,
    val trashAutoClearDays: Int = 30, // 0 = never
    val bubbleEnabled: Boolean = false,
    val doubleVolumeDown: Boolean = false,
    val volumeCombo: Boolean = false,
)

object SettingsStore {
    private const val PREFS = "memepocket_settings"

    fun load(context: Context): MemeSettings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return MemeSettings(
            autoCopy = p.getBoolean("auto_copy", true),
            saveToGallery = p.getBoolean("save_gallery", false),
            floatingPreview = p.getBoolean("floating_preview", true),
            previewSeconds = p.getInt("preview_seconds", 6).coerceIn(2, 15),
            imageFormatPng = p.getBoolean("format_png", true),
            trashAutoClearDays = p.getInt("trash_days", 30).coerceIn(0, 90),
            bubbleEnabled = p.getBoolean("bubble_enabled", false),
            doubleVolumeDown = p.getBoolean("double_volume_down", false),
            volumeCombo = p.getBoolean("volume_combo", false),
        )
    }

    fun save(context: Context, s: MemeSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("auto_copy", s.autoCopy)
            .putBoolean("save_gallery", s.saveToGallery)
            .putBoolean("floating_preview", s.floatingPreview)
            .putInt("preview_seconds", s.previewSeconds)
            .putBoolean("format_png", s.imageFormatPng)
            .putInt("trash_days", s.trashAutoClearDays)
            .putBoolean("bubble_enabled", s.bubbleEnabled)
            .putBoolean("double_volume_down", s.doubleVolumeDown)
            .putBoolean("volume_combo", s.volumeCombo)
            .apply()
    }

    // --- Accessibility heartbeat + last foreground app (written by the service) ---

    fun setHeartbeat(context: Context, atMs: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("a11y_heartbeat", atMs).apply()
    }

    fun heartbeat(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong("a11y_heartbeat", 0L)

    fun setLastForegroundPackage(context: Context, pkg: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("last_foreground_pkg", pkg).apply()
    }

    fun lastForegroundPackage(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("last_foreground_pkg", null)
}

/**
 * The private vault: image files in filesDir/memes, metadata in
 * filesDir/memes.json. Nothing here ever touches the gallery unless the
 * user explicitly turns that setting on (handled in the capture layer).
 */
object VaultStore {
    private val lock = Any()

    fun memesDir(context: Context): File =
        File(context.filesDir, "memes").apply { mkdirs() }

    private fun metaFile(context: Context): File = File(context.filesDir, "memes.json")

    fun fileFor(context: Context, item: MemeItem): File = File(memesDir(context), item.fileName)

    fun load(context: Context): List<MemeItem> = synchronized(lock) { loadLocked(context) }

    private fun loadLocked(context: Context): List<MemeItem> {
        val file = metaFile(context)
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            val out = ArrayList<MemeItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    MemeItem(
                        id = o.optString("id"),
                        fileName = o.optString("file"),
                        createdAt = o.optLong("createdAt"),
                        sourceApp = o.optString("source", "Screen"),
                        favorite = o.optBoolean("favorite"),
                        trashed = o.optBoolean("trashed"),
                        trashedAt = o.optLong("trashedAt"),
                        width = o.optInt("width"),
                        height = o.optInt("height"),
                        sizeBytes = o.optLong("size"),
                    ),
                )
            }
            // Drop metadata whose file vanished (e.g. storage cleared by hand).
            out.filter { it.id.isNotBlank() && File(memesDir(context), it.fileName).exists() }
                .sortedByDescending { it.createdAt }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveLocked(context: Context, items: List<MemeItem>) {
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("file", item.fileName)
                    .put("createdAt", item.createdAt)
                    .put("source", item.sourceApp)
                    .put("favorite", item.favorite)
                    .put("trashed", item.trashed)
                    .put("trashedAt", item.trashedAt)
                    .put("width", item.width)
                    .put("height", item.height)
                    .put("size", item.sizeBytes),
            )
        }
        val target = metaFile(context)
        val tmp = File(context.filesDir, "memes.json.tmp")
        tmp.writeText(arr.toString())
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    /** Writes a cropped bitmap into the vault and returns its metadata. */
    fun add(context: Context, bitmap: Bitmap, sourceApp: String, png: Boolean): MemeItem? {
        return try {
            val now = System.currentTimeMillis()
            val ext = if (png) "png" else "jpg"
            val fileName = "meme_${now}_${UUID.randomUUID().toString().take(6)}.$ext"
            val file = File(memesDir(context), fileName)
            file.outputStream().use { out ->
                if (png) {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } else {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
            }
            val item = MemeItem(
                id = UUID.randomUUID().toString(),
                fileName = fileName,
                createdAt = now,
                sourceApp = sourceApp.ifBlank { "Screen" },
                favorite = false,
                trashed = false,
                trashedAt = 0L,
                width = bitmap.width,
                height = bitmap.height,
                sizeBytes = file.length(),
            )
            synchronized(lock) {
                val items = loadLocked(context).toMutableList()
                items.add(0, item)
                saveLocked(context, items)
            }
            item
        } catch (e: Exception) {
            null
        }
    }

    private fun mutate(context: Context, transform: (MutableList<MemeItem>) -> Unit) {
        synchronized(lock) {
            val items = loadLocked(context).toMutableList()
            transform(items)
            saveLocked(context, items)
        }
    }

    fun setFavorite(context: Context, id: String, favorite: Boolean) = mutate(context) { items ->
        val idx = items.indexOfFirst { it.id == id }
        if (idx >= 0) items[idx] = items[idx].copy(favorite = favorite)
    }

    fun moveToTrash(context: Context, ids: Collection<String>) = mutate(context) { items ->
        val now = System.currentTimeMillis()
        for (i in items.indices) {
            if (items[i].id in ids) items[i] = items[i].copy(trashed = true, trashedAt = now)
        }
    }

    fun restore(context: Context, id: String) = mutate(context) { items ->
        val idx = items.indexOfFirst { it.id == id }
        if (idx >= 0) items[idx] = items[idx].copy(trashed = false, trashedAt = 0L)
    }

    fun deleteForever(context: Context, ids: Collection<String>) {
        val victims = load(context).filter { it.id in ids }
        victims.forEach { fileFor(context, it).delete() }
        mutate(context) { items -> items.removeAll { it.id in ids } }
    }

    fun clearTrash(context: Context) {
        val victims = load(context).filter { it.trashed }
        victims.forEach { fileFor(context, it).delete() }
        mutate(context) { items -> items.removeAll { it.trashed } }
    }

    /** Permanently deletes trash older than [days] (0 = keep forever). */
    fun purgeExpiredTrash(context: Context, days: Int) {
        if (days <= 0) return
        val cutoff = System.currentTimeMillis() - days.toLong() * 24 * 60 * 60 * 1000
        val victims = load(context).filter { it.trashed && it.trashedAt in 1 until cutoff }
        if (victims.isEmpty()) return
        victims.forEach { fileFor(context, it).delete() }
        val ids = victims.map { it.id }.toSet()
        mutate(context) { items -> items.removeAll { it.id in ids } }
    }
}

/** Decodes a vault image down-sampled so the grid never loads full bitmaps. */
fun decodeSampled(file: File, maxDim: Int): Bitmap? {
    if (!file.exists()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxDim || bounds.outHeight / (sample * 2) >= maxDim) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return try {
        BitmapFactory.decodeFile(file.absolutePath, opts)
    } catch (e: Exception) {
        null
    }
}
