package com.lyghtkit.agentguidebook.provision.codex

import io.kotest.core.spec.style.FunSpec
import java.nio.file.Files
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy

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
        assertThat(installed).contains(".local/share/agent-guidebook/hooks/post-tool-use.sh")
        assertThat(updateHookConfig(installed, "install")).isEqualTo(installed)
        assertThat(updateHookConfig(installed, "uninstall")).isEqualTo(config)
        assertThat(updateHookConfig(config, "uninstall")).isEqualTo(config)
      }

      test("잘못된 TOML과 사용자가 수정한 등록 블록은 덮어쓰지 않습니다") {
        assertThatThrownBy { updateHookConfig("[invalid", "install") }
            .isInstanceOf(IllegalArgumentException::class.java)
        val installed = updateHookConfig("", "install")
        assertThatThrownBy { updateHookConfig(installed + "extra = true\n", "uninstall") }
            .isInstanceOf(IllegalArgumentException::class.java)
      }

      test("통합 설치의 Hook 등록은 SessionStart를 추가하고 해제 시 함께 제거합니다") {
        val path = Files.createTempFile("guidebook-hooks-", ".toml")
        try {
          val existing = "model = 'example'\n"
          Files.writeString(path, existing)
          registerHook(path, "install", "python")
          val installed = Files.readString(path)
          assertThat(installed)
              .contains(
                  "[[hooks.SessionStart]]",
                  "guidebook session-start",
                  "guidebook post-tool-use",
              )
          registerHook(path, "install", "python")
          assertThat(Files.readString(path)).isEqualTo(installed)
          registerHook(path, "uninstall", "python")
          assertThat(Files.readString(path)).isEqualTo(existing)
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
          assertThat(process.waitFor()).isEqualTo(1)
          assertThat(process.inputStream.readBytes()).isEmpty()
          assertThat(process.errorStream.bufferedReader().readText()).contains("서버 소켓")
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
          assertThat(process.waitFor()).isEqualTo(2)
          assertThat(process.errorStream.bufferedReader().readText()).contains("사용법")
        }
      }
    })
