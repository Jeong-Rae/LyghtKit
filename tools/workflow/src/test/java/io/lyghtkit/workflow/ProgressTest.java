package io.lyghtkit.workflow;

import static org.junit.jupiter.api.Assertions.*;

import io.lyghtkit.workflow.infra.Commands;
import io.lyghtkit.workflow.infra.Progress;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProgressTest {
  @Test
  void logsEveryStageAndPreservesCommandOutput(@TempDir Path root) throws Exception {
    var script =
        Files.writeString(
            root.resolve("command"), "#!/bin/sh\nprintf result\nprintf detail >&2\n");
    assertTrue(script.toFile().setExecutable(true));
    var original = System.err;
    var buffer = new ByteArrayOutputStream();
    try (var log = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
      System.setErr(log);
      assertEquals("result", new Commands(root).exec("./command", "argument"));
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
  void reportsGradleOutputAndFailure(@TempDir Path root) throws Exception {
    var wrapper = Files.writeString(root.resolve("gradlew"), "#!/bin/sh\necho details\nexit 5\n");
    assertTrue(wrapper.toFile().setExecutable(true));
    var original = System.err;
    var buffer = new ByteArrayOutputStream();
    try (var log = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
      System.setErr(log);
      assertThrows(
          IOException.class,
          () ->
              Progress.command(
                  "workflow change finish",
                  () -> {
                    new Commands(root).gradle("test");
                    return "";
                  }));
    } finally {
      System.setErr(original);
    }
    var output = buffer.toString(StandardCharsets.UTF_8);
    assertTrue(output.contains("Gradle test 시작"));
    assertTrue(output.contains("details"));
    assertTrue(output.contains("Gradle test 종료 코드 5"));
    assertTrue(output.contains("workflow change finish 실패"));
    assertTrue(output.contains("초)"));
  }
}
