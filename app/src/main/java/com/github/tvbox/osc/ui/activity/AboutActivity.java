package com.github.tvbox.osc.ui.activity;

import com.blankj.utilcode.util.AppUtils;
import com.github.tvbox.osc.base.BaseVbActivity;
import com.github.tvbox.osc.databinding.ActivityAboutBinding;
import com.github.tvbox.osc.ui.cinema.screens.AboutCinemaBinder;

public class AboutActivity extends BaseVbActivity<ActivityAboutBinding> {

    @Override
    protected void init() {
        AboutCinemaBinder.bind(mBinding.composeView, AppUtils.getAppVersionName(), this::finish);
    }
}
