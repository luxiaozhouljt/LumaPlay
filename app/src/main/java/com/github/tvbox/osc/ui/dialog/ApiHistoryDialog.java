package com.github.tvbox.osc.ui.dialog;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.github.tvbox.osc.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.github.tvbox.osc.databinding.DialogTitleListBinding;
import com.github.tvbox.osc.ui.adapter.TitleWithDelAdapter;
import com.github.tvbox.osc.ui.widget.LinearSpacingItemDecoration;
import com.github.tvbox.osc.util.HawkConfig;
import com.lxj.xpopup.core.BottomPopupView;
import com.lxj.xpopup.interfaces.OnInputConfirmListener;
import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;

/**
 * @Author : Liu XiaoRan
 * @Email : 592923276@qq.com
 * @Date : on 2023/10/26 10:52.
 * @Description :
 */
public class ApiHistoryDialog extends BottomPopupView {
    private final String mPreApi;
    private final OnInputConfirmListener mOnInputConfirmListener;
    private ArrayList<String> mLiveHistory;

    public ApiHistoryDialog(@NonNull Context context, String preApi, OnInputConfirmListener onInputConfirmListener) {
        super(context);
        mPreApi = preApi;
        mOnInputConfirmListener = onInputConfirmListener;
    }

    @Override
    protected int getImplLayoutId() {
        return R.layout.dialog_title_list;
    }

    @Override
    protected void onCreate() {
        super.onCreate();
        DialogTitleListBinding binding = DialogTitleListBinding.bind(getPopupImplView());
        binding.title.setText(R.string.setting39_live_history);

        binding.ivUseTip.setOnClickListener(view -> {
            new MaterialAlertDialogBuilder(getContext())
                    .setTitle(R.string.setting39_live_help)
                    .setMessage(R.string.setting39_live_help_detail)
                    .setPositiveButton(R.string.setting39_got_it, null)
                    .show();
        });

        binding.rv.setLayoutManager(new LinearLayoutManager(getContext()));
        binding.rv.addItemDecoration(new LinearSpacingItemDecoration(20, true));
        TitleWithDelAdapter adapter = new TitleWithDelAdapter();
        binding.rv.setAdapter(adapter);

        mLiveHistory = Hawk.get(HawkConfig.LIVE_HISTORY, new ArrayList<String>());
        mLiveHistory.remove(mPreApi);
        adapter.setNewData(mLiveHistory);
        adapter.setOnItemChildClickListener((adapter1, view, position) -> {
            if (view.getId() == R.id.tvDel) {
                // 当前地址仅从候选项隐藏，删除时不改变已保存的其它地址和顺序。
                ArrayList<String> saved = Hawk.get(HawkConfig.LIVE_HISTORY, new ArrayList<String>());
                saved.remove(mLiveHistory.remove(position));
                adapter1.notifyDataSetChanged();
                Hawk.put(HawkConfig.LIVE_HISTORY, saved);
                if (mLiveHistory.isEmpty()) dismiss();
            }else {
                mOnInputConfirmListener.onConfirm(mLiveHistory.get(position));
                dismiss();
            }
        });
    }
}
