package com.blue.auto;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** 用系统无障碍服务完成截屏、手势和前台判断；不需要 Root、Shizuku 或 ADB。 */
public class BlueAccessibilityService extends AccessibilityService {
    private static final String TAG = "BlueBot";
    private static volatile BlueAccessibilityService instance;
    private volatile String lastPackage = "";

    public static BlueAccessibilityService getInstance() {
        return instance;
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            info.eventTypes |= AccessibilityEvent.TYPE_WINDOWS_CHANGED;
            setServiceInfo(info);
        }
        Log.i(TAG, "accessibility service connected");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getEventType() == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            CharSequence pkg = event.getPackageName();
            if (pkg != null && pkg.length() > 0) {
                lastPackage = pkg.toString();
            }
        }
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    // ---------- 前台应用 ----------
    public String currentForegroundPackage() {
        // 优先看当前真正持有输入焦点的应用窗口。Node 内容可能被游戏清空，但窗口信息仍在。
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                AccessibilityWindowInfo best = null;
                for (AccessibilityWindowInfo window : windows) {
                    if (window == null || window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) {
                        continue;
                    }
                    if (window.isActive()) {
                        best = window;
                        break;
                    }
                    if (best == null) best = window;
                }
                if (best != null) {
                    AccessibilityNodeInfo root = best.getRoot();
                    if (root != null) {
                        CharSequence pkg = root.getPackageName();
                        if (pkg != null && pkg.length() > 0) return pkg.toString();
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "read windows failed", e);
        }
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) {
                CharSequence pkg = root.getPackageName();
                if (pkg != null && pkg.length() > 0) return pkg.toString();
            }
        } catch (Exception e) {
            Log.w(TAG, "read active root failed", e);
        }
        return lastPackage;
    }

    public boolean isGameForeground() {
        String pkg = currentForegroundPackage();
        return Bridge.GAME_PACKAGE.equals(pkg);
    }

    // ---------- 截屏 ----------
    public Bitmap captureBlocking() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("截屏不能在主线程同步等待");
        }
        final Handler main = new Handler(Looper.getMainLooper());
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<Bitmap> bitmapRef = new AtomicReference<>();
        final AtomicReference<String> errorRef = new AtomicReference<>();

        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(),
                            new TakeScreenshotCallback() {
                                @Override
                                public void onSuccess(ScreenshotResult result) {
                                    try {
                                        android.hardware.HardwareBuffer buffer = result.getHardwareBuffer();
                                        Bitmap wrapped = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                                        Bitmap copy = wrapped == null ? null
                                                : wrapped.copy(Bitmap.Config.ARGB_8888, false);
                                        if (copy == null) {
                                            errorRef.set("系统返回了空截图");
                                        } else {
                                            bitmapRef.set(copy);
                                        }
                                        if (wrapped != null) wrapped.recycle();
                                        buffer.close();
                                    } catch (Exception e) {
                                        errorRef.set("截图转换失败: " + e.getMessage());
                                    } finally {
                                        latch.countDown();
                                    }
                                }

                                @Override
                                public void onFailure(int errorCode) {
                                    errorRef.set("系统截屏失败，错误码 " + errorCode);
                                    latch.countDown();
                                }
                            });
                } catch (Exception e) {
                    errorRef.set("发起截屏失败: " + e.getMessage());
                    latch.countDown();
                }
            }
        });
        try {
            if (!latch.await(18, TimeUnit.SECONDS)) {
                throw new IllegalStateException("截屏超时");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("截屏被中断");
        }
        Bitmap bitmap = bitmapRef.get();
        if (bitmap == null) {
            throw new IllegalStateException(errorRef.get() == null ? "截屏失败" : errorRef.get());
        }
        return bitmap;
    }

    // ---------- 手势 ----------
    private boolean dispatchBlocking(final GestureDescription description) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("手势不能在主线程同步等待");
        }
        final Handler main = new Handler(Looper.getMainLooper());
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean accepted = new AtomicBoolean(false);
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    boolean scheduled = dispatchGesture(description, new GestureResultCallback() {
                        @Override
                        public void onCompleted(GestureDescription gestureDescription) {
                            accepted.set(true);
                            latch.countDown();
                        }

                        @Override
                        public void onCancelled(GestureDescription gestureDescription) {
                            accepted.set(false);
                            latch.countDown();
                        }
                    }, null);
                    if (!scheduled) {
                        accepted.set(false);
                        latch.countDown();
                    }
                } catch (Exception e) {
                    Log.w(TAG, "dispatch gesture failed", e);
                    accepted.set(false);
                    latch.countDown();
                }
            }
        });
        try {
            long timeout = 5000;
            if (!latch.await(timeout, TimeUnit.MILLISECONDS)) return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return accepted.get();
    }

    public boolean tapBlocking(int x, int y) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription description = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 60))
                .build();
        return dispatchBlocking(description);
    }

    public boolean swipeBlocking(int x1, int y1, int x2, int y2, int durationMs) {
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        long duration = Math.max(30, Math.min(durationMs, 10000));
        GestureDescription description = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, duration))
                .build();
        return dispatchBlocking(description);
    }

    /**
     * 真正长按拖动：先发一个很短的静止起手笔画并标记 willContinue，让手指保持按下；
     * 等待长按时间后，再用 continueStroke 续接一个移动笔画（必须是下一次 dispatchGesture）。
     * 两个笔画不能放进同一个 GestureDescription，否则会被当作多指手势并被系统拒绝。
     */
    public boolean longPressDragBlocking(int x1, int y1, int x2, int y2, int holdMs, int moveMs) {
        final long hold = Math.max(250, Math.min(holdMs, 3000));
        final long move = Math.max(150, Math.min(moveMs, 4000));
        Path holdPath = new Path();
        holdPath.moveTo(x1, y1);
        holdPath.lineTo(x1, y1);
        final GestureDescription.StrokeDescription holdStroke =
                new GestureDescription.StrokeDescription(holdPath, 0, 32, true);
        final GestureDescription holdGesture = new GestureDescription.Builder()
                .addStroke(holdStroke).build();
        final Handler main = new Handler(Looper.getMainLooper());
        final CountDownLatch started = new CountDownLatch(1);
        final AtomicBoolean holdScheduled = new AtomicBoolean(false);
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    boolean s = dispatchGesture(holdGesture, new GestureResultCallback() {
                        @Override
                        public void onCompleted(GestureDescription g) { }
                        @Override
                        public void onCancelled(GestureDescription g) { }
                    }, null);
                    holdScheduled.set(s);
                } catch (Exception e) {
                    Log.w(TAG, "hold gesture failed", e);
                }
                started.countDown();
            }
        });
        try {
            if (!started.await(2, TimeUnit.SECONDS)) return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        if (!holdScheduled.get()) return false;
        try {
            Thread.sleep(hold);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        Path movePath = new Path();
        movePath.moveTo(x1, y1);
        movePath.lineTo(x2, y2);
        final GestureDescription.StrokeDescription moveStroke =
                holdStroke.continueStroke(movePath, 0, move, false);
        final GestureDescription moveGesture = new GestureDescription.Builder()
                .addStroke(moveStroke).build();
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicBoolean accepted = new AtomicBoolean(false);
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    boolean s = dispatchGesture(moveGesture, new GestureResultCallback() {
                        @Override
                        public void onCompleted(GestureDescription g) {
                            accepted.set(true);
                            done.countDown();
                        }
                        @Override
                        public void onCancelled(GestureDescription g) {
                            accepted.set(false);
                            done.countDown();
                        }
                    }, null);
                    if (!s) done.countDown();
                } catch (Exception e) {
                    Log.w(TAG, "continue gesture failed", e);
                    done.countDown();
                }
            }
        });
        try {
            boolean finished = done.await(5, TimeUnit.SECONDS);
            return finished && accepted.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public boolean backBlocking() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return performGlobalAction(GLOBAL_ACTION_BACK);
        }
        final Handler main = new Handler(Looper.getMainLooper());
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean ok = new AtomicBoolean(false);
        main.post(new Runnable() {
            @Override
            public void run() {
                ok.set(performGlobalAction(GLOBAL_ACTION_BACK));
                latch.countDown();
            }
        });
        try {
            latch.await(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return ok.get();
    }
}
