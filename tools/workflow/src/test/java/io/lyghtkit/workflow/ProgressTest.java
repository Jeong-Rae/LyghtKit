package io.lyghtkit.workflow;

import static org.junit.jupiter.api.Assertions.*;

import io.lyghtkit.workflow.infra.Commands;
import io.lyghtkit.workflow.infra.Progress;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProgressTest {
  @Test
  void streamsDiagnosticsWithoutLoggingEveryCommand(@TempDir Path root) throws Exception {
    var script =
        Files.writeString(root.resolve("command"), "#!/bin/sh\nprintf result\nprintf detail >&2\n");
    assertTrue(script.toFile().setExecutable(true));
    var original = System.err;
    var buffer = new ByteArrayOutputStream();
    try (var log = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
      System.setErr(log);
      assertEquals("result", new Commands(root).exec("sh", "./command", "argument"));
    } finally {
      System.setErr(original);
    }
    var output = buffer.toString(StandardCharsets.UTF_8);
    assertFalse(output.contains("시작"));
    assertTrue(output.contains("detail" + System.lineSeparator()));
    assertFalse(output.contains("완료"));
    assertFalse(output.contains("argument"));
  }

  @Test
  void reportsVerificationOutputAndFailure(@TempDir Path root) throws Exception {
    var script = Files.writeString(root.resolve("verify"), "#!/bin/sh\necho details\nexit 5\n");
    assertTrue(script.toFile().setExecutable(true));
    var original = System.err;
    var buffer = new ByteArrayOutputStream();
    try (var log = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
      System.setErr(log);
      var failure =
          assertThrows(
              IOException.class,
              () ->
                  Progress.command(
                      "workflow change finish",
                      () -> {
                        new Commands(root).verify(List.of("sh", "./verify", "test"));
                        return "";
                      }));
      assertTrue(failure.getMessage().contains("종료 코드 5"));
      assertTrue(failure.getMessage().contains("sh ./verify test"));
    } finally {
      System.setErr(original);
    }
    var output = buffer.toString(StandardCharsets.UTF_8);
    assertTrue(output.contains("[시작] 종료 검증 sh ./verify test"));
    assertTrue(output.contains("details"));
    assertTrue(output.contains("[실패] 종료 검증 sh ./verify test"));
    assertTrue(output.contains("[실패] workflow change finish"));
    assertTrue(output.contains("초)"));
  }

  @Test
  void showsFailedCommandAndStatus(@TempDir Path root) {
    var cmd = new Commands(root);
    var error = assertThrows(IOException.class, () -> cmd.exec("sh", "-c", "exit 9", "a b", ""));
    assertTrue(error.getMessage().contains("종료 코드 9"));
    assertTrue(error.getMessage().contains("sh -c 'exit 9' 'a b' ''"));
    var missing = assertThrows(IOException.class, () -> cmd.exec("./missing", "arg"));
    assertTrue(missing.getMessage().contains("./missing arg"));
  }

  @Test
  void hidesReviewText(@TempDir Path root) {
    var cmd = new Commands(root.resolve("missing"));
    var error =
        assertThrows(
            IOException.class,
            () -> cmd.exec("gh", "pr", "edit", "1", "--body", "private", "--title", "private"));
    assertFalse(error.getMessage().contains("private"));
    assertTrue(error.getMessage().contains("gh pr edit 1"));
    var comment =
        assertThrows(
            IOException.class, () -> cmd.exec("gh", "api", "comments", "-f", "body=private"));
    assertFalse(comment.getMessage().contains("private"));
  }
}
