package com.dsh.batterylens;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/**
 * 通用电池/充电信息读取器：
 * 依次尝试 应用直读(Shell) → Shizuku → Root(su) → 系统 BatteryManager API，
 * 动态扫描 /sys/class/power_supply 与 thermal_zone，尽量适配不同厂商机型。
 */
final class Reader {
    interface Listener { void onUpdate(); }

    static final class Sensor { String name, type, temp; }
    static final class Extra { String key, value; }

    static final class Data {
        String channel = "系统 API";
        String channelKey = "api";
        String device = "";
        String profile = "";
        String android = "";
        boolean sysfs = false;
        int levelVal = -1;
        double tempVal = Double.NaN, voltVal = Double.NaN, curVal = Double.NaN, powerVal = Double.NaN;
        String level = "—", status = "—", temp = "—", volt = "—", cur = "—", power = "—";
        String chargeFull = "—", design = "—", cycle = "—", health = "—", tech = "—", plugged = "—";
        String adapter = "—", fastcur = "—", ibus = "—", ic = "—", board = "—", btb = "—", usb = "—", fcc = "—", htccc = "—", speed = "—";
        String note = "";
        long at = 0;
        List<Sensor> sensors = new ArrayList<>();
        List<Extra> extras = new ArrayList<>();
    }

    private static final int REQ_CODE = 1001;
    private static final String PROBE =
            "for d in /sys/class/power_supply/* /sys/class/power_supply/*/*; do c=$(cat \"$d/capacity\" 2>/dev/null); [ -n \"$c\" ] && { echo ok; break; }; done";

    private static final String DISC =
            "for d in /sys/class/power_supply/*; do [ -d \"$d\" ] || continue; n=${d##*/}; " +
            "echo \"ps|$n|$(cat \"$d/type\" 2>/dev/null)|$(cat \"$d/capacity\" 2>/dev/null)|$(cat \"$d/status\" 2>/dev/null)|$(cat \"$d/online\" 2>/dev/null)\"; done; " +
            "echo THERM; " +
            "for z in /sys/class/thermal/thermal_zone*; do [ -d \"$z\" ] || continue; " +
            "echo \"tz|${z##*/}|$(cat \"$z/type\" 2>/dev/null)|$(cat \"$z/temp\" 2>/dev/null)\"; done; " +
            "echo DONE";

    private static final String VENDOR_KEYS =
            "adapter_power chg_type supported_adapter htccc_enable charging_speed main_batt_temp bat_btb_temp " +
            "chg_ic_temp usb_conn_temp primary_board_temp fastchg_current_now ibus keep_chg_soc game_bypass_charge_flag " +
            "fchg_fcc_ma fchg_disable chg_protocol_support";

    private static final String[] PS_FIELDS = {
            "online", "status", "type", "usb_type", "real_type", "current_max", "voltage_max",
            "input_current_limit", "input_suspend", "current_now", "voltage_now", "power_now",
            "temp", "health", "capacity", "charge_full", "charge_full_design", "cycle_count", "technology"
    };

    private final Context ctx;
    private final RootShell root = new RootShell();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Listener listener;
    private volatile Data data = new Data();
    private String channel = "";
    private String batteryDir;
    private String batteryName;
    private List<String> otherPs = new ArrayList<>();
    private List<String> zonePaths = new ArrayList<>();
    private boolean shizukuRequested = false;
    private boolean listenersAdded = false;
    private boolean promptPending = false;
    private long cooldownUntil = 0;

    Reader(Context c) {
        ctx = c.getApplicationContext();
        Data d = new Data();
        fillDevice(d);
        data = d;
    }

    void setListener(Listener l) { listener = l; }
    Data snapshot() { return data; }
    boolean shizukuAlive() {
        try { return Shizuku.pingBinder(); } catch (Throwable e) { return false; }
    }
    boolean shizukuGranted() {
        try { return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; } catch (Throwable e) { return false; }
    }
    String rootError() { return root.lastError; }

    void installShizukuListeners() {
        if (listenersAdded) return;
        listenersAdded = true;
        try {
            Shizuku.addBinderReceivedListener(new Shizuku.OnBinderReceivedListener() {
                public void onBinderReceived() { forceDetect(); }
            });
            Shizuku.addBinderDeadListener(new Shizuku.OnBinderDeadListener() {
                public void onBinderDead() { forceDetect(); }
            });
            Shizuku.addRequestPermissionResultListener(new Shizuku.OnRequestPermissionResultListener() {
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    if (requestCode == REQ_CODE) {
                        shizukuRequested = false;
                        forceDetect();
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    void requestShizukuPermission() {
        shizukuRequested = true;
        main.post(new Runnable() {
            public void run() {
                try { Shizuku.requestPermission(REQ_CODE); } catch (Throwable e) { shizukuRequested = false; }
            }
        });
    }

    void forceDetect() {
        synchronized (this) {
            channel = "";
            promptPending = true;
        }
        main.post(new Runnable() {
            public void run() { if (listener != null) listener.onUpdate(); }
        });
    }

    private void fillDevice(Data d) {
        String man = cap(Build.MANUFACTURER);
        String model = cap(Build.MODEL);
        d.device = (man + " " + model).trim();
        d.android = "Android " + Build.VERSION.RELEASE + "（API " + Build.VERSION.SDK_INT + "）";
        String s = (man + " " + model + " " + Build.BRAND + " " + Build.DEVICE).toLowerCase(Locale.US);
        if (s.contains("vivo") || s.contains("iqoo")) d.profile = "vivo / iQOO 识别：含 CMS/VFCS 扩展节点";
        else if (s.contains("xiaomi") || s.contains("redmi") || s.contains("poco")) d.profile = "小米 / Redmi / POCO 识别";
        else if (s.contains("oppo") || s.contains("oneplus") || s.contains("realme")) d.profile = "OPPO / 一加 / realme 识别";
        else if (s.contains("huawei") || s.contains("honor")) d.profile = "华为 / 荣耀 识别";
        else if (s.contains("samsung")) d.profile = "三星识别";
        else if (s.contains("motorola") || s.contains("moto")) d.profile = "摩托罗拉识别";
        else if (s.contains("google") || s.contains("pixel")) d.profile = "Pixel 识别";
        else d.profile = "通用 power_supply 扫描";
    }

    private static String cap(String s) {
        if (s == null || s.isEmpty()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** 由工作线程调用：探测通道→首次发现节点→读取一次数据。 */
    synchronized Data poll() {
        boolean prompt = promptPending;
        promptPending = false;
        if (channel.isEmpty() && System.currentTimeMillis() >= cooldownUntil) {
            detect(prompt);
            if (channel.isEmpty()) channel = "api";
            if (!"api".equals(channel)) discover();
        }
        Data d = new Data();
        fillDevice(d);
        d.channelKey = channel;
        d.channel = channelLabel(channel);
        d.note = channelNote(channel);
        readApiInto(d);
        if (!"api".equals(channel)) {
            String script = buildPoll();
            String out = exec(channel, script);
            if (out == null || !out.contains("__POLL_END__")) {
                // 通道失效（权限被撤销/服务退出/不支持）：重新检测一次，仍失败则 30 秒内退回系统 API
                channel = "";
                detect(prompt);
                if (!"api".equals(channel)) discover();
                d.channelKey = channel;
                d.channel = channelLabel(channel);
                d.note = channelNote(channel);
                if (!"api".equals(channel)) {
                    out = exec(channel, buildPoll());
                    if (out != null && out.contains("__POLL_END__")) {
                        parsePoll(out, d);
                    } else {
                        channel = "";
                        cooldownUntil = System.currentTimeMillis() + 30000;
                        d.channelKey = "api";
                        d.channel = channelLabel("api");
                        d.note = "读取通道暂时不可用，已退回系统 API（30 秒后自动重试）";
                    }
                }
            } else {
                parsePoll(out, d);
            }
        }
        d.at = System.currentTimeMillis();
        data = d;
        return d;
    }

    private void detect(boolean allowPrompt) {
        // 1. 应用直读（同 uid 的 sh 能读到 power_supply 即认为可直读）
        String probe = runProcess(new String[]{"/system/bin/sh", "-c", PROBE}, 3000);
        if (probe != null && probe.contains("ok")) {
            channel = "shell";
            return;
        }
        // 2. Shizuku
        if (shizukuAlive()) {
            if (shizukuGranted()) {
                channel = "shizuku";
                return;
            }
            if (allowPrompt && !shizukuRequested) {
                requestShizukuPermission();
            }
            channel = "api";
            return;
        }
        // 3. Root (su)
        if (root.isRoot()) {
            channel = "root";
            return;
        }
        // 4. 系统 API
        channel = "api";
    }

    private String channelLabel(String ch) {
        if ("shell".equals(ch)) return "应用直读";
        if ("shizuku".equals(ch)) return "Shizuku";
        if ("root".equals(ch)) return "Root";
        return "系统 API";
    }

    private String channelNote(String ch) {
        if ("shell".equals(ch)) return "读取通道：应用直读（sysfs 可由应用进程直接读取）";
        if ("shizuku".equals(ch)) return "读取通道：Shizuku（由 Shizuku 服务执行读取）";
        if ("root".equals(ch)) return "读取通道：Root（su 执行读取）";
        if (shizukuAlive()) return "读取通道：系统 API（Shizuku 已运行，授权后可读取更多节点）";
        return "读取通道：系统 BatteryManager（未获得 sysfs 读取权限；安装并启动 Shizuku 或获取 Root 可显示更多节点）";
    }

    private String exec(String ch, String script) {
        if ("shell".equals(ch)) return runProcess(new String[]{"/system/bin/sh", "-c", script}, 4000);
        if ("root".equals(ch)) return root.exec(script, 5000);
        if ("shizuku".equals(ch)) return shizukuExec(script, 5000);
        return null;
    }

    private boolean discover() {
        String out = exec(channel, DISC);
        if (out == null || !out.contains("DONE")) return false;
        String best = null;
        int bestScore = -1;
        int otherCount = 0;
        List<String> others = new ArrayList<>();
        List<String> zones = new ArrayList<>();
        List<String> zoneTypes = new ArrayList<>();
        List<Integer> zonePrio = new ArrayList<>();
        List<String> zoneTemps = new ArrayList<>();
        try {
            for (String line : out.split("\n")) {
                line = line.trim();
                if (line.startsWith("ps|")) {
                    String[] f = line.split("\\|", -1);
                    if (f.length < 6) continue;
                    String name = f[1], type = f[2], capv = f[3], stat = f[4], online = f[5];
                    int score = 0;
                    String nl = name.toLowerCase(Locale.US);
                    if (nl.equals("battery") || nl.equals("bat0") || nl.equals("bat1") || nl.equals("bms") || nl.contains("battery")) score += 6;
                    if (type.toLowerCase(Locale.US).contains("battery")) score += 5;
                    if (!capv.isEmpty()) score += 3;
                    if (!stat.isEmpty()) score += 2;
                    if (!online.isEmpty()) score += 1;
                    if (score >= 2 && score > bestScore) {
                        bestScore = score;
                        best = name;
                    }
                } else if (line.startsWith("tz|")) {
                    String[] f = line.split("\\|", -1);
                    if (f.length < 4) continue;
                    String id = f[1], type = f[2], temp = f[3].trim();
                    if (temp.isEmpty() || !temp.matches("-?[0-9]+")) continue;
                    String tl = type.toLowerCase(Locale.US);
                    int prio = 2;
                    if (tl.matches(".*(batt|charg|chg|usb|pcb|board|skin|quiet|shell).*")) prio = 0;
                    else if (tl.matches(".*(soc|cpu|gpu|ap|pm|ic|thermal|tsens|mtk).*")) prio = 1;
                    zones.add(id);
                    zoneTypes.add(type);
                    zoneTemps.add(temp);
                    zonePrio.add(prio);
                }
            }
            // 选择电量传感器之外的其他 power_supply（用于充电器信息展示）
            for (String line : out.split("\n")) {
                line = line.trim();
                if (!line.startsWith("ps|")) continue;
                String[] f = line.split("\\|", -1);
                if (f.length < 6) continue;
                String name = f[1];
                if (name.equals(best)) continue;
                String nl = name.toLowerCase(Locale.US);
                boolean interesting = f[5] != null && !f[5].isEmpty();
                if (interesting && otherCount < 5) {
                    others.add(name);
                    otherCount++;
                }
            }
        } catch (Exception ignored) {
        }
        if (best == null) return false;
        batteryName = best;
        batteryDir = "/sys/class/power_supply/" + best;
        otherPs = others;
        // 按优先级挑选最多 12 个温度传感器
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < zones.size(); i++) idx.add(i);
        Collections.sort(idx, new Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                int c = zonePrio.get(a) - zonePrio.get(b);
                return c != 0 ? c : a - b;
            }
        });
        List<String> zp = new ArrayList<>();
        List<Integer> pi = new ArrayList<>();
        for (int i = 0; i < idx.size() && zp.size() < 12; i++) {
            int k = idx.get(i);
            zp.add("/sys/class/thermal/" + zones.get(k));
            pi.add(k);
        }
        zonePaths = zp;
        return true;
    }

    private String buildPoll() {
        StringBuilder s = new StringBuilder();
        if (batteryDir != null) {
            s.append("B='").append(batteryDir).append("'; ");
            s.append("for f in capacity status temp voltage_now current_now charge_full charge_full_design cycle_count health technology current_avg voltage_avg power_now; do ")
                    .append("v=$(cat \"$B/$f\" 2>/dev/null); [ -n \"$v\" ] && echo \"b|$f|$v\"; done; ");
        }
        for (String n : otherPs) {
            for (String f : PS_FIELDS) {
                s.append("v=$(cat /sys/class/power_supply/").append(n).append("/").append(f).append(" 2>/dev/null); [ -n \"$v\" ] && echo \"ps|").append(n).append("|").append(f).append("|$v\"; ");
            }
        }
        s.append("for k in ").append(VENDOR_KEYS).append("; do ");
        s.append("if [ -r /sys/class/cms_class/$k ]; then v=$(cat /sys/class/cms_class/$k 2>/dev/null); ")
                .append("elif [ -r /sys/class/vfcs_class/$k ]; then v=$(cat /sys/class/vfcs_class/$k 2>/dev/null); else v=; fi; ")
                .append("[ -n \"$v\" ] && echo \"vf|$k|$v\"; done; ");
        for (String path : zonePaths) {
            String zn = path.substring(path.lastIndexOf('/') + 1);
            s.append("v=$(cat '").append(path).append("/temp' 2>/dev/null); t=$(cat '").append(path)
                    .append("/type' 2>/dev/null); [ -n \"$v\" ] && echo \"tz|").append(zn).append("|$t|$v\"; ");
        }
        s.append("echo __POLL_END__");
        return s.toString();
    }

    private void parsePoll(String out, Data d) {
        Map<String, String> b = new HashMap<>();
        Map<String, String> vf = new HashMap<>();
        List<Sensor> sensors = new ArrayList<>();
        List<Extra> extras = new ArrayList<>();
        for (String line : out.split("\n")) {
            line = line.trim();
            if (line.startsWith("b|")) {
                String[] f = line.split("\\|", -1);
                if (f.length >= 3) b.put(f[1], f[2]);
            } else if (line.startsWith("ps|")) {
                String[] f = line.split("\\|", -1);
                if (f.length >= 4) extras.add(extra(f[1] + " · " + f[2], f[3]));
            } else if (line.startsWith("vf|")) {
                String[] f = line.split("\\|", -1);
                if (f.length >= 3) vf.put(f[1], f[2]);
            } else if (line.startsWith("tz|")) {
                String[] f = line.split("\\|", -1);
                if (f.length >= 4) {
                    Sensor sn = new Sensor();
                    sn.name = f[1];
                    sn.type = f[2];
                    sn.temp = normThermal(f[3]);
                    sensors.add(sn);
                }
            }
        }
        d.sysfs = true;
        if (b.containsKey("capacity")) {
            int lv = toInt(b.get("capacity"));
            if (lv >= 0) {
                d.levelVal = lv;
                d.level = lv + "%";
            }
        }
        if (b.containsKey("status")) d.status = statusZh(b.get("status"));
        if (b.containsKey("temp")) {
            double t = toDouble(b.get("temp")) / 10.0;
            d.tempVal = t;
            d.temp = String.format(Locale.US, "%.1f ℃", t);
        }
        double v = Double.NaN, c = Double.NaN;
        if (b.containsKey("voltage_now")) v = toDouble(b.get("voltage_now")) / 1e6;
        else if (b.containsKey("voltage_avg")) v = toDouble(b.get("voltage_avg")) / 1e6;
        if (!Double.isNaN(v)) {
            d.voltVal = v;
            d.volt = String.format(Locale.US, "%.3f V", v);
        }
        if (b.containsKey("current_now")) c = toDouble(b.get("current_now")) / 1e6;
        else if (b.containsKey("current_avg")) c = toDouble(b.get("current_avg")) / 1e6;
        if (!Double.isNaN(c)) {
            d.curVal = c;
            d.cur = String.format(Locale.US, "%.2f A", Math.abs(c));
        }
        if (!Double.isNaN(v) && !Double.isNaN(c)) {
            d.powerVal = -c * v;
            d.power = String.format(Locale.US, "%.1f W", d.powerVal);
        }
        if (b.containsKey("charge_full")) d.chargeFull = fmtMah(b.get("charge_full"));
        if (b.containsKey("charge_full_design")) d.design = fmtMah(b.get("charge_full_design"));
        if (b.containsKey("cycle_count")) d.cycle = b.get("cycle_count").trim();
        if (b.containsKey("health")) d.health = b.get("health");
        if (b.containsKey("technology")) d.tech = b.get("technology");

        // vivo/iQOO 扩展节点
        if (vf.containsKey("adapter_power")) d.adapter = vf.get("adapter_power") + " W";
        if (vf.containsKey("fastchg_current_now")) d.fastcur = vf.get("fastchg_current_now") + " mA";
        if (vf.containsKey("ibus")) d.ibus = vf.get("ibus") + " mA";
        if (vf.containsKey("chg_ic_temp")) d.ic = fmtTenth(vf.get("chg_ic_temp"));
        if (vf.containsKey("primary_board_temp")) d.board = fmtTenth(vf.get("primary_board_temp"));
        if (vf.containsKey("bat_btb_temp")) d.btb = fmtTenth(vf.get("bat_btb_temp"));
        if (vf.containsKey("usb_conn_temp")) d.usb = fmtTenth(vf.get("usb_conn_temp"));
        if (vf.containsKey("fchg_fcc_ma")) d.fcc = vf.get("fchg_fcc_ma") + " mA";
        if (vf.containsKey("htccc_enable")) d.htccc = "0".equals(vf.get("htccc_enable")) ? "已关闭 (0)" : "开启 (1)";
        if (vf.containsKey("charging_speed")) d.speed = vf.get("charging_speed");
        // 未映射的厂商节点放到扩展列表
        for (Map.Entry<String, String> e : vf.entrySet()) {
            String k = e.getKey();
            if (k.equals("adapter_power") || k.equals("fastchg_current_now") || k.equals("ibus")
                    || k.equals("chg_ic_temp") || k.equals("primary_board_temp") || k.equals("bat_btb_temp")
                    || k.equals("usb_conn_temp") || k.equals("fchg_fcc_ma") || k.equals("htccc_enable")
                    || k.equals("charging_speed") || k.equals("main_batt_temp")) continue;
            extras.add(extra("vivo · " + k, e.getValue()));
        }
        d.sensors = sensors;
        if (extras.size() > 28) extras = new ArrayList<>(extras.subList(0, 28));
        d.extras = extras;
    }

    private static Extra extra(String k, String v) {
        Extra e = new Extra();
        e.key = k;
        e.value = v.length() > 40 ? v.substring(0, 40) + "…" : v;
        return e;
    }

    private void readApiInto(Data d) {
        try {
            Intent i = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i != null) {
                int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (level >= 0 && scale > 0) {
                    d.levelVal = level * 100 / scale;
                    d.level = d.levelVal + "%";
                }
                int t = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
                if (t != Integer.MIN_VALUE && t > -1000 && t < 1500) {
                    d.tempVal = t / 10.0;
                    d.temp = String.format(Locale.US, "%.1f ℃", d.tempVal);
                }
                int mv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
                if (mv > 0) {
                    d.voltVal = mv / 1000.0;
                    d.volt = String.format(Locale.US, "%.3f V", d.voltVal);
                }
                int st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                d.status = statusName(st);
                int pl = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                d.plugged = pluggedName(pl);
                int h = i.getIntExtra(BatteryManager.EXTRA_HEALTH, -1);
                d.health = healthName(h);
                String tech = i.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY);
                if (tech != null && !tech.isEmpty()) d.tech = tech;
                int counter = i.getIntExtra(BatteryManager.EXTRA_CHARGE_COUNTER, Integer.MIN_VALUE);
                if (counter != Integer.MIN_VALUE && counter > 0) d.chargeFull = fmtMah(String.valueOf(counter));
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------- 通道实现 ----------
    private String shizukuExec(String script, long timeoutMs) {
        ParcelFileDescriptor outP = null, errP = null;
        try {
            android.os.IBinder binder = Shizuku.getBinder();
            if (binder == null) return null;
            IShizukuService svc = IShizukuService.Stub.asInterface(binder);
            IRemoteProcess rp = svc.newProcess(new String[]{"/system/bin/sh", "-c", script}, null, null);
            if (rp == null) return null;
            try { ParcelFileDescriptor p = rp.getOutputStream(); if (p != null) p.close(); } catch (Exception ignored) {}
            outP = rp.getInputStream();
            try { errP = rp.getErrorStream(); if (errP != null) errP.close(); } catch (Exception ignored) {}
            final InputStream is = new ParcelFileDescriptor.AutoCloseInputStream(outP);
            outP = null;
            final ByteArrayOutputStream bos = new ByteArrayOutputStream();
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try {
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                    } catch (Exception ignored) {
                    } finally {
                        try { is.close(); } catch (Exception ignored) {}
                    }
                }
            });
            t.setDaemon(true);
            t.start();
            boolean done = rp.waitForTimeout(timeoutMs, "MILLISECONDS");
            t.join(500);
            if (!done) {
                try { rp.destroy(); } catch (Exception ignored) {}
                return null;
            }
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable e) {
            return null;
        } finally {
            try { if (outP != null) outP.close(); } catch (Exception ignored) {}
            try { if (errP != null) errP.close(); } catch (Exception ignored) {}
        }
    }

    private static String runProcess(String[] cmd, long timeoutMs) {
        Process p = null;
        try {
            p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            final InputStream is = p.getInputStream();
            final ByteArrayOutputStream bos = new ByteArrayOutputStream();
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try {
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                    } catch (Exception ignored) {
                    }
                }
            });
            t.setDaemon(true);
            t.start();
            boolean done = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!done) {
                p.destroy();
                t.join(300);
                return null;
            }
            t.join(500);
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable e) {
            return null;
        } finally {
            try { if (p != null) p.destroy(); } catch (Exception ignored) {}
        }
    }

    // ---------- 格式化 ----------
    private static int toInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return -1; }
    }

    private static double toDouble(String s) {
        try { return Double.parseDouble(s.trim()); } catch (Exception e) { return Double.NaN; }
    }

    private static String fmtTenth(String s) {
        double v = toDouble(s);
        if (Double.isNaN(v)) return "—";
        return String.format(Locale.US, "%.1f ℃", v / 10.0);
    }

    private static String fmtMah(String s) {
        double v = toDouble(s);
        if (Double.isNaN(v)) return "—";
        return String.format(Locale.US, "%.0f mAh", v / 1000.0);
    }

    private static String normThermal(String s) {
        double v = toDouble(s);
        if (Double.isNaN(v)) return "—";
        if (Math.abs(v) > 1000) v = v / 1000.0;
        return String.format(Locale.US, "%.1f ℃", v);
    }

    private static String statusZh(String s) {
        if (s == null) return "—";
        s = s.trim();
        if (s.equalsIgnoreCase("Charging")) return "充电中";
        if (s.equalsIgnoreCase("Discharging")) return "放电中";
        if (s.equalsIgnoreCase("Full")) return "已充满";
        if (s.equalsIgnoreCase("Not charging")) return "未充电";
        if (s.equalsIgnoreCase("Unknown")) return "未知";
        return s;
    }

    private static String statusName(int st) {
        switch (st) {
            case BatteryManager.BATTERY_STATUS_CHARGING: return "充电中";
            case BatteryManager.BATTERY_STATUS_DISCHARGING: return "放电中";
            case BatteryManager.BATTERY_STATUS_FULL: return "已充满";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return "未充电";
            default: return "未知";
        }
    }

    private static String pluggedName(int pl) {
        switch (pl) {
            case BatteryManager.BATTERY_PLUGGED_AC: return "AC 充电器";
            case BatteryManager.BATTERY_PLUGGED_USB: return "USB";
            case BatteryManager.BATTERY_PLUGGED_WIRELESS: return "无线充电";
            case BatteryManager.BATTERY_PLUGGED_DOCK: return "底座";
            default: return "未插电";
        }
    }

    private static String healthName(int h) {
        switch (h) {
            case BatteryManager.BATTERY_HEALTH_GOOD: return "Good";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: return "过热";
            case BatteryManager.BATTERY_HEALTH_DEAD: return "损坏";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return "过压";
            case BatteryManager.BATTERY_HEALTH_COLD: return "过冷";
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: return "未知故障";
            default: return "未知";
        }
    }
}
