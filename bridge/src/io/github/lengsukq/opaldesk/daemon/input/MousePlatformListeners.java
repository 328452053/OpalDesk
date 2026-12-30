package io.github.lengsukq.opaldesk.daemon.input;

import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.os.Handler;

import io.github.lengsukq.opaldesk.daemon.platform.AndroidServices;

/** Routes device and display lifecycle callbacks to the physical mouse router. */
final class MousePlatformListeners {
    private final ExternalMouseRouter owner;
    private final AndroidServices services;
    private final Handler mainHandler;
    private InputManager.InputDeviceListener inputListener;
    private DisplayManager.DisplayListener displayListener;

    MousePlatformListeners(ExternalMouseRouter owner, AndroidServices services, Handler mainHandler) {
        this.owner = owner;
        this.services = services;
        this.mainHandler = mainHandler;
    }

    void register() {
        if (services.inputManager != null) {
            inputListener = new InputManager.InputDeviceListener() {
                @Override public void onInputDeviceAdded(int deviceId) { owner.onInputTopologyChanged(); }
                @Override public void onInputDeviceRemoved(int deviceId) {
                    owner.onMouseRemoved(deviceId);
                    owner.onInputTopologyChanged();
                }
                @Override public void onInputDeviceChanged(int deviceId) { owner.onInputTopologyChanged(); }
            };
            try {
                services.inputManager.registerInputDeviceListener(inputListener, mainHandler);
            } catch (RuntimeException e) {
                System.err.println("OPALDESK_MOUSE_LISTENER_WARN: " + e.getMessage());
            }
        }
        if (services.displayManager != null) {
            displayListener = new DisplayManager.DisplayListener() {
                @Override public void onDisplayAdded(int displayId) { owner.onExternalDisplayAdded(displayId); }
                @Override public void onDisplayChanged(int displayId) {}
                @Override public void onDisplayRemoved(int displayId) { owner.onExternalDisplayRemoved(displayId); }
            };
            try {
                services.displayManager.registerDisplayListener(displayListener, mainHandler);
            } catch (RuntimeException e) {
                System.err.println("OPALDESK_MOUSE_DISP_LISTENER_WARN: " + e.getMessage());
            }
        }
    }

    void unregister() {
        if (services.inputManager != null && inputListener != null) {
            try { services.inputManager.unregisterInputDeviceListener(inputListener); } catch (RuntimeException ignored) {}
        }
        if (services.displayManager != null && displayListener != null) {
            try { services.displayManager.unregisterDisplayListener(displayListener); } catch (RuntimeException ignored) {}
        }
    }
}
