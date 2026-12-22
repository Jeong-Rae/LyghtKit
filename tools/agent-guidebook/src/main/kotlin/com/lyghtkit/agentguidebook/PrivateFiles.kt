package com.lyghtkit.agentguidebook

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFilePermissions

internal fun requirePrivate(path: Path) {
  require(path.toRealPath() == path.toAbsolutePath())
  val owner = Files.getOwner(path, NOFOLLOW_LINKS)
  val acl = Files.getFileAttributeView(path, AclFileAttributeView::class.java, NOFOLLOW_LINKS)
  if (acl != null) {
    val current =
        path.fileSystem.userPrincipalLookupService.lookupPrincipalByName(
            System.getProperty("user.name")
        )
    require(owner == current || owner.name == "BUILTIN\\Administrators")
    // Python's private directory ACL also grants access to the owner and system administrators.
    val trusted = setOf("\\OWNER RIGHTS", "NT AUTHORITY\\SYSTEM", "BUILTIN\\Administrators")
    require(
        acl.acl.none {
          it.type() == AclEntryType.ALLOW &&
              it.principal() != current &&
              it.principal().name !in trusted
        }
    )
  } else {
    require(owner.name == System.getProperty("user.name"))
    val mode = if (Files.isDirectory(path)) "rwx------" else "rw-------"
    require(Files.getPosixFilePermissions(path) == PosixFilePermissions.fromString(mode))
  }
}
