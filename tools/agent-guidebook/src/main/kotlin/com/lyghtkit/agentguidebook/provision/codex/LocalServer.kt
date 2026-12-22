package com.lyghtkit.agentguidebook.provision.codex

import com.lyghtkit.agentguidebook.Timing
import com.lyghtkit.agentguidebook.provision.Factory
import com.lyghtkit.agentguidebook.requirePrivate
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.AsynchronousCloseException
import java.nio.channels.Channels
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal fun serve(path: Path) {
  require(path.isAbsolute && Files.getOwner(path.parent).name == System.getProperty("user.name"))
  require(
      Files.getPosixFilePermissions(path.parent) == PosixFilePermissions.fromString("rwx------")
  )
  val address = UnixDomainSocketAddress.of(path)
  // The launcher holds the per-socket lock. Never unlink a live listener or a regular file.
  if (Files.exists(path, NOFOLLOW_LINKS)) {
    val mode = Files.getAttribute(path, "unix:mode", NOFOLLOW_LINKS) as Int
    require(mode and 0xf000 == 0xc000) { "소켓 경로에 다른 파일이 있습니다. $path" }
    try {
      SocketChannel.open(address).use { error("서버가 이미 실행 중입니다. $path") }
    } catch (_: ConnectException) {
      Files.delete(path)
    }
  }
  listen(StandardProtocolFamily.UNIX, address, path)
}

internal fun serveLoopback(path: Path) {
  require(path.isAbsolute)
  requirePrivate(path.parent)
  java.nio.channels.FileChannel.open(
          path.resolveSibling(path.fileName.toString() + ".lock"),
          java.nio.file.StandardOpenOption.CREATE,
          java.nio.file.StandardOpenOption.WRITE,
      )
      .use { lock ->
        requireNotNull(lock.tryLock()) { "서버가 이미 실행 중입니다. $path" }
        listen(StandardProtocolFamily.INET, java.net.InetSocketAddress("127.0.0.1", 0), path)
      }
}

private val random = java.security.SecureRandom()

private fun randomBytes() = ByteArray(32).also(random::nextBytes)

private fun listen(family: StandardProtocolFamily, address: java.net.SocketAddress, path: Path) {
  val keyBytes = if (family == StandardProtocolFamily.INET) randomBytes() else null
  val application = Timing.measure("factory") { HookApplication(Factory.fileSystem()::invoke) }
  ServerSocketChannel.open(family).use { server ->
    val stopped = CountDownLatch(1)
    val shutdown = Thread {
      server.close()
      stopped.await()
    }
    val timer = ScheduledThreadPoolExecutor(1)
    timer.removeOnCancelPolicy = true
    Runtime.getRuntime().addShutdownHook(shutdown)
    try {
      server.bind(address)
      if (keyBytes != null) {
        val port = (server.localAddress as java.net.InetSocketAddress).port
        val temp = Files.createTempFile(path.parent, ".endpoint", ".tmp")
        try {
          Files.writeString(temp, "$port " + java.util.HexFormat.of().formatHex(keyBytes))
          Files.move(
              temp,
              path,
              java.nio.file.StandardCopyOption.ATOMIC_MOVE,
              java.nio.file.StandardCopyOption.REPLACE_EXISTING,
          )
        } finally {
          Files.deleteIfExists(temp)
        }
      }
      val key = fileKey(path)
      try {
        serverLog("시작", path.toString())
        while (server.isOpen) {
          server.accept().use { socket ->
            val deadline = timer.schedule(Runnable { socket.close() }, 8, TimeUnit.SECONDS)
            try {
              if (keyBytes == null || authenticate(socket, keyBytes)) respond(socket, application)
            } catch (e: IOException) {
              System.err.println("Guidebook ERROR 연결 종료 ${e.message ?: e.javaClass.simpleName}")
            } finally {
              deadline.cancel(false)
            }
          }
        }
      } catch (_: AsynchronousCloseException) {
        // Shutdown closes the listener to interrupt accept().
      } finally {
        if (Files.exists(path, NOFOLLOW_LINKS) && fileKey(path) == key) Files.delete(path)
        serverLog("종료", path.toString())
      }
    } finally {
      timer.shutdownNow()
      stopped.countDown()
    }
  }
}

private fun fileKey(path: Path) =
    Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS).fileKey()

private fun respond(socket: SocketChannel, application: HookApplication) {
  val input = Channels.newInputStream(socket).buffered()
  val call = StringBuilder()
  while (true) {
    val next = input.read()
    if (next == 10) break
    if (next < 0 || call.length >= 80 || next.toChar() !in "0123456789-.") return
    call.append(next.toChar())
  }
  val stdout = ByteArrayOutputStream()
  val stderr = ByteArrayOutputStream()
  Timing.forCall(call.toString()) {
    val code =
        Timing.measure("application") {
          application.run(
              HookInput(input, PostToolUseInputAdapter()),
              HookOutput(stdout, stderr, PostToolUseOutputAdapter()),
          )
        }
    val body = if (code == 0) stdout else stderr
    Timing.measure("transfer") {
      val output = DataOutputStream(Channels.newOutputStream(socket))
      output.writeByte(code)
      output.writeInt(body.size())
      body.writeTo(output)
      output.flush()
    }
  }
}

// Authenticate both endpoints before sending a Codex event to a loopback port.
private fun authenticate(socket: SocketChannel, secret: ByteArray): Boolean {
  val input = java.io.DataInputStream(Channels.newInputStream(socket))
  val output = Channels.newOutputStream(socket)
  val client = ByteArray(32)
  input.readFully(client)
  val server = randomBytes()
  val mac = javax.crypto.Mac.getInstance("HmacSHA256")
  mac.init(javax.crypto.spec.SecretKeySpec(secret, "HmacSHA256"))
  output.write(server + mac.doFinal(byteArrayOf(1) + client + server))
  val proof = ByteArray(32)
  input.readFully(proof)
  return java.security.MessageDigest.isEqual(proof, mac.doFinal(byteArrayOf(2) + client + server))
}
