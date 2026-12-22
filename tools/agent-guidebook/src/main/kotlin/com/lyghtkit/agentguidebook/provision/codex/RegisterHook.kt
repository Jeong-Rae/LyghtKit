package com.lyghtkit.agentguidebook.provision.codex

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import org.tomlj.Toml

private const val linuxCommand = "\"\$HOME/.local/share/agent-guidebook/hooks/post-tool-use.sh\""
private const val postToolMatcher = "^(apply_patch|Bash)$"
private const val sessionMatcher = "^(startup|resume)$"

private fun block(command: String, event: String, matcher: String) =
    """
    [[hooks.$event]]
    matcher = "$matcher"

    [[hooks.$event.hooks]]
    type = "command"
    command = ${tomlString(command)}
    timeout = ${if (event == "SessionStart") 25 else 10}
"""
        .trimIndent() + "\n"

private fun tomlString(command: String): String =
    if ('\'' !in command) "'$command'"
    else "\"" + command.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

internal fun registerHook(path: Path, action: String, script: String? = null) {
  require(!Files.exists(path, NOFOLLOW_LINKS) || Files.isRegularFile(path, NOFOLLOW_LINKS)) {
    "일반 파일인 Codex 설정만 변경할 수 있습니다."
  }
  val text = if (Files.exists(path)) Files.readString(path) else ""
  val direct = script == "native" || script == "python"
  val command = if (direct) "guidebook post-tool-use" else linuxCommand
  val previous =
      if (direct && action == "install") {
        val legacy =
            "pwsh -NoProfile -NonInteractive -File \"" +
                Path.of(
                    System.getProperty("user.home"),
                    "AppData",
                    "Local",
                    "LyghtKit",
                    "guidebook",
                    "hooks",
                    "post-tool-use.ps1",
                ) +
                "\""
        updateHookConfig(updateHookConfig(text, "uninstall", linuxCommand), "uninstall", legacy)
      } else text
  val postToolUse = updateHookConfig(previous, action, command)
  val updated =
      if (direct) {
        updateHookConfig(
            postToolUse,
            action,
            "guidebook session-start",
            "SessionStart",
            sessionMatcher,
        )
      } else postToolUse
  if (text != updated) {
    val temp = Files.createTempFile(path.parent, ".guidebook-", ".toml")
    try {
      Files.writeString(temp, updated)
      Files.move(temp, path, ATOMIC_MOVE, REPLACE_EXISTING)
    } finally {
      Files.deleteIfExists(temp)
    }
  }
  println(path)
}

private fun parse(text: String) =
    Toml.parse(text).also {
      require(!it.hasErrors()) { "Codex 설정에 잘못된 TOML이 있습니다." }
    }

internal fun updateHookConfig(
    text: String,
    action: String,
    command: String = linuxCommand,
    event: String = "PostToolUse",
    matcher: String = postToolMatcher,
): String {
  require(action == "install" || action == "uninstall")
  val block =
      block(command, event, matcher).let {
        if (text.contains("\r\n")) it.replace("\n", "\r\n") else it
      }
  val groups = parse(text).getArray("hooks.$event")
  if (groups != null) {
    for (index in 0 until groups.size()) {
      val group = groups.getTable(index)
      if (group.getString("matcher") != matcher) continue
      val hooks = group.getArray("hooks") ?: continue
      if ((0 until hooks.size()).none { hooks.getTable(it).getString("command") == command })
          continue
      if (action == "install") return text
      // Only remove an intact generated table. A user may have added other hooks or fields.
      require(
          hooks.size() == 1 &&
              hooks.getTable(0).size() == 3 &&
              group.size() == 2 &&
              text.indexOf(block) >= 0 &&
              text.indexOf(block) == text.lastIndexOf(block)
      ) {
        "수정된 Guidebook Hook을 설정에서 직접 삭제하세요."
      }
      return text.replaceFirst(block, "").also { parse(it) }
    }
  }
  if (action == "uninstall") return text
  val separator = if (text.isEmpty() || text.endsWith("\n")) "" else "\n"
  return (text + separator + block).also { parse(it) }
}
