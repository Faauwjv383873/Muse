package com.example

import com.example.network.hatch.NoiseCipherState
import com.example.network.hatch.NoiseSymmetricState
import com.example.network.hatch.NoiseXXInitiator
import com.example.network.hatch.WireCodec
import com.example.network.hatch.X25519
import com.example.network.workspace.MuseJsonParsers
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoiseProtocolUnitTest {

  private val json = Json { ignoreUnknownKeys = true }

  private fun hexToBytes(hex: String): ByteArray {
    val clean = hex.replace(" ", "")
    return ByteArray(clean.length / 2) { i ->
      clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
  }

  private fun bytesToHex(bytes: ByteArray): String =
    bytes.joinToString("") { "%02x".format(it) }

  @Test
  fun `x25519 passes RFC 7748 section 6_1 test vectors`() {
    val alicePriv = hexToBytes("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
    val alicePubExpected = hexToBytes("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a")
    val bobPriv = hexToBytes("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
    val bobPubExpected = hexToBytes("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f")
    val sharedExpected = hexToBytes("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742")

    assertArrayEquals(alicePubExpected, X25519.publicFromPrivate(alicePriv))
    assertArrayEquals(bobPubExpected, X25519.publicFromPrivate(bobPriv))
    assertArrayEquals(sharedExpected, X25519.scalarMult(alicePriv, bobPubExpected))
    assertArrayEquals(sharedExpected, X25519.scalarMult(bobPriv, alicePubExpected))
  }

  @Test
  fun `noise XX initiator and responder complete handshake and exchange AES-GCM frames`() {
    val initiator = NoiseXXInitiator()
    val responderSym = NoiseSymmetricState()

    val noncePayload = ByteArray(34).apply {
      this[0] = 0x0a
      this[1] = 0x20
      for (i in 2 until 34) this[i] = i.toByte()
    }

    // -> e
    val msg1 = initiator.writeMessage1(noncePayload)
    val re = msg1.copyOfRange(0, 32)
    responderSym.mixHash(re)
    val recvNonce = responderSym.decryptAndHash(msg1.copyOfRange(32, msg1.size))
    assertArrayEquals(noncePayload, recvNonce)

    // <- e, ee, s, es
    val respE = X25519.generateKeyPair()
    val respS = X25519.generateKeyPair()
    responderSym.mixHash(respE.publicKey)
    responderSym.mixKey(X25519.scalarMult(respE.privateKey, re)) // ee
    val encRs = responderSym.encryptAndHash(respS.publicKey)
    responderSym.mixKey(X25519.scalarMult(respS.privateKey, re)) // es
    val attestationPayload = "test-attestation".toByteArray()
    val encPayload2 = responderSym.encryptAndHash(attestationPayload)
    val msg2 = respE.publicKey + encRs + encPayload2

    val parsedAttestation = initiator.readMessage2(msg2)
    assertArrayEquals(attestationPayload, parsedAttestation)
    assertArrayEquals(respS.publicKey, initiator.remoteStaticPublicKey)

    // -> s, se
    val msg3 = initiator.writeMessage3(ByteArray(0))
    val encInitS = msg3.copyOfRange(0, 48)
    val initS = responderSym.decryptAndHash(encInitS)
    responderSym.mixKey(X25519.scalarMult(respE.privateKey, initS)) // se
    val p3 = responderSym.decryptAndHash(msg3.copyOfRange(48, msg3.size))
    assertEquals(0, p3.size)

    val (initTx, initRx) = initiator.split()
    val (respRx, respTx) = responderSym.split()

    val secretReq = "GET /api/session/list".toByteArray()
    val ct1 = initTx.encryptWithAd(ByteArray(0), secretReq)
    assertArrayEquals(secretReq, respRx.decryptWithAd(ByteArray(0), ct1))

    val secretResp = """{"ok":true}""".toByteArray()
    val ct2 = respTx.encryptWithAd(ByteArray(0), secretResp)
    assertArrayEquals(secretResp, initRx.decryptWithAd(ByteArray(0), ct2))
  }

  @Test
  fun `wire codec encodes requests and reassembles multi-chunk NoiseTransportFrames`() {
    val req = WireCodec.ApplicationRequest(
      verb = "POST",
      path = "/chat/stream",
      headers = listOf(WireCodec.WireHeader("content-type", "application/json")),
      body = """{"items":[{"type":"text","text":"hello"}]}""".toByteArray(),
      endBody = true,
    )
    val sf = WireCodec.encodeServiceFrameRequest(7L, req)
    val sr = WireCodec.encodeServiceRequest(WireCodec.SERVICE_DAEMON, sf)
    assertTrue(sr.isNotEmpty())

    // Simulate > 48KB payload chunking + reassembly out of order
    val bigPayload = ByteArray(110_000) { (it % 251).toByte() }
    val chunks = WireCodec.splitNoisePayload(bigPayload)
    assertEquals(3, chunks.size)

    val reassembler = WireCodec.NoiseReassembler()
    assertNull(reassembler.feed(chunks[2]))
    assertNull(reassembler.feed(chunks[0]))
    val assembled = reassembler.feed(chunks[1])
    assertNotNull(assembled)
    assertArrayEquals(bigPayload, assembled)
  }

  @Test
  fun `muse json parsers decode sessions history feed ideas goals spaces tasks and connectors`() {
    val sessionsRoot = json.parseToJsonElement(
      """{"sessions":[{"session_id":"s-1","title":"\u2068Open SQL website\u2069","is_thread":true,"pinned":true,"updated_at_ms":2000},{"session_id":"s-arch","title":"Old","is_thread":true,"archived":true,"updated_at_ms":1000}]}"""
    )
    val sessions = MuseJsonParsers.parseSessions(sessionsRoot)
    assertEquals(1, sessions.size)
    assertEquals("Open SQL website", sessions[0].title)
    assertTrue(sessions[0].pinned)

    val historyRoot = json.parseToJsonElement(
      """{"chat_events":[{"seq":10,"event_name":"message.user","payload":{"role":"user","display_text":"Hi Muse","message_id":"m1"}},{"seq":11,"event_name":"message.assistant","payload":{"role":"assistant","display_text":"Hello! [[hatch_widget:w1]]","message_id":"m2","widgets":[{"widget_id":"w1","kind":"option","data":{"options":[{"label":"Yes, continue"},{"label":"Open Spaces"}]}}]}}]}"""
    )
    val (maxSeq, msgs) = MuseJsonParsers.parseHistoryEvents(historyRoot)
    assertEquals(11L, maxSeq)
    assertEquals(2, msgs.size)
    assertTrue(msgs[0].isUser)
    assertFalse(msgs[1].isUser)
    assertEquals("Hello!", msgs[1].text)
    assertEquals(2, msgs[1].quickReplies.size)
    assertEquals("Yes, continue", msgs[1].quickReplies[0].text)

    val feedRoot = json.parseToJsonElement(
      """{"days":[{"local_date":"2026-12-04","editions":[{"kind":"morning","units":[{"unit_id":"u1","title":"Morning Briefing","summary":"3 items"}]}]}]}"""
    )
    val feed = MuseJsonParsers.parseFeed(feedRoot)
    assertEquals(1, feed.size)
    assertEquals("Morning Briefing", feed[0].title)

    val tasksRoot = json.parseToJsonElement(
      """{"schedules":[{"id":"job-1","title":"Daily check","cadence":"0 9 * * *","enabled":true,"pausable":true}]}"""
    )
    val tasks = MuseJsonParsers.parseTasks(tasksRoot)
    assertEquals(1, tasks.size)
    assertEquals("Daily check", tasks[0].title)
  }

  @Test
  fun `muse json parsers extract base64, fileserver-read, relative vm path images, and soul memory`() {
    val historyWithImages = json.parseToJsonElement(
      """{"chat_events":[
        {"seq":20,"event_name":"delta.presentation","reply_to_message_id":"m-parent","payload":{"kind":"image","data":{"file_path":"outputs/bird.png","display_text":"Here is a bird"}}},
        {"seq":21,"event_name":"delta.presentation","payload":{"kind":"image","data":{"b64_json":"iVBORw0KGgo=","mime_type":"image/png"}}},
        {"seq":22,"event_name":"message.assistant","payload":{"role":"assistant","display_text":"Saved ![img](/api/session/fileserver-read?path=bird2.png)"}}
      ]}"""
    )
    val (maxSeq, msgs) = MuseJsonParsers.parseHistoryEvents(historyWithImages)
    assertEquals(22L, maxSeq)
    assertEquals(3, msgs.size)
    assertEquals("m-parent", msgs[0].replyToMessageId)
    assertEquals("noise-vm://fileserver-read?path=outputs%2Fbird.png", msgs[0].imageUrl)
    assertEquals("data:image/png;base64,iVBORw0KGgo=", msgs[1].imageUrl)
    assertEquals("https://muse.ai/api/session/fileserver-read?path=bird2.png", msgs[2].imageUrl)

    assertEquals("Helpful persona", MuseJsonParsers.extractTextPayload("""{"content":"Helpful persona"}"""))
    val entries = MuseJsonParsers.extractMemoryEntries("""{"entries":[{"text":"Prefers Bengali"},{"text":"Likes birds"}]}""")
    assertEquals(listOf("Prefers Bengali", "Likes birds"), entries)
  }

  @Test
  fun `wire codec tolerates empty or keepalive frames and proto3 zero totalChunks`() {
    assertNull(WireCodec.decodeServiceResponsePayloadOrNull(ByteArray(0)))
    // Frame containing only field 2 varint (no field 1 payload) must return null cleanly
    assertNull(WireCodec.decodeServiceResponsePayloadOrNull(byteArrayOf(0x10, 0x01)))

    val reassembler = WireCodec.NoiseReassembler()
    assertNull(reassembler.feed(ByteArray(0)))

    // Encoded chunk where totalChunks omitted (proto3 defaults to 0 on decode, treated as 1 unchunked frame)
    val zeroTotalFrame =
      WireCodec.encodeNoiseChunk(
        WireCodec.NoiseChunk(
          chunkId = 42L,
          chunkIndex = 0,
          totalChunks = 0,
          payload = "pong".toByteArray(),
        )
      )
    val assembled = reassembler.feed(zeroTotalFrame)
    assertNotNull(assembled)
    assertArrayEquals("pong".toByteArray(), assembled)
  }
}
