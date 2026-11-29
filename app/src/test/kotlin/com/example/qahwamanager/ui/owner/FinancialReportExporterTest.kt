package com.example.qahwamanager.ui.owner

import com.example.qahwamanager.data.model.Shift
import com.example.qahwamanager.data.model.ShiftStatus
import com.example.qahwamanager.data.model.ShiftWithStaff
import com.example.qahwamanager.data.model.Spending
import com.example.qahwamanager.data.model.StaffRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class FinancialReportExporterTest {

    @Test
    fun unifiedGrossFormula_neverDoubleDeductsTicketBowlShiftSpendings() {
        val tz = TimeZone.getTimeZone("UTC")
        val shiftStart = Calendar.getInstance(tz).apply {
            set(2026, Calendar.NOVEMBER, 18, 9, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        // Ticket-bowl shift: no POS orders (expected = 0), waiter spent 60 MAD on milk from drawer
        // and handed over 440 MAD counted cash -> true gross = 500 MAD, net = 440 MAD.
        val ticketBowlShift = ShiftWithStaff(
            shift = Shift(
                id = 10,
                staffId = 1,
                status = ShiftStatus.SETTLED,
                startedAt = shiftStart,
                endedAt = shiftStart + 5 * 3_600_000L,
                expectedCentimes = 0L,
                countedCentimes = 44_000L,
                isManualEntry = false,
            ),
            staffName = "Karim",
            staffRole = StaffRole.WAITER,
        )
        val milkSpending = Spending(
            id = 1,
            shiftId = 10L,
            title = "Milk & Mint",
            amountCentimes = 6_000L,
            spentAt = shiftStart + 3_600_000L,
        )

        val state = computeOwnerDashboardState(
            closedShifts = listOf(ticketBowlShift),
            period = DashboardPeriod.ALL_TIME,
            nowMillis = shiftStart + 86_400_000L,
            timeZone = tz,
            allSpendings = listOf(milkSpending),
        )

        assertEquals(50_000L, state.totalEarningsCentimes)
        assertEquals(6_000L, state.totalSpendingsCentimes)
        assertEquals(44_000L, state.netEarningsCentimes)
        assertEquals(1, state.monthlyEarnings.size)
        assertEquals(50_000L, state.monthlyEarnings.first().totalCentimes)
        assertEquals(6_000L, state.monthlyEarnings.first().spendingsCentimes)
        assertEquals(44_000L, state.monthlyEarnings.first().netCentimes)
    }

    @Test
    fun buildCsvAndHtml_includeBomEscapingAndExactTotals() {
        val report = PeriodExportData(
            periodTitle = "November 2026",
            fileSlug = "month_2026_11",
            startMillis = 1_793_491_200_000L,
            endMillis = 1_796_083_199_999L,
            grossCentimes = 50_000L,
            spendingsCentimes = 6_000L,
            netCentimes = 44_000L,
            shifts = listOf(
                ShiftExportRow(
                    shiftId = 10L,
                    startedAt = 1_794_992_400_000L,
                    slot = ShiftSlot.MORNING,
                    staffName = "Karim",
                    isManualEntry = true,
                    grossCentimes = 50_000L,
                    shiftSpendingsCentimes = 0L,
                    countedCentimes = 50_000L,
                )
            ),
            spendings = listOf(
                Spending(
                    id = 1L,
                    shiftId = null,
                    title = "Milk, Mint & Sugar",
                    amountCentimes = 6_000L,
                    spentAt = 1_794_996_000_000L,
                )
            ),
        )

        val csv = FinancialReportExporter.buildCsvContent(report, "Café C Martinéz")
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("Gross Earnings (MAD),500.00"))
        assertTrue(csv.contains("Shift Drawer Spendings (MAD),0.00"))
        assertTrue(csv.contains("General Cafe Spendings (MAD),60.00"))
        assertTrue(csv.contains("Total Spendings (MAD),60.00"))
        assertTrue(csv.contains("Net Profit (Gross - All Spendings) (MAD),440.00"))
        assertTrue(csv.contains("Net Profit Margin (%),88%"))
        assertTrue(csv.contains("\"Milk, Mint & Sugar\""))

        val html = FinancialReportExporter.buildPrintableHtml(report, "Café C Martinéz")
        assertTrue(html.contains("500.00 MAD"))
        assertTrue(html.contains("-60.00 MAD"))
        assertTrue(html.contains("440.00 MAD"))
        assertTrue(html.contains("Milk, Mint &amp; Sugar"))
    }
}
