package com.github.tvbox.osc.ui.adapter;

import com.android.cast.dlna.dmc.DLNACastManager;
import com.chad.library.adapter.base.BaseQuickAdapter;
import com.chad.library.adapter.base.BaseViewHolder;
import com.github.tvbox.osc.R;

import org.fourthline.cling.model.meta.Device;

public class CastDevicesAdapter extends BaseQuickAdapter<Device<?, ?, ?>, BaseViewHolder> {

    public CastDevicesAdapter() {
        super(R.layout.item_cast_device);
    }

    @Override
    protected void convert(BaseViewHolder helper, Device<?, ?, ?> item) {
        String name = item.getDetails() == null ? null : item.getDetails().getFriendlyName();
        if (name == null || name.trim().isEmpty() || name.contains("://") || name.contains("=")) {
            helper.setText(R.id.title, R.string.cast_unknown_device);
        } else {
            helper.setText(R.id.title, name.trim());
        }
    }

    public void update(Device<?, ?, ?> device, boolean available) {
        String id = DLNACastManager.deviceId(device);
        if (id.isEmpty()) return;
        for (int i = 0; i < getData().size(); i++) {
            if (id.equals(DLNACastManager.deviceId(getItem(i)))) {
                if (!available) remove(i);
                else if (getItem(i) != device) setData(i, device);
                return;
            }
        }
        if (available) addData(device);
    }
}
