package com.example.network.hatch

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom

/**
 * Compact Protobuf wire encoder/decoder for Hatch Noise transport and ServiceFrame RPCs:
 * - ingress_rev_proxy.NoiseTransportFrame
 * - hatch.noise.ServiceRequest / ServiceResponse
 * - hatch.noise.ServiceFrame / ApplicationRequest / ApplicationResponse / BodyChunk / Header / Reset
 */
object WireCodec {

  const val SERVICE_DAEMON = 0
  const val SERVICE_SENTINEL = 1
  const val SERVICE_VAULT = 2
  const val SERVICE_AUTHD = 3

  const val MAX_NOISE_CHUNK_PAYLOAD = 48_000
  const val MAX_NOISE_CHUNKS = 1024
  const val MAX_ASSEMBLY_BYTES = 16 * 1024 * 1024

  private val random = SecureRandom()

  data class WireHeader(
    val key: String,
    val value: String,
  )

  data class ApplicationRequest(
    val verb: String,
    val path: String,
    val headers: List<WireHeader>,
    val body: ByteArray = ByteArray(0),
    val endBody: Boolean = true,
  )

  data class ApplicationResponse(
    val status: Int,
    val headers: List<WireHeader>,
    val body: ByteArray,
    val endBody: Boolean,
  )

  sealed interface ServiceFrameKind {
    data class Response(val response: ApplicationResponse) : ServiceFrameKind

    data class BodyChunk(val data: ByteArray, val endBody: Boolean) : ServiceFrameKind

    data class Reset(val code: Int, val reason: String) : ServiceFrameKind

    data object Unknown : ServiceFrameKind
  }

  data class DecodedServiceFrame(
    val streamId: Long,
    val kind: ServiceFrameKind,
  )

  data class NoiseChunk(
    val chunkId: Long,
    val chunkIndex: Int,
    val totalChunks: Int,
    val payload: ByteArray,
  )

  fun encodeHeader(header: WireHeader): ByteArray {
    val out = ByteArrayOutputStream()
    writeString(out, 1, header.key)
    writeString(out, 2, header.value)
    return out.toByteArray()
  }

  fun encodeApplicationRequest(req: ApplicationRequest): ByteArray {
    val out = ByteArrayOutputStream()
    writeString(out, 1, req.verb)
    writeString(out, 2, req.path)
    for (h in req.headers) {
      writeBytes(out, 3, encodeHeader(h))
    }
    if (req.body.isNotEmpty()) {
      writeBytes(out, 4, req.body)
    }
    writeBool(out, 5, req.endBody)
    return out.toByteArray()
  }

  fun encodeServiceFrameRequest(streamId: Long, req: ApplicationRequest): ByteArray {
    val out = ByteArrayOutputStream()
    writeVarintField(out, 1, streamId)
    writeBytes(out, 2, encodeApplicationRequest(req))
    return out.toByteArray()
  }

  fun encodeServiceRequest(service: Int, serviceFrameBytes: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    if (service != 0) {
      writeVarintField(out, 1, service.toLong())
    }
    writeBytes(out, 2, serviceFrameBytes)
    return out.toByteArray()
  }

  fun encodeNoiseChunk(chunk: NoiseChunk): ByteArray {
    val out = ByteArrayOutputStream()
    writeVarintField(out, 1, chunk.chunkId)
    writeVarintField(out, 2, chunk.chunkIndex.toLong())
    writeVarintField(out, 3, chunk.totalChunks.toLong())
    writeBytes(out, 4, chunk.payload)
    return out.toByteArray()
  }

  fun splitNoisePayload(
    data: ByteArray,
    maxPayload: Int = MAX_NOISE_CHUNK_PAYLOAD,
  ): List<ByteArray> {
    val chunkId = randomInt64()
    if (data.isEmpty()) {
      return listOf(encodeNoiseChunk(NoiseChunk(chunkId, 0, 1, ByteArray(0))))
    }
    val total = (data.size + maxPayload - 1) / maxPayload
    require(total <= MAX_NOISE_CHUNKS) { "Payload too large for Noise framing: $total chunks" }
    return (0 until total).map { index ->
      val start = index * maxPayload
      val end = minOf(data.size, start + maxPayload)
      encodeNoiseChunk(
        NoiseChunk(
          chunkId = chunkId,
          chunkIndex = index,
          totalChunks = total,
          payload = data.copyOfRange(start, end),
        )
      )
    }
  }

  fun decodeNoiseChunk(data: ByteArray): NoiseChunk {
    var chunkId = 0L
    var chunkIndex = 0
    var totalChunks = 1
    var payload = ByteArray(0)

    forEachField(data) { fieldNum, wireType, rawVal ->
      when {
        fieldNum == 1 && wireType == 0 -> chunkId = rawVal as Long
        fieldNum == 2 && wireType == 0 -> chunkIndex = (rawVal as Long).toInt()
        fieldNum == 3 && wireType == 0 -> totalChunks = (rawVal as Long).toInt()
        fieldNum == 4 && wireType == 2 -> payload = rawVal as ByteArray
      }
    }
    return NoiseChunk(chunkId, chunkIndex, totalChunks, payload)
  }

  fun decodeServiceResponsePayload(data: ByteArray): ByteArray =
    decodeServiceResponsePayloadOrNull(data)
      ?: throw IllegalArgumentException("ServiceResponse missing payload field")

  fun decodeServiceResponsePayloadOrNull(data: ByteArray): ByteArray? {
    if (data.isEmpty()) return null
    var payload: ByteArray? = null
    forEachField(data) { fieldNum, wireType, rawVal ->
      if (fieldNum == 1 && wireType == 2) {
        payload = rawVal as ByteArray
      }
    }
    return payload
  }

  fun decodeServiceFrame(data: ByteArray): DecodedServiceFrame {
    var streamId = 0L
    var kind: ServiceFrameKind = ServiceFrameKind.Unknown

    forEachField(data) { fieldNum, wireType, rawVal ->
      when {
        fieldNum == 1 && wireType == 0 -> streamId = rawVal as Long
        fieldNum == 3 && wireType == 2 -> {
          kind = ServiceFrameKind.Response(decodeApplicationResponse(rawVal as ByteArray))
        }
        fieldNum == 4 && wireType == 2 -> {
          var chunkData = ByteArray(0)
          var endBody = false
          forEachField(rawVal as ByteArray) { n2, w2, v2 ->
            when {
              n2 == 1 && w2 == 2 -> chunkData = v2 as ByteArray
              n2 == 2 && w2 == 0 -> endBody = (v2 as Long) != 0L
            }
          }
          kind = ServiceFrameKind.BodyChunk(chunkData, endBody)
        }
        fieldNum == 5 && wireType == 2 -> {
          var code = 0
          var reason = ""
          forEachField(rawVal as ByteArray) { n2, w2, v2 ->
            when {
              n2 == 1 && w2 == 0 -> code = (v2 as Long).toInt()
              n2 == 2 && w2 == 2 -> reason = (v2 as ByteArray).toString(Charsets.UTF_8)
            }
          }
          kind = ServiceFrameKind.Reset(code, reason)
        }
      }
    }

    return DecodedServiceFrame(streamId = streamId, kind = kind)
  }

  fun decodeApplicationResponse(data: ByteArray): ApplicationResponse {
    var status = 0
    val headers = mutableListOf<WireHeader>()
    var body = ByteArray(0)
    var endBody = false

    forEachField(data) { fieldNum, wireType, rawVal ->
      when {
        fieldNum == 1 && wireType == 0 -> status = (rawVal as Long).toInt()
        fieldNum == 2 && wireType == 2 -> {
          var hKey = ""
          var hValue = ""
          forEachField(rawVal as ByteArray) { n2, w2, v2 ->
            when {
              n2 == 1 && w2 == 2 -> hKey = (v2 as ByteArray).toString(Charsets.UTF_8)
              n2 == 2 && w2 == 2 -> hValue = (v2 as ByteArray).toString(Charsets.UTF_8)
            }
          }
          headers.add(WireHeader(hKey, hValue))
        }
        fieldNum == 3 && wireType == 2 -> body = rawVal as ByteArray
        fieldNum == 4 && wireType == 0 -> endBody = (rawVal as Long) != 0L
      }
    }
    return ApplicationResponse(status = status, headers = headers, body = body, endBody = endBody)
  }

  class NoiseReassembler {
    private class PendingEntry(val totalChunks: Int) {
      val parts = HashMap<Int, ByteArray>()
      var totalSize = 0
    }

    private val pending = HashMap<Long, PendingEntry>()

    fun feed(rawFrame: ByteArray): ByteArray? {
      if (rawFrame.isEmpty()) return null
      val chunk = decodeNoiseChunk(rawFrame)
      if (chunk.totalChunks <= 1 && chunk.chunkIndex == 0) {
        return chunk.payload
      }
      require(chunk.totalChunks in 1..MAX_NOISE_CHUNKS) { "Invalid totalChunks: ${chunk.totalChunks}" }
      require(chunk.chunkIndex in 0 until chunk.totalChunks) { "Invalid chunkIndex: ${chunk.chunkIndex}" }

      val entry = pending.getOrPut(chunk.chunkId) { PendingEntry(chunk.totalChunks) }
      if (entry.totalChunks != chunk.totalChunks) {
        pending.remove(chunk.chunkId)
        throw IllegalStateException("Inconsistent totalChunks for chunkId=${chunk.chunkId}")
      }
      if (!entry.parts.containsKey(chunk.chunkIndex)) {
        entry.parts[chunk.chunkIndex] = chunk.payload
        entry.totalSize += chunk.payload.size
        if (entry.totalSize > MAX_ASSEMBLY_BYTES) {
          pending.remove(chunk.chunkId)
          throw IllegalStateException("Reassembly exceeded 16 MiB limit")
        }
      }

      if (entry.parts.size != entry.totalChunks) {
        return null
      }

      pending.remove(chunk.chunkId)
      val out = ByteArrayOutputStream(entry.totalSize)
      for (i in 0 until entry.totalChunks) {
        out.write(entry.parts[i] ?: ByteArray(0))
      }
      return out.toByteArray()
    }
  }

  private fun randomInt64(): Long {
    val b = ByteArray(8)
    random.nextBytes(b)
    return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).long
  }

  private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
    var v = value
    while (true) {
      if ((v and 0x7fL.inv()) == 0L) {
        out.write(v.toInt())
        return
      }
      out.write(((v.toInt() and 0x7f) or 0x80))
      v = v ushr 7
    }
  }

  private fun writeTag(out: ByteArrayOutputStream, fieldNumber: Int, wireType: Int) {
    writeVarint(out, ((fieldNumber shl 3) or wireType).toLong())
  }

  private fun writeVarintField(out: ByteArrayOutputStream, fieldNumber: Int, value: Long) {
    writeTag(out, fieldNumber, 0)
    writeVarint(out, value)
  }

  private fun writeBool(out: ByteArrayOutputStream, fieldNumber: Int, value: Boolean) {
    writeTag(out, fieldNumber, 0)
    out.write(if (value) 1 else 0)
  }

  private fun writeBytes(out: ByteArrayOutputStream, fieldNumber: Int, bytes: ByteArray) {
    writeTag(out, fieldNumber, 2)
    writeVarint(out, bytes.size.toLong())
    out.write(bytes)
  }

  private fun writeString(out: ByteArrayOutputStream, fieldNumber: Int, value: String) {
    writeBytes(out, fieldNumber, value.toByteArray(Charsets.UTF_8))
  }

  private inline fun forEachField(
    data: ByteArray,
    onField: (fieldNum: Int, wireType: Int, value: Any) -> Unit,
  ) {
    var idx = 0
    while (idx < data.size) {
      val (tag, afterTag) = readVarint(data, idx)
      idx = afterTag
      val fieldNum = (tag ushr 3).toInt()
      val wireType = (tag and 0x07L).toInt()
      when (wireType) {
        0 -> {
          val (v, next) = readVarint(data, idx)
          idx = next
          onField(fieldNum, wireType, v)
        }
        1 -> {
          require(idx + 8 <= data.size) { "Truncated 64-bit wire field" }
          idx += 8
        }
        2 -> {
          val (len, afterLen) = readVarint(data, idx)
          val intLen = len.toInt()
          require(intLen >= 0 && afterLen + intLen <= data.size) { "Truncated length-delimited field" }
          val slice = data.copyOfRange(afterLen, afterLen + intLen)
          idx = afterLen + intLen
          onField(fieldNum, wireType, slice)
        }
        5 -> {
          require(idx + 4 <= data.size) { "Truncated 32-bit wire field" }
          idx += 4
        }
        else -> throw IllegalArgumentException("Unsupported protobuf wireType=$wireType")
      }
    }
  }

  private fun readVarint(data: ByteArray, start: Int): Pair<Long, Int> {
    var idx = start
    var shift = 0
    var result = 0L
    while (idx < data.size) {
      val b = data[idx++].toInt() and 0xff
      result = result or ((b and 0x7f).toLong() shl shift)
      if ((b and 0x80) == 0) {
        return result to idx
      }
      shift += 7
      require(shift < 70) { "Malformed varint" }
    }
    throw IllegalArgumentException("Truncated varint")
  }
}
