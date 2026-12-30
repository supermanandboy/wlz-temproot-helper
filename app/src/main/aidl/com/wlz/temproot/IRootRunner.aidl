package com.wlz.temproot;

import com.wlz.temproot.ILogCallback;

interface IRootRunner {
    int shellUid();
    int run(String script, ILogCallback cb);
    void stop();
}
