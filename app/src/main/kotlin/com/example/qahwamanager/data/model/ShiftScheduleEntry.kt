package com.example.qahwamanager.data.model

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Planned shift assignment on the café calendar:
 * - Date-specific rotating shift (`isFixedDaily = false`, `dateKey = "2026-12-04"`), e.g. Samira 07:00–14:00, Sellam 14:00–22:00.
 * - Fixed recurring daily shift (`isFixedDaily = true`, `dateKey = ""`), e.g. Security 22:00–07:00, Cleaning 14:00–22:00.
 */
@Entity(
    tableName = "shift_schedules",
    indices = [
        Index("staffId"),
        Index("dateKey"),
        Index("remoteId", unique = true),
    ]
)
data class ShiftScheduleEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val staffId: Long,
    val dateKey: String = "",
    val isFixedDaily: Boolean = false,
    val startTime: String,
    val endTime: String,
    val note: String = "",
    @ColumnInfo(defaultValue = "") val remoteId: String = UUID.randomUUID().toString(),
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0L,
    @ColumnInfo(defaultValue = "0") val isDeleted: Boolean = false,
)

data class ShiftScheduleWithStaff(
    @Embedded val schedule: ShiftScheduleEntry,
    val staffName: String,
    val staffRole: StaffRole = StaffRole.WAITER,
)
