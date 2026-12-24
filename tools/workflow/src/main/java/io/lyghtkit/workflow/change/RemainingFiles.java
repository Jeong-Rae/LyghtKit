package io.lyghtkit.workflow.change;

import io.lyghtkit.workflow.infra.*;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;

record RemainingFiles(Workspace workspace, Path path) {
  void remove(String head) throws Exception {
    var root = workspace.root;
    if (head == null
        || !path.toRealPath()
            .equals(root.toRealPath().resolve(".worktree").resolve(path.getFileName())))
      throw new IOException("작업 공간 불일치 " + path);
    var registered = new Commands(root).git("worktree", "list", "--porcelain", "-z");
    for (var field : registered.split("\u0000")) {
      if (field.startsWith("worktree ") && Path.of(field.substring(9)).equals(path))
        throw new IOException("등록된 작업 트리입니다 " + path);
    }
    // Git may have removed its metadata before a locked file stopped directory removal.
    verifyRemainingFiles(head);
    for (int attempt = 0; ; attempt++) {
      try {
        delete(path);
        return;
      } catch (FileSystemException e) {
        if (attempt == 4) throw e;
        Thread.sleep(100L << attempt);
      }
    }
  }

  private void verifyRemainingFiles(String head) throws Exception {
    var temp = Files.createTempDirectory(workspace.dir, "cleanup-");
    var index = temp.resolve("index");
    try {
      var git = new Commands(workspace.root, index);
      git.git("read-tree", head);
      var tree = "--work-tree=" + path;
      var args =
          new ArrayList<>(
              List.of(tree, "ls-files", "--others", "--exclude-standard", "--directory"));
      var ignore = workspace.root.resolve(".gitignore");
      if (Files.isRegularFile(ignore)) args.add("--exclude-from=" + ignore);
      if (!git.git(tree, "diff", "--name-only", "--diff-filter=d", "--").isEmpty()
          || !git.git(args.toArray(String[]::new)).isEmpty())
        throw new IOException("미커밋 작업이 있습니다 " + path);
    } finally {
      Files.deleteIfExists(index);
      Files.delete(temp);
    }
  }

  private static void delete(Path entry) throws IOException {
    var attrs = Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    if (attrs.isDirectory() && !attrs.isOther()) {
      try (var children = Files.newDirectoryStream(entry)) {
        for (var child : children) delete(child);
      }
    }
    Files.delete(entry);
  }
}
