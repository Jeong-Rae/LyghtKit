import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { nativeVersions, route, versions } from "./installers.mjs";

const read = path => readFileSync(path, "utf8");
const get = (path, method = "GET") => route(
  new Request("https://tool.jeongrae.me" + path, { method }), read("install.sh"), read("install.ps1"),
  read("scripts/install-cam.sh"), read("scripts/install-cam.ps1"));

for (const [tool, version] of Object.entries(versions)) {
  test(tool, async () => {
    const sh = await get("/" + tool + "/sh").text();
    const pwsh = await get("/" + tool + "/pwsh").text();
    assert.equal(await get("/" + tool).text(), sh);
    assert.equal(await get("/" + tool + "/").text(), sh);
    assert.ok(sh.startsWith("#!/bin/sh"));
    assert.ok(pwsh.startsWith("& {"));
    assert.ok(pwsh.endsWith("}\n\n"));
    for (const script of [sh, pwsh]) {
      assert.ok(script.includes("/download/" + tool + "-v" + version));
      assert.doesNotMatch(script, /@TOOL@|@VERSION@|\r/);
    }
    assert.equal(get("/" + tool, "HEAD").body, null);
    assert.equal(get("/" + tool, "POST").status, 405);
    assert.equal(get("/" + tool + "/typo").status, 404);
  });
}
test("unknown tool", () => assert.equal(get("/constructor/sh").status, 404));
test("Guidebook version", () => assert.equal(
  read("tools/agent-guidebook/src/main/resources/guidebook.version").trim(), versions.guidebook));
test("cam uses a Python release outside the native matrix", async () => {
  assert.ok(!Object.hasOwn(nativeVersions, "cam"));
  assert.ok(read("tools/cam/cam.py").includes('version="cam ' + versions.cam + '"'));
  for (const platform of ["sh", "pwsh"]) {
    const script = await get("/cam/" + platform).text();
    assert.match(script, /cam\.py/);
    assert.doesNotMatch(script, /cam-(linux|windows)-x64/);
  }
});
