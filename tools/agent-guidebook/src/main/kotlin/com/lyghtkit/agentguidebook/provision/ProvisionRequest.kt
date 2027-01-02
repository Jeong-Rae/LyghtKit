package com.lyghtkit.agentguidebook.provision

import java.nio.file.Path
import java.util.Collections

enum class Origin {
  BASH,
  APPLY_PATCH,
  HTTP,
  UNKNOWN,
}

class ProvisionRequest(
    val sessionId: SessionId,
    val cwd: Path,
    filepaths: Collection<Path>,
    val origin: Origin = Origin.UNKNOWN,
) {
  val filepaths: List<Path> = Collections.unmodifiableList(ArrayList(filepaths))
}
