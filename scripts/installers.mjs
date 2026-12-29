export const nativeVersions = { guidebook: "0.3.0", workflow: "0.2.1", cdx: "0.1.0" };

export const versions = { ...nativeVersions, cam: "0.1.0" };

export function route(request, shell, powershell, camShell, camPowerShell) {
  if (!["GET", "HEAD"].includes(request.method)) {
    return new Response(null, { status: 405, headers: { Allow: "GET, HEAD" } });
  }
  const match = /^\/(\w+)(?:\/(sh|pwsh)?)?$/.exec(new URL(request.url).pathname);
  if (!match || !Object.hasOwn(versions, match[1])) return new Response(null, { status: 404 });

  const [, tool, platform] = match;
  if (tool === "cam") [shell, powershell] = [camShell, camPowerShell];
  const script = platform === "pwsh" ? powershell : shell;
  // pwsh reads a blank line to execute the last script block on stdin.
  const body = script.replaceAll("\r\n", "\n").replaceAll("@TOOL@", tool)
    .replaceAll("@VERSION@", versions[tool]).trimEnd() + "\n\n";
  return new Response(request.method === "HEAD" ? null : body, {
    headers: { "Content-Type": "text/plain; charset=utf-8", "Cache-Control": "no-store" },
  });
}
