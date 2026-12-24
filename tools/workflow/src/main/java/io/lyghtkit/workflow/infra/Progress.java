package io.lyghtkit.workflow.infra;

import java.io.*;
import java.nio.file.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.Callable;
import java.util.function.Function;

public final class Progress {
  private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
  private static final Timer TIMER = new Timer("workflow-progress", true);

  @FunctionalInterface
  public interface Step<T> {
    T run(Progress progress) throws Exception;
  }

  private static final ScopedValue<Boolean> QUIET = ScopedValue.newInstance();
  private final boolean quiet = QUIET.isBound();

  public static <T> T quiet(Callable<T> work) throws Exception {
    return ScopedValue.where(QUIET, true).call(work::call);
  }

  private final String stage;
  private final long start = System.nanoTime();
  private boolean finished;
  private boolean lineStart = true;
  private boolean indicator;
  private int dots;

  private Progress(String stage) {
    this.stage = stage;
  }

  public static <T> T command(String name, Callable<T> work) throws Exception {
    var progress = new Progress(name);
    progress.log("시작");
    boolean success = false;
    try {
      T result = work.call();
      success = true;
      return result;
    } finally {
      progress.finish(success ? "완료" : "실패");
    }
  }

  public static <T> T track(String stage, Step<T> work, Function<T, String> end) throws Exception {
    var progress = new Progress(stage);
    if (progress.quiet) return work.run(progress);
    progress.log("시작");
    var animation =
        new TimerTask() {
          @Override
          public void run() {
            progress.animate();
          }
        };
    if (interactive()) {
      TIMER.schedule(animation, 400, 400);
    }

    String status = "실패";
    try {
      T result = work.run(progress);
      status = end.apply(result);
      return result;
    } finally {
      animation.cancel();
      TIMER.purge();
      progress.finish(status);
    }
  }

  private static boolean interactive() {
    if ("dumb".equals(System.getenv("TERM"))) return false;
    if (!System.getProperty("os.name").equals("Linux")) return terminal();
    try {
      String device = Files.readSymbolicLink(Path.of("/proc/self/fd/2")).toString();
      return device.startsWith("/dev/pts/")
          || device.startsWith("/dev/tty")
          || device.equals("/dev/console");
    } catch (IOException ignored) {
      return terminal();
    }
  }

  private static boolean terminal() {
    var console = System.console();
    return console != null && console.isTerminal();
  }

  private synchronized void animate() {
    if (finished || !lineStart) return;
    dots = dots % 3 + 1;
    System.err.print("\r" + ".".repeat(dots) + " ".repeat(3 - dots));
    System.err.flush();
    indicator = true;
  }

  private void clearIndicator() {
    if (!indicator) return;
    System.err.print("\r   \r");
    indicator = false;
  }

  public void copyOutput(InputStream input) throws IOException {
    if (quiet) {
      input.transferTo(OutputStream.nullOutputStream());
      return;
    }
    byte[] buffer = new byte[8192];
    for (int count; (count = input.read(buffer)) != -1; ) {
      writeOutput(buffer, count);
    }
  }

  private synchronized void writeOutput(byte[] buffer, int count) {
    if (count == 0) return;
    clearIndicator();
    System.err.write(buffer, 0, count);
    System.err.flush();
    lineStart = buffer[count - 1] == '\n';
    dots = 0;
  }

  private synchronized void finish(String status) {
    finished = true;
    clearIndicator();
    if (!lineStart) System.err.println();
    log(status);
  }

  private void log(String status) {
    double seconds = (System.nanoTime() - start) / 1_000_000_000.0;
    System.err.printf(
        Locale.ROOT, "[%s] %s %s (%.1f초)%n", LocalTime.now().format(CLOCK), stage, status, seconds);
  }
}
