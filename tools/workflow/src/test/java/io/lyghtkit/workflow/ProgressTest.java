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
  void logsEveryStageAndPreservesCommandOutput(@TempDir Path root) throws Exception {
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
    assertTrue(output.contains("외부 명령 시작"));
    assertTrue(output.contains("detail" + System.lineSeparator()));
    assertTrue(output.contains("외부 명령 완료"));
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
      assertTrue(failure.getMessage().contains("[sh, ./verify, test] (" + root + ") 종료 코드 5"));
    } finally {
      System.setErr(original);
    }
    var output = buffer.toString(StandardCharsets.UTF_8);
    assertTrue(output.contains("종료 검증 sh 시작"));
    assertTrue(output.contains("details"));
    assertTrue(output.contains("종료 검증 sh 종료 코드 5"));
    assertTrue(output.contains("workflow change finish 실패"));
    assertTrue(output.contains("초)"));
  }
}
