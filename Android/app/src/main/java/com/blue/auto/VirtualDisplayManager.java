package com.blue.auto;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

import java.io.File;
import java.io.FileOutputStream;

import rikka.shizuku.Shizuku;

/** App 侧的虚拟屏控制：绑定 Shizuku 用户服务，并提供截图/注入/启动。 */
public final class VirtualDisplayManager {
    private static final String PREFS = "blue_virtual_display";
    private static final String KEY_ENABLED = "enabled";
    private static final int CHUNK = 180000;
    // 虚拟屏内部宽度 2550（与真机安全区一致），对外统一按 2800 参考宽度收发。
    private static final int VD_W = 2550;
    private static final int VD_H = 1260;
    private static final int PAD_X = 125;

    private static Context app;
    private static boolean enabled = false;
    private static volatile IBinder serviceBinder;
    private static volatile boolean binding = false;
    private static volatile String lastError = "";
    private static int displayId = 0;
    private static volatile boolean gameLaunched = false;
    private static volatile boolean screenOffRequested = false;
    private static ServiceConnection connection;
    private static IBinder.DeathRecipient deathRecipient;
    private static boolean shizukuDeadRegistered = false;

    private VirtualDisplayManager() {}

    public static void init(Context context) {
        app = context.getApplicationContext();
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        enabled = prefs.getBoolean(KEY_ENABLED, false);
        if (!shizukuDeadRegistered) {
            shizukuDeadRegistered = true;
            try {
                Shizuku.addBinderDeadListener(new Shizuku.OnBinderDeadListener() {
                    @Override
                    public void onBinderDead() {
                        onShizukuDead();
                    }
                });
            } catch (Throwable ignored) {
            }
        }
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        if (app != null) {
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_ENABLED, value).apply();
        }
        if (!value) releaseDisplay();
    }

    public static boolean isServiceReady() {
        return serviceBinder != null;
    }

    public static boolean isBinding() {
        return binding;
    }

    public static String getLastError() {
        return lastError == null ? "" : lastError;
    }

    public static boolean isActive() {
        return enabled && serviceBinder != null;
    }

    public static boolean hasDisplay() {
        return displayId > 0 && serviceBinder != null;
    }

    /** 在界面线程调用；连接回调会稍后在主线程回来。 */
    public static boolean ensureService() {
        if (app == null) return false;
        if (serviceBinder != null) return true;
        if (binding) return false;
        if (!Shizuku.pingBinder()) {
            lastError = "Shizuku 服务未运行";
            return false;
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            lastError = "还没有允许「蓝色」使用 Shizuku";
            return false;
        }
        try {
            final ComponentName component = new ComponentName(app, VdUserService.class);
            long version = 1;
            try {
                version = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).getLongVersionCode();
            } catch (Exception ignored) {
            }
            boolean debuggable = (app.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
            Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(component)
                    .daemon(false)
                    .processNameSuffix("vd")
                    .tag("blue_vd")
                    .version((int) version)
                    .debuggable(debuggable);
            connection = new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName name, IBinder binder) {
                    try {
                        deathRecipient = new IBinder.DeathRecipient() {
                            @Override
                            public void binderDied() {
                                handleServiceLost("虚拟屏服务已断开");
                            }
                        };
                        binder.linkToDeath(deathRecipient, 0);
                    } catch (Throwable ignored) {
                    }
                    serviceBinder = binder;
                    binding = false;
                    lastError = "";
                }

                @Override
                public void onServiceDisconnected(ComponentName name) {
                    handleServiceLost("虚拟屏服务已断开");
                }
            };
            binding = true;
            lastError = "";
            Shizuku.bindUserService(args, connection);
            return false;
        } catch (Throwable error) {
            binding = false;
            lastError = "连接 Shizuku 服务失败：" + error;
            return false;
        }
    }

    public static void onShizukuDead() {
        handleServiceLost("Shizuku 已断开");
    }

    private static void handleServiceLost(String message) {
        serviceBinder = null;
        binding = false;
        displayId = 0;
        gameLaunched = false;
        lastError = message;
        if (Bridge.isRunning()) {
            Bridge.cancel();
            Bridge.setState("虚拟屏连接已断开，任务已停止");
        }
    }

    private static IBinder requireBinder() {
        IBinder binder = serviceBinder;
        if (binder == null) throw new IllegalStateException("虚拟屏服务未连接" + (lastError.isEmpty() ? "" : "：" + lastError));
        return binder;
    }

    private static void call(int code, Parcel data, Parcel reply) throws RemoteException {
        IBinder binder = requireBinder();
        if (!binder.transact(code, data, reply, 0)) throw new RemoteException("Binder 调用失败");
        reply.readException();
    }

    /** 把 2800 参考坐标换成虚拟屏 2550 宽的实际坐标。 */
    private static int toVdX(int x) {
        int value = x - PAD_X;
        if (value < 0) value = 0;
        if (value > VD_W - 1) value = VD_W - 1;
        return value;
    }

    private static int toVdY(int y) {
        if (y < 0) return 0;
        if (y > VD_H - 1) return VD_H - 1;
        return y;
    }

    private static int ensureDisplay() {
        try {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(VdProtocol.DESCRIPTOR);
                call(VdProtocol.TRANSACTION_ensureDisplay, data, reply);
                displayId = reply.readInt();
            } finally {
                data.recycle();
                reply.recycle();
            }
            if (displayId <= 0) throw new IllegalStateException("创建虚拟屏失败");
            return displayId;
        } catch (Exception e) {
            throw new IllegalStateException("创建虚拟屏失败：" + e.getMessage(), e);
        }
    }

    private static int grabFrame() {
        try {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(VdProtocol.DESCRIPTOR);
                call(VdProtocol.TRANSACTION_grabFrame, data, reply);
                return reply.readInt();
            } finally {
                data.recycle();
                reply.recycle();
            }
        } catch (Exception e) {
            throw new IllegalStateException("获取虚拟屏画面失败：" + e.getMessage(), e);
        }
    }

    private static byte[] readFrameChunk(int offset, int length) {
        try {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(VdProtocol.DESCRIPTOR);
                data.writeInt(offset);
                data.writeInt(length);
                call(VdProtocol.TRANSACTION_readFrameChunk, data, reply);
                return reply.createByteArray();
            } finally {
                data.recycle();
                reply.recycle();
            }
        } catch (Exception e) {
            throw new IllegalStateException("读取虚拟屏画面失败：" + e.getMessage(), e);
        }
    }

    public static synchronized byte[] captureBytes() {
        ensureDisplay();
        int length = grabFrame();
        if (length <= 0) throw new IllegalStateException("虚拟屏暂时没有画面");
        byte[] all = new byte[length];
        int offset = 0;
        while (offset < length) {
            int want = Math.min(CHUNK, length - offset);
            byte[] chunk = readFrameChunk(offset, want);
            if (chunk == null || chunk.length <= 0) {
                throw new IllegalStateException("虚拟屏画面读取中断");
            }
            System.arraycopy(chunk, 0, all, offset, chunk.length);
            offset += chunk.length;
        }
        return all;
    }

    public static synchronized String captureToFile() {
        byte[] all = captureBytes();
        File out = new File(app.getFilesDir(), "vd_screen.jpg");
        File temp = new File(app.getFilesDir(), "vd_screen.tmp");
        try (FileOutputStream stream = new FileOutputStream(temp)) {
            stream.write(all);
        } catch (Exception e) {
            throw new IllegalStateException("保存虚拟屏截图失败：" + e.getMessage(), e);
        }
        if (!temp.renameTo(out)) {
            throw new IllegalStateException("保存虚拟屏截图失败：无法替换文件");
        }
        return out.getAbsolutePath();
    }

    public static void tap(int x, int y) {
        int id = ensureDisplay();
        try {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(VdProtocol.DESCRIPTOR);
                data.writeInt(id);
                data.writeInt(toVdX(x));
                data.writeInt(toVdY(y));
                call(VdProtocol.TRANSACTION_tap, data, reply);
            } finally {
                data.recycle();
                reply.recycle();
            }
        } catch (Exception e) {
            throw new IllegalStateException("虚拟屏点击失败：" + e.getMessage(), e);
        }
    }

    public static void swipe(int x1, int y1, int x2, int y2, int durationMs) {
        int id = ensureDisplay();
        try {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(VdProtocol.DESCRIPTOR);
                data.writeInt(id);
                data.writeInt(toVdX(x1));
                data.writeInt(toVdY(y1));
                data.writeInt(toVdX(x2));
                data.writeInt(toVdY(y2));
                data.writeInt(durationMs);
                call(VdProtocol.TRANSACTION_swipe, data, reply);
            } finally {
                data.recycle();
                reply.recycle();
            }
        } catch (Exception e) {
            throw new IllegalStateException("虚拟屏滑动失败：" + e.getMessage(), e);
        }
    }

    public static void longPressDrag(int x1, int y1, int x2, int y2, int holdMs, int moveMs) {
        int id = ensureDisplay();
        try {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(VdProtocol.DESCRIPTOR);
                data.writeInt(id);
                data.writeInt(toVdX(x1));
                data.writeInt(toVdY(y1));
                data.writeInt(toVdX(x2));
                data.writeInt(toVdY(y2));
                data.writeInt(holdMs);
                data.writeInt(moveMs);
                call(VdProtocol.TRANSACTION_longPressDrag, data, reply);
            } finally {
                data.recycle();
                reply.recycle();
            }
        } catch (Exception e) {
            throw new IllegalStateException("虚拟屏拖动失败：" + e.getMessage(), e);
        }
    }

    public static void back() {
        int id = ensureDisplay();
        try {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(VdProtocol.DESCRIPTOR);
                data.writeInt(id);
                call(VdProtocol.TRANSACTION_back, data, reply);
            } finally {
                data.recycle();
                reply.recycle();
            }
        } catch (Exception e) {
            throw new IllegalStateException("虚拟屏返回键失败：" + e.getMessage(), e);
        }
    }

    private static void screenTransact(int code) {
        IBinder binder = serviceBinder;
        if (binder == null) return;
        try {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(VdProtocol.DESCRIPTOR);
                call(code, data, reply);
            } finally {
                data.recycle();
                reply.recycle();
            }
        } catch (Exception ignored) {
        }
    }

    /** 只关闭主屏幕面板（系统保持唤醒）；仅虚拟屏模式有意义。 */
    public static void screenOff() {
        if (!enabled || serviceBinder == null) return;
        screenTransact(VdProtocol.TRANSACTION_screenOff);
        screenOffRequested = true;
    }

    public static void screenOn() {
        if (serviceBinder != null) screenTransact(VdProtocol.TRANSACTION_screenOn);
        screenOffRequested = false;
    }

    public static void screenOnIfNeeded() {
        if (screenOffRequested) screenOn();
    }

    public static boolean launchGame() {
        if (!enabled || serviceBinder == null) return false;
        int id = ensureDisplay();
        if (gameLaunched) return true;
        try {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            boolean ok;
            try {
                data.writeInterfaceToken(VdProtocol.DESCRIPTOR);
                data.writeInt(id);
                call(VdProtocol.TRANSACTION_launchGame, data, reply);
                ok = reply.readInt() != 0;
            } finally {
                data.recycle();
                reply.recycle();
            }
            if (ok) gameLaunched = true;
            return ok;
        } catch (Exception e) {
            throw new IllegalStateException("在虚拟屏启动游戏失败：" + e.getMessage(), e);
        }
    }

    public static boolean isGameForeground() {
        return enabled && serviceBinder != null && gameLaunched && displayId > 0;
    }

    public static void releaseDisplay() {
        IBinder binder = serviceBinder;
        if (binder != null && displayId > 0) {
            try {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(VdProtocol.DESCRIPTOR);
                    call(VdProtocol.TRANSACTION_releaseDisplay, data, reply);
                } finally {
                    data.recycle();
                    reply.recycle();
                }
            } catch (Exception ignored) {
            }
        }
        displayId = 0;
        gameLaunched = false;
    }

    public static String statusText() {
        if (!isEnabled()) return "未开启";
        if (!Shizuku.pingBinder()) return "需要先启动 Shizuku";
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            return "需要允许「蓝色」使用 Shizuku";
        }
        if (isServiceReady()) return "已就绪：开始后游戏在虚拟屏里运行，手机可以正常使用";
        if (isBinding()) return "正在连接虚拟屏服务…";
        String err = getLastError();
        return err.isEmpty() ? "等待连接虚拟屏服务" : err;
    }
}
