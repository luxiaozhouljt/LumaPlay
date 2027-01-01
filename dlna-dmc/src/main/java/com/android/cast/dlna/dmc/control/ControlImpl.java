package com.android.cast.dlna.dmc.control;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.cast.dlna.core.ICast;
import com.android.cast.dlna.core.Utils;

import org.fourthline.cling.controlpoint.ControlPoint;
import org.fourthline.cling.model.meta.Device;

import java.util.Map;

public class ControlImpl implements ICastInterface.IControl, CastSession.Receiver {

    private final IServiceFactory mServiceFactory;
    private final Device<?, ?, ?> mDevice;
    private final Map<String, IServiceAction.IServiceActionCallback<?>> mCallbackMap;
    private String mUri;

    public ControlImpl(@NonNull ControlPoint controlPoint, @NonNull Device<?, ?, ?> device,
                       Map<String, IServiceAction.IServiceActionCallback<?>> map, ICastInterface.ISubscriptionListener subscriptionListener) {
        mDevice = device;
        mCallbackMap = map;
        mServiceFactory = new IServiceFactory.ServiceFactoryImpl(controlPoint, device);
        if (subscriptionListener != null) {
            ((BaseServiceExecutor) mServiceFactory.getAvService()).execute(subscriptionListener);
            ((BaseServiceExecutor) mServiceFactory.getRenderService()).execute(subscriptionListener);
        }
    }

    @Override
    public void cast(Device<?, ?, ?> device, ICast object) {
        setMedia(object, getCallback(IServiceAction.ServiceAction.CAST));
    }

    @Override
    public void setMedia(ICast object, IServiceAction.IServiceActionCallback<String> callback) {
        mUri = object.getUri();
        mServiceFactory.getAvService().cast(callback, mUri, Utils.getMetadata(object));
    }

    @Override
    public void play(IServiceAction.IServiceActionCallback<Void> callback) {
        mServiceFactory.getAvService().play(callback);
    }

    @Override
    public boolean isCasting(Device<?, ?, ?> device) {
        return mDevice.equals(device);
    }

    @Override
    public boolean isCasting(Device<?, ?, ?> device, @Nullable String uri) {
        if (TextUtils.isEmpty(uri)) return isCasting(device);
        return isCasting(device) && uri != null && uri.equals(mUri);
    }

    @Override
    public void stop() {
        mServiceFactory.getAvService().stop(getCallback(IServiceAction.ServiceAction.STOP));
    }

    @Override
    public void play() {
        mServiceFactory.getAvService().play(getCallback(IServiceAction.ServiceAction.PLAY));
    }

    @Override
    public void pause() {
        mServiceFactory.getAvService().pause(getCallback(IServiceAction.ServiceAction.PAUSE));
    }

    @Override
    public void seekTo(long position) {
        mServiceFactory.getAvService().seek(getCallback(IServiceAction.ServiceAction.SEEK_TO), position);
    }

    @Override
    public void setVolume(int percent) {
        mServiceFactory.getRenderService().setVolume(getCallback(IServiceAction.ServiceAction.SET_VOLUME), percent);
    }

    @Override
    public void setMute(boolean mute) {
        mServiceFactory.getRenderService().setMute(getCallback(IServiceAction.ServiceAction.SET_MUTE), mute);
    }

    @Override
    public void setBrightness(int percent) {
        mServiceFactory.getRenderService().setBrightness(getCallback(IServiceAction.ServiceAction.SET_BRIGHTNESS), percent);
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private <T> IServiceAction.IServiceActionCallback<T> getCallback(IServiceAction.ServiceAction action) {
        Object result = mCallbackMap.get(action.name());
        if (result == null) return null;
        return (IServiceAction.IServiceActionCallback<T>) result;
    }
}
