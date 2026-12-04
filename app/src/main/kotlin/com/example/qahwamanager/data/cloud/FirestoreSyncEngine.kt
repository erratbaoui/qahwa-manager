package com.example.qahwamanager.data.cloud

import android.content.Context
import android.util.Log
import com.example.qahwamanager.data.db.InventoryDao
import com.example.qahwamanager.data.db.LoyaltyCustomerDao
import com.example.qahwamanager.data.db.MenuItemDao
import com.example.qahwamanager.data.db.OrderDao
import com.example.qahwamanager.data.db.ShiftDao
import com.example.qahwamanager.data.db.ShiftScheduleDao
import com.example.qahwamanager.data.db.SpendingDao
import com.example.qahwamanager.data.db.StaffDao
import com.example.qahwamanager.data.model.InventoryItem
import com.example.qahwamanager.data.model.LoyaltyConfig
import com.example.qahwamanager.data.model.MenuItem
import com.example.qahwamanager.data.model.Order
import com.example.qahwamanager.data.model.Shift
import com.example.qahwamanager.data.model.ShiftLeftOpen
import com.example.qahwamanager.data.model.ShiftScheduleEntry
import com.example.qahwamanager.data.model.Spending
import com.example.qahwamanager.data.model.Staff
import com.example.qahwamanager.notifications.CoOwnerAlert
import com.example.qahwamanager.notifications.CoOwnerAlertNotifier
import com.example.qahwamanager.notifications.CoOwnerAlertType
import com.example.qahwamanager.notifications.ShiftEndReminderScheduler
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bidirectional offline-first sync bridge between local Room SQLite and Cloud Firestore
 * scoped strictly to `/cafes/{cafeId}/...`.
 */
@Singleton
class FirestoreSyncEngine @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val menuItemDao: MenuItemDao,
    private val inventoryDao: InventoryDao,
    private val staffDao: StaffDao,
    private val shiftDao: ShiftDao,
    private val orderDao: OrderDao,
    private val spendingDao: SpendingDao,
    private val loyaltyCustomerDao: LoyaltyCustomerDao,
    private val shiftScheduleDao: ShiftScheduleDao,
) : SyncPublisher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inboundMutex = Mutex()
    private val listeners = mutableListOf<ListenerRegistration>()

    @Volatile
    private var activeCafeId: String? = null

    @Volatile
    private var loyaltyConfigListener: ((LoyaltyConfig) -> Unit)? = null

    @Volatile
    private var latestRemoteLoyaltyConfig: LoyaltyConfig? = null

    private val _syncStatus = MutableStateFlow(SyncStatus.IDLE)
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    override fun registerLoyaltyConfigListener(listener: (LoyaltyConfig) -> Unit) {
        loyaltyConfigListener = listener
        latestRemoteLoyaltyConfig?.let(listener)
    }

    fun startForCafe(cafeId: String) {
        if (activeCafeId == cafeId && listeners.isNotEmpty()) return
        stop()
        activeCafeId = cafeId
        _syncStatus.value = SyncStatus.SYNCING
        Log.i(TAG, "Starting Firestore sync for cafe=$cafeId")

        val cafeRef = firestore.collection("cafes").document(cafeId)

        listeners += cafeRef.collection("staff").addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) {
                Log.w(TAG, "Staff listener error", err)
                _syncStatus.value = SyncStatus.ERROR
                return@addSnapshotListener
            }
            val docs = snap?.documents.orEmpty()
            val fromCache = snap?.metadata?.isFromCache == true
            Log.i(TAG, "Staff snapshot: count=${docs.size}, fromCache=$fromCache")
            scope.launch {
                inboundMutex.withLock {
                    docs.forEach { doc ->
                        val data = doc.data ?: return@forEach
                        val remote = FirestoreSyncMapper.mapToStaff(doc.id, data) ?: return@forEach
                        val local = staffDao.getByRemoteId(remote.remoteId)
                        if (FirestoreSyncMapper.shouldApplyRemote(local?.updatedAt, remote.updatedAt)) {
                            if (local == null) staffDao.insert(remote)
                            else staffDao.update(remote.copy(id = local.id))
                        }
                    }
                    if (!fromCache) {
                        val remoteIds = docs.mapTo(hashSetOf()) { it.id }
                        staffDao.getAllSnapshot()
                            .filter { it.remoteId !in remoteIds }
                            .forEach { pushStaff(it) }
                    }
                }
                _syncStatus.value = if (fromCache) SyncStatus.OFFLINE else SyncStatus.SYNCED
            }
        }

        listeners += cafeRef.collection("menu_items").addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) {
                Log.w(TAG, "Menu listener error", err)
                return@addSnapshotListener
            }
            val docs = snap?.documents.orEmpty()
            val fromCache = snap?.metadata?.isFromCache == true
            scope.launch {
                inboundMutex.withLock {
                    docs.forEach { doc ->
                        val data = doc.data ?: return@forEach
                        val remote = FirestoreSyncMapper.mapToMenuItem(doc.id, data) ?: return@forEach
                        val local = menuItemDao.getByRemoteId(remote.remoteId)
                        if (FirestoreSyncMapper.shouldApplyRemote(local?.updatedAt, remote.updatedAt)) {
                            if (local == null) menuItemDao.insert(remote)
                            else menuItemDao.update(remote.copy(id = local.id))
                        }
                    }
                    if (!fromCache) {
                        val remoteIds = docs.mapTo(hashSetOf()) { it.id }
                        menuItemDao.getAllSnapshot()
                            .filter { it.remoteId !in remoteIds }
                            .forEach { pushMenuItem(it) }
                    }
                }
            }
        }

        listeners += cafeRef.collection("inventory_items").addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) {
                Log.w(TAG, "Inventory listener error", err)
                return@addSnapshotListener
            }
            val docs = snap?.documents.orEmpty()
            val fromCache = snap?.metadata?.isFromCache == true
            scope.launch {
                inboundMutex.withLock {
                    docs.forEach { doc ->
                        val data = doc.data ?: return@forEach
                        val remote = FirestoreSyncMapper.mapToInventoryItem(doc.id, data) ?: return@forEach
                        val local = inventoryDao.getByRemoteId(remote.remoteId)
                        if (FirestoreSyncMapper.shouldApplyRemote(local?.updatedAt, remote.updatedAt)) {
                            if (local == null) inventoryDao.insert(remote)
                            else inventoryDao.update(remote.copy(id = local.id))
                        }
                    }
                    if (!fromCache) {
                        val remoteIds = docs.mapTo(hashSetOf()) { it.id }
                        inventoryDao.getAllSnapshot()
                            .filter { it.remoteId !in remoteIds }
                            .forEach { pushInventoryItem(it) }
                    }
                }
            }
        }

        listeners += cafeRef.collection("shifts").addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) {
                Log.w(TAG, "Shifts listener error", err)
                return@addSnapshotListener
            }
            val docs = snap?.documents.orEmpty()
            val fromCache = snap?.metadata?.isFromCache == true
            scope.launch {
                inboundMutex.withLock {
                    docs.forEach { doc ->
                        val data = doc.data ?: return@forEach
                        val remote = FirestoreSyncMapper.mapToShift(doc.id, data) ?: return@forEach
                        val staff = staffDao.getByRemoteId(remote.staffRemoteId) ?: return@forEach
                        val local = shiftDao.getByRemoteId(remote.remoteId)
                        if (FirestoreSyncMapper.shouldApplyRemote(local?.updatedAt, remote.updatedAt)) {
                            val resolvedLeftOpen = remote.leftOpen.mapNotNull { lo ->
                                val order = orderDao.getByRemoteId(lo.orderRemoteId) ?: return@mapNotNull null
                                ShiftLeftOpen(shiftId = 0L, orderId = order.id, totalCentimes = lo.totalCentimes)
                            }
                            shiftDao.upsertRemoteShift(
                                shift = Shift(
                                    staffId = staff.id,
                                    status = remote.status,
                                    startedAt = remote.startedAt,
                                    endedAt = remote.endedAt,
                                    endedByTakeover = remote.endedByTakeover,
                                    settledAt = remote.settledAt,
                                    expectedCentimes = remote.expectedCentimes,
                                    countedCentimes = remote.countedCentimes,
                                    failedOwnerPinAttempts = remote.failedOwnerPinAttempts,
                                    isManualEntry = remote.isManualEntry,
                                    isDeleted = remote.isDeleted,
                                    remoteId = remote.remoteId,
                                    updatedAt = remote.updatedAt,
                                ),
                                leftOpen = resolvedLeftOpen,
                            )
                        }
                    }
                    if (!fromCache) {
                        val remoteIds = docs.mapTo(hashSetOf()) { it.id }
                        shiftDao.getAllSnapshot()
                            .filter { it.remoteId !in remoteIds }
                            .forEach { pushShift(it.id) }
                    }
                    ShiftEndReminderScheduler.ensureScheduledAndCheckNow(appContext)
                }
            }
        }

        listeners += cafeRef.collection("orders").addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) {
                Log.w(TAG, "Orders listener error", err)
                return@addSnapshotListener
            }
            val docs = snap?.documents.orEmpty()
            val fromCache = snap?.metadata?.isFromCache == true
            scope.launch {
                inboundMutex.withLock {
                    docs.forEach { doc ->
                        val data = doc.data ?: return@forEach
                        val remote = FirestoreSyncMapper.mapToOrder(doc.id, data) ?: return@forEach
                        val local = orderDao.getByRemoteId(remote.remoteId)
                        if (FirestoreSyncMapper.shouldApplyRemote(local?.updatedAt, remote.updatedAt)) {
                            val openedShiftId = remote.openedShiftRemoteId?.let { shiftDao.getByRemoteId(it)?.id }
                            val paidShiftId = remote.paidShiftRemoteId?.let { shiftDao.getByRemoteId(it)?.id }
                            val cancelledShiftId = remote.cancelledShiftRemoteId?.let { shiftDao.getByRemoteId(it)?.id }
                            orderDao.upsertRemoteOrderWithItems(
                                order = Order(
                                    tableNumber = remote.tableNumber,
                                    status = remote.status,
                                    createdAt = remote.createdAt,
                                    totalCentimes = remote.totalCentimes,
                                    openedShiftId = openedShiftId,
                                    paidShiftId = paidShiftId,
                                    paidAt = remote.paidAt,
                                    cancelledAt = remote.cancelledAt,
                                    cancelledShiftId = cancelledShiftId,
                                    remoteId = remote.remoteId,
                                    updatedAt = remote.updatedAt,
                                ),
                                items = remote.items,
                            )
                        }
                    }
                    if (!fromCache) {
                        val remoteIds = docs.mapTo(hashSetOf()) { it.id }
                        orderDao.getAllSnapshot()
                            .filter { it.remoteId !in remoteIds }
                            .forEach { pushOrder(it.id) }
                    }
                }
            }
        }

        listeners += cafeRef.collection("spendings").addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) {
                Log.w(TAG, "Spendings listener error", err)
                return@addSnapshotListener
            }
            val docs = snap?.documents.orEmpty()
            val fromCache = snap?.metadata?.isFromCache == true
            scope.launch {
                inboundMutex.withLock {
                    docs.forEach { doc ->
                        val data = doc.data ?: return@forEach
                        val remote = FirestoreSyncMapper.mapToSpending(doc.id, data) ?: return@forEach
                        val local = spendingDao.getByRemoteId(remote.remoteId)
                        if (FirestoreSyncMapper.shouldApplyRemote(local?.updatedAt, remote.updatedAt)) {
                            val localShiftId = remote.shiftRemoteId?.let { shiftDao.getByRemoteId(it)?.id }
                            val mapped = Spending(
                                id = local?.id ?: 0L,
                                shiftId = localShiftId,
                                title = remote.title,
                                amountCentimes = remote.amountCentimes,
                                spentAt = remote.spentAt,
                                remoteId = remote.remoteId,
                                updatedAt = remote.updatedAt,
                                isDeleted = remote.isDeleted,
                            )
                            if (local == null) spendingDao.insert(mapped)
                            else spendingDao.update(mapped)
                        }
                    }
                    if (!fromCache) {
                        val remoteIds = docs.mapTo(hashSetOf()) { it.id }
                        spendingDao.getAllSnapshot()
                            .filter { it.remoteId !in remoteIds }
                            .forEach { pushSpending(it.id) }
                    }
                }
            }
        }

        listeners += cafeRef.collection("loyalty_customers").addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) {
                Log.w(TAG, "Loyalty customers listener error", err)
                return@addSnapshotListener
            }
            val docs = snap?.documents.orEmpty()
            val fromCache = snap?.metadata?.isFromCache == true
            scope.launch {
                inboundMutex.withLock {
                    docs.forEach { doc ->
                        val data = doc.data ?: return@forEach
                        val remote = FirestoreSyncMapper.mapToLoyaltyCustomer(doc.id, data) ?: return@forEach
                        val local = loyaltyCustomerDao.getByRemoteId(remote.remoteId)
                            ?: loyaltyCustomerDao.getByPhone(remote.phone)
                        if (FirestoreSyncMapper.shouldApplyRemote(local?.updatedAt, remote.updatedAt)) {
                            if (local == null) loyaltyCustomerDao.insert(remote)
                            else loyaltyCustomerDao.update(remote.copy(id = local.id))
                        }
                    }
                    if (!fromCache) {
                        val remoteIds = docs.mapTo(hashSetOf()) { it.id }
                        loyaltyCustomerDao.getAllSnapshot()
                            .filter { it.remoteId !in remoteIds }
                            .forEach { pushLoyaltyCustomer(it.id) }
                    }
                }
            }
        }

        listeners += cafeRef.collection("shift_schedules").addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) {
                Log.w(TAG, "Shift schedules listener error", err)
                return@addSnapshotListener
            }
            val docs = snap?.documents.orEmpty()
            val fromCache = snap?.metadata?.isFromCache == true
            scope.launch {
                inboundMutex.withLock {
                    docs.forEach { doc ->
                        val data = doc.data ?: return@forEach
                        val remote = FirestoreSyncMapper.mapToShiftSchedule(doc.id, data) ?: return@forEach
                        val staff = staffDao.getByRemoteId(remote.staffRemoteId) ?: return@forEach
                        val local = shiftScheduleDao.getByRemoteId(remote.remoteId)
                        if (FirestoreSyncMapper.shouldApplyRemote(local?.updatedAt, remote.updatedAt)) {
                            val mapped = ShiftScheduleEntry(
                                id = local?.id ?: 0L,
                                staffId = staff.id,
                                dateKey = remote.dateKey,
                                isFixedDaily = remote.isFixedDaily,
                                startTime = remote.startTime,
                                endTime = remote.endTime,
                                note = remote.note,
                                remoteId = remote.remoteId,
                                updatedAt = remote.updatedAt,
                                isDeleted = remote.isDeleted,
                            )
                            if (local == null) shiftScheduleDao.insert(mapped)
                            else shiftScheduleDao.update(mapped)
                        }
                    }
                    if (!fromCache) {
                        val remoteIds = docs.mapTo(hashSetOf()) { it.id }
                        shiftScheduleDao.getAllSnapshot()
                            .filter { it.remoteId !in remoteIds }
                            .forEach { pushShiftSchedule(it.id) }
                    }
                    ShiftEndReminderScheduler.ensureScheduledAndCheckNow(appContext)
                }
            }
        }

        listeners += cafeRef.collection("public_profile").document("config")
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
                if (err != null) {
                    Log.w(TAG, "Public profile config listener error", err)
                    return@addSnapshotListener
                }
                val fromCache = snap?.metadata?.isFromCache == true
                val data = snap?.data
                if (data != null) {
                    FirestoreSyncMapper.mapToLoyaltyConfig(data)?.let { remoteConfig ->
                        latestRemoteLoyaltyConfig = remoteConfig
                        loyaltyConfigListener?.invoke(remoteConfig)
                    }
                } else if (!fromCache) {
                    pushLoyaltyConfig(LoyaltyConfig(updatedAt = System.currentTimeMillis()))
                }
            }

        val lastSeenAlertMs = CoOwnerAlertNotifier.getOrInitLastSeen(appContext, cafeId)
        listeners += cafeRef.collection("activity_alerts")
            .whereGreaterThan("createdAt", lastSeenAlertMs)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    Log.w(TAG, "Activity alerts listener error", err)
                    return@addSnapshotListener
                }
                val currentUid = auth.currentUser?.uid
                snap?.documentChanges.orEmpty()
                    .filter { it.type == DocumentChange.Type.ADDED }
                    .forEach { change ->
                        val doc = change.document
                        val typeStr = doc.getString("type") ?: return@forEach
                        val type = runCatching { CoOwnerAlertType.valueOf(typeStr) }.getOrNull() ?: return@forEach
                        val alert = CoOwnerAlert(
                            id = doc.id,
                            type = type,
                            title = doc.getString("title").orEmpty(),
                            amountCentimes = doc.getLong("amountCentimes"),
                            quantity = doc.getDouble("quantity"),
                            unit = doc.getString("unit"),
                            actorUid = doc.getString("actorUid").orEmpty(),
                            actorName = doc.getString("actorName").orEmpty(),
                            createdAt = doc.getLong("createdAt") ?: 0L,
                        )
                        CoOwnerAlertNotifier.notifyIfRelevant(appContext, cafeId, currentUid, alert)
                    }
            }
    }

    fun stop() {
        listeners.forEach { it.remove() }
        listeners.clear()
        activeCafeId = null
        _syncStatus.value = SyncStatus.IDLE
    }

    /** Uploads all existing local Room rows to the active café (used when creating a new café). */
    suspend fun pushAllLocalData() {
        val cafeId = activeCafeId ?: return
        val cafeRef = firestore.collection("cafes").document(cafeId)
        val batch = firestore.batch()
        var opCount = 0

        val staffList = staffDao.getAllSnapshot()
        val staffById = staffList.associateBy { it.id }
        staffList.forEach { s ->
            batch.set(cafeRef.collection("staff").document(s.remoteId), FirestoreSyncMapper.staffToMap(s))
            opCount++
        }

        menuItemDao.getAllSnapshot().forEach { m ->
            batch.set(cafeRef.collection("menu_items").document(m.remoteId), FirestoreSyncMapper.menuItemToMap(m))
            opCount++
        }

        inventoryDao.getAllSnapshot().forEach { inv ->
            batch.set(cafeRef.collection("inventory_items").document(inv.remoteId), FirestoreSyncMapper.inventoryItemToMap(inv))
            opCount++
        }

        val shifts = shiftDao.getAllSnapshot()
        val shiftById = shifts.associateBy { it.id }
        val orders = orderDao.getAllSnapshot()
        val orderById = orders.associateBy { it.id }

        shifts.forEach { shift ->
            val staffRemoteId = staffById[shift.staffId]?.remoteId ?: return@forEach
            val leftOpen = shiftDao.getLeftOpenSnapshot(shift.id).mapNotNull { lo ->
                val orderRemoteId = orderById[lo.orderId]?.remoteId ?: return@mapNotNull null
                RemoteShiftLeftOpen(orderRemoteId, lo.totalCentimes)
            }
            batch.set(
                cafeRef.collection("shifts").document(shift.remoteId),
                FirestoreSyncMapper.shiftToMap(shift, staffRemoteId, leftOpen),
            )
            opCount++
        }

        orders.forEach { order ->
            val items = orderDao.getItemsSnapshot(order.id)
            batch.set(
                cafeRef.collection("orders").document(order.remoteId),
                FirestoreSyncMapper.orderToMap(
                    order = order,
                    items = items,
                    openedShiftRemoteId = order.openedShiftId?.let { shiftById[it]?.remoteId },
                    paidShiftRemoteId = order.paidShiftId?.let { shiftById[it]?.remoteId },
                    cancelledShiftRemoteId = order.cancelledShiftId?.let { shiftById[it]?.remoteId },
                ),
            )
            opCount++
        }

        spendingDao.getAllSnapshot().forEach { spending ->
            val shiftRemoteId = spending.shiftId?.let { shiftById[it]?.remoteId }
            batch.set(
                cafeRef.collection("spendings").document(spending.remoteId),
                FirestoreSyncMapper.spendingToMap(spending, shiftRemoteId),
            )
            opCount++
        }

        loyaltyCustomerDao.getAllSnapshot().forEach { customer ->
            batch.set(
                cafeRef.collection("loyalty_customers").document(customer.remoteId),
                FirestoreSyncMapper.loyaltyCustomerToMap(customer),
            )
            opCount++
        }

        shiftScheduleDao.getAllSnapshot().forEach { schedule ->
            val staffRemoteId = staffById[schedule.staffId]?.remoteId ?: return@forEach
            batch.set(
                cafeRef.collection("shift_schedules").document(schedule.remoteId),
                FirestoreSyncMapper.shiftScheduleToMap(schedule, staffRemoteId),
            )
            opCount++
        }

        if (opCount > 0) {
            batch.commit().await()
        }
    }

    override fun pushMenuItem(item: MenuItem) {
        val cafeId = activeCafeId ?: return
        scope.launch {
            runCatching {
                firestore.collection("cafes").document(cafeId)
                    .collection("menu_items").document(item.remoteId)
                    .set(FirestoreSyncMapper.menuItemToMap(item))
                    .await()
            }.onFailure { Log.w(TAG, "Failed to push menu item ${item.remoteId}", it) }
        }
    }

    override fun pushInventoryItem(item: InventoryItem) {
        val cafeId = activeCafeId ?: return
        scope.launch {
            runCatching {
                firestore.collection("cafes").document(cafeId)
                    .collection("inventory_items").document(item.remoteId)
                    .set(FirestoreSyncMapper.inventoryItemToMap(item))
                    .await()
            }.onFailure { Log.w(TAG, "Failed to push inventory item ${item.remoteId}", it) }
        }
        if (!item.isDeleted && item.quantity <= item.lowStockThreshold) {
            publishCoOwnerAlert(
                type = CoOwnerAlertType.LOW_STOCK,
                title = item.name,
                quantity = item.quantity,
                unit = item.unit,
            )
        }
    }

    override fun pushStaff(staff: Staff) {
        val cafeId = activeCafeId ?: return
        scope.launch {
            runCatching {
                firestore.collection("cafes").document(cafeId)
                    .collection("staff").document(staff.remoteId)
                    .set(FirestoreSyncMapper.staffToMap(staff))
                    .await()
                Log.i(TAG, "Pushed staff ${staff.name} (${staff.remoteId})")
            }.onFailure { Log.w(TAG, "Failed to push staff ${staff.remoteId}", it) }
        }
    }

    override fun pushShift(shiftId: Long) {
        val cafeId = activeCafeId ?: return
        scope.launch {
            runCatching {
                val shift = shiftDao.getById(shiftId) ?: return@launch
                val staff = staffDao.getById(shift.staffId) ?: return@launch
                val leftOpen = shiftDao.getLeftOpenSnapshot(shift.id).mapNotNull { lo ->
                    val order = orderDao.getById(lo.orderId) ?: return@mapNotNull null
                    RemoteShiftLeftOpen(order.remoteId, lo.totalCentimes)
                }
                firestore.collection("cafes").document(cafeId)
                    .collection("shifts").document(shift.remoteId)
                    .set(FirestoreSyncMapper.shiftToMap(shift, staff.remoteId, leftOpen))
                    .await()
                Log.i(TAG, "Pushed shift $shiftId (${shift.remoteId})")
            }.onFailure { Log.w(TAG, "Failed to push shift $shiftId", it) }
        }
    }

    override fun pushOrder(orderId: Long) {
        val cafeId = activeCafeId ?: return
        scope.launch {
            runCatching {
                val order = orderDao.getById(orderId) ?: return@launch
                val items = orderDao.getItemsSnapshot(order.id)
                val openedShiftRemote = order.openedShiftId?.let { shiftDao.getById(it)?.remoteId }
                val paidShiftRemote = order.paidShiftId?.let { shiftDao.getById(it)?.remoteId }
                val cancelledShiftRemote = order.cancelledShiftId?.let { shiftDao.getById(it)?.remoteId }
                firestore.collection("cafes").document(cafeId)
                    .collection("orders").document(order.remoteId)
                    .set(
                        FirestoreSyncMapper.orderToMap(
                            order = order,
                            items = items,
                            openedShiftRemoteId = openedShiftRemote,
                            paidShiftRemoteId = paidShiftRemote,
                            cancelledShiftRemoteId = cancelledShiftRemote,
                        )
                    )
                    .await()
            }.onFailure { Log.w(TAG, "Failed to push order $orderId", it) }
        }
    }

    override fun pushSpending(spendingId: Long) {
        val cafeId = activeCafeId ?: return
        scope.launch {
            runCatching {
                val spending = spendingDao.getById(spendingId) ?: return@launch
                val shiftRemoteId = spending.shiftId?.let { shiftDao.getById(it)?.remoteId }
                firestore.collection("cafes").document(cafeId)
                    .collection("spendings").document(spending.remoteId)
                    .set(FirestoreSyncMapper.spendingToMap(spending, shiftRemoteId))
                    .await()
                Log.i(TAG, "Pushed spending $spendingId (${spending.remoteId})")
            }.onFailure { Log.w(TAG, "Failed to push spending $spendingId", it) }
        }
    }

    override fun pushLoyaltyCustomer(customerId: Long) {
        val cafeId = activeCafeId ?: return
        scope.launch {
            runCatching {
                val customer = loyaltyCustomerDao.getById(customerId) ?: return@launch
                firestore.collection("cafes").document(cafeId)
                    .collection("loyalty_customers").document(customer.remoteId)
                    .set(FirestoreSyncMapper.loyaltyCustomerToMap(customer))
                    .await()
                Log.i(TAG, "Pushed loyalty customer $customerId (${customer.remoteId})")
            }.onFailure { Log.w(TAG, "Failed to push loyalty customer $customerId", it) }
        }
    }

    override fun pushShiftSchedule(scheduleId: Long) {
        val cafeId = activeCafeId ?: return
        scope.launch {
            runCatching {
                val schedule = shiftScheduleDao.getById(scheduleId) ?: return@launch
                val staff = staffDao.getById(schedule.staffId) ?: return@launch
                firestore.collection("cafes").document(cafeId)
                    .collection("shift_schedules").document(schedule.remoteId)
                    .set(FirestoreSyncMapper.shiftScheduleToMap(schedule, staff.remoteId))
                    .await()
                Log.i(TAG, "Pushed shift schedule $scheduleId (${schedule.remoteId})")
            }.onFailure { Log.w(TAG, "Failed to push shift schedule $scheduleId", it) }
        }
    }

    override fun pushLoyaltyConfig(config: LoyaltyConfig) {
        val cafeId = activeCafeId ?: return
        scope.launch {
            runCatching {
                firestore.collection("cafes").document(cafeId)
                    .collection("public_profile").document("config")
                    .set(FirestoreSyncMapper.loyaltyConfigToMap(config))
                    .await()
                Log.i(TAG, "Pushed loyalty config for cafe=$cafeId")
            }.onFailure { Log.w(TAG, "Failed to push loyalty config", it) }
        }
    }

    override fun publishCoOwnerAlert(
        type: CoOwnerAlertType,
        title: String,
        amountCentimes: Long?,
        quantity: Double?,
        unit: String?,
    ) {
        val cafeId = activeCafeId ?: return
        val user = auth.currentUser ?: return
        val cleanedTitle = title.trim().take(120)
        if (cleanedTitle.isEmpty()) return
        val actorName = user.displayName?.takeIf { it.isNotBlank() }
            ?: user.email?.substringBefore("@")?.take(40)
            ?: ""
        val now = System.currentTimeMillis()
        val payload = buildMap<String, Any?> {
            put("type", type.name)
            put("title", cleanedTitle)
            if (amountCentimes != null) put("amountCentimes", amountCentimes.coerceAtLeast(0L))
            if (quantity != null) put("quantity", quantity.coerceAtLeast(0.0))
            if (!unit.isNullOrBlank()) put("unit", unit.take(30))
            put("actorUid", user.uid)
            put("actorName", actorName)
            put("createdAt", now)
        }
        scope.launch {
            runCatching {
                firestore.collection("cafes").document(cafeId)
                    .collection("activity_alerts").document(UUID.randomUUID().toString())
                    .set(payload)
                    .await()
            }.onFailure { Log.w(TAG, "Failed to publish co-owner alert ($type)", it) }
        }
    }

    companion object {
        private const val TAG = "FirestoreSyncEngine"
    }
}
