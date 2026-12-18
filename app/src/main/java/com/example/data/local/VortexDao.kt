package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VpnProfileDao {
    @Query("SELECT * FROM vpn_profiles ORDER BY id ASC")
    fun observeAll(): Flow<List<VpnProfileEntity>>

    @Query("SELECT * FROM vpn_profiles ORDER BY id ASC")
    suspend fun getAllOnce(): List<VpnProfileEntity>

    @Query("SELECT * FROM vpn_profiles WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): VpnProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(profile: VpnProfileEntity): Long

    @Update
    suspend fun update(profile: VpnProfileEntity)

    @Query("DELETE FROM vpn_profiles WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM vpn_profiles")
    suspend fun count(): Int
}

@Dao
interface ExitNodeDao {
    @Query("SELECT * FROM exit_nodes ORDER BY id ASC")
    fun observeAll(): Flow<List<ExitNodeEntity>>

    @Query("SELECT * FROM exit_nodes WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ExitNodeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(node: ExitNodeEntity): Long

    @Update
    suspend fun update(node: ExitNodeEntity)

    @Query("DELETE FROM exit_nodes WHERE id = :id")
    suspend fun deleteById(id: Long)
}
