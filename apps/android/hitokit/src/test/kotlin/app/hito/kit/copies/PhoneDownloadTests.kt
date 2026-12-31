package app.hito.kit.copies

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PhoneDownloadTests {
    @get:Rule
    val temporary = TemporaryFolder()

    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]
    private val recording = "7b0a62c1-58e4-4d2b-9c59-7c1d1b0d3a11"
    private val lease = "7b0a62c1-58e4-4d2b-9c59-7c1d1b0d3a99"

    private val sources = "GET /api/v1/recordings/$recording/playback-sources"
    private val copy = "/api/v1/recordings/$recording/download"
    private val leases = "POST /api/v1/playback/leases"
    private val audio = "GET /api/v1/playback/leases/$lease/audio"
    private val release = "DELETE /api/v1/playback/leases/$lease"

    private fun json(status: Int, body: String) = FakeServer.Answer.Json(status, body)
    private fun text(status: Int, body: String = "") = FakeServer.Answer.Text(status, body)
    private fun sequence(vararg answers: FakeServer.Answer) = FakeServer.Answer.Sequence(answers.toList())

    private fun source(id: String, provider: String): String =
        """{"id":"$id","label":"$id","provider":"$provider","ready":true}"""

    private fun status(state: String): String =
        """{"status":"$state","intent_id":"i1","bytes_received":0,"total_bytes":null,"matches_source_choice":true,"error":null}"""

    private fun download(fake: FakeServer, playable: Boolean = true): PhoneDownload = PhoneDownload(
        api = HitoAPI(address = address, token = "session-token-1", client = fake.client),
        playable = { playable },
        wait = {}
    )

    private suspend fun problem(work: suspend () -> Unit): Throwable {
        try {
            work()
        } catch (error: Exception) {
            return error
        }
        fail("Nothing was thrown")
        throw IllegalStateException()
    }

    @Test
    fun aTrackInTheLibraryIsTakenStraightFromTheServer() = runTest {
        val fake = FakeServer(
            mapOf(
                sources to json(200, "[${source("s1", "local")}]"),
                leases to json(201, """{"id":"$lease"}"""),
                audio to text(200, "ID3-the-audio"),
                release to text(204)
            )
        )
        val saved = download(fake).fetch(recording, temporary.root)
        assertEquals(PhoneCopies.Saved("$recording.mp3", 13), saved)
        assertEquals("ID3-the-audio", File(temporary.root, saved.name).readText())
        assertEquals(release, fake.requests.last().line)
        assertFalse(fake.requests.any { it.line.endsWith("/download") })
        assertTrue(fake.requests.all { it.authorization == "Bearer session-token-1" })
    }

    @Test
    fun aServiceTrackGoesThroughTheServersOwnCopyAndThatCopyIsGivenBack() = runTest {
        val fake = FakeServer(
            mapOf(
                sources to sequence(
                    json(200, "[${source("s1", "plugin")}]"),
                    json(200, "[${source("s1", "plugin")}]"),
                    json(200, "[${source("s1", "plugin")},${source("s2", "download")}]")
                ),
                "GET $copy" to sequence(json(200, "null"), json(200, status("queued")), json(200, status("ready"))),
                "POST $copy" to json(202, """{"intent_id":"i1"}"""),
                leases to json(201, """{"id":"$lease"}"""),
                audio to text(200, "fLaC-the-audio"),
                release to text(204),
                "DELETE /api/v1/downloads/i1" to text(204)
            )
        )
        val saved = download(fake).fetch(recording, temporary.root)
        assertEquals("$recording.flac", saved.name)
        assertEquals("s2", fake.requests.first { it.line == leases }.json?.get("source_id"))
        assertEquals("DELETE /api/v1/downloads/i1", fake.requests.last().line)
    }

    @Test
    fun aServiceThatOnlyAllowsPlayingIsNeverFetched() = runTest {
        val words = "This source supports playback only. Downloads are unavailable."
        val fake = FakeServer(
            mapOf(
                sources to json(200, "[${source("s1", "plugin")}]"),
                "GET $copy" to json(200, "null"),
                "POST $copy" to json(409, """{"error":"$words"}""")
            )
        )
        val problem = problem { download(fake).fetch(recording, temporary.root) }
        assertEquals(PhoneDownload.Problem.Refused(words), problem)
        assertFalse(fake.requests.any { it.line == leases })
    }

    @Test
    fun aCopySomeoneAlreadyAskedForIsKeptOnTheServer() = runTest {
        val fake = FakeServer(
            mapOf(
                sources to sequence(
                    json(200, "[${source("s1", "plugin")}]"),
                    json(200, "[${source("s1", "plugin")}]"),
                    json(200, "[${source("s2", "download")}]")
                ),
                "GET $copy" to sequence(json(200, status("running")), json(200, status("ready"))),
                leases to json(201, """{"id":"$lease"}"""),
                audio to text(200, "ID3-the-audio"),
                release to text(204)
            )
        )
        download(fake).fetch(recording, temporary.root)
        assertFalse(
            fake.requests.any { it.line == "POST $copy" || it.line.startsWith("DELETE /api/v1/downloads") }
        )
    }

    @Test
    fun audioThePhoneCannotPlayIsNotKept() = runTest {
        val fake = FakeServer(
            mapOf(
                sources to json(200, "[${source("s1", "local")}]"),
                leases to json(201, """{"id":"$lease"}"""),
                audio to text(200, "fLaC-the-audio"),
                "HEAD /api/v1/playback/leases/$lease/audio" to text(409),
                release to text(204)
            )
        )
        val problem = problem { download(fake, playable = false).fetch(recording, temporary.root) }
        assertEquals(PhoneDownload.Problem.Unplayable, problem)
        assertTrue(temporary.root.list().orEmpty().isEmpty())
        assertEquals(release, fake.requests.last().line)
    }

    @Test
    fun aSessionThatEndedIsReportedAsSuch() = runTest {
        val fake = FakeServer(
            mapOf(
                sources to json(200, "[${source("s1", "local")}]"),
                leases to json(201, """{"id":"$lease"}"""),
                audio to json(401, """{"error":"signed out"}"""),
                release to text(204)
            )
        )
        val problem = problem { download(fake).fetch(recording, temporary.root) }
        assertEquals(HitoAPI.Problem.SignedOut, problem)
        assertTrue(temporary.root.list().orEmpty().isEmpty())
    }

    @Test
    fun theFileTypeComesFromTheAudioItself() {
        fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
        assertEquals("mp3", PhoneDownload.kind(bytes(0xFF, 0xFB, 0x90, 0x00)))
        assertEquals("aac", PhoneDownload.kind(bytes(0xFF, 0xF1, 0x50, 0x80)))
        assertEquals("m4a", PhoneDownload.kind(bytes(0, 0, 0, 0x20) + "ftypM4A ".toByteArray()))
        assertEquals("webm", PhoneDownload.kind(bytes(0x1A, 0x45, 0xDF, 0xA3)))
        assertEquals("ogg", PhoneDownload.kind("OggS".toByteArray()))
        assertNull(PhoneDownload.kind("<html>".toByteArray()))
        assertNull(PhoneDownload.kind(ByteArray(0)))
    }
}
