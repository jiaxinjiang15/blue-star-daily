package com.blue.auto;

import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.display.VirtualDisplayConfig;
import android.media.Image;
import android.media.ImageReader;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 运行在 Shizuku 的 shell 用户服务进程里：
 * 创建一块后台虚拟屏，把游戏放进去跑；截图走 ImageReader，输入走 input -d。
 * Binder 协议手写（见 VdProtocol），不依赖 AIDL 编译工具。
 */
public class VdUserService extends Binder {
    // 真机横屏有左右各 125px 的显示安全区，游戏界面会被夹在中间 2550px 内；
    // 虚拟屏这里按 2550x1260 建屏，再把画面补黑边成 2800x1260 交给 Python，
    // 这样真机调好的固定坐标和 OCR 坐标都能直接对上。
    private static final int VD_W = 2550;
    private static final int VD_H = 1260;
    private static final int PAD_X = 125;
    private static final int W = 2800;
    private static final int H = 1260;
    private static final int DPI = 560;
    // PUBLIC + PRESENTATION + OWN_CONTENT_ONLY + SUPPORTS_TOUCH + ROTATES_WITH_CONTENT
    // + TRUSTED + OWN_DISPLAY_GROUP + ALWAYS_UNLOCKED + TOUCH_FEEDBACK_DISABLED
    // + DEVICE_DISPLAY_GROUP。去掉了 OWN_FOCUS(1<<14)，避免抢走真机输入焦点导致键盘弹不出来。
    private static final int FLAGS = 48331;
    private static final String GAME_PKG = "com.manjuu.promilia";
    private static final String GAME_ACT = "com.unity3d.player.UnityPlayerActivity";

    private ImageReader reader;
    private HandlerThread handlerThread;
    private Object displayManager;
    private Object displayCallback;
    private Class<?> callbackClass;
    private int displayId = 0;
    private final AtomicReference<byte[]> lastJpeg = new AtomicReference<>();
    private volatile long lastFrameAt = 0;
    private volatile long lastConverted = 0;
    private byte[] capturedFrame;
    private final Object frameLock = new Object();
    private int frameSeq = 0;
    private int encodedSeq = -1;
    private Bitmap vdFrame;
    private Bitmap paddedFrame;

    public VdUserService() {
    }

    public VdUserService(Context context) {
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        if (code == IBinder.INTERFACE_TRANSACTION) {
            reply.writeString(VdProtocol.DESCRIPTOR);
            return true;
        }
        if (code == VdProtocol.TRANSACTION_destroy) {
            destroy();
            return true;
        }
        data.enforceInterface(VdProtocol.DESCRIPTOR);
        try {
            switch (code) {
                case VdProtocol.TRANSACTION_ensureDisplay: {
                    int id = ensureDisplay();
                    reply.writeNoException();
                    reply.writeInt(id);
                    return true;
                }
                case VdProtocol.TRANSACTION_launchGame: {
                    int id = data.readInt();
                    boolean ok = launchGame(id);
                    reply.writeNoException();
                    reply.writeInt(ok ? 1 : 0);
                    return true;
                }
                case VdProtocol.TRANSACTION_grabFrame: {
                    int length = grabFrame();
                    reply.writeNoException();
                    reply.writeInt(length);
                    return true;
                }
                case VdProtocol.TRANSACTION_readFrameChunk: {
                    int offset = data.readInt();
                    int length = data.readInt();
                    byte[] chunk = readFrameChunk(offset, length);
                    reply.writeNoException();
                    reply.writeByteArray(chunk);
                    return true;
                }
                case VdProtocol.TRANSACTION_tap: {
                    int id = data.readInt();
                    int x = data.readInt();
                    int y = data.readInt();
                    input(id, "tap", String.valueOf(x), String.valueOf(y));
                    reply.writeNoException();
                    return true;
                }
                case VdProtocol.TRANSACTION_swipe: {
                    int id = data.readInt();
                    int x1 = data.readInt();
                    int y1 = data.readInt();
                    int x2 = data.readInt();
                    int y2 = data.readInt();
                    int duration = data.readInt();
                    input(id, "swipe", String.valueOf(x1), String.valueOf(y1),
                            String.valueOf(x2), String.valueOf(y2), String.valueOf(duration));
                    reply.writeNoException();
                    return true;
                }
                case VdProtocol.TRANSACTION_longPressDrag: {
                    int id = data.readInt();
                    int x1 = data.readInt();
                    int y1 = data.readInt();
                    int x2 = data.readInt();
                    int y2 = data.readInt();
                    int hold = data.readInt();
                    int move = data.readInt();
                    input(id, "draganddrop", String.valueOf(x1), String.valueOf(y1),
                            String.valueOf(x2), String.valueOf(y2), String.valueOf(hold + move));
                    reply.writeNoException();
                    return true;
                }
                case VdProtocol.TRANSACTION_back: {
                    int id = data.readInt();
                    input(id, "keyevent", "4");
                    reply.writeNoException();
                    return true;
                }
                case VdProtocol.TRANSACTION_releaseDisplay: {
                    releaseDisplay();
                    reply.writeNoException();
                    return true;
                }
                case VdProtocol.TRANSACTION_screenOff: {
                    // KEYCODE_SLEEP：只熄屏，不用电源键
                    screenKey("223");
                    reply.writeNoException();
                    return true;
                }
                case VdProtocol.TRANSACTION_screenOn: {
                    screenKey("224");
                    reply.writeNoException();
                    return true;
                }
                default:
                    break;
            }
        } catch (Throwable error) {
            reply.writeException(new IllegalStateException(String.valueOf(error)));
            return true;
        }
        return super.onTransact(code, data, reply, flags);
    }

    public synchronized int ensureDisplay() {
        if (displayId > 0) return displayId;
        try {
            reader = ImageReader.newInstance(VD_W, VD_H, PixelFormat.RGBA_8888, 2);
            VirtualDisplayConfig.Builder builder = new VirtualDisplayConfig.Builder(
                    "blue_vd", VD_W, VD_H, DPI).setFlags(FLAGS).setSurface(reader.getSurface());
            try {
                Method setUniqueId = VirtualDisplayConfig.Builder.class.getMethod("setUniqueId", String.class);
                setUniqueId.invoke(builder, "blue_vd_" + System.currentTimeMillis());
            } catch (Throwable ignored) {
            }
            VirtualDisplayConfig config = builder.build();
            Class<?> serviceManager = Class.forName("android.os.ServiceManager");
            IBinder displayBinder = (IBinder) serviceManager
                    .getMethod("getService", String.class).invoke(null, "display");
            Class<?> idmClass = Class.forName("android.hardware.display.IDisplayManager");
            displayManager = Class.forName("android.hardware.display.IDisplayManager$Stub")
                    .getMethod("asInterface", IBinder.class).invoke(null, displayBinder);
            final Binder callbackBinder = new Binder() {
                @Override
                protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                    return true;
                }
            };
            callbackClass = Class.forName("android.hardware.display.IVirtualDisplayCallback");
            displayCallback = Proxy.newProxyInstance(
                    VdUserService.class.getClassLoader(), new Class[]{callbackClass},
                    (proxy, method, args) -> method.getName().equals("asBinder") ? callbackBinder : null);
            Method create = idmClass.getMethod("createVirtualDisplay",
                    VirtualDisplayConfig.class, callbackClass,
                    Class.forName("android.media.projection.IMediaProjection"), String.class);
            displayId = (Integer) create.invoke(displayManager, config, displayCallback, null, "com.android.shell");

            handlerThread = new HandlerThread("blue-vd");
            handlerThread.start();
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader r) {
                    Image image = r.acquireLatestImage();
                    if (image == null) return;
                    try {
                        long now = SystemClock.elapsedRealtime();
                        if (now - lastConverted < 200) return;
                        lastConverted = now;
                        Image.Plane plane = image.getPlanes()[0];
                        ByteBuffer buffer = plane.getBuffer();
                        int rowStride = plane.getRowStride();
                        synchronized (frameLock) {
                            if (vdFrame == null) {
                                vdFrame = Bitmap.createBitmap(VD_W, VD_H, Bitmap.Config.ARGB_8888);
                            }
                            if (rowStride == VD_W * 4) {
                                buffer.rewind();
                                vdFrame.copyPixelsFromBuffer(buffer);
                            } else {
                                byte[] all = new byte[VD_W * VD_H * 4];
                                byte[] row = new byte[VD_W * 4];
                                for (int y = 0; y < VD_H; y++) {
                                    buffer.position(y * rowStride);
                                    buffer.get(row);
                                    System.arraycopy(row, 0, all, y * VD_W * 4, VD_W * 4);
                                }
                                vdFrame.copyPixelsFromBuffer(ByteBuffer.wrap(all));
                            }
                            frameSeq++;
                            lastFrameAt = SystemClock.elapsedRealtime();
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        image.close();
                    }
                }
            }, new Handler(handlerThread.getLooper()));
            return displayId;
        } catch (Throwable error) {
            cleanup();
            throw new IllegalStateException("创建虚拟屏失败：" + error);
        }
    }

    public boolean launchGame(int displayId) {
        try {
            execShell("/system/bin/am", "force-stop", GAME_PKG);
            Thread.sleep(1200);
            Class<?> serviceManager = Class.forName("android.os.ServiceManager");
            IBinder activityBinder = (IBinder) serviceManager
                    .getMethod("getService", String.class).invoke(null, "activity");
            Class<?> iamClass = Class.forName("android.app.IActivityManager");
            Object iam = Class.forName("android.app.IActivityManager$Stub")
                    .getMethod("asInterface", IBinder.class).invoke(null, activityBinder);
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(GAME_PKG, GAME_ACT));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ActivityOptions options = ActivityOptions.makeBasic();
            options.setLaunchDisplayId(displayId);
            Bundle bundle = options.toBundle();
            Method start = iamClass.getMethod("startActivityAsUser",
                    Class.forName("android.app.IApplicationThread"), String.class, Intent.class, String.class,
                    IBinder.class, String.class, int.class, int.class,
                    Class.forName("android.app.ProfilerInfo"), Bundle.class, int.class);
            Object result = start.invoke(iam, null, "com.android.shell", intent, null, null, null, 0, 0, null, bundle, -2);
            return result instanceof Integer && (Integer) result == 0;
        } catch (Throwable error) {
            throw new IllegalStateException("在虚拟屏启动游戏失败：" + error);
        }
    }

    public synchronized int grabFrame() {
        ensureDisplay();
        long deadline = SystemClock.elapsedRealtime() + 3500;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (lastFrameAt != 0
                    && SystemClock.elapsedRealtime() - lastFrameAt < 1500) break;
            try {
                Thread.sleep(40);
            } catch (InterruptedException e) {
                break;
            }
        }
        byte[] data;
        synchronized (frameLock) {
            if (vdFrame == null) throw new IllegalStateException("虚拟屏暂时没有画面");
            if (frameSeq == encodedSeq) {
                data = lastJpeg.get();
            } else {
                if (paddedFrame == null) {
                    paddedFrame = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                }
                Canvas canvas = new Canvas(paddedFrame);
                canvas.drawColor(Color.BLACK);
                canvas.drawBitmap(vdFrame, PAD_X, 0, null);
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                paddedFrame.compress(Bitmap.CompressFormat.JPEG, 84, bos);
                data = bos.toByteArray();
                lastJpeg.set(data);
                encodedSeq = frameSeq;
            }
        }
        if (data == null) throw new IllegalStateException("虚拟屏暂时没有画面");
        capturedFrame = data;
        return data.length;
    }

    private synchronized byte[] readFrameChunk(int offset, int length) {
        byte[] frame = capturedFrame;
        if (frame == null) return new byte[0];
        if (offset < 0) offset = 0;
        if (length < 0) length = 0;
        if (offset >= frame.length) return new byte[0];
        int end = Math.min(frame.length, offset + length);
        byte[] chunk = new byte[end - offset];
        System.arraycopy(frame, offset, chunk, 0, chunk.length);
        return chunk;
    }

    public synchronized void releaseDisplay() {
        try {
            execShell("/system/bin/am", "force-stop", GAME_PKG);
        } catch (Throwable ignored) {
        }
        if (displayId > 0 && displayManager != null && displayCallback != null && callbackClass != null) {
            try {
                Method release = Class.forName("android.hardware.display.IDisplayManager")
                        .getMethod("releaseVirtualDisplay", callbackClass);
                release.invoke(displayManager, displayCallback);
            } catch (Throwable ignored) {
            }
        }
        cleanup();
    }

    private synchronized void cleanup() {
        displayId = 0;
        displayManager = null;
        displayCallback = null;
        callbackClass = null;
        lastJpeg.set(null);
        lastFrameAt = 0;
        encodedSeq = -1;
        capturedFrame = null;
        synchronized (frameLock) {
            frameSeq = 0;
            if (vdFrame != null) {
                try {
                    vdFrame.recycle();
                } catch (Throwable ignored) {
                }
                vdFrame = null;
            }
            if (paddedFrame != null) {
                try {
                    paddedFrame.recycle();
                } catch (Throwable ignored) {
                }
                paddedFrame = null;
            }
        }
        if (reader != null) {
            try {
                reader.close();
            } catch (Throwable ignored) {
            }
            reader = null;
        }
        if (handlerThread != null) {
            try {
                handlerThread.quitSafely();
            } catch (Throwable ignored) {
            }
            handlerThread = null;
        }
    }

    private void destroy() {
        releaseDisplay();
        System.exit(0);
    }

    private void input(int displayId, String... args) {
        String[] command = new String[args.length + 3];
        command[0] = "/system/bin/input";
        command[1] = "-d";
        command[2] = String.valueOf(displayId);
        for (int i = 0; i < args.length; i++) command[i + 3] = args[i];
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            boolean done = process.waitFor(10, TimeUnit.SECONDS);
            if (!done) {
                process.destroy();
                throw new IllegalStateException("输入命令超时");
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException("输入命令失败：" + new String(
                        process.getInputStream().readAllBytes()).trim());
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Throwable error) {
            throw new IllegalStateException("输入失败：" + error);
        }
    }

    private void execShell(String... command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            process.waitFor(8, TimeUnit.SECONDS);
        } catch (Throwable ignored) {
        }
    }

    private void screenKey(String keyCode) {
        try {
            execShell("/system/bin/input", "keyevent", keyCode);
        } catch (Throwable ignored) {
        }
    }
}
