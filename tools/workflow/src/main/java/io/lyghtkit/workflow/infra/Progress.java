package io.lyghtkit.workflow.infra;

import java.io.*;
import java.nio.file.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.Callable;

public final class Progress {
  private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
  private static final Timer TIMER = new Timer("workflow-progress", true);
  private static final ScopedValue<Boolean> QUIET = ScopedValue.newInstance();
  private static final ScopedValue<Progress> CURRENT = ScopedValue.newInstance();

  @FunctionalInterface
  public interface Step<T> {
    T run(Progress progress) throws Exception;
  }

  public static <T> T quiet(Callable<T> work) throws Exception {
    return ScopedValue.where(QUIET, true).call(work::call);
  }

  private final boolean quiet = QUIET.isBound();
  private final boolean live;
  private final PrintStream out;
  private TimerTask animation;
  private String active;
  private String pending;
  private boolean visible;
  private boolean lineStart = true;
  private int dots;

  Progress(PrintStream out, boolean live) {
    this.out = out;
    this.live = live;
  }

  public static <T> T command(String name, Callable<T> work) throws Exception {
    if (QUIET.isBound()) return work.call();
    if (CURRENT.isBound()) CURRENT.get().endStep("완료");
    return new Progress(System.err, interactive() && System.getenv("NO_COLOR") == null)
        .runCommand(name, work);
  }

  <T> T runCommand(String name, Callable<T> work) throws Exception {
    long start = System.nanoTime();
    if (live) show("시작", name);
    else print("시작", name);
    boolean success = false;
    try {
      T result = ScopedValue.where(CURRENT, this).call(work::call);
      success = true;
      return result;
    } finally {
      String status = success ? "완료" : "실패";
      endStep(status);
      double seconds = (System.nanoTime() - start) / 1_000_000_000.0;
      print(status, name + String.format(Locale.ROOT, " (%.1f초)", seconds));
    }
  }

  public static void step(String description) {
    if (CURRENT.isBound() && !QUIET.isBound()) CURRENT.get().beginStep(description);
  }

  private synchronized void beginStep(String description) {
    if (!live) {
      print("진행", description);
      return;
    }
    endStep("완료");
    pending = description;
    show("진행", description);
  }

  private synchronized void endStep(String status) {
    clear();
    if (pending != null) print(status, pending);
    pending = null;
  }

  public static <T> T track(Step<T> work) throws Exception {
    var progress =
        CURRENT.isBound() && !QUIET.isBound() ? CURRENT.get() : new Progress(System.err, false);
    try {
      return work.run(progress);
    } finally {
      progress.finishOutput();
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

  private synchronized void show(String status, String message) {
    active = format(status, message);
    draw();
    animation =
        new TimerTask() {
          @Override
          public void run() {
            synchronized (Progress.this) {
              if (animation != this || !lineStart) return;
              dots = dots % 3 + 1;
              draw();
            }
          }
        };
    TIMER.schedule(animation, 400, 400);
  }

  private void draw() {
    // 긴 명령도 진행 중에는 한 줄에만 표시하고 확정된 로그는 줄바꿈을 허용합니다.
    out.print("\r\033[2K\033[?7l" + active + ".".repeat(dots) + "\033[?7h");
    out.flush();
    visible = true;
  }

  private void erase() {
    if (visible) out.print("\r\033[2K");
    visible = false;
  }

  private void clear() {
    if (animation != null) {
      animation.cancel();
      TIMER.purge();
      animation = null;
    }
    erase();
    dots = 0;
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
    erase();
    out.write(buffer, 0, count);
    out.flush();
    lineStart = buffer[count - 1] == '\n';
    dots = 0;
  }

  private synchronized void finishOutput() {
    if (!lineStart) out.println();
    lineStart = true;
  }

  private void print(String status, String message) {
    out.println(format(status, message));
  }

  private String format(String status, String message) {
    String label = "[" + status + "]";
    if (live) {
      int color =
          switch (status) {
            case "완료" -> 32;
            case "실패" -> 31;
            default -> 36;
          };
      label = "\033[" + color + "m" + label + "\033[0m";
    }
    return "[" + LocalTime.now().format(CLOCK) + "] " + label + " " + message;
  }
}
