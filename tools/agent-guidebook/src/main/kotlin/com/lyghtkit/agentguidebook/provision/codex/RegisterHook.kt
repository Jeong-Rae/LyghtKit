package com.lyghtkit.agentguidebook.provision.codex

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import org.tomlj.Toml

private const val command = "\"\$HOME/.local/share/agent-guidebook/hooks/post-tool-use.sh\""
private const val matcher = "^(apply_patch|Bash)$"
private val block =
    """
    [[hooks.PostToolUse]]
    matcher = "$matcher"

    [[hooks.PostToolUse.hooks]]
    type = "command"
    command = '$command'
    timeout = 10
"""
        .trimIndent() + "\n"

internal fun registerHook(path: Path, action: String) {
  require(!Files.exists(path, NOFOLLOW_LINKS) || Files.isRegularFile(path, NOFOLLOW_LINKS)) {
    "일반 파일인 Codex 설정만 변경할 수 있습니다."
  }
  val text = if (Files.exists(path)) Files.readString(path) else ""
  val updated = updateHookConfig(text, action)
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

internal fun updateHookConfig(text: String, action: String): String {
  require(action == "install" || action == "uninstall")
  val groups = parse(text).getArray("hooks.PostToolUse")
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
