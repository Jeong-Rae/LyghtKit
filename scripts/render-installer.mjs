import { readFileSync } from "node:fs";
import { route } from "./installers.mjs";

const [tool, platform] = process.argv.slice(2);
const response = route(new Request("https://tool.jeongrae.me/" + tool + "/" + platform),
  readFileSync("install.sh", "utf8"), readFileSync("install.ps1", "utf8"),
  readFileSync("scripts/install-cam.sh", "utf8"), readFileSync("scripts/install-cam.ps1", "utf8"));
if (!response.ok) throw Error("Unknown installer");
process.stdout.write(await response.text());
