package com.dev.desktop.common;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinNT.HRESULT;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Paints the native Windows title bar in the application's colours. JavaFX cannot style the
 * title bar because Windows draws it, so this asks the Desktop Window Manager (DWM) directly.
 * Other platforms and older Windows versions keep their default title bar.
 */
final class WindowsTitleBar {
    private static final System.Logger LOG = System.getLogger(WindowsTitleBar.class.getName());
    private static final boolean IS_WINDOWS = System.getProperty("os.name", "").startsWith("Windows");

    // DWM window attributes from dwmapi.h.
    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE = 20; // Windows 10 20H1 and later
    private static final int DWMWA_BORDER_COLOR = 34;            // Windows 11 and later
    private static final int DWMWA_CAPTION_COLOR = 35;
    private static final int DWMWA_TEXT_COLOR = 36;

    // Same values as -c-surface, -c-text and -c-border in app.css.
    private static final int CAPTION_RGB = 0x151F32;
    private static final int TEXT_RGB = 0xF1F5F9;
    private static final int BORDER_RGB = 0x26354D;

    private WindowsTitleBar() {
    }

    /** Call from the window's "shown" event on the JavaFX thread. */
    static void applyAppColors(Window window) {
        if (!IS_WINDOWS || !(window instanceof Stage stage)) {
            return;
        }
        // When "shown" fires the native window still has an empty title, and it is found by
        // title, so wait one pulse until JavaFX has passed the title on to Windows.
        Platform.runLater(() -> applyNow(stage));
    }

    private static void applyNow(Stage stage) {
        try {
            HWND handle = findWindowOfThisProcess(stage.getTitle());
            if (handle == null) {
                LOG.log(System.Logger.Level.DEBUG, "No native window titled \"{0}\"", stage.getTitle());
                return;
            }
            setAttribute(handle, DWMWA_USE_IMMERSIVE_DARK_MODE, 1);
            setAttribute(handle, DWMWA_CAPTION_COLOR, toColorRef(CAPTION_RGB));
            setAttribute(handle, DWMWA_TEXT_COLOR, toColorRef(TEXT_RGB));
            setAttribute(handle, DWMWA_BORDER_COLOR, toColorRef(BORDER_RGB));
        } catch (LinkageError error) {
            // The title bar is cosmetic: the app keeps working with the default one.
            LOG.log(System.Logger.Level.WARNING, "Could not load the native libraries for the title bar", error);
        }
    }

    /** Matches by process as well as title, so a second running copy of the app is never touched. */
    private static HWND findWindowOfThisProcess(String title) {
        int processId = Kernel32.INSTANCE.GetCurrentProcessId();
        AtomicReference<HWND> match = new AtomicReference<>();
        User32.INSTANCE.EnumWindows((handle, data) -> {
            IntByReference windowProcessId = new IntByReference();
            User32.INSTANCE.GetWindowThreadProcessId(handle, windowProcessId);
            if (windowProcessId.getValue() == processId && title.equals(windowTitle(handle))) {
                match.set(handle);
                return false;
            }
            return true;
        }, null);
        return match.get();
    }

    private static String windowTitle(HWND handle) {
        char[] buffer = new char[User32.INSTANCE.GetWindowTextLength(handle) + 1];
        User32.INSTANCE.GetWindowText(handle, buffer, buffer.length);
        return Native.toString(buffer);
    }

    private static void setAttribute(HWND handle, int attribute, int value) {
        HRESULT result = Dwmapi.INSTANCE.DwmSetWindowAttribute(
                handle, attribute, new IntByReference(value), Integer.BYTES);
        if (result.intValue() != 0) {
            // Expected on Windows 10, which supports dark mode but not custom colours.
            LOG.log(System.Logger.Level.DEBUG, "DWM attribute {0} not supported (HRESULT {1})",
                    attribute, Integer.toHexString(result.intValue()));
        }
    }

    /** Windows COLORREF stores colours as 0x00BBGGRR, the reverse of CSS hex order. */
    private static int toColorRef(int rgb) {
        int red = (rgb >> 16) & 0xFF;
        int green = (rgb >> 8) & 0xFF;
        int blue = rgb & 0xFF;
        return (blue << 16) | (green << 8) | red;
    }

    private interface Dwmapi extends StdCallLibrary {
        Dwmapi INSTANCE = Native.load("dwmapi", Dwmapi.class, W32APIOptions.DEFAULT_OPTIONS);

        HRESULT DwmSetWindowAttribute(HWND handle, int attribute, IntByReference value, int size);
    }
}
