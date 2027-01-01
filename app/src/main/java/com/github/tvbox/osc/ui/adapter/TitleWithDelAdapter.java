package com.github.tvbox.osc.ui.adapter;

import com.chad.library.adapter.base.BaseQuickAdapter;
import com.chad.library.adapter.base.BaseViewHolder;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.util.live.LocalLivePlaylist;

import java.util.ArrayList;

public class TitleWithDelAdapter extends BaseQuickAdapter<String, BaseViewHolder> {
    public TitleWithDelAdapter() {
        super(R.layout.item_stroke_button, new ArrayList<>());
    }

    @Override
    protected void convert(BaseViewHolder helper, String item) {
        if (item.startsWith(LocalLivePlaylist.PREFIX)) helper.setText(R.id.tvName, R.string.setting39_live_local);
        else helper.setText(R.id.tvName, item);
        helper.getView(R.id.tvDel).setContentDescription(helper.itemView.getContext()
                .getString(R.string.setting39_delete_playlist, helper.getLayoutPosition() + 1));
        helper.addOnClickListener(R.id.tvName,R.id.tvDel);
    }
}
