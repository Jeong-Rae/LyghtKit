package com.lyghtkit.agentguidebook.provision.codex

import com.lyghtkit.agentguidebook.Timing
import com.lyghtkit.agentguidebook.provision.Factory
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
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal fun serve(path: Path) {
  require(path.isAbsolute)
  val parent = path.parent
  val owner = Files.getOwner(parent, NOFOLLOW_LINKS)
  val windowsAcl =
      Files.getFileAttributeView(parent, AclFileAttributeView::class.java, NOFOLLOW_LINKS)
  if (windowsAcl != null) {
    require(owner.name.substringAfterLast('\\').equals(System.getProperty("user.name"), true))
    require(Files.isDirectory(parent, NOFOLLOW_LINKS))
    require(windowsAcl.acl.none { it.type() == AclEntryType.ALLOW && it.principal() != owner }) {
      "현재 사용자만 접근할 수 있는 소켓 디렉터리가 필요합니다. $parent"
    }
  } else {
    require(owner.name == System.getProperty("user.name"))
    require(Files.getPosixFilePermissions(parent) == PosixFilePermissions.fromString("rwx------"))
  }
  val address = UnixDomainSocketAddress.of(path)
  // The launcher holds the per-socket lock. Never unlink a live listener or a regular file.
  if (Files.exists(path, NOFOLLOW_LINKS)) {
    require(windowsAcl == null) { "소켓 경로를 이미 사용 중입니다. $path" }
    val mode = Files.getAttribute(path, "unix:mode", NOFOLLOW_LINKS) as Int
    require(mode and 0xf000 == 0xc000) { "소켓 경로에 다른 파일이 있습니다. $path" }
    try {
      SocketChannel.open(address).use { error("서버가 이미 실행 중입니다. $path") }
    } catch (_: ConnectException) {
      Files.delete(path)
    }
  }
  val application = Timing.measure("factory") { HookApplication(Factory.fileSystem()::invoke) }
  ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { server ->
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
      val key = fileKey(path)
      try {
        serverLog("시작", address.toString())
        while (server.isOpen) {
          server.accept().use { socket ->
            val deadline = timer.schedule(Runnable { socket.close() }, 8, TimeUnit.SECONDS)
            try {
              respond(socket, application)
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
        serverLog("종료", address.toString())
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
