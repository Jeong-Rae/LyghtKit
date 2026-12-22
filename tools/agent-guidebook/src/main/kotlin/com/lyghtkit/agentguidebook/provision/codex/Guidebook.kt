package com.lyghtkit.agentguidebook.provision.codex

import com.lyghtkit.agentguidebook.requirePrivate
import com.lyghtkit.agentguidebook.snapshot.plan
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.system.exitProcess

private const val usage =
    """사용법
  guidebook                                  로컬 서버 시작
  guidebook --http [--port PORT] [--project PATH]
  guidebook --socket PATH                    Unix 소켓 서버 시작
  guidebook hook install                     Codex Hook 등록
  guidebook hook uninstall                   Codex Hook 해제
  guidebook dev --help                       개발 명령 확인
  guidebook -h, --help                       사용법 확인
  guidebook -V, --version                    버전 확인

HTTP 서버에는 GUIDEBOOK_HTTP_TOKEN이 필요합니다. 기본 포트는 8787입니다."""

private const val development =
    """개발 명령
  guidebook dev investigate          저장소 지침 조사
  guidebook dev snapshot-plan FILE...   수집할 지침 제안"""

object Guidebook {
  private val directory = Path.of(System.getProperty("user.home"), ".cache", "agent-guidebook")
  private val endpoint = directory.resolve("endpoint")

  @JvmStatic
  fun main(args: Array<String>) {
    try {
      val tail = args.drop(1)
      when (val command = args.firstOrNull()) {
        null -> {
          prepareDirectory()
          serveLoopback(endpoint)
        }
        "-h",
        "--help" -> {
          require(tail.isEmpty())
          println(usage)
        }
        "-V",
        "--version" -> {
          require(tail.isEmpty())
          val version =
              checkNotNull(javaClass.getResourceAsStream("/guidebook.version"))
                  .bufferedReader()
                  .use { it.readText().trim() }
          println("guidebook $version")
        }
        "hook" -> {
          if (tail == listOf("--help") || tail == listOf("-h")) {
            println(usage)
            return
          }
          require(tail.singleOrNull() in listOf("install", "uninstall"))
          val config = root().resolve(".codex/config.toml")
          require(!Files.isSymbolicLink(config.parent) && !Files.isSymbolicLink(config))
          if (tail.single() == "uninstall" && !Files.exists(config)) return
          Files.createDirectories(config.parent)
          registerHook(config, tail.single(), "native")
        }
        "session-start",
        "post-tool-use" -> {
          require(tail.isEmpty())
          if (System.getenv("GUIDEBOOK_EVALUATOR") == "1") return
          if (command == "post-tool-use") {
            System.getenv("GUIDEBOOK_SOCKET")
                ?.takeIf { it.isNotBlank() }
                ?.let {
                  SocketClient.main(arrayOf(it))
                }
          }
          startServer()
          if (command == "post-tool-use") LoopbackClient.main(arrayOf(endpoint.toString()))
        }
        "--socket" -> {
          require(tail.size == 1)
          val path = Path.of(tail.single()).toAbsolutePath()
          Files.createDirectories(
              path.parent,
              PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")),
          )
          java.nio.channels.FileChannel.open(
                  path.resolveSibling("${path.fileName}.lock"),
                  java.nio.file.StandardOpenOption.CREATE,
                  java.nio.file.StandardOpenOption.WRITE,
              )
              .use {
                checkNotNull(it.tryLock()) { "서버가 이미 실행 중입니다." }
                serve(path)
              }
        }
        "--http" -> {
          val options = tail.chunked(2)
          require(options.all { it.size == 2 && it.first() in listOf("--project", "--port") })
          val values = options.associate { it.first() to it.last() }
          require(values.size == options.size)
          val port = values.getOrDefault("--port", "8787").toInt()
          require(port in 1..65535)
          serveHttp(values["--project"]?.let { Path.of(it).toAbsolutePath() } ?: root(), port)
        }
        "dev",
        "research",
        "snapshot" ->
            when {
              tail.isEmpty() || tail == listOf("--help") || tail == listOf("-h") ->
                  println(development)
              tail == listOf("investigate") -> investigate(root())
              tail.first() in listOf("plan", "snapshot-plan") && tail.size > 1 ->
                  plan(root(), tail.drop(1))
              else -> throw IllegalArgumentException(development)
            }
        else -> throw IllegalArgumentException(usage)
      }
    } catch (e: Exception) {
      System.err.println("Guidebook ERROR ${e.message ?: e.javaClass.simpleName}")
      exitProcess(if (e is IllegalArgumentException) 2 else 1)
    }
  }

  private fun root(): Path {
    val git =
        ProcessBuilder("git", "rev-parse", "--show-toplevel")
            .redirectError(ProcessBuilder.Redirect.INHERIT)
            .start()
    val path = git.inputStream.bufferedReader().use { it.readText().trimEnd() }
    check(git.waitFor() == 0 && path.isNotEmpty()) { "Git 저장소에서 실행하세요." }
    return Path.of(path)
  }

  private fun prepareDirectory() {
    if (directory.fileSystem.supportedFileAttributeViews().contains("posix")) {
      Files.createDirectories(
          directory,
          PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")),
      )
    } else Files.createDirectories(directory)
    requirePrivate(directory)
  }

  private fun startServer() {
    prepareDirectory()
    if (LoopbackClient.ready(endpoint)) return
    val executable = ProcessHandle.current().info().command().orElseThrow()
    val child =
        ProcessBuilder(executable, "-Duser.home=" + System.getProperty("user.home"))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(
                ProcessBuilder.Redirect.appendTo(directory.resolve("server.log").toFile())
            )
            .start()
    child.outputStream.close()
    repeat(100) {
      Thread.sleep(50)
      if (LoopbackClient.ready(endpoint)) return
    }
    error("서버를 시작할 수 없습니다. $directory/server.log 파일을 확인하세요.")
  }
}
