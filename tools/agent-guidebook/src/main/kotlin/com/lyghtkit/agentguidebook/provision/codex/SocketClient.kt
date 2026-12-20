package com.lyghtkit.agentguidebook.provision.codex

import java.io.DataInputStream
import java.io.IOException
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import kotlin.system.exitProcess

object SocketClient {
  @JvmStatic
  fun main(args: Array<String>) {
    try {
      exitProcess(exchange(args.single()))
    } catch (e: IOException) {
      System.err.println("Guidebook ERROR 서버 통신에 실패했습니다. ${args.single()} (${e.message})")
      exitProcess(1)
    }
  }

  private fun exchange(path: String): Int {
    val address = UnixDomainSocketAddress.of(path)
    return SocketChannel.open(address).use { socket ->
      System.`in`.copyTo(Channels.newOutputStream(socket))
      socket.shutdownOutput()
      val input = DataInputStream(Channels.newInputStream(socket))
      val code = input.readUnsignedByte()
      val body = ByteArray(input.readInt())
      input.readFully(body)
      val stream = if (code == 0) System.out else System.err
      stream.write(body)
      stream.flush()
      code
    }
  }
}
