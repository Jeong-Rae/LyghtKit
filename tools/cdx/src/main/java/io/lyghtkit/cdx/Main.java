package io.lyghtkit.cdx;

import com.google.gson.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

public final class Main {
  private static final String USAGE = "Usage: cdx switch";

  public static void main(String[] args) {
    try {
      System.exit(run(List.of(args)));
    } catch (Exception e) {
      System.err.println(e.getMessage());
      System.exit(1);
    }
  }

  static int run(List<String> args) throws Exception {
    if (args.isEmpty() || args.equals(List.of("--help")) || args.equals(List.of("-h"))) {
      System.out.println(USAGE);
      return 0;
    }
    if (args.equals(List.of("--version"))) {
      System.out.println("cdx 0.1.0");
      return 0;
    }
    if (!args.equals(List.of("switch"))) throw new IOException(USAGE);
    var user = Path.of(System.getProperty("user.home"));
    var configured = System.getenv().getOrDefault("CODEX_HOME", "~/.codex");
    var home =
        configured.startsWith("~/") ? user.resolve(configured.substring(2)) : Path.of(configured);
    var accounts = accounts(home);
    if (accounts.isEmpty()) throw new IOException("No accounts found.");
    var console = System.console();
    if (console == null || !console.isTerminal())
      throw new IOException("Interactive terminal required.");
    for (int i = 0; i < accounts.size(); i++) {
      console.printf("[%d] %s%n", i + 1, name(accounts.get(i)));
    }
    while (true) {
      String input = console.readLine("Select an account (Enter to cancel): ");
      if (input == null) return 130;
      input = input.strip();
      if (input.isEmpty() || input.equals("q")) return 0;
      int index;
      try {
        index = Integer.parseInt(input) - 1;
      } catch (NumberFormatException ignored) {
        continue;
      }
      if (index < 0 || index >= accounts.size()) continue;
      Path selected = accounts.get(index);
      var codex = findCodex(System.getenv("PATH"));
      replaceAuth(selected);
      try {
        var process =
            new ProcessBuilder(codex.toString(), "app-server", "daemon", "restart")
                .inheritIO()
                .start();
        if (process.waitFor() != 0) throw new IOException("exit " + process.exitValue());
      } catch (IOException e) {
        throw new IOException("Updated auth.json, but daemon restart failed: " + e.getMessage(), e);
      }
      console.printf("Switched to %s%n", name(selected));
      return 0;
    }
  }

  static Path findCodex(String path) throws IOException {
    var commands =
        File.separatorChar == '\\' ? List.of("codex.exe", "codex.cmd") : List.of("codex");
    for (String directory : path.split(File.pathSeparator)) {
      if (directory.isBlank()) continue;
      for (var command : commands) {
        var file = Path.of(directory, command);
        if (Files.isRegularFile(file) && Files.isExecutable(file)) return file;
      }
    }
    throw new IOException("codex not found");
  }

  private static String name(Path file) {
    String key = file.getFileName().toString();
    return key.substring(4, key.length() - 5);
  }

  static List<Path> accounts(Path home) throws IOException {
    if (!Files.isDirectory(home)) return List.of();
    try (var files = Files.list(home)) {
      return files
          .filter(p -> p.getFileName().toString().matches("key\\..*\\.json"))
          .filter(
              p -> {
                try {
                  readAccount(p);
                  return true;
                } catch (IOException invalid) {
                  return false;
                }
              })
          .sorted()
          .toList();
    }
  }

  private static byte[] readAccount(Path file) throws IOException {
    var bytes = Files.readAllBytes(file);
    try (var json =
        new com.google.gson.stream.JsonReader(
            new InputStreamReader(
                new ByteArrayInputStream(bytes), java.nio.charset.StandardCharsets.UTF_8))) {
      json.setStrictness(Strictness.STRICT);
      if (JsonParser.parseReader(json).isJsonObject()
          && json.peek() == com.google.gson.stream.JsonToken.END_DOCUMENT) return bytes;
    } catch (JsonParseException invalid) {
      throw new IOException("Invalid auth.json");
    }
    throw new IOException("Invalid auth.json");
  }

  static void replaceAuth(Path source) throws IOException {
    byte[] bytes = readAccount(source);
    Path temp = Files.createTempFile(source.getParent(), ".auth.", ".tmp");
    try {
      try (var channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
        var data = ByteBuffer.wrap(bytes);
        while (data.hasRemaining()) channel.write(data);
        channel.force(true);
      }
      Files.move(
          temp,
          source.resolveSibling("auth.json"),
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(temp);
    }
  }
}
