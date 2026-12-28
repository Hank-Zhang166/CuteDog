package com.cutedog.app.life

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** App-private and separate from reminders, exports and chat. All methods run on IO. */
internal class ItemStore private constructor(private val app: Context) :
    SQLiteOpenHelper(app, "item-spots.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE spots(
            id TEXT PRIMARY KEY, name TEXT NOT NULL, place TEXT NOT NULL,
            updated INTEGER NOT NULL, photo BLOB)""")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    // The home page needs only the count. No private locations, names or photos.
    fun count(): Long = android.database.DatabaseUtils.queryNumEntries(readableDatabase, "spots")

    fun list(): List<ItemSpot> {
        // Recover abandoned camera output and unsaved drafts after process death.
        val stale = System.currentTimeMillis() - 86_400_000L
        for (dir in listOf(camera, drafts)) dir.listFiles()?.forEach {
            if (it.isFile && it.lastModified() < stale) it.delete()
        }
        return readableDatabase.rawQuery(
            "SELECT id,name,place,photo IS NOT NULL,updated FROM spots ORDER BY updated DESC", null
        ).use { cursor -> buildList {
            while (cursor.moveToNext()) add(ItemSpot(cursor.getString(0), cursor.getString(1),
                cursor.getString(2), cursor.getInt(3) == 1, cursor.getLong(4)))
        } }
    }

    // A single atomic row owns the compressed photo. Replacement and deletion leave no side files.
    fun save(id: String, name: String, place: String, keepPhoto: Boolean, draft: String?) {
        require(name.isNotBlank() && place.isNotBlank())
        val fields = ContentValues().apply {
            put("id", id)
            put("name", name.trim())
            put("place", place.trim())
            put("updated", System.currentTimeMillis())
            if (draft != null) put("photo", file(drafts, draft).readBytes())
            else if (!keepPhoto) putNull("photo")
        }
        val db = writableDatabase
        if (db.update("spots", fields, "id=?", arrayOf(id)) == 0) db.insertOrThrow("spots", null, fields)
    }

    fun delete(id: String) { writableDatabase.delete("spots", "id=?", arrayOf(id)) }

    private val camera = File(app.cacheDir, "item-camera")
    private val drafts = File(app.cacheDir, "item-drafts")
    private fun file(dir: File, token: String) = File(dir, UUID.fromString(token).toString() + ".jpg")
    fun cameraUri(token: String): Uri {
        camera.mkdirs()
        return FileProvider.getUriForFile(app, app.packageName + ".item.camera", file(camera, token))
    }
    fun discardCamera(token: String) { file(camera, token).delete() }
    fun discardDraft(token: String?) { if (token != null) file(drafts, token).delete() }

    fun photo(id: String, draft: String?, limit: Int): Bitmap? {
        val bytes = if (draft != null) file(drafts, draft).readBytes() else
            readableDatabase.rawQuery("SELECT photo FROM spots WHERE id=?", arrayOf(id)).use {
                if (it.moveToFirst()) it.getBlob(0) else null
            } ?: return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        options.inSampleSize = itemSample(options.outWidth, options.outHeight, limit)
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    /** Copy only the re-encoded pixels. Neither the external URI nor GPS metadata is retained. */
    fun prepare(uri: Uri): String {
        require(uri.scheme == "content")
        fun open() = requireNotNull(app.contentResolver.openInputStream(uri))
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, options) }
        options.inSampleSize = itemSample(options.outWidth, options.outHeight, MAX_SIDE)
        options.inJustDecodeBounds = false
        val orientation = runCatching {
            open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
        }.getOrDefault(1)
        val pixels = requireNotNull(open().use { BitmapFactory.decodeStream(it, null, options) })
        val image = oriented(pixels, orientation)
        val bytes = ByteArrayOutputStream()
        try {
            // Stay well below Android's CursorWindow limit, even for very noisy images.
            for (quality in listOf(85, 65, 45)) {
                bytes.reset()
                check(image.compress(Bitmap.CompressFormat.JPEG, quality, bytes))
                if (bytes.size() <= 768 * 1024) break
            }
            check(bytes.size() in 1..768 * 1024)
        } finally { image.recycle() }
        drafts.mkdirs()
        val token = UUID.randomUUID().toString()
        val target = file(drafts, token)
        try { target.outputStream().use { bytes.writeTo(it) } }
        catch (e: Exception) { target.delete(); throw e }
        return token
    }

    private fun oriented(source: Bitmap, orientation: Int): Bitmap {
        if (orientation !in 2..8) return source
        val matrix = Matrix().apply {
            setRotate(when (orientation) {
                3, 4 -> 180f
                5, 6 -> 90f
                7, 8 -> -90f
                else -> 0f
            })
            if (orientation == 2 || orientation == 4 || orientation == 5 || orientation == 7)
                postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
            .also { if (it !== source) source.recycle() }
    }

    companion object {
        const val MAX_SIDE = 1440
        @Volatile private var instance: ItemStore? = null
        fun get(context: Context): ItemStore = instance ?: synchronized(this) {
            instance ?: ItemStore(context.applicationContext).also { instance = it }
        }
    }
}
