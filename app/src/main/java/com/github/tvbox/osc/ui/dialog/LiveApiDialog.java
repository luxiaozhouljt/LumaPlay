package com.github.tvbox.osc.ui.dialog;

import android.content.Context;

import androidx.annotation.NonNull;

import com.blankj.utilcode.util.ToastUtils;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.databinding.DialogLiveApiBinding;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.live.LocalLivePlaylist;
import com.lxj.xpopup.XPopup;
import com.lxj.xpopup.core.CenterPopupView;
import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;

public class LiveApiDialog extends CenterPopupView {

    private DialogLiveApiBinding mBinding;

    private final Runnable importDocument;
    private String localAddress;

    public LiveApiDialog(@NonNull Context context, Runnable importDocument) {
        super(context);
        this.importDocument = importDocument;
    }

    @Override
    protected int getImplLayoutId() {
        return R.layout.dialog_live_api;
    }

    @Override
    protected void onCreate() {
        super.onCreate();
        mBinding = DialogLiveApiBinding.bind(getPopupImplView());
        String liveApi = Hawk.get(HawkConfig.LIVE_URL, "");
        updateEt(liveApi);

        mBinding.ivHistory.setOnClickListener(view -> {
            ArrayList<String> liveHistory = Hawk.get(HawkConfig.LIVE_HISTORY, new ArrayList<String>());
            if (liveHistory.isEmpty() || (liveHistory.size() == 1 && liveHistory.contains(liveApi))) {
                ToastUtils.showShort(R.string.setting39_live_empty);
                return;
            }
            new XPopup.Builder(getContext())
                    .asCustom(new ApiHistoryDialog(getContext(),liveApi, this::updateEt))
                    .show();
        });

        mBinding.btnImport.setOnClickListener(v -> {
            dismiss();
            importDocument.run();
        });
        mBinding.btnCancel.setOnClickListener(v -> dismiss());
        mBinding.btnConfirm.setOnClickListener(view -> {
            String newLive = mBinding.etUrl.getText().toString().trim();
            if (localAddress != null && newLive.equals(getContext().getString(R.string.setting39_live_local))) newLive = localAddress;
            if (newLive.startsWith("/") || newLive.startsWith("file:") || newLive.startsWith("clan://localhost/")) {
                ToastUtils.showLong(R.string.setting39_live_use_file);
                return;
            }
            // Capture Live input into Settings & Live History (max 20)
            if (!Hawk.put(HawkConfig.LIVE_URL, newLive)) {
                ToastUtils.showLong(R.string.library_write_error);
                return;
            }
            if (!newLive.isEmpty()) {
                ArrayList<String> liveHistory = Hawk.get(HawkConfig.LIVE_HISTORY, new ArrayList<String>());
                if (!liveHistory.contains(newLive))
                    liveHistory.add(0, newLive);
                if (liveHistory.size() > 20)
                    liveHistory.remove(20);
                Hawk.put(HawkConfig.LIVE_HISTORY, liveHistory);
            }
            ToastUtils.showShort(R.string.setting39_live_saved);
            dismiss();
        });
    }

    private void updateEt(String text){
        localAddress = text.startsWith(LocalLivePlaylist.PREFIX) ? text : null;
        if (localAddress != null) text = getContext().getString(R.string.setting39_live_local);
        mBinding.etUrl.setText(text);
        mBinding.etUrl.setSelection(text.length());
    }
}
