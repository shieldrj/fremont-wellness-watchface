package com.shieldrj.gameday

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

// What the watch knows about one game, read from ESPN's feed. No Android in this file, so all of it is tested.

data class Side(
    val id: String,
    val abbr: String,
    val name: String,
    val color: Int,
    val otherColor: Int,
    val logo: String,
    val score: Int,
    val timeouts: Int,
    val record: String
)

enum class Phase { BEFORE, LIVE, FINAL }

data class Game(
    val id: String,
    val kickoff: Instant,
    /** False while the league has set the day but not the hour. */
    val timeSet: Boolean,
    val atHome: Boolean,
    val phase: Phase,
    /** "4th", "OT", or a whole phrase such as "Halftime". Then [clock] is empty. */
    val period: String,
    val clock: String,
    val us: Side,
    val them: Side,
    /** Null when nobody has it. */
    val ourBall: Boolean?,
    /** Yards from our own goal line, 0 to 100, whoever has the ball. */
    val ball: Int?,
    val driveStart: Int?,
    val firstDown: Int?,
    /** "2nd & 7", or the last thing that happened when there is no down. */
    val headline: String,
    /** "at BAL 34" */
    val spot: String
) {
    companion object {
        /** [json] is one event of ESPN's scoreboard feed, seen from the side of team [ourId]. */
        fun parse(json: JSONObject, ourId: String): Game {
            val game = json.getJSONArray("competitions").getJSONObject(0)
            val sides = game.getJSONArray("competitors").let { a -> (0 until a.length()).map(a::getJSONObject) }
            val ours = sides.first { it.getJSONObject("team").getString("id") == ourId }
            val theirs = sides.first { it !== ours }
            val atHome = ours.optString("homeAway") == "home"
            val now = game.optJSONObject("situation") ?: JSONObject()
            val status = game.optJSONObject("status") ?: json.getJSONObject("status")
            val type = status.getJSONObject("type")
            val state = type.optString("name")
            val phase = when {
                type.optString("state") == "in" -> Phase.LIVE
                type.optString("state") == "post" -> Phase.FINAL
                else -> Phase.BEFORE
            }
            val whole = when (state) {
                "STATUS_HALFTIME" -> "Halftime"
                "STATUS_END_PERIOD" -> "End of " + periodName(status.optInt("period"))
                "STATUS_DELAYED", "STATUS_RAIN_DELAY" -> "Delayed"
                "STATUS_POSTPONED" -> "Postponed"
                "STATUS_CANCELED" -> "Canceled"
                else -> if (phase == Phase.FINAL) "Final" else null
            }
            // The feed counts yards from the home team's goal line.
            fun ours(yardLine: Int) = (if (atHome) yardLine else 100 - yardLine).coerceIn(0, 100)

            val play = now.optJSONObject("lastPlay")
            val holder = now.optString("possession")
            val ourBall = if (phase != Phase.LIVE || holder.isEmpty() || state == "STATUS_HALFTIME") null else holder == ourId
            val ball = if (ourBall != null && now.has("yardLine")) ours(now.getInt("yardLine")) else null
            val down = now.optInt("down")
            val distance = now.optInt("distance")
            val firstDown = if (ball == null || down !in 1..4) null else {
                (if (ourBall == true) ball + distance else ball - distance).takeIf { it in 1..99 }
            }
            // After a punt or an interception the feed names the new team but still holds the old team's
            // drive. Only who had the ball when the play began tells them apart.
            val drive = play?.optJSONObject("drive")?.optJSONObject("start")
            val sameTeam = play?.optJSONObject("start")?.optJSONObject("team")?.optString("id") == holder
            return Game(
                id = json.getString("id"),
                kickoff = OffsetDateTime.parse(json.getString("date")).toInstant(),
                timeSet = game.optBoolean("timeValid", true),
                atHome = atHome,
                phase = phase,
                period = whole ?: periodName(status.optInt("period")),
                clock = if (whole == null) status.optString("displayClock") else "",
                us = side(ours, now.optInt(if (atHome) "homeTimeouts" else "awayTimeouts", 3)),
                them = side(theirs, now.optInt(if (atHome) "awayTimeouts" else "homeTimeouts", 3)),
                ourBall = ourBall,
                ball = ball,
                driveStart = if (ball != null && sameTeam && down in 1..4 && drive?.has("yardLine") == true) {
                    // For the first plays of a drive the feed may not know, and says 0.
                    drive.getInt("yardLine").takeIf { it in 1..99 }?.let(::ours)
                } else {
                    null
                },
                firstDown = firstDown,
                headline = when {
                    state == "STATUS_HALFTIME" -> lead(ours, theirs)
                    else -> now.optString("shortDownDistanceText")
                        .ifEmpty { play?.optJSONObject("type")?.optString("text").orEmpty() }
                },
                spot = now.optString("possessionText").let { if (it.isEmpty() || ourBall == null) "" else "at $it" }
            )
        }

        private fun lead(ours: JSONObject, theirs: JSONObject): String {
            val by = (ours.optString("score").toIntOrNull() ?: 0) - (theirs.optString("score").toIntOrNull() ?: 0)
            return if (by > 0) "Up $by" else if (by < 0) "Down ${-by}" else "Tied"
        }

        private fun side(json: JSONObject, timeouts: Int): Side {
            val team = json.getJSONObject("team")
            val records = json.optJSONArray("records")
            return Side(
                id = team.getString("id"),
                abbr = team.optString("abbreviation"),
                name = team.optString("name").ifEmpty { team.optString("shortDisplayName") },
                color = colorOf(team.optString("color"), 0x444444),
                otherColor = colorOf(team.optString("alternateColor"), 0x444444),
                logo = team.optString("logo"),
                score = json.optString("score").toIntOrNull() ?: 0,
                timeouts = timeouts.coerceIn(0, 3),
                record = records?.optJSONObject(0)?.optString("summary").orEmpty()
            )
        }

        private fun colorOf(hex: String, fallback: Int) = hex.toIntOrNull(16) ?: fallback

        fun periodName(n: Int) = when {
            n <= 1 -> "1st"
            n == 2 -> "2nd"
            n == 3 -> "3rd"
            n == 4 -> "4th"
            n == 5 -> "OT"
            else -> "${n - 4}OT"
        }
    }

    /** Whether the watch should be following this game at [now]. */
    fun isOn(now: Instant): Boolean = phase != Phase.FINAL && timeSet &&
        now >= kickoff.minus(20, ChronoUnit.MINUTES) && now < kickoff.plus(7, ChronoUnit.HOURS)

    /**
     * The feed often does not know where a drive began. Then it began where we first saw that team with the
     * ball, which [before], the picture until now, remembers.
     */
    fun rememberingDrive(before: Game?): Game = when {
        ball == null || driveStart != null -> this
        before?.id == id && before.ourBall == ourBall && before.driveStart != null -> copy(driveStart = before.driveStart)
        else -> copy(driveStart = ball)
    }

    /** A touchdown is the only way to gain six or more at once. */
    fun isOurTouchdownAfter(before: Game?): Boolean =
        before != null && before.id == id && phase != Phase.BEFORE && us.score - before.us.score in 6..8

    val matchup get() = (if (atHome) "vs " else "at ") + them.name

    /** "Today 5:15 PM", "Thu 5:15 PM", "Jan 10, 10:00 AM", or "Jan 10, time TBD". */
    fun kickoffText(now: ZonedDateTime): String {
        // Without a time the feed says midnight in New York, which is still the day before in California.
        val at = kickoff.atZone(if (timeSet) now.zone else ZoneId.of("America/New_York"))
        val days = ChronoUnit.DAYS.between(now.toLocalDate(), at.toLocalDate())
        val time = if (timeSet) at.format(DateTimeFormatter.ofPattern("h:mm a", Locale.US)) else "time TBD"
        return when {
            days == 0L -> "Today $time"
            days in 1..6 && timeSet -> at.format(DateTimeFormatter.ofPattern("EEE", Locale.US)) + " $time"
            else -> at.format(DateTimeFormatter.ofPattern("MMM d", Locale.US)) + ", $time"
        }
    }
}

/** Colors that can be told apart on the field. All are 0xRRGGBB. */
object Paint {
    const val ORANGE = 0xFB4F14

    private fun parts(c: Int) = listOf(c shr 16 and 255, c shr 8 and 255, c and 255)
    fun brightness(c: Int) = parts(c).let { (r, g, b) -> (0.299 * r + 0.587 * g + 0.114 * b) / 255 }
    private fun distance(a: Int, b: Int) = parts(a).zip(parts(b)).sumOf { (x, y) -> abs(x - y) }

    /** Their end zone. The other color when the first would look like ours, as with Denver. */
    fun endZone(them: Side): Int = if (distance(them.color, ORANGE) < 120) them.otherColor else them.color

    /** The same color, lightened until it shows on dark grass. */
    fun onGrass(color: Int): Int {
        var c = color
        while (brightness(c) < 0.45) {
            c = parts(c).fold(0) { all, p -> (all shl 8) or (p + (255 - p) / 8 + 1).coerceAtMost(255) }
        }
        return c
    }
}

/** Holds each update back, so the watch does not give away a play the TV has not shown yet. */
class TvDelay<T> {
    private val waiting = ArrayDeque<Pair<Long, T>>()

    fun add(at: Long, item: T) = waiting.addLast(at to item)

    /** The newest item at least [delay] old, dropping the ones before it; null if none is due. */
    fun due(now: Long, delay: Long): T? {
        var item: T? = null
        while (waiting.isNotEmpty() && waiting.first().first + delay <= now) item = waiting.removeFirst().second
        return item
    }

    val isEmpty get() = waiting.isEmpty()
}

/** The first local moment of the day after [date]. */
fun startOfNextDay(date: LocalDate, zone: ZoneId): Instant = date.plusDays(1).atStartOfDay(zone).toInstant()
