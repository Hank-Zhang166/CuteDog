package com.cutedog.app.life

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.core.database.sqlite.transaction
import java.io.ByteArrayOutputStream
import org.json.JSONArray
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/** App-private, separate from chat and the reminder export. Call only from IO. */
internal class TripStore private constructor(private val app: Context) :
    SQLiteOpenHelper(app, "trips.db", null, 2) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE stop(
            id INTEGER PRIMARY KEY AUTOINCREMENT, trip TEXT NOT NULL, day INTEGER NOT NULL,
            place TEXT NOT NULL, start_min INTEGER, end_min INTEGER, transport TEXT NOT NULL,
            notes TEXT NOT NULL)""")
        db.execSQL("CREATE INDEX day_time ON stop(day, start_min)")
        db.execSQL("""CREATE TABLE photo(
            token TEXT PRIMARY KEY, stop_id INTEGER REFERENCES stop(id) ON DELETE CASCADE,
            position INTEGER NOT NULL, created INTEGER NOT NULL)""")
        db.execSQL("CREATE INDEX stop_photos ON photo(stop_id, position)")
        db.execSQL("""CREATE TABLE strip(
            token TEXT NOT NULL REFERENCES photo(token) ON DELETE CASCADE, part INTEGER NOT NULL,
            width INTEGER NOT NULL, height INTEGER NOT NULL, pixels BLOB NOT NULL,
            PRIMARY KEY(token,part))""")
        createPlans(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createPlans(db)
    }

    private fun createPlans(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE plan(name TEXT PRIMARY KEY NOT NULL,
            first_day INTEGER NOT NULL, last_day INTEGER NOT NULL CHECK(last_day >= first_day))""")
        db.execSQL("ALTER TABLE stop ADD COLUMN kind TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE stop ADD COLUMN places TEXT NOT NULL DEFAULT '[]'")
        db.execSQL("CREATE INDEX trip_days ON stop(trip,day)")
        db.execSQL("INSERT INTO plan SELECT trip,MIN(day),MAX(day) FROM stop GROUP BY trip")
    }

    fun plans(): List<TripPlan> = readableDatabase.rawQuery(
        "SELECT name,first_day,last_day FROM plan ORDER BY first_day DESC,name", null
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(TripPlan(c.getString(0), LocalDate.ofEpochDay(c.getLong(1)),
                LocalDate.ofEpochDay(c.getLong(2))))
        }
    }

    /** Plans are independent of stops, so an empty or partially filled trip survives reopening. */
    fun savePlan(previous: String?, plan: TripPlan) {
        val name = plan.name.trim()
        val first = plan.start.toEpochDay()
        val last = plan.end.toEpochDay()
        val fields = ContentValues().apply {
            put("name", name); put("first_day", first); put("last_day", last)
        }
        writableDatabase.transaction {
            if (previous == null) insertOrThrow("plan", null, fields)
            else {
                // Never orphan existing stops when reducing the range.
                rawQuery("SELECT 1 FROM stop WHERE trip=? AND (day<? OR day>?) LIMIT 1",
                    arrayOf(previous, first.toString(), last.toString())).use { require(!it.moveToFirst()) }
                check(update("plan", fields, "name=?", arrayOf(previous)) == 1)
                if (name != previous) update("stop", ContentValues().apply { put("trip", name) },
                    "trip=?", arrayOf(previous))
            }
        }
    }

    fun list(): List<TripStop> {
        // Never load image bytes when switching days or answering a voice question.
        return readableDatabase.rawQuery("""SELECT s.id,s.trip,s.day,s.place,s.start_min,
            s.end_min,s.transport,s.notes,p.token,s.kind,s.places FROM stop s LEFT JOIN photo p ON p.stop_id=s.id
            ORDER BY s.day,s.start_min IS NULL,s.start_min,s.id,p.position""", null).use { c ->
            val rows = mutableListOf<TripStop>()
            fun clock(index: Int) = if (c.isNull(index)) null else LocalTime.ofSecondOfDay(c.getLong(index) * 60)
            while (c.moveToNext()) {
                val id = c.getLong(0)
                if (rows.lastOrNull()?.id != id) {
                    val sub = JSONArray(c.getString(10))
                    val category = TripKind.entries.find { it.name == c.getString(9) } ?: TripKind.suggest(c.getString(3))
                    rows.add(TripStop(id, c.getString(1), LocalDate.ofEpochDay(c.getLong(2)), c.getString(3),
                        clock(4), clock(5), c.getString(6), c.getString(7), category = category,
                        subplaces = List(sub.length()) { sub.getString(it) }))
                }
                if (!c.isNull(8)) rows[rows.lastIndex] = rows.last().copy(photos = rows.last().photos + c.getString(8))
            }
            rows
        }
    }

    fun save(stop: TripStop, requireExisting: Boolean = false): Long {
        val row = stop.validated()
        val values = ContentValues().apply {
            put("trip", row.trip)
            put("day", row.date.toEpochDay())
            put("place", row.place)
            put("start_min", row.start?.toSecondOfDay()?.div(60))
            put("end_min", row.end?.toSecondOfDay()?.div(60))
            put("transport", row.transport)
            put("notes", row.notes)
            put("kind", row.category.name)
            put("places", JSONArray(row.subplaces).toString())
        }
        return writableDatabase.transaction {
            val day = row.date.toEpochDay()
            if (requireExisting) {
                rawQuery("SELECT 1 FROM plan WHERE name=?", arrayOf(row.trip)).use { check(it.moveToFirst()) }
            } else execSQL("INSERT OR IGNORE INTO plan(name,first_day,last_day) VALUES(?,?,?)", arrayOf<Any>(row.trip, day, day))
            execSQL("UPDATE plan SET first_day=MIN(first_day,?),last_day=MAX(last_day,?) WHERE name=?",
                arrayOf<Any>(day, day, row.trip))
            val id = if (row.id == 0L) insertOrThrow("stop", null, values) else {
                check(update("stop", values, "id=?", arrayOf(row.id.toString())) == 1)
                row.id
            }
            // A removed attachment stays in the saved itinerary until this edit commits.
            execSQL("UPDATE photo SET position=-1 WHERE stop_id=?", arrayOf(id))
            row.photos.forEachIndexed { index, token ->
                val fields = ContentValues().apply { put("stop_id", id); put("position", index) }
                check(update("photo", fields, "token=? AND (stop_id IS NULL OR stop_id=?)",
                    arrayOf(token, id.toString())) == 1)
            }
            delete("photo", "stop_id=? AND position=-1", arrayOf(id.toString()))
            id
        }
    }

    fun delete(id: Long, drafts: List<String> = emptyList()) {
        writableDatabase.transaction {
            delete("stop", "id=?", arrayOf(id.toString()))
            drafts.forEach { delete("photo", "token=? AND stop_id IS NULL", arrayOf(it)) }
        }
    }

    fun deleteTrip(name: String) {
        writableDatabase.transaction {
            delete("stop", "trip=?", arrayOf(name))
            delete("plan", "name=?", arrayOf(name))
        }
    }

    fun discardDrafts(tokens: List<String>) {
        if (tokens.isEmpty()) return
        writableDatabase.transaction {
            tokens.forEach { token -> delete("photo", "token=? AND stop_id IS NULL", arrayOf(token)) }
        }
    }

    fun purgeAbandonedDrafts() {
        val cutoff = System.currentTimeMillis() - 86_400_000L
        writableDatabase.delete("photo", "stop_id IS NULL AND created<?", arrayOf(cutoff.toString()))
    }

    fun strips(token: String): List<Pair<Int, Int>> = readableDatabase.rawQuery(
        "SELECT width,height FROM strip WHERE token=? ORDER BY part", arrayOf(token)
    ).use { c -> buildList { while (c.moveToNext()) add(c.getInt(0) to c.getInt(1)) } }

    fun image(token: String, part: Int, thumb: Boolean): Bitmap? {
        val bytes = readableDatabase.rawQuery("SELECT pixels FROM strip WHERE token=? AND part=?",
            arrayOf(token, part.toString())).use { if (it.moveToFirst()) it.getBlob(0) else null } ?: return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = if (thumb) 4 else 1 })
    }

    /**
     * Tall screenshots must retain text at phone width. Decode and store vertical strips:
     * neither an Android CursorWindow nor a GPU texture has to hold a whole scrolling capture.
     * Re-encoding retains no URI grants, location metadata or source file names.
     */
    fun prepare(uri: Uri): String {
        require(uri.scheme == "content")
        fun open() = requireNotNull(app.contentResolver.openInputStream(uri))
        val orientation = runCatching {
            open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
        }.getOrDefault(1)
        val token = UUID.randomUUID().toString()
        open().use { stream ->
            @Suppress("DEPRECATION")
            val decoder = requireNotNull(if (Build.VERSION.SDK_INT >= 31) BitmapRegionDecoder.newInstance(stream)
                else BitmapRegionDecoder.newInstance(stream, false))
            try {
                val rotated = orientation in 5..8
                val width = if (rotated) decoder.height else decoder.width
                val height = if (rotated) decoder.width else decoder.height
                require(width in 1..100_000 && height in 1..100_000)
                var sample = 1
                while (width > 1920 * sample || height > 32768 * sample ||
                    width.toLong() * height > 36_000_000L * sample * sample) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                writableDatabase.transaction {
                    insertOrThrow("photo", null, ContentValues().apply {
                        put("token", token); put("created", System.currentTimeMillis()); put("position", 0)
                    })
                    val reversed = orientation in listOf(3, 4, 7, 8)
                    val stride = 768 * sample
                    for (y in 0 until height step stride) {
                        val next = minOf(y + stride, height)
                        val a = if (reversed) height - next else y
                        val b = if (reversed) height - y else next
                        val rect = if (rotated) Rect(a, 0, b, width) else Rect(0, a, width, b)
                        val raw = requireNotNull(decoder.decodeRegion(rect, options))
                        val pixels = orient(raw, orientation)
                        try {
                            insertOrThrow("strip", null, ContentValues().apply {
                                put("token", token); put("part", y / stride)
                                put("width", pixels.width); put("height", pixels.height)
                                put("pixels", encode(pixels))
                            })
                        } finally { pixels.recycle() }
                    }
                }
            } finally { decoder.recycle() }
        }
        return token
    }

    private fun encode(pixels: Bitmap): ByteArray {
        val buffer = ByteArrayOutputStream()
        for (quality in listOf(92, 76, 55, 35)) {
            buffer.reset()
            check(pixels.compress(Bitmap.CompressFormat.JPEG, quality, buffer))
            if (buffer.size() in 1..1_000_000) return buffer.toByteArray()
        }
        error("Image section exceeds the attachment limit")
    }

    private fun orient(source: Bitmap, orientation: Int): Bitmap {
        if (orientation !in 2..8) return source
        val transform = Matrix().apply {
            setRotate(when (orientation) {
                3, 4 -> 180f
                5, 6 -> 90f
                7, 8 -> -90f
                else -> 0f
            })
            if (orientation in listOf(2, 4, 5, 7)) postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, transform, true)
            .also { if (it !== source) source.recycle() }
    }

    companion object {
        @Volatile private var instance: TripStore? = null
        fun get(context: Context): TripStore = instance ?: synchronized(this) {
            instance ?: TripStore(context.applicationContext).also { instance = it }
        }
    }
}
