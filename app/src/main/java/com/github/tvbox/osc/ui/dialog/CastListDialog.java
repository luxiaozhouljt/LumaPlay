package com.github.tvbox.osc.ui.dialog;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.android.cast.dlna.dmc.DLNACastManager;
import com.android.cast.dlna.dmc.OnDeviceRegistryListener;
import com.android.cast.dlna.dmc.control.CastSession;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.bean.CastVideo;
import com.github.tvbox.osc.ui.adapter.CastDevicesAdapter;
import com.lxj.xpopup.core.CenterPopupView;

import org.fourthline.cling.model.meta.Device;

import java.util.ArrayList;

public class CastListDialog extends CenterPopupView implements OnDeviceRegistryListener, CastSession.Listener {
    private final CastVideo castVideo;
    private final DLNACastManager manager = DLNACastManager.getInstance();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final CastDevicesAdapter devices = new CastDevicesAdapter();
    private TextView status;
    private View refresh;
    private boolean registered;
    private boolean pending;
    private String selected;
    private final Runnable bindTimeout = this::onServiceDisconnected;
    private final Runnable endSearch = () -> {
        refresh.setEnabled(true);
        if (selected == null) status.setText(devices.getData().isEmpty() ? R.string.cast_empty : R.string.cast_choose);
    };

    public CastListDialog(@NonNull Context context, CastVideo castVideo) {
        super(context);
        this.castVideo = castVideo;
    }

    @Override protected int getImplLayoutId() {
        return R.layout.dialog_cast;
    }

    @Override protected void onCreate() {
        super.onCreate();
        status = findViewById(R.id.cast_status);
        refresh = findViewById(R.id.btn_confirm);
        findViewById(R.id.btn_cancel).setOnClickListener(view -> dismiss());
        if (castVideo.problem() != CastVideo.Problem.NONE) {
            status.setText(castVideo.problem() == CastVideo.Problem.PRIVATE
                    ? R.string.cast_private : R.string.cast_unsupported);
            refresh.setVisibility(GONE);
            return;
        }

        RecyclerView list = findViewById(R.id.rv);
        list.setLayoutManager(new LinearLayoutManager(getContext()));
        list.setAdapter(devices);
        devices.setOnItemClickListener((adapter, view, position) -> {
            Device<?, ?, ?> device = devices.getItem(position);
            if (!registered || device == null) return;
            String id = DLNACastManager.deviceId(device);
            if (pending && id.equals(selected)) return;
            handler.removeCallbacks(endSearch);
            refresh.setEnabled(true);
            pending = true;
            selected = id;
            status.setText(R.string.cast_sending);
            manager.cast(device, castVideo, this);
        });
        refresh.setOnClickListener(view -> discover());
        discover();
    }

    private void discover() {
        refresh.setEnabled(false);
        if (selected == null) status.setText(R.string.cast_searching);
        if (!registered) {
            registered = true;
            handler.postDelayed(bindTimeout, 6_000L);
            manager.registerDeviceListener(this);
            if (registered && !manager.bindCastService(getContext())) onServiceDisconnected();
        } else {
            search();
        }
    }

    @Override public void onServiceConnected() {
        handler.removeCallbacks(bindTimeout);
        search();
    }

    private void search() {
        handler.removeCallbacks(endSearch);
        if (manager.search(null, 3)) handler.postDelayed(endSearch, 6_000L);
        else onServiceDisconnected();
    }

    @Override public void onServiceDisconnected() {
        release();
        devices.setNewData(new ArrayList<>());
        refresh.setEnabled(true);
        status.setText(R.string.cast_service_failed);
    }

    @Override public void onDeviceAdded(Device<?, ?, ?> device) {
        boolean first = devices.getData().isEmpty();
        devices.update(device, DLNACastManager.canCast(device));
        if (selected == null && first && !devices.getData().isEmpty()) status.setText(R.string.cast_choose);
    }

    @Override public void onDeviceUpdated(Device<?, ?, ?> device) {
        if (DLNACastManager.canCast(device)) onDeviceAdded(device);
        else onDeviceRemoved(device);
    }

    @Override public void onDeviceRemoved(Device<?, ?, ?> device) {
        boolean hadDevices = !devices.getData().isEmpty();
        devices.update(device, false);
        if (selected == null && hadDevices && devices.getData().isEmpty()) status.setText(R.string.cast_empty);
    }

    @Override public void onResult(CastSession.Result result) {
        if (!registered) return;
        handler.removeCallbacks(endSearch);
        refresh.setEnabled(true);
        pending = false;
        if (result != CastSession.Result.PLAYING) selected = null;
        switch (result) {
            case PLAYING: status.setText(R.string.cast_accepted); break;
            case FAILED: status.setText(R.string.cast_failed); break;
            case TIMED_OUT: status.setText(R.string.cast_timeout); break;
            case DISCONNECTED: status.setText(R.string.cast_disconnected); break;
        }
    }

    private void release() {
        handler.removeCallbacksAndMessages(null);
        if (!registered) return;
        registered = false;
        pending = false;
        selected = null;
        manager.detachCast(this);
        manager.unregisterListener(this);
        manager.unbindCastService(getContext());
    }

    @Override protected void beforeDismiss() {
        release();
        super.beforeDismiss();
    }

    @Override protected void onDetachedFromWindow() {
        release();
        super.onDetachedFromWindow();
    }
}
