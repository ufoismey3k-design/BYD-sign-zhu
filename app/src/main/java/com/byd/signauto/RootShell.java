package com.byd.signauto;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

/**
 * 执行 root (su) 命令并读取输出。
 */
public class RootShell {

    public static class Result {
        public int exitCode = -1;
        public String stdout = "";
        public String stderr = "";
        public boolean ok() {
            return exitCode == 0;
        }
        public String all() {
            if (stderr != null && !stderr.isEmpty()) {
                return stdout + "\n[stderr] " + stderr;
            }
            return stdout;
        }
    }

    /**
     * 以 root 执行一条命令。timeoutSec 超时会强制结束并返回 exitCode = -2。
     */
    public static Result exec(String command, int timeoutSec) {
        Result r = new Result();
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", command});
            final Process fp = p;
            // 后台读取输出，避免缓冲区阻塞
            Thread outReader = new Thread(() -> r.stdout = readAll(fp.getInputStream()));
            Thread errReader = new Thread(() -> r.stderr = readAll(fp.getErrorStream()));
            outReader.start();
            errReader.start();

            boolean finished = p.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                r.exitCode = -2;
                r.stderr = "timeout after " + timeoutSec + "s";
            } else {
                r.exitCode = p.exitValue();
            }
            outReader.join(2000);
            errReader.join(2000);
        } catch (Exception e) {
            r.exitCode = -1;
            r.stderr = e.getClass().getSimpleName() + ": " + e.getMessage();
            if (p != null) {
                try { p.destroyForcibly(); } catch (Exception ignored) {}
            }
        }
        return r;
    }

    private static String readAll(java.io.InputStream is) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (sb.length() > 0) sb.append("\n");
                sb.append(line);
            }
        } catch (Exception ignored) {
        }
        return sb.toString();
    }

    /** 检测是否有 root */
    public static boolean hasRoot() {
        Result r = exec("id", 8);
        return r.ok() && r.stdout.contains("uid=0");
    }
}
