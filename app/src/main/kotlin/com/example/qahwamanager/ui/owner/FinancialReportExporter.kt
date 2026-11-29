package com.example.qahwamanager.ui.owner

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.example.qahwamanager.data.model.Spending
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ShiftExportRow(
    val shiftId: Long,
    val startedAt: Long,
    val slot: ShiftSlot,
    val staffName: String,
    val isManualEntry: Boolean,
    val grossCentimes: Long,
    val shiftSpendingsCentimes: Long,
    val countedCentimes: Long?,
) {
    val netCentimes: Long
        get() = grossCentimes - shiftSpendingsCentimes
}

data class PeriodExportData(
    val periodTitle: String,
    val fileSlug: String,
    val startMillis: Long,
    val endMillis: Long,
    val grossCentimes: Long,
    val spendingsCentimes: Long,
    val netCentimes: Long,
    val shifts: List<ShiftExportRow>,
    val spendings: List<Spending>,
) {
    val shiftLinkedSpendingsCentimes: Long
        get() = spendings.filter { it.shiftId != null }.sumOf { it.amountCentimes }

    val generalSpendingsCentimes: Long
        get() = spendings.filter { it.shiftId == null }.sumOf { it.amountCentimes }

    val profitMarginPercent: Int?
        get() = if (grossCentimes > 0L) ((netCentimes * 100L) / grossCentimes).toInt() else null
}

/**
 * Exports any Weekly or Monthly financial ledger to:
 * 1. UTF-8 (with BOM) CSV / Excel file shared via Android [FileProvider] & Share Sheet.
 * 2. Branded A4 PDF Financial Statement generated natively via Android [PdfDocument] and shared
 *    directly as a `.pdf` file via [FileProvider] (zero WebView / Print Spooler dependency).
 */
object FinancialReportExporter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f
    private const val MAX_Y = 785f

    fun formatMadPlain(centimes: Long): String {
        val sign = if (centimes < 0) "-" else ""
        val abs = kotlin.math.abs(centimes)
        val whole = abs / 100
        val rem = abs % 100
        return "$sign$whole.${rem.toString().padStart(2, '0')}"
    }

    /** Builds a UTF-8 with BOM CSV string so Arabic & French names open cleanly in Excel/Sheets. */
    fun buildCsvContent(report: PeriodExportData, cafeName: String): String {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val sb = StringBuilder()
        // UTF-8 BOM for Microsoft Excel compatibility with Arabic/French characters
        sb.append('\uFEFF')
        sb.appendLine("Qahwa Manager Financial Statement")
        sb.appendLine("Cafe,${csvCell(cafeName)}")
        sb.appendLine("Period,${csvCell(report.periodTitle)}")
        sb.appendLine("Gross Earnings (MAD),${formatMadPlain(report.grossCentimes)}")
        sb.appendLine("Shift Drawer Spendings (MAD),${formatMadPlain(report.shiftLinkedSpendingsCentimes)}")
        sb.appendLine("General Cafe Spendings (MAD),${formatMadPlain(report.generalSpendingsCentimes)}")
        sb.appendLine("Total Spendings (MAD),${formatMadPlain(report.spendingsCentimes)}")
        sb.appendLine("Net Profit (Gross - All Spendings) (MAD),${formatMadPlain(report.netCentimes)}")
        report.profitMarginPercent?.let { sb.appendLine("Net Profit Margin (%),$it%") }
        sb.appendLine("Shifts Count,${report.shifts.size}")
        sb.appendLine()

        sb.appendLine("EARNINGS BY SHIFT")
        sb.appendLine("Date,Slot,Waiter,Source,Gross (MAD),Shift Spendings (MAD),Net Profit (MAD),Counted Cash (MAD)")
        for (row in report.shifts) {
            val source = if (row.isManualEntry) "Manual" else "POS"
            val counted = row.countedCentimes?.let { formatMadPlain(it) } ?: ""
            sb.appendLine(
                listOf(
                    csvCell(dateFmt.format(Date(row.startedAt))),
                    csvCell(row.slot.name),
                    csvCell(row.staffName),
                    csvCell(source),
                    formatMadPlain(row.grossCentimes),
                    formatMadPlain(row.shiftSpendingsCentimes),
                    formatMadPlain(row.netCentimes),
                    counted,
                ).joinToString(",")
            )
        }
        sb.appendLine()

        sb.appendLine("SPENDINGS / EXPENSES")
        sb.appendLine("Date,Reason,Scope,Amount (MAD)")
        for (spending in report.spendings) {
            val scope = if (spending.shiftId != null) "Shift #${spending.shiftId}" else "General Expense"
            sb.appendLine(
                listOf(
                    csvCell(dateFmt.format(Date(spending.spentAt))),
                    csvCell(spending.title),
                    csvCell(scope),
                    formatMadPlain(spending.amountCentimes),
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    fun shareCsv(context: Context, report: PeriodExportData, cafeName: String) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeSlug = report.fileSlug.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val file = File(dir, "qahwa_${safeSlug}.csv")
        file.writeText(buildCsvContent(report, cafeName), Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_SUBJECT, "$cafeName — ${report.periodTitle}")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, report.periodTitle))
        }
    }

    fun buildPrintableHtml(report: PeriodExportData, cafeName: String): String {
        val dateFmt = SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault())
        val shiftRows = if (report.shifts.isEmpty()) {
            """<tr><td colspan="6" style="text-align:center;color:#666;">—</td></tr>"""
        } else {
            report.shifts.joinToString("") { row ->
                val badge = if (row.isManualEntry) "Manual" else "POS"
                val counted = row.countedCentimes?.let { "${formatMadPlain(it)} MAD" } ?: "—"
                """
                <tr>
                  <td>${escapeHtml(dateFmt.format(Date(row.startedAt)))}</td>
                  <td>${escapeHtml(row.slot.name)}</td>
                  <td>${escapeHtml(row.staffName)}</td>
                  <td>$badge</td>
                  <td class="num">${formatMadPlain(row.grossCentimes)} MAD</td>
                  <td class="num">$counted</td>
                </tr>
                """.trimIndent()
            }
        }
        val spendingRows = if (report.spendings.isEmpty()) {
            """<tr><td colspan="4" style="text-align:center;color:#666;">—</td></tr>"""
        } else {
            report.spendings.joinToString("") { s ->
                val scope = if (s.shiftId != null) "Shift #${s.shiftId}" else "General"
                """
                <tr>
                  <td>${escapeHtml(dateFmt.format(Date(s.spentAt)))}</td>
                  <td>${escapeHtml(s.title)}</td>
                  <td>$scope</td>
                  <td class="num neg">-${formatMadPlain(s.amountCentimes)} MAD</td>
                </tr>
                """.trimIndent()
            }
        }
        return """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="UTF-8" />
              <style>
                @page { size: A4; margin: 12mm; }
                body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; color: #143023; font-size: 10pt; }
                .header { background: #143023; color: #FAF6F0; padding: 16px 20px; border-radius: 12px; border-bottom: 4px solid #D4A359; margin-bottom: 14px; }
                .header h1 { margin: 0 0 4px 0; font-size: 16pt; }
                .header p { margin: 0; font-size: 10pt; color: #D4A359; font-weight: 600; }
                .kpis { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px; margin-bottom: 16px; }
                .kpi { border: 1px solid #D8CFC2; border-left: 4px solid #D4A359; border-radius: 8px; padding: 10px 12px; background: #FAF6F0; }
                .kpi .lbl { font-size: 8.5pt; color: #52665C; text-transform: uppercase; font-weight: 700; }
                .kpi .val { font-size: 13pt; font-weight: 800; margin-top: 2px; }
                h2 { font-size: 11.5pt; margin: 14px 0 6px 0; border-bottom: 1.5px solid #D4A359; padding-bottom: 3px; }
                table { width: 100%; border-collapse: collapse; font-size: 9pt; }
                th, td { border: 1px solid #D8CFC2; padding: 6px 8px; text-align: left; }
                th { background: #FAF6F0; font-weight: 700; }
                .num { text-align: right; font-variant-numeric: tabular-nums; font-weight: 600; }
                .neg { color: #B4412C; }
              </style>
            </head>
            <body>
              <div class="header">
                <h1>${escapeHtml(cafeName)} — Financial Statement</h1>
                <p>${escapeHtml(report.periodTitle)}</p>
              </div>
              <div class="kpis">
                <div class="kpi"><div class="lbl">Gross Earnings</div><div class="val">${formatMadPlain(report.grossCentimes)} MAD</div></div>
                <div class="kpi"><div class="lbl">Total Spendings</div><div class="val neg">-${formatMadPlain(report.spendingsCentimes)} MAD</div></div>
                <div class="kpi"><div class="lbl">Net Profit</div><div class="val">${formatMadPlain(report.netCentimes)} MAD</div></div>
              </div>
              <h2>Earnings by Shift (${report.shifts.size})</h2>
              <table>
                <thead><tr><th>Date</th><th>Slot</th><th>Waiter</th><th>Source</th><th class="num">Gross</th><th class="num">Counted</th></tr></thead>
                <tbody>$shiftRows</tbody>
              </table>
              <h2>Spendings &amp; Expenses (${report.spendings.size})</h2>
              <table>
                <thead><tr><th>Date</th><th>Reason</th><th>Scope</th><th class="num">Amount</th></tr></thead>
                <tbody>$spendingRows</tbody>
              </table>
            </body>
            </html>
        """.trimIndent()
    }

    /**
     * Generates a real multi-page A4 `.pdf` file natively via [PdfDocument] and opens Android's
     * Share Sheet (`application/pdf`) so the owner can save, print, or send it on WhatsApp/Email.
     */
    fun printPdfStatement(context: Context, report: PeriodExportData, cafeName: String) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeSlug = report.fileSlug.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val file = File(dir, "qahwa_${safeSlug}.pdf")

        val document = PdfDocument()
        try {
            val forestColor = Color.parseColor("#143023")
            val goldColor = Color.parseColor("#D4A359")
            val creamColor = Color.parseColor("#FAF6F0")
            val mutedColor = Color.parseColor("#52665C")
            val borderColor = Color.parseColor("#D8CFC2")
            val negColor = Color.parseColor("#B4412C")

            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1f
                color = borderColor
            }
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 16f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = goldColor
                textSize = 10.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = forestColor
                textSize = 12f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val headerCellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = forestColor
                textSize = 9f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = forestColor
                textSize = 9f
            }
            val bodyRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = forestColor
                textSize = 9f
                textAlign = Paint.Align.RIGHT
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val negRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = negColor
                textSize = 9f
                textAlign = Paint.Align.RIGHT
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val kpiLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = mutedColor
                textSize = 8f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val kpiValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = forestColor
                textSize = 13f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = mutedColor
                textSize = 8f
            }

            var pageNumber = 1
            var page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
            var canvas = page.canvas
            var y = MARGIN

            fun drawFooter() {
                canvas.drawLine(MARGIN, PAGE_HEIGHT - 32f, PAGE_WIDTH - MARGIN, PAGE_HEIGHT - 32f, strokePaint)
                canvas.drawText("Qahwa Manager POS · $cafeName", MARGIN, PAGE_HEIGHT - 18f, footerPaint)
                val pageText = "Page $pageNumber"
                val w = footerPaint.measureText(pageText)
                canvas.drawText(pageText, PAGE_WIDTH - MARGIN - w, PAGE_HEIGHT - 18f, footerPaint)
            }

            fun ensureSpace(needed: Float) {
                if (y + needed > MAX_Y) {
                    drawFooter()
                    document.finishPage(page)
                    pageNumber++
                    page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                    canvas = page.canvas
                    y = MARGIN
                }
            }

            // 1. Header Banner
            fillPaint.color = forestColor
            val headerRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 64f)
            canvas.drawRoundRect(headerRect, 10f, 10f, fillPaint)
            fillPaint.color = goldColor
            canvas.drawRect(MARGIN, y + 60f, PAGE_WIDTH - MARGIN, y + 64f, fillPaint)
            canvas.drawText("$cafeName — Financial Statement", MARGIN + 16f, y + 26f, titlePaint)
            canvas.drawText(report.periodTitle, MARGIN + 16f, y + 46f, subPaint)
            y += 78f

            // 2. KPI Summary Boxes (Gross, Spendings, Net Profit + Margin)
            val contentWidth = PAGE_WIDTH - MARGIN * 2
            val boxGap = 10f
            val boxWidth = (contentWidth - boxGap * 2) / 3f
            val marginSuffix = report.profitMarginPercent?.let { " ($it%)" } ?: ""
            val kpis = listOf(
                Triple("GROSS EARNINGS", "${formatMadPlain(report.grossCentimes)} MAD", forestColor),
                Triple("TOTAL SPENDINGS", "-${formatMadPlain(report.spendingsCentimes)} MAD", negColor),
                Triple("NET PROFIT$marginSuffix", "${formatMadPlain(report.netCentimes)} MAD", forestColor),
            )
            kpis.forEachIndexed { idx, (label, value, valueColor) ->
                val left = MARGIN + idx * (boxWidth + boxGap)
                val rect = RectF(left, y, left + boxWidth, y + 48f)
                fillPaint.color = creamColor
                canvas.drawRoundRect(rect, 8f, 8f, fillPaint)
                canvas.drawRoundRect(rect, 8f, 8f, strokePaint)
                fillPaint.color = goldColor
                canvas.drawRect(left, y + 4f, left + 4f, y + 44f, fillPaint)
                canvas.drawText(label, left + 12f, y + 18f, kpiLabelPaint)
                kpiValuePaint.color = valueColor
                canvas.drawText(value, left + 12f, y + 38f, kpiValuePaint)
            }
            y += 58f

            // Formula Breakdown Line
            val formulaRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 26f)
            fillPaint.color = creamColor
            canvas.drawRoundRect(formulaRect, 6f, 6f, fillPaint)
            canvas.drawRoundRect(formulaRect, 6f, 6f, strokePaint)
            val formulaText =
                "Net Profit = Gross (${formatMadPlain(report.grossCentimes)})" +
                    " - Shift Spendings (${formatMadPlain(report.shiftLinkedSpendingsCentimes)})" +
                    " - General Expenses (${formatMadPlain(report.generalSpendingsCentimes)})" +
                    " = ${formatMadPlain(report.netCentimes)} MAD"
            canvas.drawText(formulaText, MARGIN + 10f, y + 16f, headerCellPaint)
            y += 38f

            val dateFmt = SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault())

            // 3. Earnings by Shift Table (with Gross, Shift Spendings, and Net Profit per shift)
            ensureSpace(44f)
            canvas.drawText("Earnings by Shift (${report.shifts.size})", MARGIN, y, sectionPaint)
            y += 8f
            fillPaint.color = goldColor
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 1.5f, fillPaint)
            y += 12f

            fillPaint.color = creamColor
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 20f, fillPaint)
            canvas.drawText("Date", MARGIN + 6f, y + 13f, headerCellPaint)
            canvas.drawText("Waiter", MARGIN + 108f, y + 13f, headerCellPaint)
            canvas.drawText("Source", MARGIN + 215f, y + 13f, headerCellPaint)
            canvas.drawText("Gross", PAGE_WIDTH - MARGIN - 168f, y + 13f, headerCellPaint)
            canvas.drawText("Spendings", PAGE_WIDTH - MARGIN - 108f, y + 13f, headerCellPaint)
            canvas.drawText("Net Profit", PAGE_WIDTH - MARGIN - 44f, y + 13f, headerCellPaint)
            y += 22f

            if (report.shifts.isEmpty()) {
                canvas.drawText("No shifts recorded for this period.", MARGIN + 6f, y + 12f, bodyPaint)
                y += 20f
            } else {
                for (row in report.shifts) {
                    ensureSpace(20f)
                    val source = if (row.isManualEntry) "Manual" else "POS"
                    canvas.drawText(dateFmt.format(Date(row.startedAt)), MARGIN + 6f, y + 12f, bodyPaint)
                    canvas.drawText(row.staffName.take(16), MARGIN + 108f, y + 12f, bodyPaint)
                    canvas.drawText("$source · ${row.slot.name.take(3)}", MARGIN + 215f, y + 12f, bodyPaint)
                    canvas.drawText("${formatMadPlain(row.grossCentimes)}", PAGE_WIDTH - MARGIN - 134f, y + 12f, bodyRightPaint)
                    canvas.drawText(
                        if (row.shiftSpendingsCentimes > 0L) "-${formatMadPlain(row.shiftSpendingsCentimes)}" else "0.00",
                        PAGE_WIDTH - MARGIN - 66f,
                        y + 12f,
                        if (row.shiftSpendingsCentimes > 0L) negRightPaint else bodyRightPaint,
                    )
                    canvas.drawText("${formatMadPlain(row.netCentimes)} MAD", PAGE_WIDTH - MARGIN - 6f, y + 12f, bodyRightPaint)
                    y += 18f
                    canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, strokePaint)
                }
                // Totals row for shifts
                ensureSpace(22f)
                fillPaint.color = creamColor
                canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 20f, fillPaint)
                val shiftsNet = report.shifts.sumOf { it.netCentimes }
                canvas.drawText("SHIFT TOTALS", MARGIN + 6f, y + 13f, headerCellPaint)
                canvas.drawText(formatMadPlain(report.grossCentimes), PAGE_WIDTH - MARGIN - 134f, y + 13f, bodyRightPaint)
                canvas.drawText("-${formatMadPlain(report.shiftLinkedSpendingsCentimes)}", PAGE_WIDTH - MARGIN - 66f, y + 13f, negRightPaint)
                canvas.drawText("${formatMadPlain(shiftsNet)} MAD", PAGE_WIDTH - MARGIN - 6f, y + 13f, bodyRightPaint)
                y += 22f
            }

            y += 20f

            // 4. Spendings & Expenses Table
            ensureSpace(44f)
            canvas.drawText("Spendings & Expenses (${report.spendings.size})", MARGIN, y, sectionPaint)
            y += 8f
            fillPaint.color = goldColor
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 1.5f, fillPaint)
            y += 12f

            fillPaint.color = creamColor
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 20f, fillPaint)
            canvas.drawText("Date", MARGIN + 6f, y + 13f, headerCellPaint)
            canvas.drawText("Reason", MARGIN + 130f, y + 13f, headerCellPaint)
            canvas.drawText("Scope", MARGIN + 340f, y + 13f, headerCellPaint)
            canvas.drawText("Amount", PAGE_WIDTH - MARGIN - 45f, y + 13f, headerCellPaint)
            y += 22f

            if (report.spendings.isEmpty()) {
                canvas.drawText("No spendings recorded for this period.", MARGIN + 6f, y + 12f, bodyPaint)
                y += 20f
            } else {
                for (s in report.spendings) {
                    ensureSpace(20f)
                    val scope = if (s.shiftId != null) "Shift #${s.shiftId}" else "General"
                    canvas.drawText(dateFmt.format(Date(s.spentAt)), MARGIN + 6f, y + 12f, bodyPaint)
                    canvas.drawText(s.title.take(32), MARGIN + 130f, y + 12f, bodyPaint)
                    canvas.drawText(scope, MARGIN + 340f, y + 12f, bodyPaint)
                    canvas.drawText("-${formatMadPlain(s.amountCentimes)} MAD", PAGE_WIDTH - MARGIN - 6f, y + 12f, negRightPaint)
                    y += 18f
                    canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, strokePaint)
                }
            }

            drawFooter()
            document.finishPage(page)

            FileOutputStream(file).use { out ->
                document.writeTo(out)
            }
        } finally {
            document.close()
        }

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_SUBJECT, "$cafeName — ${report.periodTitle}")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, report.periodTitle))
        }
    }

    private fun csvCell(raw: String): String {
        val escaped = raw.replace("\"", "\"\"")
        return if (escaped.contains(',') || escaped.contains('"') || escaped.contains('\n')) {
            "\"$escaped\""
        } else {
            escaped
        }
    }

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
