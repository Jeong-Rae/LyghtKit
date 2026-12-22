import shell from "../install.sh";
import powershell from "../install.ps1";

export default {
  fetch(request) {
    const path = new URL(request.url).pathname;
    if (request.method !== "GET" && request.method !== "HEAD") {
      return new Response(null, { status: 405 });
    }
    const script = path === "/guidebook/pwsh" ? powershell : shell;
    return new Response(script.replaceAll("\r\n", "\n") + "\n", {
      headers: {
        "Content-Type": "text/plain; charset=utf-8",
        "Cache-Control": "no-store",
      },
    });
  },
};
