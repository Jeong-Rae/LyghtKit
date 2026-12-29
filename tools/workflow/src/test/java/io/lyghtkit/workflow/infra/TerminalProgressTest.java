package io.lyghtkit.workflow.infra;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class TerminalProgressTest {
  private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
  private final Progress progress =
      new Progress(new PrintStream(bytes, true, StandardCharsets.UTF_8), true);

  private String output() {
    return bytes.toString(StandardCharsets.UTF_8);
  }

  @Test
  void replacesOnlyTheCurrentRow() throws Exception {
    progress.runCommand(
        "review show",
        () -> {
          Progress.step("PR 조회");
          assertTrue(output().contains("[진행]\033[0m PR 조회"));
          assertFalse(output().contains("\n"));
          Progress.step("변경 내용 조회");
          assertTrue(output().contains("\r\033[2K"));
          assertTrue(output().contains("[완료]\033[0m PR 조회"));
          return null;
        });
    var lines =
        java.util.Arrays.stream(output().split(System.lineSeparator()))
            .map(line -> line.substring(line.lastIndexOf('\r') + 1))
            .toList();
    assertEquals(3, lines.size());
    assertTrue(lines.get(0).endsWith("[완료]\033[0m PR 조회"));
    assertTrue(lines.get(1).endsWith("[완료]\033[0m 변경 내용 조회"));
    assertTrue(lines.get(2).contains("[완료]\033[0m review show"));
  }

  @Test
  void preservesDiagnosticsAndMarksTheInterruptedStep() {
    assertThrows(
        IOException.class,
        () ->
            progress.runCommand(
                "change finish",
                () -> {
                  Progress.step("병합 권한 확인");
                  Progress.step("CI 결과 확인");
                  Progress.track(
                      log -> {
                        log.copyOutput(
                            new ByteArrayInputStream(
                                "first\nlast".getBytes(StandardCharsets.UTF_8)));
                        return null;
                      });
                  throw new IOException();
                }));
    assertTrue(output().contains("[완료]\033[0m 병합 권한 확인"));
    assertTrue(output().contains("\r\033[2Kfirst\nlast" + System.lineSeparator()));
    assertTrue(output().contains("[실패]\033[0m CI 결과 확인"));
    assertTrue(output().contains("[실패]\033[0m change finish"));
    assertFalse(output().contains("[완료]\033[0m CI 결과 확인"));
  }
}
