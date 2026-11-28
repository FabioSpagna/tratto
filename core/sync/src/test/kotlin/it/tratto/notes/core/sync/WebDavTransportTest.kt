package it.tratto.notes.core.sync

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavTransportTest {
    private val server = MockWebServer().apply { start() }
    private val dav = WebDavTransport(server.url("/remote.php/dav/files/fabio/Tratto").toString(), "fabio", "segreta")

    @After
    fun stop() = server.shutdown()

    @Test
    fun list_parsesTheMultistatus_withoutTheFolderItself() {
        server.enqueue(
            MockResponse().setResponseCode(207).setBody(
                """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">
                <d:response><d:href>/remote.php/dav/files/fabio/Tratto/devices/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
                <d:response><d:href>/remote.php/dav/files/fabio/Tratto/devices/Tablet%20A/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
                <d:response><d:href>/remote.php/dav/files/fabio/Tratto/devices/x.trlog</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>42</d:getcontentlength></d:prop></d:propstat></d:response>
                </d:multistatus>""",
            ),
        )
        val files = dav.list("devices")
        assertEquals(listOf(RemoteFile("Tablet A", 0, 0, true), RemoteFile("x.trlog", 42, 0, false)), files)
        val request = server.takeRequest()
        assertEquals("PROPFIND", request.method)
        assertEquals("1", request.getHeader("Depth"))
        assertTrue(request.getHeader("Authorization")!!.startsWith("Basic "))
    }

    @Test
    fun write_createsTheFoldersThenPuts_readMissingIsNull() {
        repeat(3) { server.enqueue(MockResponse().setResponseCode(if (it == 0) 405 else 201)) } // MKCOL devices exists, MKCOL A, PUT
        dav.write("devices/A/1.trlog", byteArrayOf(1, 2))
        assertEquals("MKCOL", server.takeRequest().method)
        assertEquals("MKCOL", server.takeRequest().method)
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/remote.php/dav/files/fabio/Tratto/devices/A/1.trlog", put.path)

        server.enqueue(MockResponse().setResponseCode(404))
        assertNull(dav.read("devices/A/2.trlog"))
    }

    @Test
    fun wrongPassword_isAnAccessError() {
        server.enqueue(MockResponse().setResponseCode(401))
        val error = runCatching { dav.read("x") }.exceptionOrNull() as TransportException
        assertEquals(401, error.httpCode)
    }
}
