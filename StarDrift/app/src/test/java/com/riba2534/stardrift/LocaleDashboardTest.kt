package com.riba2534.stardrift

import com.riba2534.stardrift.game.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.util.Locale

class LocaleDashboardTest {
    private val idle = DriveInput()
    private val buffer = ByteBuffer.allocate(DialStream.BYTES)

    private fun inEachRegion(block: () -> Unit) {
        val previous = Locale.getDefault(Locale.Category.FORMAT)
        try {
            for (tag in listOf("zh-CN", "de-DE", "ar-EG", "fr-FR", "fa-IR", "th-TH-u-nu-thai")) {
                Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag(tag))
                block()
            }
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, previous)
        }
    }

    private fun snapshot(r: Race) = Dashboard.read(r, idle, idle, false, ViewMode.CHASE, "")

    private fun start(r: Race, mode: Mode) {
        r.startCountdown(mode)
        repeat(270) { r.update(Race.STEP, idle) }
        assertEquals(Phase.RACING, r.phase)
    }

    @Test fun firstSplitAndRestartUseTheSameAtlasInDemoAndRace() = inEachRegion {
        val race = Race()
        val stream = DialStream()
        for (mode in listOf(Mode.DEMO, Mode.RACE)) {
            start(race, mode)
            val driver = KartAi(3, 0.97f)
            repeat(952) {
                val input = if (mode == Mode.DEMO) idle else driver.drive(race.player, race.track, null, Race.STEP)
                race.update(Race.STEP, input)
            }
            assertEquals(10.577778f, race.raceTime, 0.000001f)
            val d = snapshot(race)
            assertEquals("第 1 段 9.04 秒", d.message)
            assertTrue(stream.update(d) { stream.write(buffer) })
            race.pause(true)
            race.update(.3f, idle)
            assertEquals(d.time, snapshot(race).time)
            assertEquals(d.message, snapshot(race).message)
            race.pause(false)
            race.startCountdown(Mode.PRACTICE)
            assertEquals("", race.sectorNotice)
            assertTrue(stream.update(snapshot(race)) { stream.write(buffer) })
        }
    }

    @Test fun allNineSplitsAndNewRecordsKeepTheirOriginalTimes() = inEachRegion {
        val race = Race()
        val stream = DialStream()
        val driver = KartAi(3, .96f)
        start(race, Mode.RACE)
        var splits = 0
        var records = 0
        while (race.phase == Phase.RACING && race.raceTime < 140f) {
            val previous = race.record
            val notice = race.sectorNotice
            race.update(Race.STEP, driver.drive(race.player, race.track, null, Race.STEP))
            if (race.record !== previous) {
                records++
                val saved = checkNotNull(race.record)
                val decoded = checkNotNull(LapRecord.decode(saved.encode(), race.track))
                assertEquals(race.bestLap, decoded.seconds, 0f)
                assertEquals(race.lastSectors.toList(), decoded.sectors)
            }
            if (race.sectorNotice.isEmpty() || race.sectorNotice == notice) continue
            val i = splits++ % 3
            val duration = if (i == 2) race.lastSectors[i] else race.sectors[i]
            val split = "第 ${i + 1} 段 %.2f 秒".format(Locale.ROOT, duration)
            val difference = previous?.let { "  %+.2f".format(Locale.ROOT, duration - it.sectors[i]) }.orEmpty()
            val frame = snapshot(race)
            assertEquals(split + difference, frame.message)
            assertEquals("${race.playerLapDisplay()}/3", frame.lap)
            assertTrue(stream.update(frame) { stream.write(buffer) })
        }
        assertEquals(Phase.FINISHED, race.phase)
        assertEquals(9, splits)
        assertTrue(records >= 2)
        val record = race.record
        race.backToTitle()
        assertSame(record, race.record)
        assertEquals("0:00.00", snapshot(race).time)
        assertEquals("", race.sectorNotice)
    }

    @Test fun storedRecordGivesPositiveNegativeAndZeroDeltas() = inEachRegion {
        val race = Race()
        val stream = DialStream()
        val driver = KartAi(3, .97f)
        start(race, Mode.RACE)
        while (race.record == null && race.raceTime < 45f) {
            race.update(Race.STEP, driver.drive(race.player, race.track, null, Race.STEP))
        }
        val first = checkNotNull(race.record)
        val adjusted = first.sectors.toMutableList()
        adjusted[0] -= .5f
        adjusted[1] += .5f
        val saved = LapRecord(first.seconds, adjusted, first.path)
        race.record = checkNotNull(LapRecord.decode(saved.encode(), race.track))
        start(race, Mode.RACE)
        driver.reset()
        val deltas = mutableListOf<String>()
        while (deltas.size < 3 && race.raceTime < 45f) {
            val last = race.sectorNotice
            race.update(Race.STEP, driver.drive(race.player, race.track, null, Race.STEP))
            if (race.sectorNotice.isEmpty() || last == race.sectorNotice) continue
            val frame = snapshot(race)
            deltas += frame.message.substringAfter(" 秒  ")
            assertTrue(stream.update(frame) { stream.write(buffer) })
        }
        assertEquals(listOf("+0.50", "-0.50", "+0.00"), deltas)
    }

    @Test fun finalSplitsHaveTwoDecimalsAndPlainSpaces() = inEachRegion {
        val race = Race()
        floatArrayOf(0f, 9.125f, 105.999f).copyInto(race.lastSectors)
        assertEquals("0.00  /  9.13  /  106.00", race.lastSectorTimes())
    }

    @Test fun clockCarriesAndLongDurationsStayInTheGlyphGrid() = inEachRegion {
        val stream = DialStream()
        val base = snapshot(Race())
        for ((seconds, expected) in listOf(
            0f to "0:00.00", .005f to "0:00.00", .015f to "0:00.02",
            59.999f to "1:00.00", 3599.999f to "60:00.00", 59999.99f to "999:59.99",
            60000f to "16h40m", 360000f to "100h00m",
        )) {
            val clock = Dashboard.clock(seconds)
            assertEquals(expected, clock)
            for (sign in listOf("+", "-")) {
                val frame = base.copy(time = clock, best = clock, message = "第 3 段 88888.88 秒  ${sign}88888.88")
                stream.update(frame) { stream.write(buffer) }
            }
        }
    }
}
