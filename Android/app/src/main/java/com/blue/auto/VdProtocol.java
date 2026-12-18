package com.blue.auto;

/** 虚拟屏用户服务的 Binder 协议（手写，不依赖 AIDL 编译工具）。 */
final class VdProtocol {
    static final String DESCRIPTOR = "com.blue.auto.IVirtualDisplayService";

    static final int TRANSACTION_ensureDisplay = 1;
    static final int TRANSACTION_launchGame = 2;
    static final int TRANSACTION_grabFrame = 3;
    static final int TRANSACTION_readFrameChunk = 4;
    static final int TRANSACTION_tap = 5;
    static final int TRANSACTION_swipe = 6;
    static final int TRANSACTION_longPressDrag = 7;
    static final int TRANSACTION_back = 8;
    static final int TRANSACTION_releaseDisplay = 9;
    static final int TRANSACTION_screenOff = 10;
    static final int TRANSACTION_screenOn = 11;
    /** Shizuku 保留的用户服务销毁事务号。 */
    static final int TRANSACTION_destroy = 16777114;

    private VdProtocol() {}
}
