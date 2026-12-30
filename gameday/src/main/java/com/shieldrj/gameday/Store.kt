package com.shieldrj.gameday

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime

const val TAG = "GameDay"

/** ESPN's public feed. It is not an official product, so everything here must survive a surprise. */
object Espn {
    private const val ROOT = "https://site.api.espn.com/apis/site/v2/sports/football"

    fun bytes(url: String): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 6000
        connection.readTimeout = 6000
        try {
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    private fun json(path: String) = JSONObject(String(bytes("$ROOT/$path")))

    fun event(league: String, id: String): JSONObject = json("$league/scoreboard/$id")

    /** The game in progress, the one just finished, or the next one. Null out of season. */
    fun nextEventId(league: String, team: String, now: Instant): String? {
        val next = json("$league/teams/$team").getJSONObject("team").optJSONArray("nextEvent")?.optJSONObject(0)
        if (next != null) {
            val state = next.getJSONArray("competitions").getJSONObject(0)
                .optJSONObject("status")?.optJSONObject("type")?.optString("state")
            val started = java.time.OffsetDateTime.parse(next.getString("date")).toInstant()
            if (state != "post" || Duration.between(started, now) < Store.KEEP_FINAL) return next.getString("id")
        }
        val events = json("$league/teams/$team/schedule").optJSONArray("events") ?: return null
        return (0 until events.length()).map(events::getJSONObject).firstOrNull {
            it.getJSONArray("competitions").getJSONObject(0)
                .getJSONObject("status").getJSONObject("type").optString("state") == "pre"
        }?.getString("id")
    }
}

/** What is on the watch now, and the few things it remembers. */
object Store {
    /** How long after kickoff a final score stays up. */
    val KEEP_FINAL: Duration = Duration.ofHours(14)
    private val STALE: Duration = Duration.ofHours(6)
    private const val CELEBRATE = 20_000L

    @Volatile var game: Game? = null
        private set
    @Volatile private var celebrateUntil = 0L
    /** Called on any thread when the picture changes. For the full-screen view. */
    @Volatile var onChange: (() -> Unit)? = null

    private var loaded = false
    private val refreshing = Mutex()

    private fun prefs(context: Context) = context.getSharedPreferences("game", Context.MODE_PRIVATE)
    fun league(context: Context) = prefs(context).getString("league", null) ?: "nfl"
    fun team(context: Context) = prefs(context).getString("team", null) ?: "4" // Cincinnati

    var delaySeconds = 0
        private set

    fun setDelay(context: Context, seconds: Int) {
        delaySeconds = seconds.coerceIn(0, 120)
        prefs(context).edit().putInt("delay", delaySeconds).apply()
    }

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        delaySeconds = prefs(context).getInt("delay", 0)
        val saved = prefs(context).getString("event", null) ?: return
        game = runCatching { Game.parse(JSONObject(saved), team(context)) }.getOrNull()
    }

    /** For testing: the touchdown screen, without waiting for one. */
    fun celebrate(context: Context) {
        celebrateUntil = System.currentTimeMillis() + CELEBRATE
        redraw(context, all = false)
    }

    fun celebrating(now: Long = System.currentTimeMillis()) = now < celebrateUntil

    /** Puts [event] on the watch. True if it was a Bengals touchdown. */
    fun show(context: Context, event: JSONObject): Boolean {
        load(context)
        val before = game
        val next = Game.parse(event, team(context)).rememberingDrive(before)
        val touchdown = next.isOurTouchdownAfter(before)
        if (touchdown) celebrateUntil = System.currentTimeMillis() + CELEBRATE
        game = next
        prefs(context).edit().putString("event", event.toString()).apply()
        if (next != before) redraw(context, all = before?.phase != next.phase || before.id != next.id)
        return touchdown
    }

    fun redraw(context: Context, all: Boolean = true) {
        onChange?.invoke()
        val sources = listOf(FieldService::class.java, AsleepFieldService::class.java) +
            if (all) listOf(KickoffService::class.java) else emptyList()
        sources.forEach {
            ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, it)).requestUpdateAll()
        }
    }

    /** Looks up the game to show, unless that was done lately. */
    suspend fun refresh(context: Context, force: Boolean = false) = refreshing.withLock {
        load(context)
        val now = Instant.now()
        val checked = Instant.ofEpochMilli(prefs(context).getLong("checked", 0))
        val old = game
        val expired = old != null && old.phase == Phase.FINAL && now > old.kickoff + KEEP_FINAL
        // After a failure, wait a few minutes before trying again.
        val wait = if (old == null || expired) Duration.ofMinutes(4) else STALE
        if (!force && Duration.between(checked, now) < wait) return@withLock
        prefs(context).edit().putLong("checked", now.toEpochMilli()).apply()
        withContext(Dispatchers.IO) {
            runCatching {
                val league = league(context)
                val id = prefs(context).getString("only", null) ?: Espn.nextEventId(league, team(context), now)
                if (id == null) {
                    if (expired) clear(context)
                    return@runCatching
                }
                val event = Espn.event(league, id)
                val next = Game.parse(event, team(context))
                Logos.fetch(context, next.us)
                Logos.fetch(context, next.them)
                show(context, event)
            }.onFailure { Log.w(TAG, "Could not look up the game", it) }
        }
    }

    private fun clear(context: Context) {
        game = null
        prefs(context).edit().remove("event").apply()
        redraw(context)
    }

    /** For testing: follow another team, in college too. Null goes back to the Bengals. */
    fun follow(context: Context, league: String?, team: String?, event: String?) {
        prefs(context).edit().putString("league", league).putString("team", team).putString("only", event)
            .remove("event").remove("checked").apply()
        game = null
        celebrateUntil = 0
    }
}

/** Team logos, downloaded once each. They belong to the teams, so none is kept in this public repo. */
object Logos {
    private val ready = HashMap<String, Bitmap>()
    private fun file(context: Context, side: Side) =
        File(context.filesDir, "logo-" + side.logo.substringAfter("teamlogos/").replace(Regex("[^A-Za-z0-9]"), "_"))

    fun fetch(context: Context, side: Side) {
        if (side.logo.isEmpty() || file(context, side).exists()) return
        // The version for dark backgrounds, where there is one.
        val dark = side.logo.replace("/500/", "/500-dark/")
        val bytes = runCatching { Espn.bytes(dark) }.recoverCatching { Espn.bytes(side.logo) }.getOrNull() ?: return
        file(context, side).writeBytes(bytes)
    }

    @Synchronized
    fun get(context: Context, side: Side): Bitmap? = ready[side.logo] ?: file(context, side).takeIf { it.exists() }
        ?.let { BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inSampleSize = 2 }) }
        ?.also { ready[side.logo] = it }
}

/** Wakes the app: before kickoff, at midnight for the day's name, and every few hours for a moved game. */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        // Start the service at once: the permission an exact alarm gives is short.
        Store.load(app)
        GameService.startIfOn(app)
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                withTimeoutOrNull(9000) { Store.refresh(app) }
                GameService.startIfOn(app)
                Store.redraw(app)
                arm(app)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        fun arm(context: Context) {
            val now = ZonedDateTime.now()
            val game = Store.game
            val times = mutableListOf(now.plusHours(6).toInstant(), startOfNextDay(now.toLocalDate(), now.zone).plusSeconds(2))
            if (game != null && game.timeSet && game.phase == Phase.BEFORE) {
                times += game.kickoff.minusSeconds(20 * 60 - 5)
            }
            // During a game this brings the service back if the watch ever stops it.
            if (game?.isOn(now.toInstant()) == true) times += now.plusMinutes(5).toInstant()
            val next = times.filter { it > now.toInstant() }.min()
            val pending = PendingIntent.getBroadcast(
                context, 1, Intent(context, WakeReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            context.getSystemService(AlarmManager::class.java)
                .setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toEpochMilli(), pending)
        }
    }
}
