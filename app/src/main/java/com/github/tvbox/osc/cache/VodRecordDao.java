package com.github.tvbox.osc.cache;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/**
 * @author pj567
 * @date :2021/1/7
 * @description:
 */
@Dao
public interface VodRecordDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(VodRecord record);

    @Query("select * from vodRecord order by updateTime desc, id desc limit :size offset :offset")
    List<VodRecord> getPage(int size, int offset);

    @Query("select * from vodRecord where `sourceKey`=:sourceKey and `vodId`=:vodId order by updateTime desc, id desc limit 1")
    VodRecord getVodRecord(String sourceKey, String vodId);

    @Query("select * from vodRecord where vodId = :vodId")
    List<VodRecord> getByVodId(String vodId);

    @Delete
    int delete(VodRecord record);

    @Query("select count(*) from vodRecord")
    int getCount();

    @Query("DELETE FROM vodRecord WHERE id IN (:ids)")
    int deleteRows(List<Integer> ids);

    @Query("DELETE FROM vodRecord")
    void deleteAll();
}
