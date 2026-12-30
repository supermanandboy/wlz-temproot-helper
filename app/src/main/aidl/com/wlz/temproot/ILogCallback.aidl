package com.wlz.temproot;

interface ILogCallback {
    void onLine(String line);
    void onFinished(int code);
}
