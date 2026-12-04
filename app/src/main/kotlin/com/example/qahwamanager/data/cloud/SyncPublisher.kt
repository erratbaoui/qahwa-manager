package com.example.qahwamanager.data.cloud

import com.example.qahwamanager.data.model.InventoryItem
import com.example.qahwamanager.data.model.LoyaltyConfig
import com.example.qahwamanager.data.model.MenuItem
import com.example.qahwamanager.data.model.Staff
import com.example.qahwamanager.notifications.CoOwnerAlertType

enum class SyncStatus { IDLE, SYNCING, SYNCED, OFFLINE, ERROR }

/**
 * Non-blocking outbound hook called by repositories after local Room mutations.
 * Default [NoOpSyncPublisher] keeps unit tests completely offline and fast.
 */
interface SyncPublisher {
    fun pushMenuItem(item: MenuItem)
    fun pushInventoryItem(item: InventoryItem)
    fun pushStaff(staff: Staff)
    fun pushShift(shiftId: Long)
    fun pushOrder(orderId: Long)
    fun pushSpending(spendingId: Long) = Unit
    fun pushLoyaltyCustomer(customerId: Long) = Unit
    fun pushShiftSchedule(scheduleId: Long) = Unit
    fun pushLoyaltyConfig(config: LoyaltyConfig) = Unit
    fun registerLoyaltyConfigListener(listener: (LoyaltyConfig) -> Unit) = Unit
    fun publishCoOwnerAlert(
        type: CoOwnerAlertType,
        title: String,
        amountCentimes: Long? = null,
        quantity: Double? = null,
        unit: String? = null,
    ) = Unit
}

object NoOpSyncPublisher : SyncPublisher {
    override fun pushMenuItem(item: MenuItem) = Unit
    override fun pushInventoryItem(item: InventoryItem) = Unit
    override fun pushStaff(staff: Staff) = Unit
    override fun pushShift(shiftId: Long) = Unit
    override fun pushOrder(orderId: Long) = Unit
    override fun pushSpending(spendingId: Long) = Unit
}
