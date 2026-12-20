package io.github.josephgyimah.gameboost;

// Runs inside a small helper process that Shizuku starts with shell (ADB) rights.
interface IShell {
    // Shizuku calls this when it shuts the helper down.
    void destroy() = 16777114;

    // Force-stops each package. Returns how many were stopped.
    int forceStop(in String[] packages) = 1;

    // Names of all running processes (like "ps -A").
    String[] runningProcesses() = 2;
}
