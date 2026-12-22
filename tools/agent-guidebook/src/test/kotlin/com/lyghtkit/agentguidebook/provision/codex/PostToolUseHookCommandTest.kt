package com.lyghtkit.agentguidebook.provision.codex

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.nio.file.Files

class PostToolUseHookCommandTest :
    FunSpec({
      test("설치와 해제를 반복해도 다른 설정과 Hook을 보존합니다") {
        val config =
            """
            # user settings
            model = 'example'
            [[hooks.PostToolUse]]
            matcher = "^(apply_patch|Bash)$"
            [[hooks.PostToolUse.hooks]]
            type = "command"
            command = 'other'
            """
                .trimIndent() + "\n"
        val installed = updateHookConfig(config, "install")
        installed shouldContain ".local/share/agent-guidebook/hooks/post-tool-use.sh"
        updateHookConfig(installed, "install") shouldBe installed
        updateHookConfig(installed, "uninstall") shouldBe config
        updateHookConfig(config, "uninstall") shouldBe config
      }

      test("잘못된 TOML과 사용자가 수정한 등록 블록은 덮어쓰지 않습니다") {
        shouldThrow<IllegalArgumentException> { updateHookConfig("[invalid", "install") }
        val installed = updateHookConfig("", "install")
        shouldThrow<IllegalArgumentException> {
          updateHookConfig(installed + "extra = true\n", "uninstall")
        }
      }

      test("통합 설치의 Hook 등록은 SessionStart를 추가하고 해제 시 함께 제거합니다") {
        val path = Files.createTempFile("guidebook-hooks-", ".toml")
        try {
          val existing = "model = 'example'\n"
          Files.writeString(path, existing)
          registerHook(path, "install", "python")
          val installed = Files.readString(path)
          installed shouldContain "[[hooks.SessionStart]]"
          installed shouldContain "guidebook session-start"
          installed shouldContain "guidebook post-tool-use"
          registerHook(path, "install", "python")
          Files.readString(path) shouldBe installed
          registerHook(path, "uninstall", "python")
          Files.readString(path) shouldBe existing
        } finally {
          Files.delete(path)
        }
      }

      test("서버가 없으면 입력을 처리하지 않고 실패합니다") {
        val directory = Files.createTempDirectory("missing server ")
        try {
          val command = ProcessBuilder("bash", "bin/post-tool-use.sh")
          command.environment()["GUIDEBOOK_SOCKET"] = directory.resolve("missing.sock").toString()
          command.environment().remove("GUIDEBOOK_EVALUATOR")
          val process = command.start()
          process.waitFor() shouldBe 1
          process.inputStream.readBytes().size shouldBe 0
          process.errorStream.bufferedReader().readText() shouldContain "서버 소켓"
        } finally {
          Files.delete(directory)
        }
      }

      test("이전 명령과 잘못된 서버 옵션을 거부합니다") {
        for (args in
            listOf(
                "serve",
                "hook",
                "post-tool-use",
                "http 8787",
                "score dir",
                "investigate",
                "snapshot-plan file",
                "evaluate",
                "--port 1234",
                "--project .",
                "--http --port 65536",
                "--http --socket sock",
                "--socket",
                "snapshot plan",
                "notify x",
            )) {
          val process = ProcessBuilder(listOf("bash", "bin/guidebook") + args.split(" ")).start()
          process.outputStream.close()
          process.waitFor() shouldBe 2
          process.errorStream.bufferedReader().readText() shouldContain "사용법"
        }
      }
    })
