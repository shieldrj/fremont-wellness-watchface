package com.shieldrj.radar

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.util.Log
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.resume

const val TAG = "Radar"

/** Fetches the weather around the watch and keeps the two finished pictures for the face. */
object Store {
    /** The system asks every 5 minutes, for both pictures at once. Short, so that only the second of the pair is skipped. */
    private const val EVERY = 2 * 60_000L
    /** With no rain around, the radar is asked half as often. */
    private const val EVERY_DRY = 9 * 60_000L
    private const val AFTER_FAILURE = 60_000L
    /** Past this the picture says how old it is, and the ring stops guessing. */
    const val OLD_MINUTES = 20L

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val busy = Mutex()

    private var groundFor: Place? = null
    private var ground: Art.Ground? = null

    private fun prefs(c: Context) = c.getSharedPreferences("radar", Context.MODE_PRIVATE)
    private fun kept(c: Context) = File(c.filesDir, "ground")
    private fun frames(c: Context) = File(c.filesDir, "frames").apply { mkdirs() }
    private fun mapFile(c: Context) = File(c.filesDir, "map.png")
    private fun ringFile(c: Context) = File(c.filesDir, "ring.png")

    fun map(c: Context): ByteArray? = mapFile(c).takeIf { it.exists() }?.readBytes()
    fun ring(c: Context): ByteArray? = ringFile(c).takeIf { it.exists() }?.readBytes()
    fun words(c: Context): String = prefs(c).getString("words", null) ?: "Radar"

    fun cities(c: Context) = City.parse(c.assets.open("cities.csv").use { it.readBytes().decodeToString() })
    fun minuteNow() = System.currentTimeMillis() / 60_000

    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun due(c: Context) = System.currentTimeMillis() >= prefs(c).getLong("again", 0)

    /** Brings the pictures up to date unless that was done lately. True if they were redrawn. */
    suspend fun refresh(c: Context, force: Boolean = false): Boolean = busy.withLock {
        if (!force && !due(c)) return false
        val began = System.currentTimeMillis()
        val result = runCatching { draw(c) }.onFailure { Log.w(TAG, "Could not update: $it") }
        val wait = result.getOrNull()?.let { wet -> if (wet) EVERY else EVERY_DRY } ?: AFTER_FAILURE
        prefs(c).edit().putLong("again", began + wait).apply()
        Log.i(TAG, "Update ${if (result.isSuccess) "done" else "failed"} in ${System.currentTimeMillis() - began} ms: ${words(c)}")
        true
    }

    fun tellFace(c: Context) = listOf(MapService::class.java, RingService::class.java).forEach {
        ComplicationDataSourceUpdateRequester.create(c, ComponentName(c, it)).requestUpdateAll()
    }

    /** Draws both pictures. True if there is rain around. */
    private suspend fun draw(c: Context): Boolean {
        val place = place(c)
        if (place == null) {
            save(c, noPlace(c), Art.ring(0, FloatArray(0)), "Open Radar to allow location")
            return false
        }
        val view = Art.faceView(place)
        val center = place.rounded()
        val pictures = runCatching { latest(c, center) }.onFailure { Log.w(TAG, "No new radar: $it") }.getOrDefault(emptyList())
            .ifEmpty { onHand(c, center) }
        val now = minuteNow()
        val newest = pictures.maxByOrNull { it.minute }
        val age = newest?.let { now - it.minute }
        val old = age == null || age > OLD_MINUTES
        val wet = newest != null && Forecast.isWet(newest.rain)

        val motion = if (wet && !old) Forecast.motion(pictures, 1 / Web.SQUARES_PER_KM) else null
        val next = when {
            old -> FloatArray(0)
            wet -> here(center, place).let { (x, y) -> Forecast.nextHour(newest!!.rain, motion, x, y, age!!.toInt(), Web.SQUARES_PER_KM) }
            else -> FloatArray(60)
        }
        val rain = if (wet) Art.rainLayer(view, center, newest!!.rain) else null
        val weather = when {
            rain != null && Art.shows(rain) -> rain
            // Without a signal, asking for clouds as well would only take longer to fail.
            !old && isDaylight(place, now * 60) -> clouds(c, center)?.let { Art.cloudLayer(view, center, it) }
            else -> rain
        }
        // A new area with no signal has no map. Say so: the last place's map would look right and be wrong.
        val ground = runCatching { groundAt(c, place) }.onFailure { Log.w(TAG, "No map: $it") }.getOrNull()
        val note = when {
            old -> newest?.let { "Radar from ${clock(it.minute)}" } ?: "No signal"
            ground == null -> "No map yet"
            else -> null
        }
        val words = if (old) note!! else Forecast.words(next)
        Log.i(TAG, "wet $wet, radar $age min old, motion $motion")
        save(c, Art.map(ground, weather, view, note, c), Art.ring((now % 60).toInt(), next), words)
        check(!old) { "the newest radar picture is ${age ?: "?"} minutes old" }
        checkNotNull(ground) { "no map of this area" }
        return wet
    }

    /** Where [place] is in a radar picture around [center]. */
    fun here(center: Place, place: Place) =
        View(center, Web.SQUARES / 2f, Web.SQUARES / 2f, Web.KM / Web.SQUARES).pixel(place.lat, place.lon)

    private fun groundAt(c: Context, place: Place): Art.Ground {
        ground?.takeIf { groundFor == place }?.let { return it }
        val began = System.currentTimeMillis()
        val made = Art.ground(c, Art.faceView(place), kept(c), cities(c), Art.PANEL - 4, 203f)
        Log.i(TAG, "Drew the ground in ${System.currentTimeMillis() - began} ms")
        ground = made
        groundFor = place
        return made
    }

    private fun save(c: Context, map: Bitmap, ring: Bitmap, words: String) {
        fun png(b: Bitmap) = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it); b.recycle() }.toByteArray()
        mapFile(c).writeBytes(png(map))
        ringFile(c).writeBytes(png(ring))
        prefs(c).edit().putString("words", words).apply()
    }

    private fun noPlace(c: Context) = Bitmap.createBitmap(Art.SIZE, Art.SIZE, Bitmap.Config.ARGB_8888).also {
        val canvas = android.graphics.Canvas(it)
        canvas.drawColor(0xFF071019.toInt())
        Art.pill(c, canvas, "Tap to turn on radar", 180f, 30f)
    }

    fun clock(minute: Long): String = DateTimeFormatter.ofPattern("h:mm", Locale.US).withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochSecond(minute * 60))

    // --- Radar pictures. Named by place and minute, and kept for a little over an hour. ---

    private fun name(center: Place, minute: Long) = "${center.lat}_${center.lon}_$minute.png"

    private fun minutesOnHand(c: Context, center: Place) = frames(c).list().orEmpty()
        .filter { it.startsWith("${center.lat}_${center.lon}_") && it.endsWith(".png") }
        .mapNotNull { it.substringAfterLast('_').removeSuffix(".png").toLongOrNull() }

    private fun open(c: Context, center: Place, minute: Long): Frame? {
        val b = BitmapFactory.decodeFile(File(frames(c), name(center, minute)).path) ?: return null
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        val frame = if (b.width == Web.SQUARES && b.height == Web.SQUARES) Frame(minute, Rain.read(b.width, px)) else null
        b.recycle()
        return frame
    }

    private fun onHand(c: Context, center: Place) = minutesOnHand(c, center).sorted().takeLast(1).mapNotNull { open(c, center, it) }

    /** The picture nearest [minute], downloaded if none within 3 minutes is here already. */
    private fun fetch(c: Context, center: Place, minute: Long, exact: Boolean): Long? {
        if (!exact) minutesOnHand(c, center).minByOrNull { Math.abs(it - minute) }?.takeIf { Math.abs(it - minute) <= 3 }?.let { return it }
        val bytes = Web.bytes(Web.radar(center, minute))
        // A server error arrives as XML with a cheerful 200.
        check(bytes.size > 8 && bytes[1] == 'P'.code.toByte()) { "Not a picture" }
        File(frames(c), name(center, minute)).writeBytes(bytes)
        return minute
    }

    /** The newest picture, and if it shows rain the ones before it that say where the rain is going. */
    private suspend fun latest(c: Context, center: Place): List<Frame> = coroutineScope {
        frames(c).listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 80 * 60_000 }?.forEach { it.delete() }
        val newest = minuteNow() - 2 // about how long NOAA takes
        val first = open(c, center, fetch(c, center, newest, exact = true)!!)!!
        if (!Forecast.isWet(first.rain)) return@coroutineScope listOf(first)
        listOf(first) + listOf(10, 20, 30).map { back ->
            async(Dispatchers.IO) { runCatching { fetch(c, center, newest - back, exact = false)?.let { open(c, center, it) } }.getOrNull() }
        }.awaitAll().filterNotNull()
    }

    /** The last hour, oldest first, for the full screen. */
    suspend fun lastHour(c: Context, center: Place): List<Frame> = coroutineScope {
        val newest = minuteNow() - 2
        (60 downTo 0 step 10).map { back ->
            async(Dispatchers.IO) { runCatching { fetch(c, center, newest - back, exact = false)?.let { open(c, center, it) } }.getOrNull() }
        }.awaitAll().filterNotNull().distinctBy { it.minute }.sortedBy { it.minute }
    }

    // --- Clouds, for dry days ---

    private fun clouds(c: Context, center: Place): IntArray? {
        val f = File(c.filesDir, "clouds.png")
        val key = "${center.lat}_${center.lon}"
        val now = minuteNow()
        if (prefs(c).getString("cloudsFor", null) != key || now - prefs(c).getLong("cloudsAt", 0) > 25 || !f.exists()) {
            // Some times are blank for the first hour, so step back until one is not.
            val got = listOf(50L, 60, 70, 80, 90).firstNotNullOfOrNull { back ->
                runCatching { Web.bytes(Web.satellite(center, (now - back) / 10 * 10)) }.getOrNull()?.takeIf { it.size > 5000 }
            }
            if (got == null) return null
            f.writeBytes(got)
            prefs(c).edit().putString("cloudsFor", key).putLong("cloudsAt", now).apply()
        }
        val b = BitmapFactory.decodeFile(f.path) ?: return null
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        b.recycle()
        // NASA now and then sends one solid color. A real picture never has so little blue in it.
        val faulty = px.count { (it and 255) < 60 && (it shr 16 and 255) > 200 } > px.size / 4
        return px.takeIf { it.size == Web.SQUARES * Web.SQUARES && !faulty }
    }

    // --- Where the watch is ---

    /** For testing somewhere else. Null goes back to where the watch really is. */
    fun pretend(c: Context, place: Place?) {
        prefs(c).edit().putString("pretend", place?.let { "${it.lat},${it.lon}" }).remove("again").apply()
    }

    private fun saved(c: Context, key: String) = prefs(c).getString(key, null)?.split(',')?.let { (a, b) -> Place(a.toDouble(), b.toDouble()) }

    /** To about a kilometer: enough for a map this wide, and steady, so the map is not redrawn for a walk down the hall. */
    @SuppressLint("MissingPermission")
    suspend fun place(c: Context): Place? {
        saved(c, "pretend")?.let { return it }
        val last = saved(c, "place")
        if (!allowed(c)) return last
        val manager = c.getSystemService(LocationManager::class.java)
        val providers = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        fun recent() = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        var found = recent()
        if (found == null || System.currentTimeMillis() - found.time > 10 * 60_000) {
            providers.firstOrNull()?.let { p ->
                withTimeoutOrNull(5000) {
                    suspendCancellableCoroutine<Location?> { answer ->
                        val stop = CancellationSignal()
                        answer.invokeOnCancellation { stop.cancel() }
                        manager.getCurrentLocation(p, stop, c.mainExecutor) { if (answer.isActive) answer.resume(it) }
                    }
                }
            }?.let { found = it }
        }
        val at = found ?: return last
        fun near(v: Double) = Math.round(v * 100) / 100.0
        val fresh = Place(near(at.latitude), near(at.longitude))
        // Do not hop back and forth between two squares.
        if (last != null && Math.abs(last.lat - at.latitude) < .012 && Math.abs(last.lon - at.longitude) < .012) return last
        prefs(c).edit().putString("place", "${fresh.lat},${fresh.lon}").apply()
        return fresh
    }
}
