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

  public record Result(int status, String output, String command) {
    public IOException failure(String reason) {
      return new IOException(reason + " (종료 코드 " + status + ")\n  " + command);
    }
  }

  public Result run(String... args) throws Exception {
    return execute(false, args);
  }

  public void verify(List<String> command) throws Exception {
    var args = command.toArray(String[]::new);
    Progress.command(
        "종료 검증 " + display(args),
        () -> {
          var result = execute(true, args);
          if (result.status() != 0) throw result.failure("종료 검증 실패 (" + cwd + ")");
          return result;
        });
  }

  private static Result result(int status, String output, String[] args) {
    return new Result(status, output, status == 0 ? "" : display(args));
  }

  private static String display(String[] args) {
    var line = new StringJoiner(" ");
    boolean hide = false;
    for (String arg : args) {
      String value = hide ? "***" : arg;
      if (args[0].equals("gh") && arg.startsWith("body=")) value = "body=***";
      hide =
          args[0].equals("gh")
              && (arg.equals("--body") || arg.equals("--title") || arg.equals("--subject"));
      value = value.replace("\n", "\\n").replace("\r", "\\r").replace("\033", "\\e");
      line.add(
          value.matches("[a-zA-Z0-9_./@%+=:,-]+")
              ? value
              : "'" + value.replace("'", "'\\''") + "'");
    }
    return line.toString();
  }

  private Result execute(boolean stream, String... args) throws Exception {
    try {
      return Progress.track(progress -> launch(progress, stream, args));
    } catch (IOException error) {
      throw new IOException(
          "명령 실행 실패 (" + cwd + ") " + error.getMessage() + "\n  " + display(args), error);
    }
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
        return result(p.waitFor(), "", args);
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
      return result(status, out, args);
    } finally {
      if (p.isAlive()) p.destroy();
    }
  }

  public String exec(String... args) throws Exception {
    var r = run(args);
    if (r.status() != 0) throw r.failure("명령 실패");
    return r.output();
  }

  public String git(String... args) throws Exception {
    var cmd = new ArrayList<String>();
    cmd.add("git");
    cmd.addAll(List.of(args));
    return exec(cmd.toArray(String[]::new));
  }
}
