package com.lyghtkit.agentguidebook.provision.codex

import com.lyghtkit.agentguidebook.Timing
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.storage.file.FileRepositoryBuilder

internal class GitChangedFileReader(
    private val windowsGit: String? = System.getenv("GUIDEBOOK_WINDOWS_GIT"),
) {

  /** 명령 실행 후 Worktree에 남아 있는 추가, 수정 및 충돌 파일을 반환합니다. */
  fun read(cwd: Path): List<Path> {
    val repository =
        Timing.measure("gitOpen") {
          FileRepositoryBuilder().setMustExist(true).findGitDir(cwd.toFile()).build()
        }

    return repository.use {
      val root = it.workTree.toPath().toAbsolutePath().normalize()
      val paths = Timing.measure("gitStatus") { windowsStatus(root) ?: jgitStatus(it) }
      paths
          .sorted()
          .map { relativePath -> root.resolve(relativePath).normalize() }
          .filter { filepath -> filepath.startsWith(root) && Files.isRegularFile(filepath) }
    }
  }

  private fun jgitStatus(repository: Repository): Set<String> {
    val status = Git(repository).use { git -> git.status().call() }
    return buildSet {
      addAll(status.added)
      addAll(status.changed)
      addAll(status.modified)
      addAll(status.untracked)
      addAll(status.conflicting)
    }
  }

  private fun windowsStatus(root: Path): Set<String>? {
    val executable = windowsGit?.takeIf { it.startsWith("/") } ?: return null
    if (!root.startsWith("/mnt") || root.nameCount < 2 || root.getName(1).toString().length != 1) {
      return null
    }
    return try {
      readStatus(executable, root)
    } catch (_: IOException) {
      null
    }
  }

  // Windows 드라이브에서는 Git for Windows가 직접 파일 상태를 읽을 수 있다.
  // 출력량과 관계없이 제한 시간을 지키도록 표준 출력을 임시 파일에 기록한다.
  internal fun readStatus(executable: String, root: Path): Set<String>? {
    val output = Files.createTempFile("guidebook-status-", ".tmp")
    try {
      val process =
          ProcessBuilder(
                  executable,
                  "--no-optional-locks",
                  "-c",
                  "core.fsmonitor=false",
                  "status",
                  "--porcelain=v1",
                  "-z",
                  "--no-renames",
                  "--untracked-files=all",
              )
              .directory(root.toFile())
              .redirectError(ProcessBuilder.Redirect.DISCARD)
              .redirectOutput(output.toFile())
              .start()
      try {
        if (!process.waitFor(2, TimeUnit.SECONDS) || process.exitValue() != 0) return null
      } finally {
        if (process.isAlive) process.destroyForcibly()
      }
      return Files.readString(output)
          .splitToSequence('\u0000')
          .filter { it.isNotEmpty() }
          .map { it.substring(3) }
          .toSet()
    } finally {
      Files.deleteIfExists(output)
    }
  }
}
