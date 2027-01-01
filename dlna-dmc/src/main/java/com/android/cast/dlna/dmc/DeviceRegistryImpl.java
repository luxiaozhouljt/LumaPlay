package com.android.cast.dlna.dmc;

import android.os.Handler;
import android.os.Looper;

import org.fourthline.cling.model.meta.RemoteDevice;
import org.fourthline.cling.registry.DefaultRegistryListener;
import org.fourthline.cling.registry.Registry;

/** Separate listener per service binding so queued discoveries can't leak into a later dialog. */
final class DeviceRegistryImpl extends DefaultRegistryListener {
    private final Handler main = new Handler(Looper.getMainLooper());
    private OnDeviceRegistryListener listener;

    DeviceRegistryImpl(OnDeviceRegistryListener listener) {
        this.listener = listener;
    }

    void close() {
        listener = null;
        main.removeCallbacksAndMessages(null);
    }

    @Override public void remoteDeviceAdded(Registry registry, RemoteDevice device) {
        main.post(() -> { if (listener != null) listener.onDeviceAdded(device); });
    }

    @Override public void remoteDeviceUpdated(Registry registry, RemoteDevice device) {
        main.post(() -> { if (listener != null) listener.onDeviceUpdated(device); });
    }

    @Override public void remoteDeviceRemoved(Registry registry, RemoteDevice device) {
        main.post(() -> { if (listener != null) listener.onDeviceRemoved(device); });
    }
}
