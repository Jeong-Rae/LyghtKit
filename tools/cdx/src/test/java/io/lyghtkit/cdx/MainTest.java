package io.lyghtkit.cdx;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MainTest {
  @TempDir Path home;

  @Test
  void filtersAndSortsAccounts() throws Exception {
    var b = Files.writeString(home.resolve("key.b.json"), "{}");
    var a = Files.writeString(home.resolve("key.a.json"), "{\"name\":\"a\"}");
    Files.writeString(home.resolve("key.invalid.json"), "{broken:true}");
    Files.writeString(home.resolve("key.list.json"), "[]");
    assertEquals(List.of(a, b), Main.accounts(home));
  }

  @Test
  void validatesAgainBeforeReplacing() throws Exception {
    var file = Files.writeString(home.resolve("key.test.json"), "{}\n");
    var auth = Files.writeString(home.resolve("auth.json"), "old");
    Main.replaceAuth(file);
    assertArrayEquals(Files.readAllBytes(file), Files.readAllBytes(auth));
    Files.writeString(file, "{} trailing");
    assertThrows(IOException.class, () -> Main.replaceAuth(file));
    assertEquals("{}\n", Files.readString(auth));
  }

  @Test
  void requiresCodexOnPath() throws Exception {
    assertThrows(IOException.class, () -> Main.findCodex(home.toString()));
    var exe = Files.createFile(home.resolve(File.separatorChar == '\\' ? "codex.cmd" : "codex"));
    assertTrue(exe.toFile().setExecutable(true));
    assertEquals(exe, Main.findCodex(home.toString()));
  }
}
