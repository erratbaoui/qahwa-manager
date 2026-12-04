package com.example.qahwamanager.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.qahwamanager.data.model.ShiftScheduleEntry
import com.example.qahwamanager.data.model.ShiftScheduleWithStaff
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

@Dao
interface ShiftScheduleDao {

    @Query(
        """
        SELECT shift_schedules.*, staff.name AS staffName, staff.role AS staffRole
        FROM shift_schedules
        JOIN staff ON staff.id = shift_schedules.staffId
        WHERE shift_schedules.isDeleted = 0
          AND (shift_schedules.isFixedDaily = 1 OR shift_schedules.dateKey = :dateKey)
        ORDER BY shift_schedules.startTime ASC, shift_schedules.id ASC
        """
    )
    fun observeForDate(dateKey: String): Flow<List<ShiftScheduleWithStaff>>

    @Query(
        """
        SELECT shift_schedules.*, staff.name AS staffName, staff.role AS staffRole
        FROM shift_schedules
        JOIN staff ON staff.id = shift_schedules.staffId
        WHERE shift_schedules.isDeleted = 0
        ORDER BY shift_schedules.isFixedDaily DESC, shift_schedules.dateKey DESC, shift_schedules.startTime ASC
        """
    )
    fun observeAll(): Flow<List<ShiftScheduleWithStaff>>

    @Query("SELECT * FROM shift_schedules")
    suspend fun getAllSnapshot(): List<ShiftScheduleEntry>

    @Query("SELECT * FROM shift_schedules WHERE id = :id")
    suspend fun getById(id: Long): ShiftScheduleEntry?

    @Query("SELECT * FROM shift_schedules WHERE remoteId = :remoteId")
    suspend fun getByRemoteId(remoteId: String): ShiftScheduleEntry?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: ShiftScheduleEntry): Long

    @Update
    suspend fun update(entry: ShiftScheduleEntry)
}

object EmptyShiftScheduleDao : ShiftScheduleDao {
    override fun observeForDate(dateKey: String): Flow<List<ShiftScheduleWithStaff>> = flowOf(emptyList())
    override fun observeAll(): Flow<List<ShiftScheduleWithStaff>> = flowOf(emptyList())
    override suspend fun getAllSnapshot(): List<ShiftScheduleEntry> = emptyList()
    override suspend fun getById(id: Long): ShiftScheduleEntry? = null
    override suspend fun getByRemoteId(remoteId: String): ShiftScheduleEntry? = null
    override suspend fun insert(entry: ShiftScheduleEntry): Long = 0L
    override suspend fun update(entry: ShiftScheduleEntry) = Unit
}
