package com.dsh.batterylens;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int BG = 0xFF0E1116;
    private static final int CARD = 0xFF171C24;
    private static final int TILE = 0xFF1E2530;
    private static final int INK = 0xFFE8EDF2;
    private static final int MUTED = 0xFF8A94A6;
    private static final int ACCENT = 0xFF4C8DFF;
    private static final int GREEN = 0xFF22D3A6;
    private static final int AMBER = 0xFFFFB020;
    private static final int DANGER = 0xFFFF5A6A;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService ex = Executors.newSingleThreadExecutor();
    private Reader reader;
    private volatile boolean polling = false;
    private long lastPoll = 0;
    private String sensorSig = "";
    private String extraSig = "";

    private GaugeView gauge;
    private TextView channelBadge, deviceName, deviceProfile, deviceAndroid, channelNote;
    private TextView btnRedetect, btnShizuku;
    private LinearLayout sensorBox, extraBox;

    private TextView tvLevel, tvStatus, tvPlug, tvTemp, tvVolt, tvCur, tvPower;
    private TextView tvFull, tvDesign, tvCycle, tvHealth, tvTech;
    private TextView tvAdapter, tvFast, tvIbus, tvIc, tvBoard, tvBtb, tvUsb, tvFcc, tvHtccc, tvSpeed;

    private final Runnable tick = new Runnable() {
        public void run() {
            render();
            long now = System.currentTimeMillis();
            if (!polling && now - lastPoll >= 1800) {
                lastPoll = now;
                polling = true;
                ex.execute(new Runnable() {
                    public void run() {
                        try {
                            reader.poll();
                        } catch (Throwable ignored) {
                        } finally {
                            polling = false;
                        }
                    }
                });
            }
            ui.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        reader = new Reader(this);
        buildUi();
        reader.installShizukuListeners();
        reader.setListener(new Reader.Listener() {
            public void onUpdate() {
                ui.post(new Runnable() { public void run() { render(); } });
            }
        });
        reader.forceDetect();
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(tick);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ex.shutdownNow();
        super.onDestroy();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private GradientDrawable rounded(int fill, float radiusDp, int strokeW, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (strokeW > 0) g.setStroke(dp(strokeW), strokeColor);
        return g;
    }

    private LinearLayout card(int padDp) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(rounded(CARD, 18, 1, 0xFF232B36));
        c.setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView sectionTitle(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(MUTED);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        v.setPadding(dp(2), 0, 0, dp(10));
        return v;
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(14), dp(16), dp(28));
        sv.addView(root);

        // 顶栏
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(2), dp(4), dp(2), dp(12));
        TextView title = new TextView(this);
        title.setText("电池信息");
        title.setTextColor(INK);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 23);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        channelBadge = new TextView(this);
        channelBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        channelBadge.setTypeface(Typeface.DEFAULT_BOLD);
        channelBadge.setPadding(dp(11), dp(6), dp(11), dp(6));
        channelBadge.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showChannelDialog(); }
        });
        header.addView(channelBadge);
        root.addView(header);

        // 设备信息
        LinearLayout devCard = card(16);
        deviceName = new TextView(this);
        deviceName.setTextColor(INK);
        deviceName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        deviceName.setTypeface(Typeface.DEFAULT_BOLD);
        devCard.addView(deviceName);
        deviceProfile = new TextView(this);
        deviceProfile.setTextColor(ACCENT);
        deviceProfile.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        deviceProfile.setPadding(0, dp(5), 0, 0);
        devCard.addView(deviceProfile);
        deviceAndroid = new TextView(this);
        deviceAndroid.setTextColor(MUTED);
        deviceAndroid.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        deviceAndroid.setPadding(0, dp(4), 0, 0);
        devCard.addView(deviceAndroid);
        channelNote = new TextView(this);
        channelNote.setTextColor(MUTED);
        channelNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        channelNote.setLineSpacing(dp(2), 1f);
        channelNote.setPadding(0, dp(8), 0, 0);
        devCard.addView(channelNote);
        root.addView(devCard);

        // 仪表
        LinearLayout gaugeCard = card(6);
        gauge = new GaugeView(this);
        gaugeCard.addView(gauge, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(218)));
        root.addView(gaugeCard);

        // 操作按钮
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.bottomMargin = dp(12);
        btnRow.setLayoutParams(brlp);
        btnRedetect = actionBtn("重新检测", ACCENT, 0xFF06140F);
        btnRedetect.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                reader.forceDetect();
                lastPoll = 0;
                toast("正在重新检测读取通道…");
            }
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.rightMargin = dp(5);
        btnRow.addView(btnRedetect, lp1);
        btnShizuku = actionBtn("授权 Shizuku", 0xFF2A3342, 0xFFC9D2DE);
        btnShizuku.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (!reader.shizukuAlive()) {
                    toast("未检测到运行中的 Shizuku 服务");
                } else if (reader.shizukuGranted()) {
                    toast("已获得 Shizuku 授权");
                } else {
                    reader.requestShizukuPermission();
                    toast("请在 Shizuku 弹窗中允许本应用");
                }
            }
        });
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp2.leftMargin = dp(5);
        btnRow.addView(btnShizuku, lp2);
        root.addView(btnRow);

        // 电池参数
        LinearLayout paramCard = card(12);
        paramCard.addView(sectionTitle("电池参数 · 点击卡片查看说明"));
        LinearLayout r1 = row();
        tvLevel = addTile(r1, "电量", "level");
        tvStatus = addTile(r1, "充电状态", "status");
        paramCard.addView(r1);
        LinearLayout r2 = row();
        tvPlug = addTile(r2, "充电器", "plug");
        tvTemp = addTile(r2, "电池温度", "temp");
        paramCard.addView(r2);
        LinearLayout r3 = row();
        tvVolt = addTile(r3, "电池电压", "volt");
        tvCur = addTile(r3, "电池电流", "cur");
        paramCard.addView(r3);
        LinearLayout r4 = row();
        tvPower = addTile(r4, "电池端功率", "power");
        tvHealth = addTile(r4, "健康状态", "health");
        paramCard.addView(r4);
        LinearLayout r5 = row();
        tvFull = addTile(r5, "满充容量", "full");
        tvDesign = addTile(r5, "设计容量", "design");
        paramCard.addView(r5);
        LinearLayout r6 = row();
        tvCycle = addTile(r6, "循环次数", "cycle");
        tvTech = addTile(r6, "电池技术", "tech");
        paramCard.addView(r6);
        root.addView(paramCard);

        // 充电与温控
        LinearLayout chgCard = card(12);
        chgCard.addView(sectionTitle("充电与温控 · 点击卡片查看说明（识别到才显示数值）"));
        LinearLayout c1 = row();
        tvAdapter = addTile(c1, "适配器功率", "adapter");
        tvFast = addTile(c1, "快充电流", "fastcur");
        chgCard.addView(c1);
        LinearLayout c2 = row();
        tvIbus = addTile(c2, "总线电流", "ibus");
        tvSpeed = addTile(c2, "充电速度档", "speed");
        chgCard.addView(c2);
        LinearLayout c3 = row();
        tvIc = addTile(c3, "充电IC温度", "ic");
        tvBoard = addTile(c3, "主板温度", "board");
        chgCard.addView(c3);
        LinearLayout c4 = row();
        tvBtb = addTile(c4, "连接器温度", "btb");
        tvUsb = addTile(c4, "USB口温度", "usb");
        chgCard.addView(c4);
        LinearLayout c5 = row();
        tvFcc = addTile(c5, "当前限流 fchg_fcc_ma", "fcc");
        tvHtccc = addTile(c5, "高温限流 htccc_enable", "htccc");
        chgCard.addView(c5);
        root.addView(chgCard);

        // 温度传感器
        LinearLayout sensorCard = card(14);
        sensorCard.addView(sectionTitle("温度传感器（thermal_zone）"));
        sensorBox = new LinearLayout(this);
        sensorBox.setOrientation(LinearLayout.VERTICAL);
        sensorCard.addView(sensorBox);
        root.addView(sensorCard);

        // 扩展节点
        LinearLayout extraCard = card(14);
        extraCard.addView(sectionTitle("其他已识别节点"));
        extraBox = new LinearLayout(this);
        extraBox.setOrientation(LinearLayout.VERTICAL);
        extraCard.addView(extraBox);
        root.addView(extraCard);

        TextView note = new TextView(this);
        note.setText("识别逻辑：动态扫描 /sys/class/power_supply 与 /sys/class/thermal，结合 Android BatteryManager。不同厂商的节点路径、单位和含义可能不同，部分数值可能缺失或偏差，仅供参考。本应用只读，不修改任何节点或系统设置。读取通道优先级：应用直读 → Shizuku → Root → 系统 API。");
        note.setTextColor(MUTED);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        note.setLineSpacing(dp(3), 1f);
        note.setPadding(dp(4), dp(2), dp(4), 0);
        root.addView(note);

        setContentView(sv);
    }

    private TextView actionBtn(String text, int fill, int textColor) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(textColor);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(dp(8), dp(13), dp(8), dp(13));
        b.setBackground(rounded(fill, 14, 0, 0));
        return b;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private TextView addTile(LinearLayout row, final String label, final String key) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(TILE, 14, 0, 0));
        box.setClickable(true);
        box.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        box.setLayoutParams(lp);

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(MUTED);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        l.setSingleLine(true);
        l.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(l);

        TextView v = new TextView(this);
        v.setText("—");
        v.setTextColor(INK);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0, dp(3), 0, 0);
        box.addView(v);

        row.addView(box);
        final TextView val = v;
        box.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                showTileInfo(label, key, val.getText().toString());
            }
        });
        return v;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void showChannelDialog() {
        Reader.Data d = reader.snapshot();
        StringBuilder sb = new StringBuilder();
        sb.append(d.channel).append("\n\n");
        sb.append(d.channelKey.equals("shell") ? "应用进程可直接读取部分 sysfs 节点。" :
                d.channelKey.equals("shizuku") ? "通过 Shizuku 服务（shell/root 身份）读取 sysfs。" :
                d.channelKey.equals("root") ? "通过 su 以 root 身份读取 sysfs。" :
                "仅使用 Android BatteryManager 系统接口。\n安装并启动 Shizuku（或 Sui）并授权，或获取 Root 后可读取更多厂商节点。");
        sb.append("\n\n读取通道优先级：应用直读 → Shizuku → Root → 系统 API。\n本应用只读，不修改任何节点或系统设置。");
        new AlertDialog.Builder(this)
                .setTitle("读取通道")
                .setMessage(sb.toString())
                .setPositiveButton("知道了", null)
                .show();
    }

    private void render() {
        Reader.Data d = reader.snapshot();
        boolean alive = reader.shizukuAlive();
        boolean granted = reader.shizukuGranted();
        btnShizuku.setVisibility((alive && !granted) ? View.VISIBLE : View.GONE);

        channelBadge.setText(d.channel);
        channelBadge.setTextColor("api".equals(d.channelKey) ? AMBER : GREEN);
        channelBadge.setBackground(rounded("api".equals(d.channelKey) ? 0xFF2A2213 : 0xFF12261F, 20, 1,
                "api".equals(d.channelKey) ? 0xFF5A451A : 0xFF1F5C4A));

        deviceName.setText(d.device);
        deviceProfile.setText(d.profile);
        deviceAndroid.setText(d.android);
        channelNote.setText(d.note);

        gauge.setData(d.levelVal, (float) d.powerVal,
                Double.isNaN(d.tempVal) ? 0f : (float) d.tempVal, d.status,
                "Charging".equals(d.status) || "充电中".equals(d.status), d.at > 0);

        tvLevel.setText(d.level);
        tvStatus.setText(d.status);
        tvPlug.setText(d.plugged);
        tvTemp.setText(d.temp);
        tvTemp.setTextColor(!Double.isNaN(d.tempVal) && d.tempVal >= 45 ? DANGER
                : (!Double.isNaN(d.tempVal) && d.tempVal >= 40 ? AMBER : INK));
        tvVolt.setText(d.volt);
        tvCur.setText(d.cur);
        tvPower.setText(d.power);
        tvFull.setText(d.chargeFull);
        tvDesign.setText(d.design);
        tvCycle.setText(d.cycle);
        tvHealth.setText(d.health);
        tvTech.setText(d.tech);
        tvAdapter.setText(d.adapter);
        tvFast.setText(d.fastcur);
        tvIbus.setText(d.ibus);
        tvIc.setText(d.ic);
        tvIc.setTextColor(tileTempColor(d.ic, 48f, 43f));
        tvBoard.setText(d.board);
        tvBtb.setText(d.btb);
        tvUsb.setText(d.usb);
        tvFcc.setText(d.fcc);
        tvHtccc.setText(d.htccc);
        tvSpeed.setText(d.speed);

        // 温度传感器
        StringBuilder sig = new StringBuilder();
        for (Reader.Sensor s : d.sensors) sig.append(s.name).append(s.type).append(s.temp).append(';');
        if (!sig.toString().equals(sensorSig)) {
            sensorSig = sig.toString();
            sensorBox.removeAllViews();
            if (d.sensors.isEmpty()) {
                sensorBox.addView(hintText("未读取到 thermal_zone（需要 Shizuku / Root 或机型不支持）"));
            } else {
                for (Reader.Sensor s : d.sensors) {
                    sensorBox.addView(sensorRow(s));
                }
            }
        }
        // 扩展节点
        StringBuilder esig = new StringBuilder();
        for (Reader.Extra e : d.extras) esig.append(e.key).append('=').append(e.value).append(';');
        String es = esig.toString();
        if (!es.equals(extraSig)) {
            extraSig = es;
            extraBox.removeAllViews();
            if (d.extras.isEmpty()) {
                extraBox.addView(hintText("未发现其他 power_supply / 厂商节点（可能受权限限制或机型结构不同）"));
            } else {
                for (Reader.Extra e : d.extras) extraBox.addView(extraRow(e.key, e.value));
            }
        }
    }

    private int tileTempColor(String text, float redAt, float amberAt) {
        if (text == null || text.equals("—")) return INK;
        try {
            float v = Float.parseFloat(text.replace("℃", "").replace(" ", "").trim());
            if (v >= redAt) return DANGER;
            if (v >= amberAt) return AMBER;
        } catch (Exception ignored) {
        }
        return INK;
    }

    private TextView hintText(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(MUTED);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        v.setLineSpacing(dp(2), 1f);
        v.setPadding(0, dp(4), 0, dp(4));
        return v;
    }

    private LinearLayout sensorRow(Reader.Sensor s) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(6), 0, dp(6));
        TextView name = new TextView(this);
        String label = (s.type == null || s.type.isEmpty() || "null".equals(s.type)) ? s.name : s.type;
        name.setText(label);
        name.setTextColor(0xFFC9D2DE);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView temp = new TextView(this);
        temp.setText(s.temp);
        temp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        temp.setTypeface(Typeface.DEFAULT_BOLD);
        temp.setTextColor(tileTempColor(s.temp, 45f, 40f));
        r.addView(temp);
        return r;
    }

    private LinearLayout extraRow(String key, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(5), 0, dp(5));
        TextView k = new TextView(this);
        k.setText(key);
        k.setTextColor(MUTED);
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        k.setSingleLine(true);
        k.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(k, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(INK);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(dp(8), 0, 0, 0);
        r.addView(v);
        return r;
    }

    private static final class TileInfo {
        String summary, normal, source;
        String[] bullets;
        TileInfo(String summary, String normal, String source, String... bullets) {
            this.summary = summary;
            this.normal = normal;
            this.source = source;
            this.bullets = bullets;
        }
    }

    private void showTileInfo(String label, String key, String value) {
        TileInfo info = tileInfo(key);
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadii(new float[]{dp(28), dp(28), dp(28), dp(28), 0, 0, 0, 0});
        root.setBackground(bg);
        root.setPadding(dp(22), dp(10), dp(22), dp(32));

        View handle = new View(this);
        GradientDrawable hb = new GradientDrawable();
        hb.setColor(0xFFE3E6EE);
        hb.setCornerRadius(dp(2));
        handle.setBackground(hb);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(12);
        root.addView(handle, hlp);

        LinearLayout hr = new LinearLayout(this);
        hr.setOrientation(LinearLayout.HORIZONTAL);
        hr.setGravity(Gravity.CENTER_VERTICAL);
        TextView tag = new TextView(this);
        tag.setText("指标说明");
        tag.setTextColor(0xFF6C5CE7);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tag.setTypeface(Typeface.DEFAULT_BOLD);
        hr.addView(tag, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(0xFFB8BDC9);
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        close.setPadding(dp(12), dp(2), dp(2), dp(2));
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dialog.dismiss(); }
        });
        hr.addView(close);
        root.addView(hr);

        TextView title = new TextView(this);
        title.setText(label);
        title.setTextColor(0xFF1B1F2A);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 25);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, dp(2), 0, dp(8));
        root.addView(title);

        TextView sum = new TextView(this);
        sum.setText(info.summary);
        sum.setTextColor(0xFF3A3F4B);
        sum.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        sum.setLineSpacing(dp(4), 1f);
        root.addView(sum);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(0xFFF4F2FB, 18, 0, 0));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(16);
        card.setLayoutParams(clp);
        TextView cvLabel = new TextView(this);
        cvLabel.setText("当前值");
        cvLabel.setTextColor(0xFF8A86A0);
        cvLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        card.addView(cvLabel);
        TextView cv = new TextView(this);
        cv.setText(value);
        cv.setTextColor("—".equals(value) ? 0xFF8A86A0 : 0xFF12A67E);
        cv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        cv.setTypeface(Typeface.DEFAULT_BOLD);
        cv.setPadding(0, dp(2), 0, dp(10));
        card.addView(cv);
        View div = new View(this);
        div.setBackgroundColor(0xFFE6E3F2);
        card.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        TextView nl = new TextView(this);
        nl.setText("参考 / 说明");
        nl.setTextColor(0xFF8A86A0);
        nl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        nl.setPadding(0, dp(10), 0, dp(2));
        card.addView(nl);
        TextView nv = new TextView(this);
        nv.setText(info.normal);
        nv.setTextColor(0xFF3A3F4B);
        nv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        nv.setLineSpacing(dp(2), 1f);
        card.addView(nv);
        root.addView(card);

        TextView sh = new TextView(this);
        sh.setText("详细说明");
        sh.setTextColor(0xFF6C5CE7);
        sh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        sh.setTypeface(Typeface.DEFAULT_BOLD);
        sh.setPadding(0, dp(18), 0, dp(4));
        root.addView(sh);
        for (int i = 0; i < info.bullets.length; i++) {
            LinearLayout br = new LinearLayout(this);
            br.setOrientation(LinearLayout.HORIZONTAL);
            br.setPadding(0, dp(4), 0, dp(4));
            TextView dot = new TextView(this);
            dot.setText("•");
            dot.setTextColor(0xFF6C5CE7);
            dot.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            dot.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.rightMargin = dp(8);
            dot.setLayoutParams(dlp);
            br.addView(dot);
            TextView bt = new TextView(this);
            bt.setText(info.bullets[i]);
            bt.setTextColor(0xFF3A3F4B);
            bt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            bt.setLineSpacing(dp(3), 1f);
            br.addView(bt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            root.addView(br);
        }

        TextView sh2 = new TextView(this);
        sh2.setText("数据来源");
        sh2.setTextColor(0xFF6C5CE7);
        sh2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        sh2.setTypeface(Typeface.DEFAULT_BOLD);
        sh2.setPadding(0, dp(16), 0, dp(6));
        root.addView(sh2);
        TextView src = new TextView(this);
        src.setText(info.source);
        src.setTextColor(0xFF5A6070);
        src.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        src.setTypeface(Typeface.MONOSPACE);
        src.setBackground(rounded(0xFFF4F5F8, 10, 0, 0));
        src.setPadding(dp(10), dp(8), dp(10), dp(8));
        src.setLineSpacing(dp(2), 1f);
        root.addView(src);

        TextView ok = new TextView(this);
        ok.setText("知道了");
        ok.setGravity(Gravity.CENTER);
        ok.setTextColor(0xFFFFFFFF);
        ok.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        ok.setTypeface(Typeface.DEFAULT_BOLD);
        ok.setBackground(rounded(0xFF1B1F2A, 16, 0, 0));
        ok.setPadding(0, dp(14), 0, dp(14));
        LinearLayout.LayoutParams okp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        okp.topMargin = dp(20);
        ok.setLayoutParams(okp);
        ok.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dialog.dismiss(); }
        });
        root.addView(ok);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.TRANSPARENT);
        sv.setFillViewport(false);
        sv.addView(root);
        dialog.setContentView(sv);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.gravity = Gravity.BOTTOM;
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.dimAmount = 0.55f;
            w.setAttributes(lp);
            w.setWindowAnimations(android.R.style.Animation_Dialog);
            w.setNavigationBarColor(0xFFFFFFFF);
        }
        dialog.show();
    }

    private TileInfo tileInfo(String key) {
        String api = "BatteryManager（系统 API）";
        if ("level".equals(key)) {
            return new TileInfo("当前电量百分比，来自系统电源框架或 power_supply/capacity。",
                    "范围 0～100%；满电判定因厂商而异",
                    "BatteryManager EXTRA_LEVEL / sysfs power_supply/*/capacity",
                    "系统 API 与 sysfs 的电量通常一致，个别机型会有 1～2% 的取整差异。",
                    "双电芯机型可能显示合并电量，百分比不受影响。",
                    "充电时电量持续上升；长时间卡在同一数值可能是系统限充/电池保护。");
        }
        if ("status".equals(key)) {
            return new TileInfo("电池当前的充放电状态。",
                    "充电中 / 放电中 / 已充满 / 未充电",
                    "BatteryManager EXTRA_STATUS / sysfs power_supply/*/status",
                    "Charging = 充电中；Discharging = 放电中；Full = 已充满；Not charging = 未充电。",
                    "插着充电器但显示“未充电”通常是系统限充、温度保护或充电器功率不足。",
                    "不同厂商的状态文案可能不同，这里统一译为中文。");
        }
        if ("plug".equals(key)) {
            return new TileInfo("当前接入的充电器类型。",
                    "AC 充电器 / USB / 无线充电 / 底座 / 未插电",
                    "BatteryManager EXTRA_PLUGGED",
                    "该字段只看“是否插入电源”，不区分快充协议和功率。",
                    "想了解充电器能力可查看“其他已识别节点”里的 current_max、voltage_max 等。");
        }
        if ("temp".equals(key)) {
            return new TileInfo("电池温度，通常来自电池 NTC 传感器。",
                    "正常充电约 25～35℃",
                    "BatteryManager EXTRA_TEMPERATURE（0.1℃）/ sysfs power_supply/*/temp",
                    "系统 API 与 sysfs 的温度一般一致；本应用把 0.1℃ 换算为 ℃。",
                    "≥40℃ 多数机型开始降流，≥45℃ 明显限制充电，≥50℃ 可能停止充电；具体阈值因厂商而异。",
                    "温度是真实传感器读数，本应用只读、不修改。");
        }
        if ("volt".equals(key)) {
            return new TileInfo("电池端电压。",
                    "常见单芯约 3.0～4.5V",
                    "BatteryManager EXTRA_VOLTAGE（mV）/ sysfs power_supply/*/voltage_now（µV）",
                    "充电末段接近 4.4～4.5V 后会进入恒压（CV）阶段并逐步降流。",
                    "双电芯机型的节点可能按单芯或总压显示，数值会与“单芯电压”不同。",
                    "电压随电量和负载波动，属于正常现象。");
        }
        if ("cur".equals(key)) {
            return new TileInfo("电池电流绝对值（充电/放电方向由功率正负体现）。",
                    "慢充约 0.5～3A，快充可达 8～15A",
                    "sysfs power_supply/*/current_now（µA，充电时通常为负）",
                    "power_supply 标准单位是 µA，少数厂商自定义节点单位不同，应用已按标准单位换算。",
                    "充电时 current_now 通常为负值，放电为正；部分厂商方向相反，因此功率符号可能相反。",
                    "需要更完整的电流信息时，可使用 Shizuku 或 Root 通道。");
        }
        if ("power".equals(key)) {
            return new TileInfo("电池端功率 = 电池电压 × 电池电流，反映真正进入或流出电池的功率。",
                    "充电为正，放电为负",
                    "由 voltage_now 与 current_now 计算（-current × voltage）",
                    "电池端功率不等于充电器标称功率：充电器端还要扣系统负载与转换损耗。",
                    "若机型电流方向相反，功率的正负号也会相反，属于驱动差异。",
                    "高功率充电时发热更明显，请结合电池温度一起看。");
        }
        if ("health".equals(key)) {
            return new TileInfo("电池健康状态，由系统或电量计给出。",
                    "Good 为正常；其他为异常提示",
                    api + " EXTRA_HEALTH / sysfs battery/health",
                    "常见值：Good（正常）、Overheat（过热）、Over voltage（过压）、Cold（过冷）、Dead（损坏）。",
                    "部分机型只会给出 Good 或 Unknown，不提供更细的健康度。",
                    "电池实际健康度还可结合“满充容量 / 设计容量”粗略估算。");
        }
        if ("full".equals(key)) {
            return new TileInfo("当前电池实际可充入的满充容量。",
                    "随电池老化逐渐下降",
                    "sysfs charge_full（µAh）/ BatteryManager EXTRA_CHARGE_COUNTER",
                    "双电芯机型可能按单芯或多芯合计显示，厂商统计口径不同。",
                    "数值下降不一定代表故障，建议结合循环次数一起判断。",
                    "若机型未提供该节点，会显示“—”。");
        }
        if ("design".equals(key)) {
            return new TileInfo("出厂设计容量，即电池的标称容量。",
                    "厂商标称值",
                    "sysfs charge_full_design（µAh）",
                    "“满充容量 ÷ 设计容量”可粗略估算容量保持率。",
                    "不同机型/双电芯的标称与统计口径不同，仅供参考。",
                    "若机型未提供该节点，会显示“—”。");
        }
        if ("cycle".equals(key)) {
            return new TileInfo("电池循环次数（完整充放电次数）。",
                    "越少越新；常见电池设计寿命约 500～1000 次",
                    "sysfs cycle_count / 部分机型由系统服务统计",
                    "并不是所有机型都开放 cycle_count，未提供时显示“—”。",
                    "循环次数多、容量下降属于正常老化。");
        }
        if ("tech".equals(key)) {
            return new TileInfo("电池类型/技术。",
                    "常见为 Li-ion、Li-poly",
                    api + " EXTRA_TECHNOLOGY / sysfs battery/technology",
                    "不同厂商写法略有不同（Li-ion、Li-poly、Li-ion Polymer 等）。",
                    "该字段不影响充电策略，仅作信息展示。");
        }
        if ("adapter".equals(key)) {
            return new TileInfo("系统识别到的适配器功率（厂商扩展节点）。",
                    "0 W = 未识别 / 未插电 / 未走快充协议",
                    "vivo/iQOO：/sys/class/cms_class/adapter_power；其他机型通常无此节点",
                    "其他厂商的充电器能力可查看“其他已识别节点”里的 current_max、voltage_max、input_current_limit。",
                    "适配器标称功率是充电器端峰值，实际电池端功率会更低。",
                    "普通机型没有该节点时会显示“—”，这是正常现象。");
        }
        if ("fastcur".equals(key)) {
            return new TileInfo("快充通路当前电流（厂商扩展节点）。",
                    "随协议和充电阶段变化",
                    "vivo/iQOO：/sys/class/cms_class/fastchg_current_now（mA）",
                    "它反映快充链路电流，不等同于电池端电流。",
                    "其他厂商私有节点名不同，可能不在本应用已适配的列表中。");
        }
        if ("ibus".equals(key)) {
            return new TileInfo("充电总线电流（厂商扩展节点）。",
                    "通常与充电器输出电流相关",
                    "vivo/iQOO：/sys/class/cms_class/ibus（mA）",
                    "其他机型可能没有该节点，未提供时显示“—”。");
        }
        if ("speed".equals(key)) {
            return new TileInfo("系统当前的充电速度档位（厂商扩展节点）。",
                    "0 或默认 = 系统自动策略",
                    "vivo/iQOO：/sys/class/cms_class/charging_speed",
                    "由系统根据电量、温度、场景自动调整。",
                    "其他机型通常没有此节点，未提供时显示“—”。");
        }
        if ("ic".equals(key)) {
            return new TileInfo("充电芯片（充电 IC）温度（厂商扩展节点）。",
                    "建议低于 45℃",
                    "vivo/iQOO：/sys/class/cms_class/chg_ic_temp（0.1℃）",
                    "充电 IC 过热会触发系统降流甚至停充，属于硬件/系统保护。",
                    "其他机型可查看 thermal_zone 中名称含 charger/chg 的传感器。",
                    "约 48℃ 时卡片会变红提醒，此时建议降低充电功率或加强散热。");
        }
        if ("board".equals(key)) {
            return new TileInfo("主板温度（厂商扩展节点）。",
                    "建议低于 45℃",
                    "vivo/iQOO：/sys/class/cms_class/primary_board_temp（0.1℃）",
                    "主板过热时系统温控会限制 CPU 与充电功率。",
                    "其他机型可在 thermal_zone 中找到对应的 board/skin 传感器。");
        }
        if ("btb".equals(key)) {
            return new TileInfo("电池 BTB 连接器温度（厂商扩展节点）。",
                    "建议低于 45℃",
                    "vivo/iQOO：/sys/class/cms_class/bat_btb_temp（0.1℃）",
                    "连接器发热大时可能触发限流。",
                    "明显偏高时建议停止快充并检查接口。",
                    "其他机型可能没有该节点。");
        }
        if ("usb".equals(key)) {
            return new TileInfo("USB 接口温度（厂商扩展节点）。",
                    "通常接近室温",
                    "vivo/iQOO：/sys/class/cms_class/usb_conn_temp（0.1℃）",
                    "接口接触不良或发热异常时系统会降流保护。",
                    "其他机型可查看 thermal_zone 中名称含 usb 的传感器。");
        }
        if ("fcc".equals(key)) {
            return new TileInfo("快充电流上限 fchg_fcc_ma（厂商扩展节点，本应用只读）。",
                    "0 = 不额外限制；正数 = 当前软件上限（mA）",
                    "vivo/iQOO：/sys/class/vfcs_class/fchg_fcc_ma",
                    "该节点是“上限”而非实际电流：实际电流还受温度表、CV 阶段、适配器与场景限制。",
                    "普通机型/AOSP 通常没有这个节点；可参考 power_supply 的 current_max、input_current_limit。",
                    "本应用不修改任何充电节点；如需温控解除/限流控制，请使用同系列的“充电温控”应用。");
        }
        if ("htccc".equals(key)) {
            return new TileInfo("高温充电限流开关 htccc_enable（厂商扩展节点，本应用只读）。",
                    "1 = 默认开启；0 = 放宽高温限流",
                    "vivo/iQOO：/sys/class/cms_class/htccc_enable",
                    "1 表示高温时会更早降流；0 表示放宽高温限流（实测约 +3℃）。",
                    "普通机型通常没有该节点，会显示“—”。",
                    "本应用只读不写，不会改变该开关。");
        }
        return new TileInfo("", "", "");
    }
}
