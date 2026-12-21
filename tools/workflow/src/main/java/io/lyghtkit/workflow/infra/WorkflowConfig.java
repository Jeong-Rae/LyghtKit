package io.lyghtkit.workflow.infra;

import io.lyghtkit.workflow.domain.Change;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.tomlj.Toml;
import org.tomlj.TomlParseResult;

public record WorkflowConfig(String target, String changePrefix) {
  private static final String FILE = ".workflow.toml";
  private static final String DEFAULT_PREFIX = "C-";

  public WorkflowConfig {
    Change.valid(changePrefix);
  }

  static WorkflowConfig load(Path root, Commands cmd) throws Exception {
    var file = root.resolve(FILE);
    if (!Files.exists(file)) file = Path.of(cmd.git("rev-parse", "--show-toplevel")).resolve(FILE);
    var config =
        Files.exists(file) ? parse(file) : new WorkflowConfig(localTarget(cmd), DEFAULT_PREFIX);
    cmd.git("check-ref-format", "--branch", config.target());
    return config;
  }

  private static WorkflowConfig parse(Path file) throws IOException {
    var toml = readToml(file);
    if (!toml.isString("target")) throw new IOException(file + "에 문자열 target을 지정하세요");
    if (toml.contains("change") && !toml.isTable("change"))
      throw new IOException(file + "에 [change] 테이블을 지정하세요");
    if (toml.contains("change.prefix") && !toml.isString("change.prefix"))
      throw new IOException(file + "에 문자열 change.prefix를 지정하세요");
    try {
      return new WorkflowConfig(
          toml.getString("target"), toml.getString("change.prefix", () -> DEFAULT_PREFIX));
    } catch (IllegalArgumentException error) {
      throw new IOException(file + " change.prefix " + error.getMessage(), error);
    }
  }

  public static List<String> finishCommand(Path root) throws IOException {
    var file = root.resolve(FILE);
    String guidance = file + "에 실행 파일과 인자를 문자열 배열 finish.command로 지정하세요";
    if (!Files.exists(file)) throw new IOException(guidance);
    var toml = readToml(file);
    if (!toml.isArray("finish.command")) throw new IOException(guidance);
    var array = toml.getArray("finish.command");
    var args = new ArrayList<String>();
    for (int i = 0; i < array.size(); i++) {
      if (!(array.get(i) instanceof String arg) || arg.indexOf('\0') >= 0)
        throw new IOException(guidance);
      args.add(arg);
    }
    if (args.isEmpty() || args.getFirst().isBlank()) throw new IOException(guidance);
    return List.copyOf(args);
  }

  private static TomlParseResult readToml(Path file) throws IOException {
    var toml = Toml.parse(file);
    if (toml.hasErrors()) throw new IOException(file + " " + toml.errors());
    return toml;
  }

  private static String localTarget(Commands cmd) throws Exception {
    var local = cmd.run("git", "config", "--local", "--get", "workflow.target");
    return switch (local.status()) {
      case 0 -> local.output();
      case 1 -> "main";
      default -> throw new IOException("workflow.target 설정을 읽을 수 없습니다");
    };
  }
}
