package io.github.josephgyimah.gameboost;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Runs in a small separate process that Shizuku starts with shell (ADB) rights,
 * the same rights you get from a computer with "adb shell". That is what lets it
 * really force-stop other apps without root. It only runs the two fixed commands below.
 */
public class ShellService extends IShell.Stub {
    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+");

    public ShellService() {
    }

    @Override
    public void destroy() {
        System.exit(0);
    }

    @Override
    public int forceStop(String[] packages) {
        int stopped = 0;
        if (packages == null) return 0;
        for (String p : packages) {
            if (p == null || !PACKAGE.matcher(p).matches()) continue;
            // "cmd activity" talks to Android directly and is much faster than "am".
            if (run("cmd", "activity", "force-stop", p) == 0) stopped++;
        }
        return stopped;
    }

    @Override
    public String[] runningProcesses() {
        List<String> names = new ArrayList<>();
        try {
            java.lang.Process pr = new ProcessBuilder("ps", "-A", "-o", "NAME")
                    .redirectErrorStream(true).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(pr.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    if (!line.isEmpty() && !line.equals("NAME")) names.add(line);
                }
            }
            pr.waitFor();
        } catch (Exception ignored) {
        }
        return names.toArray(new String[0]);
    }

    private static int run(String... cmd) {
        try {
            java.lang.Process pr = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            try (InputStream in = pr.getInputStream()) {
                byte[] buf = new byte[512];
                while (in.read(buf) != -1) {
                    // drain output so the command never blocks
                }
            }
            return pr.waitFor();
        } catch (Exception e) {
            return -1;
        }
    }
}
