package homebudget.domain

import homebudget.core.Money
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class DomainTest {
    private val date = LocalDate.parse("2025-01-31")

    @Test fun moneyParsesExactGroszAndRejectsPrecisionLoss() {
        assertEquals(123456L, Money.parse("1\u00a0234,56"))
        assertEquals(10L, Money.parse("0.10"))
        assertNull(Money.parse("0,001"))
        assertNull(Money.parse("-4,50"))
    }

    @Test fun transfersMoveMoneyWithoutChangingTotals() {
        val entries = listOf(
            Transaction("1", Kind.INCOME, 10_000, date, "Salary", "bank"),
            Transaction("2", Kind.TRANSFER, 5_000, date, "Savings", "bank", "savings"),
            Transaction("3", Kind.EXPENSE, 499, date, "Lunch", "bank")
        )
        assertEquals(Totals(10_000, 499), Finance.totals(entries))
        assertEquals(4_501, Finance.walletBalance(entries, "bank"))
        assertEquals(5_000, Finance.walletBalance(entries, "savings"))
    }

    @Test fun allocationsRespectReceiptTotalAndRemainder() {
        val receipt = Receipt(total = 2030, items = listOf(
            ReceiptItem("Chleb", total = 650, category = "food"),
            ReceiptItem("Mydło", total = 990, category = "house")
        ))
        assertEquals(mapOf("food" to 650L, "house" to 990L, null to 390L), Finance.allocations(receipt))
        assertThrows(IllegalArgumentException::class.java) { Finance.allocations(receipt.copy(total = 1000)) }
    }

    @Test fun parserReadsPolishFiscalReceiptIncludingDiscount() {
        val receipt = ReceiptParser.parse("""
            MARKET XYZ
            ul. Krótka 6
            NIP 123-456-78-90
            31.01.2025 12:45
            PARAGON FISKALNY
            Chleb Żyt. 2 x 4,50 9,00 A
            RABAT -1,00
            MLEKO 3,45 B
            SUMA PLN 11,45
            KARTA PŁATNICZA
            Nr paragonu 123/04
        """.trimIndent())
        assertEquals("MARKET XYZ", receipt.store)
        assertEquals(date, receipt.day)
        assertEquals("12:45", receipt.time)
        assertEquals("1234567890", receipt.nip)
        assertEquals("123/04", receipt.number)
        assertEquals("KARTA PŁATNICZA", receipt.payment)
        assertEquals(1145L, receipt.total)
        assertEquals(ReceiptItem("Chleb Żyt.", "2", 450, 100, 800), receipt.items[0])
        assertEquals(345L, receipt.items[1].total)
    }

    @Test fun parserLeavesUnknownValuesBlank() {
        val receipt = ReceiptParser.parse("PARAGON FISKALNY\nNIP 123\nSKRÓT\nSUMA PLN")
        assertNull(receipt.store)
        assertNull(receipt.day)
        assertNull(receipt.nip)
        assertNull(receipt.total)
        assertTrue(receipt.items.isEmpty())
    }

    @Test fun duplicatesRequireDateAndSeller() {
        val original = Receipt(store = "Market", day = date, number = "123", total = 4000)
        assertTrue(original.potentialDuplicate(original.copy(store = " market ")))
        assertFalse(original.potentialDuplicate(original.copy(number = "124")))
        assertFalse(original.potentialDuplicate(original.copy(day = null)))
        assertFalse(original.potentialDuplicate(original.copy(store = "Other")))
    }

    @Test fun recurringAnchorsToOriginalMonthDay() {
        val value = Schedule("id", "Bill", 500, date, ScheduleType.BILL, "wallet")
        assertEquals(LocalDate.parse("2025-02-28"), value.advance().next)
        assertEquals(LocalDate.parse("2025-03-31"), value.advance().advance().next)
    }

    @Test fun rangeAnalyticsIgnoreEntriesOutsideRange() {
        val entries = listOf(Transaction("1", Kind.EXPENSE, 200, date, "A", "bank"),
            Transaction("2", Kind.EXPENSE, 500, date.plusDays(1), "B", "bank"))
        val report = Analytics.report(Ledger(transactions = entries), date.minusDays(1), date, Period.WEEK, date)
        assertEquals(100L, report.average)
        assertEquals(200L, report.forecast)
        assertEquals(200L, report.periods.single().amount)
    }
}
