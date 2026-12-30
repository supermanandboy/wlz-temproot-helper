package com.wlz.temproot;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import rikka.shizuku.Shizuku;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Timer;
import java.util.TimerTask;

public class MainActivity extends Activity {
    private static final int REQ_SHIZUKU = 1001;
    private static final String PKG = "/sdcard/KernelSU";
    private static final String SETUP_SH = PKG + "/setup.sh";
    private static final String VERIFY_SH = PKG + "/verify.sh";

    private static final int N = 8;
    private static final String[] STAGES = {
            "1/8  环境与一键包完整性校验",
            "2/8  部署提权载荷至 /data/local/tmp",
            "3/8  内核提权 CVE-2026-43499 (GhostLock)",
            "4/8  清除华为 STP root 检测",
            "5/8  加载 KernelSU 内核模块 (load_ko)",
            "6/8  安装用户态与 Zygisk / LSPosed 模块",
            "7/8  UAPI 配对与安全守卫 (guard)",
            "8/8  软重启与最终验证 (verify.sh)"
    };
    private static final long[] STAGE_TIMEOUT_MS = {
            60000, 60000, 180000, 60000, 120000, 300000, 120000, 180000
    };

    private static final int BG = Color.parseColor("#0F1218");
    private static final int CARD = Color.parseColor("#18202B");
    private static final int FG = Color.parseColor("#E6EDF3");
    private static final int MUTED = Color.parseColor("#8B949E");
    private static final int ACCENT = Color.parseColor("#4FC3F7");
    private static final int OK = Color.parseColor("#3FB950");
    private static final int WARN = Color.parseColor("#D29922");
    private static final int ERR = Color.parseColor("#F85149");

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);

    private IRootRunner runner;
    private boolean running;
    private boolean failed;
    private int stage = -1;
    private final int[] progress = new int[N];
    private long stageStartMs;
    private long setupDoneMs;
    private boolean verifyStarted;
    private final StringBuilder log = new StringBuilder();
    private Timer watchdog;

    private TextView shizukuState, kernelState, progressText, timingText, stageHeader;
    private TextView[] stageViews;
    private TextView logView;
    private ScrollView logScroll;
    private Button btnAuth, btnStart, btnVerify, btnStop, btnCopy;
    private ProgressBar bar;

    private final Shizuku.OnBinderReceivedListener binderReceived = () -> {
        android.util.Log.d("WLZAPP", "binderReceived");
        ui.post(this::bindUserService);
    };
    private final Shizuku.OnBinderDeadListener binderDead = () -> ui.post(() -> {
        android.util.Log.d("WLZAPP", "binderDead");
        runner = null;
        refreshShizukuState();
    });
    private final Shizuku.OnRequestPermissionResultListener permResult = (req, grant) -> {
        if (req == REQ_SHIZUKU) {
            ui.post(() -> {
                if (grant == PackageManager.PERMISSION_GRANTED) {
                    toast("Shizuku 授权成功");
                    bindUserService();
                } else {
                    toast("Shizuku 授权被拒绝");
                    refreshShizukuState();
                }
            });
        }
    };

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            runner = IRootRunner.Stub.asInterface(service);
            refreshShizukuState();
            refreshKernelState();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            runner = null;
            refreshShizukuState();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        android.util.Log.d("WLZAPP", "onCreate start");
        buildUi();
        android.util.Log.d("WLZAPP", "buildUi done");
        Shizuku.addBinderReceivedListenerSticky(binderReceived);
        android.util.Log.d("WLZAPP", "addBinderReceivedListenerSticky done");
        Shizuku.addBinderDeadListener(binderDead);
        Shizuku.addRequestPermissionResultListener(permResult);
        bindUserService();
        android.util.Log.d("WLZAPP", "onCreate done");
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(binderReceived);
        Shizuku.removeBinderDeadListener(binderDead);
        Shizuku.removeRequestPermissionResultListener(permResult);
        if (runner != null) {
            try { getApplicationContext().unbindService(conn); } catch (Exception ignored) {}
        }
        if (watchdog != null) watchdog.cancel();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- UI

    private static float dp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundColor(CARD);
        l.setPadding((int) dp(this, 14), (int) dp(this, 12), (int) dp(this, 14), (int) dp(this, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = (int) dp(this, 10);
        l.setLayoutParams(lp);
        return l;
    }

    private TextView label(String text, int color, float size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button button(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(color);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setPadding((int) dp(this, 8), (int) dp(this, 8), (int) dp(this, 8), (int) dp(this, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = (int) dp(this, 6);
        b.setLayoutParams(lp);
        return b;
    }

    private void buildUi() {
        ScrollView root = new ScrollView(this);
        root.setBackgroundColor(BG);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) dp(this, 14), (int) dp(this, 18), (int) dp(this, 14), (int) dp(this, 24));
        root.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        col.addView(label("WLZ-AN00 临时 Root 助手", FG, 20, true));
        TextView sub = label("CVE-2026-43499 · KernelSU v3.3.2 · 可审计一键部署", MUTED, 12, false);
        sub.setPadding(0, (int) dp(this, 2), 0, (int) dp(this, 12));
        col.addView(sub);

        // status card
        LinearLayout st = card();
        st.addView(label("运行状态", ACCENT, 13, true));
        shizukuState = label("Shizuku: 检测中…", MUTED, 13, false);
        shizukuState.setPadding(0, (int) dp(this, 6), 0, 0);
        st.addView(shizukuState);
        kernelState = label("KernelSU: 检测中…", MUTED, 13, false);
        kernelState.setPadding(0, (int) dp(this, 4), 0, 0);
        st.addView(kernelState);
        LinearLayout authRow = new LinearLayout(this);
        authRow.setOrientation(LinearLayout.HORIZONTAL);
        authRow.setGravity(Gravity.END);
        authRow.setPadding(0, (int) dp(this, 8), 0, 0);
        btnAuth = button("授权 / 重连 Shizuku", Color.parseColor("#274C77"));
        btnAuth.setOnClickListener(v -> requestShizuku());
        authRow.addView(btnAuth);
        st.addView(authRow);
        col.addView(st);

        // progress card
        LinearLayout pc = card();
        stageHeader = label("等待开始", FG, 15, true);
        pc.addView(stageHeader);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) dp(this, 10));
        bp.topMargin = (int) dp(this, 10);
        bar.setLayoutParams(bp);
        pc.addView(bar);
        progressText = label("总进度 0%", ACCENT, 12, true);
        progressText.setPadding(0, (int) dp(this, 6), 0, 0);
        pc.addView(progressText);
        timingText = label("当前步骤已等待 0s", MUTED, 12, false);
        timingText.setPadding(0, (int) dp(this, 2), 0, 0);
        pc.addView(timingText);
        col.addView(pc);

        // stage list
        LinearLayout sl = card();
        sl.addView(label("执行阶段", ACCENT, 13, true));
        stageViews = new TextView[N];
        for (int i = 0; i < N; i++) {
            stageViews[i] = label("○  " + STAGES[i], MUTED, 12.5f, false);
            stageViews[i].setPadding(0, (int) dp(this, 6), 0, 0);
            sl.addView(stageViews[i]);
        }
        col.addView(sl);

        // buttons
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, 0, 0, (int) dp(this, 10));
        btnStart = button("开始提权", Color.parseColor("#1F7A4C"));
        btnStart.setOnClickListener(v -> startSetup());
        btnVerify = button("仅验证", Color.parseColor("#274C77"));
        btnVerify.setOnClickListener(v -> runVerify());
        btnStop = button("停止", Color.parseColor("#8B3A3A"));
        btnStop.setOnClickListener(v -> stopRun());
        btnCopy = button("复制日志", Color.parseColor("#3A4352"));
        btnCopy.setOnClickListener(v -> copyLog());
        btns.addView(btnStart);
        btns.addView(btnVerify);
        col.addView(btns);
        LinearLayout btns2 = new LinearLayout(this);
        btns2.setOrientation(LinearLayout.HORIZONTAL);
        btnStop.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        btnCopy.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        btns2.addView(btnStop);
        btns2.addView(btnCopy);
        col.addView(btns2);

        // log card
        LinearLayout lc = card();
        lc.addView(label("实时输出", ACCENT, 13, true));
        logView = new TextView(this);
        logView.setTextColor(Color.parseColor("#C9D1D9"));
        logView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setBackgroundColor(Color.parseColor("#0B0E13"));
        logView.setPadding((int) dp(this, 8), (int) dp(this, 8), (int) dp(this, 8), (int) dp(this, 8));
        logView.setTextIsSelectable(true);
        logScroll = new ScrollView(this);
        logScroll.setBackgroundColor(Color.parseColor("#0B0E13"));
        logScroll.addView(logView, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) dp(this, 240)));
        lc.addView(logScroll);
        col.addView(lc);

        // guide card
        LinearLayout gc = card();
        gc.addView(label("使用说明", ACCENT, 13, true));
        gc.addView(label(
                "1. 先用 Shizuku App 启动服务（USB 调试授权，或无线调试配对；本系统无无线调试时用 USB 调试启动一次）。\n"
                        + "2. 点「授权 / 重连 Shizuku」允许本 App。\n"
                        + "3. 点「开始提权」，实时观察每个阶段与卡点。\n"
                        + "4. 完成后 KernelSU v3.3.2 管理器即可使用。\n"
                        + "5. 手机完全断电重启后需重新插 USB 启动 Shizuku 并再点一次开始。\n"
                        + "注意：提权会短暂修改内核内存态，有概率自动重启；请勿用于不可逆系统修改。",
                MUTED, 11.5f, false));
        col.addView(gc);
    }

    // ----------------------------------------------------------- Shizuku

    private void refreshShizukuState() {
        android.util.Log.d("WLZAPP", "refreshShizukuState begin");
        boolean alive = Shizuku.pingBinder();
        android.util.Log.d("WLZAPP", "pingBinder=" + alive);
        boolean granted = alive && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        String uid = "?";
        if (runner != null) {
            try { uid = String.valueOf(runner.shellUid()); } catch (RemoteException ignored) {}
        }
        String txt = !alive
                ? "Shizuku: 未运行（请先打开 Shizuku App 启动服务）"
                : (!granted
                    ? "Shizuku: 已运行，待本 App 授权"
                    : "Shizuku: 已授权 · 执行 UID = " + uid + (runner != null ? " (shell)" : " (连接中)"));
        shizukuState.setText(txt);
        shizukuState.setTextColor(!alive ? ERR : (granted && runner != null ? OK : WARN));
    }

    private void refreshKernelState() {
        if (runner == null) {
            kernelState.setText("KernelSU: 未检测（Shizuku 未连接）");
            kernelState.setTextColor(MUTED);
            return;
        }
        String cmd = "echo SU=$(/data/adb/su -c id 2>/dev/null | head -1); "
                + "echo UAPI=$(/data/adb/ksu/bin/ksud --self-check 2>/dev/null | grep -o 'uapi_version=[0-9]*' | head -1)";
        try {
            runner.run(cmd, new ILogCallback.Stub() {
                @Override public void onLine(String line) {
                    ui.post(() -> {
                        if (line.startsWith("SU=uid=0")) {
                            kernelState.setText("KernelSU: 已就绪 · uid=0(root)");
                            kernelState.setTextColor(OK);
                        } else if (line.startsWith("SU=")) {
                            kernelState.setText("KernelSU: 未加载（需点「开始提权」）");
                            kernelState.setTextColor(MUTED);
                        }
                    });
                }
                @Override public void onFinished(int code) {}
            });
        } catch (RemoteException e) {
            kernelState.setText("KernelSU: 检测失败");
            kernelState.setTextColor(ERR);
        }
    }

    private void bindUserService() {
        android.util.Log.d("WLZAPP", "bindUserService begin");
        if (!Shizuku.pingBinder()) {
            android.util.Log.d("WLZAPP", "bindUserService: pingBinder false");
            refreshShizukuState();
            return;
        }
        int perm = Shizuku.checkSelfPermission();
        android.util.Log.d("WLZAPP", "checkSelfPermission=" + perm);
        if (perm != PackageManager.PERMISSION_GRANTED) {
            refreshShizukuState();
            return;
        }
        try {
            if (runner != null) {
                try { getApplicationContext().unbindService(conn); } catch (Exception ignored) {}
                runner = null;
            }
            Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                    new ComponentName(this, RootShellService.class))
                    .daemon(false)
                    .processNameSuffix("shell")
                    .version(1);
            Shizuku.bindUserService(args, conn);
        } catch (Throwable e) {
            toast("绑定 Shizuku UserService 失败: " + e.getMessage());
            refreshShizukuState();
        }
    }

    private void requestShizuku() {
        if (!Shizuku.pingBinder()) {
            toast("Shizuku 未运行：请先打开 Shizuku App 启动服务");
            return;
        }
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            toast("已授权，重新连接中…");
            bindUserService();
            return;
        }
        Shizuku.requestPermission(REQ_SHIZUKU);
    }

    private boolean ready() {
        if (!Shizuku.pingBinder()) {
            toast("Shizuku 未运行，请先打开 Shizuku App");
            return false;
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            toast("请先点「授权 / 重连 Shizuku」");
            return false;
        }
        if (runner == null) {
            toast("Shell 通道尚未连接，稍等或点「授权 / 重连 Shizuku」");
            return false;
        }
        return true;
    }

    // ------------------------------------------------------------- runner

    private void appendLog(String line) {
        log.append(line).append('\n');
        if (log.length() > 120000) {
            log.delete(0, log.length() - 90000);
        }
        logView.setText(log.toString());
        logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void note(String s) {
        appendLog("[" + clock.format(new Date()) + "] " + s);
    }

    private void setStageView(int i, String icon, int color) {
        if (i < 0 || i >= N) return;
        stageViews[i].setText(icon + "  " + STAGES[i]);
        stageViews[i].setTextColor(color);
    }

    private void enterStage(int s) {
        if (s < 0 || s >= N) return;
        if (stage >= 0 && stage < s) {
            for (int i = stage; i < s; i++) {
                if (progress[i] < 100) {
                    progress[i] = 100;
                    setStageView(i, "✓", OK);
                }
            }
        }
        stage = s;
        stageStartMs = System.currentTimeMillis();
        stageHeader.setText(STAGES[s]);
        stageHeader.setTextColor(ACCENT);
        setStageView(s, "◉", ACCENT);
        updateProgress();
    }

    private void completeStage(int s) {
        if (s < 0 || s >= N) return;
        progress[s] = 100;
        setStageView(s, "✓", OK);
        updateProgress();
    }

    private void setStagePct(int s, int pct) {
        if (s < 0 || s >= N) return;
        progress[s] = Math.max(progress[s], Math.min(100, pct));
        if (stage == s) updateProgress();
    }

    private void updateProgress() {
        int sum = 0;
        for (int v : progress) sum += v;
        int pct = sum / N;
        bar.setProgress(pct);
        progressText.setText("总进度 " + pct + "%");
    }

    private void markFail(String where) {
        failed = true;
        running = false;
        stageHeader.setText("失败 / 卡在：" + where);
        stageHeader.setTextColor(ERR);
        if (stage >= 0) setStageView(stage, "✗", ERR);
        btnStart.setEnabled(true);
        btnVerify.setEnabled(true);
        btnStop.setEnabled(false);
        note("[APP] 检测到失败标记：" + where);
    }

    private final ILogCallback.Stub mainCb = new ILogCallback.Stub() {
        @Override public void onLine(String line) {
            ui.post(() -> handleLine(line));
        }
        @Override public void onFinished(int code) {
            ui.post(() -> {
                note("[APP] 进程结束 code=" + code);
                if (!failed && code == 0 && stage == 7 && !verifyStarted) {
                    setupDoneMs = System.currentTimeMillis();
                }
                if (!running) {
                    btnStart.setEnabled(true);
                    btnVerify.setEnabled(true);
                    btnStop.setEnabled(false);
                }
            });
        }
    };

    private void handleLine(String line) {
        if (line == null) return;
        appendLog(line);
        if (!running) return;

        if (line.contains("package integrity: OK")) {
            completeStage(0);
            enterStage(1);
        } else if (line.contains("--- [1] staging")) {
            enterStage(1);
            setStagePct(1, 30);
        } else if (line.contains("--- [2] temporary root")) {
            enterStage(2);
            setStagePct(2, 10);
        } else if (line.contains("running cve_gate exploit")) {
            enterStage(2);
            setStagePct(2, 25);
            note("[APP] exploit 运行中，通常 15~60 秒无输出属正常，请耐心等待");
        } else if (line.contains("slide-kaslr-ok")) {
            setStagePct(2, 55);
        } else if (line.contains("pipe-physrw-summary") || line.contains("done=1 root=1")) {
            setStagePct(2, 75);
        } else if (line.contains("exploit completed")) {
            completeStage(2);
            setStagePct(3, 50);
        } else if (line.contains("checkroot_ref cleared")) {
            completeStage(3);
            enterStage(4);
            setStagePct(4, 30);
        } else if (line.contains("slide=0x")) {
            setStagePct(4, 50);
        } else if (line.contains("loading kernel module via hu")) {
            setStagePct(4, 70);
        } else if (line.contains("module loaded OK")) {
            completeStage(4);
            enterStage(5);
            setStagePct(5, 20);
        } else if (line.contains("--- [3] installing userspace")) {
            enterStage(5);
            setStagePct(5, 40);
        } else if (line.contains("ROOT_SETUP_OK")) {
            setStagePct(5, 85);
        } else if (line.contains("uapi pairing: kernel module uapi_version=7")) {
            completeStage(5);
            enterStage(6);
            setStagePct(6, 30);
        } else if (line.contains("guard[post] ok") || line.contains("guard[pre] ok")) {
            setStagePct(6, 80);
        } else if (line.contains("SETUP_DONE") || line.contains("soft reboot requested")) {
            completeStage(6);
            enterStage(7);
            setupDoneMs = System.currentTimeMillis();
            note("[APP] 安装完成，正在等待软重启稳定后自动运行 verify.sh …");
        } else if (line.contains("SETUP_FAIL") || line.contains("FATAL:")) {
            markFail(extractStageName());
        } else if (line.contains("VERIFY_OK")) {
            for (int i = 0; i < N; i++) completeStage(i);
            stageHeader.setText("全部完成 · VERIFY_OK（KernelSU 可用）");
            stageHeader.setTextColor(OK);
            running = false;
            btnStart.setEnabled(true);
            btnVerify.setEnabled(true);
            btnStop.setEnabled(false);
            note("[APP] 验证通过：KernelSU + ZygiskNext + LSPosed 全部就绪");
        } else if (line.contains("VERIFY_FAILED") || line.startsWith("FAIL:")) {
            markFail("验证失败：" + line.trim());
        }
    }

    private String extractStageName() {
        return stage >= 0 ? STAGES[stage] : "未知阶段";
    }

    private void startSetup() {
        if (!ready() || running) return;
        failed = false;
        running = true;
        verifyStarted = false;
        setupDoneMs = 0;
        stage = -1;
        for (int i = 0; i < N; i++) {
            progress[i] = 0;
            setStageView(i, "○", MUTED);
        }
        log.setLength(0);
        logView.setText("");
        btnStart.setEnabled(false);
        btnVerify.setEnabled(false);
        btnStop.setEnabled(true);
        enterStage(0);
        note("[APP] 开始部署：Shizuku shell -> " + SETUP_SH);
        String script = "cd " + PKG + " 2>/dev/null || exit 90; "
                + "echo '=== [APP] 开始 KernelSU 一键部署 ==='; "
                + "sh " + SETUP_SH + " 2>&1; "
                + "_rc=$?; echo \"SETUP_EXIT=$_rc\"; exit $_rc";
        try {
            runner.run(script, mainCb);
        } catch (RemoteException e) {
            markFail("启动脚本失败: " + e.getMessage());
        }
        startWatchdog();
    }

    private void runVerify() {
        if (!ready() || running) return;
        failed = false;
        running = true;
        verifyStarted = true;
        stage = 6;
        enterStage(7);
        note("[APP] 仅运行验证：" + VERIFY_SH);
        try {
            runner.run("sh " + VERIFY_SH + " 2>&1; echo \"VERIFY_EXIT=$?\"", mainCb);
        } catch (RemoteException e) {
            markFail("启动 verify.sh 失败: " + e.getMessage());
        }
        startWatchdog();
    }

    private void stopRun() {
        if (runner != null) {
            try { runner.stop(); } catch (RemoteException ignored) {}
        }
        running = false;
        btnStart.setEnabled(true);
        btnVerify.setEnabled(true);
        btnStop.setEnabled(false);
        note("[APP] 用户请求停止");
        if (watchdog != null) { watchdog.cancel(); watchdog = null; }
    }

    private void startWatchdog() {
        if (watchdog != null) watchdog.cancel();
        watchdog = new Timer("wlz-watchdog", true);
        watchdog.scheduleAtFixedRate(new TimerTask() {
            @Override public void run() {
                ui.post(() -> {
                    if (!running) return;
                    long elapsed = System.currentTimeMillis() - stageStartMs;
                    String hint = "";
                    if (stage >= 0 && elapsed > STAGE_TIMEOUT_MS[stage]) {
                        hint = "  ⚠ 耗时偏长，可能卡在此步骤";
                        timingText.setTextColor(WARN);
                    } else {
                        timingText.setTextColor(MUTED);
                    }
                    timingText.setText("当前步骤已等待 " + (elapsed / 1000) + "s" + hint);
                    if (setupDoneMs > 0 && !verifyStarted
                            && System.currentTimeMillis() - setupDoneMs > 18000) {
                        verifyStarted = true;
                        note("[APP] 软重启等待超时，主动执行 verify.sh");
                        try {
                            runner.run("sh " + VERIFY_SH + " 2>&1; echo \"VERIFY_EXIT=$?\"", mainCb);
                        } catch (RemoteException e) {
                            note("[APP] verify 启动失败: " + e.getMessage());
                        }
                    }
                });
            }
        }, 1000, 1000);
    }

    private void copyLog() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && !TextUtils.isEmpty(log)) {
            cm.setPrimaryClip(ClipData.newPlainText("WLZ root log", log.toString()));
            toast("日志已复制");
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
