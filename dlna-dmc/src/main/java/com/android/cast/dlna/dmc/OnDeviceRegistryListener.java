package com.android.cast.dlna.dmc;

import org.fourthline.cling.model.meta.Device;

/**
 * this listener call in UI thread.
 */
public interface OnDeviceRegistryListener {
    default void onServiceConnected() {}

    default void onServiceDisconnected() {}

    void onDeviceAdded(Device<?, ?, ?> device);

    void onDeviceUpdated(Device<?, ?, ?> device);

    void onDeviceRemoved(Device<?, ?, ?> device);
}
