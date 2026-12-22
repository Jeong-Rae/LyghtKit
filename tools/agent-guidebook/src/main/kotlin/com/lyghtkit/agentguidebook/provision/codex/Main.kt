package com.lyghtkit.agentguidebook.provision.codex

import com.lyghtkit.agentguidebook.cli.resolveDevCommand
import com.lyghtkit.agentguidebook.http.localHttp
import com.lyghtkit.agentguidebook.requirePrivate
import com.lyghtkit.agentguidebook.snapshot.plan
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import kotlin.system.exitProcess

fun main(args: Array<String>) {
  try {
    when (args.firstOrNull()) {
      "dev" -> exitProcess(resolveDevCommand(args.drop(1).toTypedArray()))
      "version" ->
          println("guidebook ${HookApplication::class.java.`package`.implementationVersion}")
      "private-file" -> requirePrivate(Path.of(args[1]))
      "loopback" -> serveLoopback(Path.of(args[1]))
      "socket" -> serve(Path.of(args[1]))
      "http" -> serveHttp(Path.of(args[1]), args[2].toInt())
      "hook" -> registerHook(Path.of(args[2]), args[1], args.getOrNull(3))
      "plan" -> plan(Path.of(args[1]), args.drop(2))
      "investigate" -> investigate(Path.of(args[1]))
      else -> {
        System.err.println("Guidebook ERROR guidebook --help로 사용법을 확인하세요.")
        exitProcess(2)
      }
    }
  } catch (e: Exception) {
    System.err.println("Guidebook ERROR ${e.message ?: e.javaClass.simpleName}")
    exitProcess(1)
  }
}

internal fun serveHttp(project: Path, port: Int) {
  val token =
      requireNotNull(System.getenv("GUIDEBOOK_HTTP_TOKEN")) {
        "GUIDEBOOK_HTTP_TOKEN이 필요합니다."
      }
  val server = localHttp(project, port, token)
  val address = "http://127.0.0.1:$port"
  val stopped = CountDownLatch(1)
  server.start(wait = false)
  Runtime.getRuntime()
      .addShutdownHook(
          Thread {
            try {
              server.stop(1000, 5000)
              serverLog("종료", address)
            } finally {
              stopped.countDown()
            }
          }
      )
  serverLog("시작", address)
  stopped.await()
}

internal fun serverLog(event: String, address: String) {
  System.err.println("Guidebook INFO 서버 $event $address")
}
