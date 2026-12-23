package com.dsh.batterylens;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** 持久 root shell（su），带结束标记同步。 */
final class RootShell {
    private Process proc;
    private BufferedWriter out;
    private final LinkedBlockingQueue<String> lines = new LinkedBlockingQueue<>();
    private int seq = 0;
    volatile String lastError = "";

    synchronized void close() {
        try { if (out != null) out.close(); } catch (Exception ignored) {}
        try { if (proc != null) proc.destroy(); } catch (Exception ignored) {}
        proc = null;
        out = null;
    }

    private synchronized boolean ensure() {
        if (proc != null) {
            try {
                proc.exitValue();
                close();
            } catch (IllegalThreadStateException alive) {
                return true;
            }
        }
        String[] candidates = {"/system/bin/su", "/system/xbin/su", "su"};
        StringBuilder errs = new StringBuilder();
        for (String bin : candidates) {
            try {
                ProcessBuilder pb = new ProcessBuilder(bin);
                pb.redirectErrorStream(true);
                proc = pb.start();
                out = new BufferedWriter(new OutputStreamWriter(proc.getOutputStream(), "UTF-8"));
                lines.clear();
                final BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream(), "UTF-8"));
                Thread t = new Thread(new Runnable() {
                    public void run() {
                        try {
                            String l;
                            while ((l = r.readLine()) != null) lines.offer(l);
                        } catch (Exception ignored) {
                        } finally {
                            lines.offer("__EOF__");
                        }
                    }
                }, "rootshell-reader");
                t.setDaemon(true);
                t.start();
                lastError = "";
                return true;
            } catch (Exception e) {
                if (errs.length() > 0) errs.append(" | ");
                errs.append(bin).append(": ").append(e.getClass().getSimpleName()).append(" ").append(e.getMessage());
                lastError = errs.toString();
                close();
            }
        }
        return false;
    }

    synchronized String exec(String cmd, long timeoutMs) {
        if (!ensure()) return null;
        int my = ++seq;
        String marker = "__BL_END_" + my + "__";
        try {
            out.write(cmd);
            out.write("\necho " + marker + "\n");
            out.flush();
        } catch (Exception e) {
            lastError = "write: " + e.getMessage();
            close();
            return null;
        }
        StringBuilder sb = new StringBuilder();
        long deadline = System.currentTimeMillis() + timeoutMs;
        try {
            while (true) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) { lastError = "timeout"; close(); return null; }
                String l = lines.poll(left, TimeUnit.MILLISECONDS);
                if (l == null) { lastError = "timeout"; close(); return null; }
                if (l.equals(marker)) break;
                if (l.equals("__EOF__")) {
                    if (sb.length() == 0) lastError = "su 无输出（未授权或被拒绝）";
                    close();
                    return sb.length() == 0 ? null : sb.toString();
                }
                sb.append(l).append('\n');
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        return sb.toString();
    }

    synchronized boolean isRoot() {
        String r = exec("id", 15000);
        return r != null && r.contains("uid=0");
    }
}
