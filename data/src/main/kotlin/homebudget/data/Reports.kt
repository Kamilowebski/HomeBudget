package homebudget.data

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import homebudget.core.Money
import homebudget.domain.*
import java.io.OutputStream

object Reports {
    fun csv(ledger: Ledger, output: OutputStream) {
        fun cell(text: String): String {
            val prefix = if (text.trimStart().firstOrNull() in listOf('=', '+', '-', '@') ||
                text.firstOrNull() in listOf('\r', '\n', '\t')) "'" else ""
            return "\"" + prefix + text.replace("\"", "\"\"") + "\""
        }
        output.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write("\uFEFFid;data;typ;kwota_pln;nazwa;portfel;portfel_docelowy;kategoria;osoba;notatka\r\n")
            ledger.transactions.forEach { item ->
                val fields = listOf(item.id, item.day.toString(), item.kind.name, Money.edit(item.amount), item.name,
                    ledger.wallets.find { it.id == item.wallet }?.name.orEmpty(), ledger.wallets.find { it.id == item.destination }?.name.orEmpty(),
                    ledger.categories.find { it.id == item.category }?.name.orEmpty(), ledger.people.find { it.id == item.person }?.name.orEmpty(), item.note)
                writer.write(fields.joinToString(";") { cell(it) } + "\r\n")
            }
        }
    }

    fun pdf(ledger: Ledger, output: OutputStream) {
        val totals = Finance.totals(ledger.transactions)
        val rows = listOf("Przychody  ${Money.format(totals.income)}", "Wydatki  ${Money.format(totals.expense)}",
            "Bilans  ${Money.format(totals.balance)}", "") + ledger.transactions.map {
            "${it.day}    ${it.name.take(46)}    ${Money.format(it.amount)}    ${it.kind.name}"
        }
        val document = PdfDocument()
        try {
            val heading = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 22f; typeface = Typeface.DEFAULT_BOLD }
            val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f }
            rows.chunked(38).forEachIndexed { index, lines ->
                val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
                page.canvas.drawText("HomeBudget · ${ledger.budget?.name.orEmpty().take(35)}", 36f, 51f, heading)
                lines.forEachIndexed { line, content -> page.canvas.drawText(content, 36f, 82f + line * 19f, body) }
                page.canvas.drawText((index + 1).toString(), 548f, 813f, body)
                document.finishPage(page)
            }
            document.writeTo(output)
        } finally { document.close() }
    }
}
