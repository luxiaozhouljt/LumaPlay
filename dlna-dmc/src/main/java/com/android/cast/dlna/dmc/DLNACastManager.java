package com.android.cast.dlna.dmc;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.cast.dlna.core.ContentType;
import com.android.cast.dlna.core.ICast;
import com.android.cast.dlna.dmc.control.CastSession;
import com.android.cast.dlna.dmc.control.ControlImpl;
import com.android.cast.dlna.dmc.control.ICastInterface;
import com.android.cast.dlna.dmc.control.IServiceAction;
import com.orhanobut.logger.AndroidLogAdapter;
import com.orhanobut.logger.Logger;

import org.fourthline.cling.android.AndroidUpnpService;
import org.fourthline.cling.model.message.header.STAllHeader;
import org.fourthline.cling.model.message.header.UDADeviceTypeHeader;
import org.fourthline.cling.model.meta.Device;
import org.fourthline.cling.model.meta.LocalDevice;
import org.fourthline.cling.model.meta.Service;
import org.fourthline.cling.model.types.DeviceType;
import org.fourthline.cling.model.types.ServiceType;
import org.fourthline.cling.model.types.UDAServiceType;
import org.fourthline.cling.registry.Registry;
import org.fourthline.cling.support.model.DIDLContent;
import org.fourthline.cling.support.model.MediaInfo;
import org.fourthline.cling.support.model.PositionInfo;
import org.fourthline.cling.support.model.TransportInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 *
 */
public final class DLNACastManager implements ICastInterface.IControl, ICastInterface.IGetInfo, OnDeviceRegistryListener {

    //public static final DeviceType DEVICE_TYPE_DMR = new UDADeviceType("MediaRenderer");
    public static final ServiceType SERVICE_AV_TRANSPORT = new UDAServiceType("AVTransport");
    public static final ServiceType SERVICE_RENDERING_CONTROL = new UDAServiceType("RenderingControl");
    public static final ServiceType SERVICE_CONNECTION_MANAGER = new UDAServiceType("ConnectionManager");
    public static final ServiceType SERVICE_CONTENT_DIRECTORY = new UDAServiceType("ContentDirectory");

    private static class Holder {
        private static final DLNACastManager INSTANCE = new DLNACastManager();
    }

    public static DLNACastManager getInstance() {
        return Holder.INSTANCE;
    }

    private AndroidUpnpService mDLNACastService;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, IServiceAction.IServiceActionCallback<?>> mActionEventCallbackMap = new LinkedHashMap<>();

    private DeviceType mSearchDeviceType;
    private Binding binding;
    private final List<OnDeviceRegistryListener> listeners = new ArrayList<>();
    private final CastSession<ControlImpl> casts = new CastSession<>(timeout -> {
        mMainHandler.postDelayed(timeout, 12_000L);
        return () -> mMainHandler.removeCallbacks(timeout);
    });

    private DLNACastManager() {
    }

    public void enableLog() {
        java.util.logging.Logger.getLogger("org.fourthline.cling").setLevel(Level.FINEST);
        Logger.addLogAdapter(new AndroidLogAdapter());
    }

    // Each binding owns its registry listener. Delayed callbacks from a closed binding are ignored.
    public boolean bindCastService(@NonNull Context context) {
        if (binding != null) return true;
        Context app = context.getApplicationContext();
        Binding pending = new Binding(app);
        binding = pending;
        try {
            if (app.bindService(new Intent(app, DLNACastService.class), pending, Context.BIND_AUTO_CREATE)) return true;
        } catch (SecurityException | IllegalStateException denied) {
            // Release even failed bind attempts and allow a fresh attempt.
        }
        pending.release(false);
        return false;
    }

    public void unbindCastService(@NonNull Context context) {
        if (binding != null && listeners.isEmpty()) binding.release(false);
    }

    private final class Binding implements ServiceConnection {
        private final Context app;
        private final DeviceRegistryImpl discovery = new DeviceRegistryImpl(DLNACastManager.this);

        Binding(Context app) {
            this.app = app;
        }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (binding != this || binder == mDLNACastService) return;
            if (!(binder instanceof AndroidUpnpService)) {
                release(true);
                return;
            }
            mDLNACastService = (AndroidUpnpService) binder;
            try {
                Registry registry = mDLNACastService.getRegistry();
                registry.addListener(discovery);
                if (_mediaServer != null) {
                    registry.addDevice(_mediaServer);
                    _mediaServer = null;
                }
            } catch (RuntimeException unavailable) {
                release(true);
                return;
            }
            for (OnDeviceRegistryListener listener : new ArrayList<>(listeners)) notifyConnected(listener);
        }

        @Override public void onServiceDisconnected(ComponentName name) { release(true); }
        @Override public void onBindingDied(ComponentName name) { release(true); }
        @Override public void onNullBinding(ComponentName name) { release(true); }

        void release(boolean disconnected) {
            if (binding != this) return;
            binding = null;
            AndroidUpnpService previous = mDLNACastService;
            mDLNACastService = null;
            discovery.close();
            casts.close();
            try {
                if (previous != null) previous.getRegistry().removeListener(discovery);
            } catch (RuntimeException unavailable) {
                // The registry may have already been destroyed by Android.
            }
            try {
                app.unbindService(this);
            } catch (IllegalArgumentException | SecurityException alreadyReleased) {
                // No active binding remained after a failed or dead connection.
            }
            if (disconnected) {
                for (OnDeviceRegistryListener listener : new ArrayList<>(listeners)) listener.onServiceDisconnected();
            }
        }
    }

    @Nullable
    public AndroidUpnpService getService() {
        return mDLNACastService;
    }

    public void registerDeviceListener(OnDeviceRegistryListener listener) {
        if (listener == null || listeners.contains(listener)) return;
        listeners.add(listener);
        notifyConnected(listener);
    }

    private void notifyConnected(OnDeviceRegistryListener listener) {
        if (mDLNACastService == null || !listeners.contains(listener)) return;
        listener.onServiceConnected();
        if (mDLNACastService == null || !listeners.contains(listener)) return;
        for (Device<?, ?, ?> device : mDLNACastService.getRegistry().getDevices()) {
            if (checkDeviceType(device)) listener.onDeviceAdded(device);
        }
    }

    public void unregisterListener(OnDeviceRegistryListener listener) {
        listeners.remove(listener);
    }

    @Override public void onDeviceAdded(Device<?, ?, ?> device) {
        if (!checkDeviceType(device)) return;
        for (OnDeviceRegistryListener listener : new ArrayList<>(listeners)) listener.onDeviceAdded(device);
    }

    @Override public void onDeviceUpdated(Device<?, ?, ?> device) {
        if (!checkDeviceType(device)) return;
        for (OnDeviceRegistryListener listener : new ArrayList<>(listeners)) listener.onDeviceUpdated(device);
        if (!canCast(device)) casts.removed(deviceId(device));
    }

    @Override public void onDeviceRemoved(Device<?, ?, ?> device) {
        // Update rows first so an empty list cannot overwrite the selected TV's disconnect message.
        if (checkDeviceType(device)) {
            for (OnDeviceRegistryListener listener : new ArrayList<>(listeners)) listener.onDeviceRemoved(device);
        }
        casts.removed(deviceId(device));
    }

    private boolean checkDeviceType(Device<?, ?, ?> device) {
        return device != null && (mSearchDeviceType == null || mSearchDeviceType.equals(device.getType()));
    }

    public static String deviceId(Device<?, ?, ?> device) {
        if (device == null || device.getIdentity() == null || device.getIdentity().getUdn() == null) return "";
        return device.getIdentity().getUdn().toString();
    }

    public static boolean canCast(Device<?, ?, ?> device) {
        if (deviceId(device).isEmpty()) return false;
        Service<?, ?> transport = device.findService(SERVICE_AV_TRANSPORT);
        return transport != null && transport.getAction("SetAVTransportURI") != null && transport.getAction("Play") != null;
    }

    // ---- MediaServer
    // -----------------------------------------------------------------------------------------
    private LocalDevice _mediaServer;

    public void addMediaServer(LocalDevice mediaServer) {
        if (mDLNACastService != null && mediaServer != null) {
            if (mDLNACastService.getRegistry().getDevice(mediaServer.getIdentity().getUdn(), true) == null) {
                mDLNACastService.getRegistry().addDevice(mediaServer);
            }
        } else {
            _mediaServer = mediaServer;
        }
    }

    public void removeMediaServer(LocalDevice mediaServer) {
        if (mDLNACastService != null && mediaServer != null) {
            mDLNACastService.getRegistry().removeDevice(mediaServer);
        } else {
            _mediaServer = null;
        }
    }

    // -----------------------------------------------------------------------------------------
    // ---- search
    // -----------------------------------------------------------------------------------------
    public boolean search(DeviceType type, int maxSeconds) {
        if (mDLNACastService == null) return false;
        mSearchDeviceType = type;
        try {
            // Let the registry expire missing devices. Clearing it also removes the selected TV.
            mDLNACastService.getControlPoint().search(type == null ? new STAllHeader() : new UDADeviceTypeHeader(type), maxSeconds);
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    @Override
    public void cast(Device<?, ?, ?> device, ICast object) {
        ICastInterface.CastEventListener callback = (ICastInterface.CastEventListener)
                mActionEventCallbackMap.get(IServiceAction.ServiceAction.CAST.name());
        cast(device, object, result -> {
            if (callback == null) return;
            if (result == CastSession.Result.PLAYING) callback.onSuccess(object.getUri());
            else callback.onFailed(result.name());
        });
    }

    public void cast(Device<?, ?, ?> device, ICast object, CastSession.Listener listener) {
        if (mDLNACastService == null) {
            listener.onResult(CastSession.Result.DISCONNECTED);
            return;
        }
        if (!canCast(device) || object == null || object.getUri().isEmpty()) {
            listener.onResult(CastSession.Result.FAILED);
            return;
        }
        ControlImpl target;
        try {
            target = new ControlImpl(mDLNACastService.getControlPoint(), device, mActionEventCallbackMap, mSubscriptionListener);
        } catch (RuntimeException unavailable) {
            listener.onResult(CastSession.Result.FAILED);
            return;
        }
        casts.start(deviceId(device), target, object, listener);
    }

    public void detachCast(CastSession.Listener owner) {
        casts.detach(owner);
    }

    @Override
    public void play() {
        if (casts.current() != null) casts.current().play();
    }

    @Override
    public void pause() {
        if (casts.current() != null) casts.current().pause();
    }

    @Override
    public boolean isCasting(Device<?, ?, ?> device) {
        return casts.current() != null && casts.current().isCasting(device);
    }

    @Override
    public boolean isCasting(Device<?, ?, ?> device, @Nullable String uri) {
        return casts.current() != null && casts.current().isCasting(device, uri);
    }

    @Override
    public void stop() {
        ControlImpl previous = casts.current();
        casts.close();
        if (previous != null) previous.stop();
    }

    @Override
    public void seekTo(long position) {
        if (casts.current() != null) casts.current().seekTo(position);
    }

    @Override
    public void setVolume(int percent) {
        if (casts.current() != null) casts.current().setVolume(percent);
    }

    @Override
    public void setMute(boolean mute) {
        if (casts.current() != null) casts.current().setMute(mute);
    }

    @Override
    public void setBrightness(int percent) {
        if (casts.current() != null) casts.current().setBrightness(percent);
    }

    // -----------------------------------------------------------------------------------------
    // ---- Callback
    // -----------------------------------------------------------------------------------------
    public void registerActionCallbacks(IServiceAction.IServiceActionCallback<?>... callbacks) {
        _innerRegisterActionCallback(callbacks);
    }

    public void unregisterActionCallbacks() {
        if (mActionEventCallbackMap.size() > 0) {
            mActionEventCallbackMap.clear();
        }
    }

    private void _innerRegisterActionCallback(IServiceAction.IServiceActionCallback<?>... callbacks) {
        if (callbacks != null && callbacks.length > 0) {
            for (IServiceAction.IServiceActionCallback<?> callback : callbacks) {
                if (callback instanceof ICastInterface.CastEventListener) {
                    mActionEventCallbackMap.put(IServiceAction.ServiceAction.CAST.name(), callback);
                } else if (callback instanceof ICastInterface.PlayEventListener) {
                    mActionEventCallbackMap.put(IServiceAction.ServiceAction.PLAY.name(), callback);
                } else if (callback instanceof ICastInterface.PauseEventListener) {
                    mActionEventCallbackMap.put(IServiceAction.ServiceAction.PAUSE.name(), callback);
                } else if (callback instanceof ICastInterface.StopEventListener) {
                    mActionEventCallbackMap.put(IServiceAction.ServiceAction.STOP.name(), callback);
                } else if (callback instanceof ICastInterface.SeekToEventListener) {
                    mActionEventCallbackMap.put(IServiceAction.ServiceAction.SEEK_TO.name(), callback);
                }
            }
        }
    }

    private ICastInterface.ISubscriptionListener mSubscriptionListener;

    public void registerSubscriptionListener(ICastInterface.ISubscriptionListener listener) {
        mSubscriptionListener = listener;
    }

    // -----------------------------------------------------------------------------------------
    // ---- query
    // -----------------------------------------------------------------------------------------
    public void getMediaInfo(Device<?, ?, ?> device, ICastInterface.GetInfoListener<MediaInfo> listener) {
        new QueryRequest.MediaInfoRequest(device.findService(SERVICE_AV_TRANSPORT)).execute(mDLNACastService.getControlPoint(), listener);
    }

    public void getPositionInfo(Device<?, ?, ?> device, ICastInterface.GetInfoListener<PositionInfo> listener) {
        new QueryRequest.PositionInfoRequest(device.findService(SERVICE_AV_TRANSPORT)).execute(mDLNACastService.getControlPoint(), listener);
    }

    public void getTransportInfo(Device<?, ?, ?> device, ICastInterface.GetInfoListener<TransportInfo> listener) {
        new QueryRequest.TransportInfoRequest(device.findService(SERVICE_AV_TRANSPORT)).execute(mDLNACastService.getControlPoint(), listener);
    }

    public void getVolumeInfo(Device<?, ?, ?> device, ICastInterface.GetInfoListener<Integer> listener) {
        new QueryRequest.VolumeInfoRequest(device.findService(SERVICE_RENDERING_CONTROL)).execute(mDLNACastService.getControlPoint(), listener);
    }

    public void getContent(Device<?, ?, ?> device, ContentType contentType, ICastInterface.GetInfoListener<DIDLContent> listener) {
        new QueryRequest.BrowseContentRequest(device.findService(SERVICE_CONTENT_DIRECTORY), contentType.id).execute(mDLNACastService.getControlPoint(), listener);
    }
}
