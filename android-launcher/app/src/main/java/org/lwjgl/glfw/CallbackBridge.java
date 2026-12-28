/*
 * From Zalith Launcher 2 (GPL-3.0-or-later), which carries it from PojavLauncher (LGPL-3.0).
 * Modified for Obsidian: SDL, Zalith's key map and its UI state are removed; every native
 * method and every method the native bridge calls keeps its name and signature.
 * See third_party/licenses/ for the full texts.
 */
package org.lwjgl.glfw;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;

import androidx.annotation.Keep;
import androidx.annotation.Nullable;

import com.movtery.zalithlauncher.bridge.LoggerBridge;
import com.movtery.zalithlauncher.bridge.NativeLibraryLoader;
import com.movtery.zalithlauncher.bridge.ZLNativeInvoker;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import dalvik.annotation.optimization.CriticalNative;

public class CallbackBridge {
    public interface GrabListener {
        void onGrabChanged(boolean grabbing);
    }

    public static final int GLFW_KEY_UNKNOWN = -1;
    public static final int GLFW_KEY_LAST = 348;
    public static final int GLFW_MOD_SHIFT = 0x1;
    public static final int GLFW_MOD_CONTROL = 0x2;
    public static final int GLFW_MOD_ALT = 0x4;
    public static final int GLFW_MOD_CAPS_LOCK = 0x10;
    public static final int GLFW_MOD_NUM_LOCK = 0x20;
    public static final int GLFW_KEY_LEFT_SHIFT = 340;
    public static final int GLFW_KEY_LEFT_CONTROL = 341;
    public static final int GLFW_KEY_LEFT_ALT = 342;
    public static final int GLFW_KEY_CAPS_LOCK = 280;
    public static final int GLFW_KEY_NUM_LOCK = 282;

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static volatile ClipboardManager sClipboardManager;
    private static volatile boolean isGrabbing = false;
    private static volatile @Nullable GrabListener sGrabListener;
    public static volatile @Nullable Context sContext;

    private static void postFrameCallbackDelayed(Choreographer.FrameCallback callback, long delayMillis) {
        MAIN_HANDLER.post(() -> Choreographer.getInstance().postFrameCallbackDelayed(callback, delayMillis));
    }

    public static final int CLIPBOARD_COPY = 2000;
    public static final int CLIPBOARD_PASTE = 2001;
    public static final int CLIPBOARD_OPEN = 2002;

    /** SDL is not part of Obsidian's Java engine: its integration request is declined. */
    @SuppressWarnings("unused")
    @Keep
    public static boolean notifyLauncher(int type, int... action) {
        return false;
    }

    @SuppressWarnings("unused")
    @Keep
    public static void nativeNotifyLauncher(int type, int... action) {
        notifyLauncher(type, action);
    }

    public static volatile int windowWidth, windowHeight;
    public static volatile int physicalWidth, physicalHeight;
    public static float mouseX, mouseY, deltaX, deltaY;
    public volatile static boolean holdingAlt, holdingCapslock, holdingCtrl,
            holdingNumlock, holdingShift;
    public static final ByteBuffer sGamepadButtonBuffer;
    public static final FloatBuffer sGamepadAxisBuffer;
    public static boolean sGamepadDirectInput = false;

    public static void setGrabListener(@Nullable GrabListener listener) {
        sGrabListener = listener;
    }

    public static void putMouseEvent(int button) {
        putMouseEvent(button, true);
        postFrameCallbackDelayed(l -> putMouseEvent(button, false), 33);
    }

    public static void putMouseEvent(int button, boolean isDown) {
        sendMouseKeycode(button, getCurrentMods(), isDown);
    }

    public static void sendCursorPos(float x, float y) {
        mouseX = x;
        mouseY = y;
        deltaX = 0f;
        deltaY = 0f;
        nativeSendCursorPos(mouseX, mouseY);
    }

    public static void sendCursorDelta(float x, float y) {
        deltaX = x;
        deltaY = y;
        mouseX += x;
        mouseY += y;
        nativeSendCursorPos(mouseX, mouseY);
    }

    public static void sendKeycode(int keycode, char keychar, int scancode, int modifiers, boolean isDown) {
        if (keycode > GLFW_KEY_UNKNOWN && keycode <= GLFW_KEY_LAST) {
            nativeSendKey(keycode, scancode, isDown ? 1 : 0, modifiers);
        }
        if (isDown && keychar != '\u0000' && !Character.isISOControl(keychar)) {
            nativeSendCharMods(keychar, modifiers);
            nativeSendChar(keychar);
        }
    }

    public static void sendChar(char keychar, int modifiers) {
        nativeSendCharMods(keychar, modifiers);
        nativeSendChar(keychar);
    }

    public static void sendKeyPress(int keyCode, int modifiers, boolean status) {
        sendKeycode(keyCode, '\u0000', 0, modifiers, status);
    }

    public static void sendKeyPress(int keyCode) {
        sendKeyPress(keyCode, getCurrentMods(), true);
        sendKeyPress(keyCode, getCurrentMods(), false);
    }

    public static void sendMouseButton(int button, boolean status) {
        sendMouseKeycode(button, getCurrentMods(), status);
    }

    public static void sendMouseKeycode(int button, int modifiers, boolean isDown) {
        nativeSendMouseButton(button, isDown ? 1 : 0, modifiers);
    }

    public static void sendScroll(double xoffset, double yoffset) {
        nativeSendScroll(xoffset, yoffset);
    }

    public static void sendUpdateWindowSize(int w, int h) {
        windowWidth = w;
        windowHeight = h;
        nativeSendScreenSize(w, h);
    }

    public static boolean isGrabbing() {
        return isGrabbing;
    }

    public static void resetInputState() {
        nativeResetInputState();
        deltaX = 0f;
        deltaY = 0f;
        holdingAlt = false;
        holdingCapslock = false;
        holdingCtrl = false;
        holdingNumlock = false;
        holdingShift = false;
    }

    @SuppressWarnings("unused")
    @Keep
    public static @Nullable String accessAndroidClipboard(int type, String copy) {
        String result = null;
        switch (type) {
            case CLIPBOARD_COPY: {
                ClipboardManager clipboard = getClipboardManager();
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("Obsidian", copy));
                }
                break;
            }
            case CLIPBOARD_PASTE: {
                ClipboardManager clipboard = getClipboardManager();
                if (clipboard != null && clipboard.hasPrimaryClip()
                        && clipboard.getPrimaryClipDescription() != null
                        && clipboard.getPrimaryClipDescription().hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) {
                    CharSequence text = clipboard.getPrimaryClip().getItemAt(0).getText();
                    result = text == null ? "" : text.toString();
                } else {
                    result = "";
                }
                break;
            }
            case CLIPBOARD_OPEN:
                ZLNativeInvoker.openLink(copy);
                break;
        }
        return result;
    }

    private static @Nullable ClipboardManager getClipboardManager() {
        ClipboardManager clipboard = sClipboardManager;
        if (clipboard != null) return clipboard;
        Context context = sContext;
        if (context == null) return null;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            sClipboardManager = clipboard;
        } else {
            CountDownLatch latch = new CountDownLatch(1);
            MAIN_HANDLER.post(() -> {
                try {
                    sClipboardManager = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                } finally {
                    latch.countDown();
                }
            });
            try {
                latch.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            clipboard = sClipboardManager;
        }
        return clipboard;
    }

    public static int getCurrentMods() {
        int currMods = 0;
        if (holdingAlt) currMods |= GLFW_MOD_ALT;
        if (holdingCapslock) currMods |= GLFW_MOD_CAPS_LOCK;
        if (holdingCtrl) currMods |= GLFW_MOD_CONTROL;
        if (holdingNumlock) currMods |= GLFW_MOD_NUM_LOCK;
        if (holdingShift) currMods |= GLFW_MOD_SHIFT;
        return currMods;
    }

    public static void setModifiers(int keyCode, boolean isDown) {
        switch (keyCode) {
            case GLFW_KEY_LEFT_SHIFT: holdingShift = isDown; return;
            case GLFW_KEY_LEFT_CONTROL: holdingCtrl = isDown; return;
            case GLFW_KEY_LEFT_ALT: holdingAlt = isDown; return;
            case GLFW_KEY_CAPS_LOCK: holdingCapslock = isDown; return;
            case GLFW_KEY_NUM_LOCK: holdingNumlock = isDown;
        }
    }

    @SuppressWarnings("unused")
    @Keep
    private static void onDirectInputEnable() {
        LoggerBridge.append("Obsidian: direct gamepad input enabled");
        sGamepadDirectInput = true;
    }

    @SuppressWarnings("unused")
    @Keep
    private static void onGrabStateChanged(final boolean grabbing) {
        isGrabbing = grabbing;
        deltaX = 0f;
        deltaY = 0f;
        postFrameCallbackDelayed((time) -> {
            if (isGrabbing != grabbing) return;
            GrabListener listener = sGrabListener;
            if (listener != null) listener.onGrabChanged(grabbing);
        }, 16);
    }

    @SuppressWarnings("unused")
    @Keep
    private static void onCursorShapeChanged(final int shape) {
    }

    private static GraphicOutputListener sGraphicOutputListener;

    public static void setGraphicOutputListener(GraphicOutputListener listener) {
        sGraphicOutputListener = listener;
    }

    @SuppressWarnings("unused")
    @Keep
    private static void onGraphicOutput() {
        if (sGraphicOutputListener != null) {
            sGraphicOutputListener.onGraphicOutput();
        }
    }

    @Keep @CriticalNative public static native void nativeSetUseInputStackQueue(boolean useInputStackQueue);
    @Keep @CriticalNative private static native boolean nativeSendChar(char codepoint);
    @Keep @CriticalNative private static native boolean nativeSendCharMods(char codepoint, int mods);
    @Keep @CriticalNative private static native void nativeSendKey(int key, int scancode, int action, int mods);
    @Keep @CriticalNative private static native void nativeSendCursorPos(float x, float y);
    @Keep @CriticalNative private static native void nativeSendMouseButton(int button, int action, int mods);
    @Keep @CriticalNative private static native void nativeResetInputState();
    @Keep @CriticalNative private static native void nativeSendScroll(double xoffset, double yoffset);
    @Keep @CriticalNative private static native void nativeSendScreenSize(int width, int height);
    @Keep public static native void nativeSetWindowAttrib(int attrib, int value);
    @Keep public static native void nativeSetGrabbing(boolean grab);
    @Keep public static native int getCurrentFps();
    private static native ByteBuffer nativeCreateGamepadButtonBuffer();
    private static native ByteBuffer nativeCreateGamepadAxisBuffer();

    static {
        NativeLibraryLoader.loadPojavLib();
        sGamepadButtonBuffer = nativeCreateGamepadButtonBuffer();
        sGamepadAxisBuffer = nativeCreateGamepadAxisBuffer().order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
    }
}
