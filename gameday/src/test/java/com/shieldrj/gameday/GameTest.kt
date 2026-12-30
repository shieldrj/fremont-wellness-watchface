package com.shieldrj.gameday

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** The shape is ESPN's feed as it was on 2026-12-30, cut to what the app reads. The games are made up. */
class GameTest {

    private val cincinnati = """{"id":"4","abbreviation":"CIN","name":"Bengals","color":"fb4f14","alternateColor":"000000","logo":"c"}"""
    private val baltimore = """{"id":"33","abbreviation":"BAL","name":"Ravens","color":"29126f","alternateColor":"000000","logo":"b"}"""
    private val live = """{"name":"STATUS_IN_PROGRESS","state":"in"}"""
    private val before = """{"name":"STATUS_SCHEDULED","state":"pre"}"""

    private fun game(
        home: Boolean = true,
        type: String = live,
        period: Int = 4,
        situation: String? = null,
        ours: Int = 24,
        theirs: Int = 17,
        date: String = "2027-01-01T01:15Z",
        timeValid: Boolean = true
    ): Game {
        val (h, a) = if (home) cincinnati to baltimore else baltimore to cincinnati
        val (hs, vs) = if (home) ours to theirs else theirs to ours
        return Game.parse(
            JSONObject(
                """{"id":"1","date":"$date","competitions":[{"timeValid":$timeValid,
                "status":{"displayClock":"2:51","period":$period,"type":$type},
                "competitors":[
                {"homeAway":"home","score":"$hs","team":$h,"records":[{"summary":"10-5"}]},
                {"homeAway":"away","score":"$vs","team":$a}]
                ${situation?.let { ",\"situation\":$it" }.orEmpty()}}]}"""
            ),
            "4"
        )
    }

    private fun play(team: String, yardLine: Int, down: Int = 2, distance: Int = 7, driveStart: Int = 25, playTeam: String = team) =
        """{"possession":"$team","yardLine":$yardLine,"down":$down,"distance":$distance,"homeTimeouts":2,"awayTimeouts":1,
        "shortDownDistanceText":"2nd & 7","possessionText":"BAL 34",
        "lastPlay":{"type":{"text":"Rush"},"team":{"id":"$team"},"start":{"team":{"id":"$playTeam"}},"drive":{"start":{"yardLine":$driveStart}}}}"""

    @Test
    fun atHomeWeDriveTowardAHundred() {
        val g = game(situation = play("4", 66))
        assertEquals(true, g.ourBall)
        assertEquals(listOf(66, 73, 25), listOf(g.ball, g.firstDown, g.driveStart))
        assertEquals(listOf("4th", "2:51", "2nd & 7", "at BAL 34"), listOf(g.period, g.clock, g.headline, g.spot))
        assertEquals(listOf(24, 17, 2, 1), listOf(g.us.score, g.them.score, g.us.timeouts, g.them.timeouts))
        assertEquals("10-5", g.us.record)
    }

    /** The feed counts from the home goal line, so on the road every number turns around. */
    @Test
    fun onTheRoadTheFieldIsTurnedAround() {
        val g = game(home = false, situation = play("4", 34, driveStart = 75))
        assertEquals(listOf(66, 73, 25), listOf(g.ball, g.firstDown, g.driveStart))
        assertEquals(listOf(24, 17, 1, 2), listOf(g.us.score, g.them.score, g.us.timeouts, g.them.timeouts))
    }

    @Test
    fun theyDriveDownTowardOurGoal() {
        val g = game(situation = play("33", 40, driveStart = 80))
        assertEquals(false, g.ourBall)
        assertEquals(listOf(40, 33, 80), listOf(g.ball, g.firstDown, g.driveStart))
    }

    @Test
    fun noFirstDownLineInTheEndZone() {
        assertNull(game(situation = play("4", 95, distance = 5)).firstDown)
        assertNull(game(situation = play("33", 4, distance = 4)).firstDown)
    }

    /** Seen live on 2026-12-30: a punt return is the new team's play, with the old team's drive in it. */
    @Test
    fun aDriveIsNotShownForTheWrongTeam() {
        assertNull(game(situation = play("4", 50, playTeam = "33")).driveStart)
    }

    /** Seen live on 2026-12-30: a drive at midfield that "started" at 0. */
    @Test
    fun aDriveThatStartsNowhereIsNotShown() {
        assertNull(game(situation = play("4", 46, driveStart = 0)).driveStart)
    }

    @Test
    fun aDriveIsRememberedUntilTheBallChangesHands() {
        fun seen(team: String, at: Int) = game(situation = play(team, at, driveStart = 0))
        val first = seen("4", 30).rememberingDrive(null)
        assertEquals(30, first.driveStart)
        val second = seen("4", 45).rememberingDrive(first)
        assertEquals(30, second.driveStart)
        assertEquals(60, seen("33", 60).rememberingDrive(second).driveStart)
        // What the feed does know wins.
        assertEquals(25, game(situation = play("4", 45)).rememberingDrive(first).driveStart)
    }

    @Test
    fun withNoDownTheLastPlayIsNamed() {
        val g = game(situation = """{"possession":"4","yardLine":1,"down":0,"distance":1,"lastPlay":{"type":{"text":"Timeout"}}}""")
        assertEquals("Timeout", g.headline)
        assertEquals("", g.spot)
        assertNull(g.firstDown)
        assertNull(g.driveStart)
    }

    @Test
    fun halftimeAndOvertime() {
        val half = game(type = """{"name":"STATUS_HALFTIME","state":"in"}""", period = 2, situation = play("4", 1))
        assertEquals(listOf("Halftime", ""), listOf(half.period, half.clock))
        assertNull(half.ball)
        assertEquals(listOf("Up 7", ""), listOf(half.headline, half.spot))
        assertEquals("OT", game(period = 5).period)
        assertEquals("2OT", game(period = 6).period)
        assertEquals("Final", game(type = """{"name":"STATUS_FINAL_OVERTIME","state":"post"}""", period = 5).period)
    }

    @Test
    fun aLiveGameWithNoSituationStillShowsTheScore() {
        val g = game()
        assertEquals(24, g.us.score)
        assertNull(g.ball)
    }

    @Test
    fun onlyOurTouchdownsAreCelebrated() {
        val start = game(ours = 17)
        assertTrue(game(ours = 23).isOurTouchdownAfter(start))
        assertTrue(game(ours = 25).isOurTouchdownAfter(start))
        assertFalse(game(ours = 20).isOurTouchdownAfter(start))
        assertFalse(game(ours = 17, theirs = 24).isOurTouchdownAfter(start))
        assertFalse(game(ours = 23).isOurTouchdownAfter(null))
        // The extra point after it is not a second touchdown, and a score taken back is not one.
        assertFalse(game(ours = 24).isOurTouchdownAfter(game(ours = 23)))
        assertFalse(game(ours = 17).isOurTouchdownAfter(game(ours = 23)))
    }

    @Test
    fun followsFromTwentyMinutesBeforeUntilTheFinal() {
        val g = game(type = before)
        assertFalse(g.isOn(Instant.parse("2027-01-01T00:54:00Z")))
        assertTrue(g.isOn(Instant.parse("2027-01-01T00:56:00Z")))
        assertTrue(g.isOn(Instant.parse("2027-01-01T04:30:00Z")))
        assertFalse(g.isOn(Instant.parse("2027-01-01T09:00:00Z")))
        assertFalse(game(type = """{"name":"STATUS_FINAL","state":"post"}""").isOn(Instant.parse("2027-01-01T04:30:00Z")))
        assertFalse(game(type = before, timeValid = false).isOn(Instant.parse("2027-01-01T01:15:00Z")))
    }

    @Test
    fun kickoffInWords() {
        val la = ZoneId.of("America/Los_Angeles")
        val g = game(type = before)
        assertEquals("Thu 5:15 PM", g.kickoffText(ZonedDateTime.of(2026, 12, 30, 10, 9, 0, 0, la)))
        assertEquals("Today 5:15 PM", g.kickoffText(ZonedDateTime.of(2026, 12, 31, 0, 1, 0, 0, la)))
        assertEquals("Dec 31, 5:15 PM", g.kickoffText(ZonedDateTime.of(2026, 12, 20, 9, 0, 0, 0, la)))
        // A game with no hour yet: the feed says midnight in New York, still Saturday in California.
        val open = game(type = before, date = "2027-01-10T05:00Z", timeValid = false)
        assertEquals("Jan 10, time TBD", open.kickoffText(ZonedDateTime.of(2027, 1, 1, 9, 0, 0, 0, la)))
        assertEquals("vs Ravens", g.matchup)
        assertEquals("at Ravens", game(home = false, type = before).matchup)
    }

    @Test
    fun aTeamInOrangeGetsItsOtherColor() {
        val ravens = game().them
        assertEquals(0x29126f, Paint.endZone(ravens))
        assertEquals(0x0a2343, Paint.endZone(ravens.copy(color = 0xfb4f14, otherColor = 0x0a2343)))
        assertTrue(Paint.brightness(Paint.onGrass(0x29126f)) >= 0.45)
        assertTrue(Paint.brightness(Paint.onGrass(0x000000)) >= 0.45)
    }

    @Test
    fun delayHoldsPlaysBackAndSkipsToTheNewest() {
        val held = TvDelay<String>()
        held.add(1000, "a")
        held.add(5000, "b")
        held.add(9000, "c")
        assertNull(held.due(20_000, 30_000))
        assertEquals("b", held.due(35_500, 30_000))
        assertNull(held.due(36_000, 30_000))
        assertEquals("c", held.due(39_000, 30_000))
        assertTrue(held.isEmpty)
    }
}
