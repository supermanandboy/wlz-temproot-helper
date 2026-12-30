package com.wlz.temproot;

import android.os.RemoteException;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Shizuku UserService: instantiated by Shizuku's ServiceStarter inside the shell
 * uid process and cast directly to IBinder, so it must extend IRootRunner.Stub
 * (which extends android.os.Binder) rather than android.app.Service.
 */
public class RootShellService extends IRootRunner.Stub {
    private static final String TAG = "WLZRootShell";
    private final AtomicReference<Process> current = new AtomicReference<>();

    private void emit(ILogCallback cb, String line) {
        if (cb == null) return;
        try {
            cb.onLine(line);
        } catch (RemoteException ignored) {
        }
    }

    private void done(ILogCallback cb, int code) {
        if (cb == null) return;
        try {
            cb.onFinished(code);
        } catch (RemoteException ignored) {
        }
    }

    @Override
    public int shellUid() {
        return android.os.Process.myUid();
    }

    @Override
    public int run(String script, ILogCallback cb) {
        Process prev = current.getAndSet(null);
        if (prev != null && prev.isAlive()) {
            prev.destroy();
        }
        Thread t = new Thread(() -> {
            int code = -1;
            try {
                ProcessBuilder pb = new ProcessBuilder("/system/bin/sh", "-c", script);
                pb.redirectErrorStream(true);
                pb.directory(new java.io.File("/data/local/tmp"));
                Process p = pb.start();
                current.set(p);
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        emit(cb, line);
                    }
                }
                code = p.waitFor();
            } catch (Throwable e) {
                emit(cb, "[service] exception: " + e);
                Log.e(TAG, "run failed", e);
            } finally {
                current.set(null);
                done(cb, code);
            }
        }, "wlz-shell-runner");
        t.setDaemon(true);
        t.start();
        return 0;
    }

    @Override
    public void stop() {
        Process p = current.getAndSet(null);
        if (p != null && p.isAlive()) {
            p.destroy();
        }
    }
}
