import shell from "../install.sh";
import powershell from "../install.ps1";
import camShell from "./install-cam.sh";
import camPowerShell from "./install-cam.ps1";
import { route } from "./installers.mjs";

export default {
  fetch(request) {
    return route(request, shell, powershell, camShell, camPowerShell);
  },
};
