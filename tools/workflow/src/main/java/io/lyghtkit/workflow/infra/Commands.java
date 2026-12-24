package io.lyghtkit.workflow.infra;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.FutureTask;

public record Commands(Path cwd, Path index) {
  public Commands(Path cwd) {
    this(cwd, null);
  }

  public record Result(int status, String output) {}

  public Result run(String... args) throws Exception {
    return execute(false, args);
  }

  public void verify(List<String> command) throws Exception {
    String label = "종료 검증 " + command + " (" + cwd + ")";
    Result result;
    try {
      result = execute(true, command.toArray(String[]::new));
    } catch (IOException error) {
      throw new IOException(label + ": " + error.getMessage(), error);
    }
    if (result.status() != 0) throw new IOException(label + " 종료 코드 " + result.status());
  }

  private Result execute(boolean stream, String... args) throws Exception {
    String operation = args.length > 1 ? args[1] : "";
    String stage =
        switch (args[0]) {
          case "gh" -> operation.equals("pr") && args.length > 2 ? "gh pr " + args[2] : "gh api";
          case "git" -> "git " + operation;
          default -> stream ? "종료 검증 " + args[0] : "외부 명령";
        };
    return Progress.track(
        stage,
        progress -> launch(progress, stream, args),
        result -> result.status() == 0 ? "완료" : "종료 코드 " + result.status());
  }

  private Result launch(Progress progress, boolean stream, String[] args) throws Exception {
    var pb = new ProcessBuilder(args).directory(cwd.toFile()).redirectErrorStream(stream);
    if (index != null) pb.environment().put("GIT_INDEX_FILE", index.toString());
    pb.environment().put("GIT_TERMINAL_PROMPT", "0");
    pb.environment().put("GH_PROMPT_DISABLED", "1");
    var p = pb.start();
    try {
      p.getOutputStream().close();
      if (stream) {
        progress.copyOutput(p.getInputStream());
        return new Result(p.waitFor(), "");
      }
      var diagnostics =
          new FutureTask<Void>(
              () -> {
                progress.copyOutput(p.getErrorStream());
                return null;
              });
      Thread.ofPlatform().daemon().start(diagnostics);
      String out =
          new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).stripTrailing();
      int status = p.waitFor();
      diagnostics.get();
      return new Result(status, out);
    } finally {
      if (p.isAlive()) p.destroy();
    }
  }

  public String exec(String... args) throws Exception {
    var r = run(args);
    if (r.status() != 0) throw new IOException(args[0] + " " + args[1] + " 실패 " + r.output());
    return r.output();
  }

  public String git(String... args) throws Exception {
    var cmd = new ArrayList<String>();
    cmd.add("git");
    cmd.addAll(List.of(args));
    return exec(cmd.toArray(String[]::new));
  }
}
