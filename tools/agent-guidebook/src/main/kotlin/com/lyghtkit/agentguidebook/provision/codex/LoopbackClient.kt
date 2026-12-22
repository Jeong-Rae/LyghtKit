package com.lyghtkit.agentguidebook.provision.codex

import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.StandardProtocolFamily
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.system.exitProcess

object LoopbackClient {
  @JvmStatic
  fun main(args: Array<String>) {
    if (System.getenv("GUIDEBOOK_EVALUATOR") == "1") return
    try {
      exitProcess(exchange(Path.of(args.single()), System.`in`.readBytes()))
    } catch (e: IOException) {
      fail(e.message ?: e.javaClass.simpleName)
    } catch (e: IllegalArgumentException) {
      fail("Guidebook 서버 주소가 올바르지 않습니다.")
    }
  }

  private fun fail(message: String): Nothing {
    System.err.write("Guidebook ERROR $message\n".toByteArray())
    System.err.flush()
    exitProcess(1)
  }

  internal fun ready(endpoint: Path): Boolean =
      try {
        exchange(
            endpoint,
            """{"hook_event_name":"PostToolUse","tool_name":"Read"}""".toByteArray(),
            true,
        ) == 0
      } catch (_: IOException) {
        false
      } catch (_: IllegalArgumentException) {
        false
      }

  private fun exchange(endpoint: Path, event: ByteArray, probe: Boolean = false): Int {
    val fields = Files.readString(endpoint).trim().split(Regex("\\s+"), limit = 2)
    require(fields.size == 2)
    val (port, key) = fields
    val secret = HexFormat.of().parseHex(key)
    require(secret.size == 32)
    val nonce = ByteArray(32).also(SecureRandom()::nextBytes)
    SocketChannel.open(StandardProtocolFamily.INET).socket().use { socket ->
      socket.connect(InetSocketAddress("127.0.0.1", port.toInt()), 8_000)
      socket.soTimeout = if (probe) 500 else 8_000
      val input = DataInputStream(socket.getInputStream())
      val output = socket.getOutputStream()
      output.write(nonce)
      val challenge = nonce + ByteArray(32).also(input::readFully)
      val mac = Mac.getInstance("HmacSHA256")
      mac.init(SecretKeySpec(secret, "HmacSHA256"))
      val serverProof = ByteArray(32).also(input::readFully)
      if (!MessageDigest.isEqual(serverProof, mac.doFinal(byteArrayOf(1) + challenge))) {
        throw IOException("Guidebook 서버 인증에 실패했습니다.")
      }
      output.write(mac.doFinal(byteArrayOf(2) + challenge))
      output.write("${ProcessHandle.current().pid()}-${System.nanoTime()}\n".toByteArray())
      output.write(event)
      socket.shutdownOutput()
      val code = input.readUnsignedByte()
      val size = input.readInt()
      if (size < 0) throw IOException("Guidebook 서버 응답 길이가 올바르지 않습니다.")
      val body = input.readNBytes(size)
      if (body.size != size) throw IOException("Guidebook 서버가 응답을 완료하기 전에 연결을 종료했습니다.")
      if (probe) return code
      val stream = if (code == 0) System.out else System.err
      stream.write(body)
      stream.flush()
      return code
    }
  }
}
