package com.github.tvbox.osc.cache;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface DownloadEpisodeDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(DownloadEpisode episode);

    @Update
    int update(DownloadEpisode episode);

    @Delete
    int delete(DownloadEpisode episode);

    @Query("update downloadEpisode set status = 3, updateTime = :now where status = 0")
    void pauseWaiting(long now);

    @Query("update downloadEpisode set status = 5, errMsg = :message, downloadedBytes = 0, updateTime = :now where id = :id and status = 4")
    int markFileMissing(int id, String message, long now);

    @Query("select * from downloadEpisode where id = :id")
    DownloadEpisode get(int id);

    @Query("select exists(select 1 from downloadEpisode where localDir = :localDir and id != :episodeId)")
    boolean isDirectoryShared(String localDir, int episodeId);

    @Query("select * from downloadEpisode order by createTime desc")
    List<DownloadEpisode> getAll();

    @Query("select * from downloadEpisode where vodId = :vodId and flag = :flag order by episodeIndex asc")
    List<DownloadEpisode> getByVod(String vodId, String flag);

    @Query("update downloadEpisode set sourceKey = :storageKey where id = :id and sourceKey = :rawKey and status = 4")
    int bindLegacyDownload(int id, String rawKey, String storageKey);

    @Query("select * from downloadEpisode where sourceKey = :sourceKey and vodId = :vodId and flag = :flag and episodeIndex = :episodeIndex limit 1")
    DownloadEpisode getByEpisode(String sourceKey, String vodId, String flag, int episodeIndex);

    @Query("select exists(select 1 from downloadEpisode where status in (0,1,2) or (:includePaused and status = 3))")
    boolean hasActiveTasks(boolean includePaused);

    @Query("select * from downloadEpisode where status = 0 order by createTime, id limit 1")
    DownloadEpisode firstWaiting();

    @Query("select * from downloadEpisode where status = :status order by createTime, id")
    List<DownloadEpisode> getByStatus(int status);

    @Query("select * from downloadEpisode where status = 4 and localFilePath = :path limit 2")
    List<DownloadEpisode> completedByPath(String path);

    @Query("select * from downloadEpisode where status = 4 and sourceKey = :sourceKey and vodId = :vodId and flag = :flag and episodeIndex = :episodeIndex limit 1")
    DownloadEpisode getCompleted(String sourceKey, String vodId, String flag, int episodeIndex);

    @Query("select * from downloadEpisode where status = 4 and rawUrl = :rawUrl limit 1")
    DownloadEpisode getCompletedByRawUrl(String rawUrl);

    @Query("select * from downloadEpisode where status = 4 and (resolvedUrl = :url or rawUrl = :url) limit 1")
    DownloadEpisode getCompletedByUrl(String url);

    @Query("select count(id) from downloadEpisode where sourceKey = :sourceKey and vodId = :vodId and flag = :flag")
    int countByVod(String sourceKey, String vodId, String flag);

    @Query("delete from downloadEpisode where sourceKey = :sourceKey and vodId = :vodId and flag = :flag")
    int deleteByVod(String sourceKey, String vodId, String flag);

    @Query("delete from downloadEpisode")
    void deleteAll();
}
