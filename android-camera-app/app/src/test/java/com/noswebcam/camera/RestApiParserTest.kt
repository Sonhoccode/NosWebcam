package com.noswebcam.camera

import com.noswebcam.camera.camera.StreamConfig
import com.noswebcam.camera.camera.VideoCodec
import com.noswebcam.camera.network.parseHttpRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class RestApiParserTest {

    @Test
    fun parseGetRequest() {
        val raw = "GET /api/status?verbose=1 HTTP/1.1\r\nHost: 127.0.0.1:8081\r\n\r\n"
        val req = parseHttpRequest(ByteArrayInputStream(raw.toByteArray()))
        assertNotNull(req)
        assertEquals("GET", req!!.method)
        assertEquals("/api/status", req.path)
        assertEquals("", req.body)
    }

    @Test
    fun parsePostRequestWithJsonBody() {
        val body = """{"codec":"h264","bitrate_bps":4000000}"""
        val raw = "POST /api/config HTTP/1.1\r\nContent-Length: ${body.length}\r\n\r\n$body"
        val req = parseHttpRequest(ByteArrayInputStream(raw.toByteArray()))
        assertNotNull(req)
        assertEquals("POST", req!!.method)
        assertEquals("/api/config", req.path)
        assertEquals(body, req.body)
    }

    @Test
    fun parseChunkedPostRequestWithJsonBody() {
        val body = """{"torch":true}"""
        val hexLen = body.length.toString(16)
        val raw = "POST /api/control HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n$hexLen\r\n$body\r\n0\r\n\r\n"
        val req = parseHttpRequest(ByteArrayInputStream(raw.toByteArray()))
        assertNotNull(req)
        assertEquals("POST", req!!.method)
        assertEquals("/api/control", req.path)
        assertEquals(body, req.body)
    }

    @Test
    fun streamConfigSanitizesOutOfRangeValues() {
        val cfg = StreamConfig(
            codec = VideoCodec.H264,
            width = 10,
            height = 99999,
            fps = 120,
            bitrateBps = 500,
            jpegQuality = 100
        ).sanitized()
        assertEquals(176, cfg.width)
        assertEquals(2160, cfg.height)
        assertEquals(60, cfg.fps)
        assertEquals(2_000_000, cfg.bitrateBps)
        assertEquals(90, cfg.jpegQuality)
        assertNull(VideoCodec.fromWire("vp9"))
    }
}
