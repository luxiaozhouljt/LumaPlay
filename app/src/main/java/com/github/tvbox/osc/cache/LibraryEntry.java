package com.github.tvbox.osc.cache;

import com.github.tvbox.osc.bean.VodInfo;

/** 历史行的主键只标识这一条记录。同名影片和相同站点编号都可能出现多次。 */
public final class LibraryEntry {
    public final int rowId;
    public final VodInfo video;
    public final long updatedAt;

    public LibraryEntry(int rowId, VodInfo video, long updatedAt) {
        this.rowId = rowId;
        this.video = video;
        this.updatedAt = updatedAt;
    }
}
