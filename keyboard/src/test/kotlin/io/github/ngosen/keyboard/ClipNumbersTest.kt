package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Normalizer
import java.util.Random

class ClipNumbersTest {
    private fun check(text: String, vararg want: String) = assertEquals(text, want.toList(), ClipNumbers.find(text))

    @Test fun `finds account and card numbers`() {
        check("Nguyễn Văn A, STK 0123456789 Vietcombank", "0123456789")
        check("STK:0123456789", "0123456789")
        check("SỐ TÀI KHOẢN 123456", "123456")
        check("stk Vietcombank: 123456", "123456")
        check("VCB:0071000123456-LE VAN C", "0071000123456")
        check("stk: 1903 2345 6789 012 tcb Tran Thi B", "190323456789012")
        check("VCB 0071000123456 LE VAN C", "0071000123456")
        check("Em gửi anh số tk 123456 ACB ạ", "123456")
        check("so tai khoan 1020-3040-50", "1020304050")
        check("TK BIDV: 5811 0000 123456", "58110000123456")
        check("5811 0000 123456 BIDV", "58110000123456")
        check("TK 19036789000000 Techcombank", "19036789000000")
        check("Số thẻ 9704 3612 3456 7890 123", "9704361234567890123")
        check("9704 1234 5678 9012 exp 12/28", "9704123456789012")
        check("1903 2345 6789 01 TCB", "19032345678901")
        check("STK\n0123456789\nNGUYEN VAN A\n500.000", "0123456789")
        check("STK VietinBank 711A12345678", "711A12345678")
        check("CCCD 079201001234", "079201001234")
        check("Số thẻ 9704 1234  5678 9012", "9704123456789012")
        check("Số thẻ 9704\u00a01234\u00a05678\u00a09012", "9704123456789012")
        check("STK 1020\u20133040\u201350", "1020304050")
        check("*0123456789*", "0123456789")
        check("STK: 12345678\u20609012", "123456789012")
        check("MST 0101234567-001", "0101234567-001")
        check(Normalizer.normalize("số tài khoản 123456", Normalizer.Form.NFD), "123456")
    }

    @Test fun `finds phone numbers however they are written`() {
        check("gọi anh 0987 654 321 nhé", "0987654321")
        check("098.765.4321 Lan", "0987654321")
        check("0912-345-678", "0912345678")
        check("09 87 65 43 21", "0987654321")
        check("sđt +84 987 654 321", "0987654321")
        check("+84987654321", "0987654321")
        check("Gọi +1 415 555 2671", "+14155552671")
        check("Gọi +84 (0) 987 654 321", "0987654321")
        check("(+84) 987 654 321", "0987654321")
        check("Gọi +84 0987 654 321", "0987654321")
        check("Gọi +84 987654321", "0987654321")
        check("(028) 3822 1234", "02838221234")
        check("0987654321 k gọi được thì nhắn", "0987654321")
    }

    @Test fun `keeps numbers side by side apart`() {
        check("0123456789 0987654321", "0123456789", "0987654321")
        check("0123 456 789 0987 654 321", "0123456789", "0987654321")
        check("STK 0123456789 - sđt 0987 654 321", "0123456789", "0987654321")
        check("0987 654 321 - 0912 345 678", "0987654321", "0912345678")
        check("Họp 01.01.2027 0987654321", "0987654321")
        check("0123456789, 0123456789", "0123456789")
        check("Gọi 0987 654 321 12345678", "0987654321", "12345678")
        check("1020 3040 0987654321", "10203040", "0987654321")
        check("0123456789\u200B0987654321", "0123456789", "0987654321")
        check("0123456789\u20630987654321", "0123456789", "0987654321")
        check("0123456789 14:30", "0123456789")
        check("0123456789 500k", "0123456789")
        check("01/01/2027 0123456789", "0123456789")
        check("STK 19001234 0987 654 321", "19001234", "0987654321")
    }

    @Test fun `leaves a count beside a number out`() {
        check("Bàn 12 0987 654 321", "0987654321")
        check("lúc 2 0123456789", "0123456789")
        check("0123456789 2 cái", "0123456789")
        check("STK 0123456789 2 cái", "0123456789")
        check("STK 0123456789 2 CÁI", "0123456789")
        check("STK 1903 2345 6789 01 tcb", "19032345678901")
    }

    @Test fun `gives none where the ends are in doubt`() {
        check("5207 6517 4017 5356 2 cái")
        check("STK 5207 6517 4017 2 cái")
        check("0071.0001 2345 6789")
        check("1903 2345 6789 0123 4567 8901")
        check("19 0234 5678 901")
        check("0071000123 456")
        check("0071000123456 12 TCB")
        check("STK 0123456789 12 TCB")
        check("1903 2345 - 6789 01")
        check("8888 3338 22 12")
        check("STK 1903 2345 6789 0123TCB")
        check("STK 0123456789 1234TCB")
        check("Số thẻ: 97041234 56789012")
        check("STK 0123456789 01 nguyen van a")
        check("STK 711A12345678****")
        check("STK 711A12345678-01")
        check("TCB1234 0123456789")
        check("STK 0123 456 789 1234 5678")
        check("Gọi +1 415 555 2671 1234")
        check("+84 987 654 321 12")
        check("Mã đơn DH0101234567-001")
        check("TCB1903 2345 6789 0123")
        check("1903 2345 6789 0123/TCB")
        check("TK 12345678****")
        check("12345678••••")
    }

    @Test fun `leaves amounts, dates and codes`() {
        for (text in listOf(
            "Chuyển 1.500.000đ nhé", "10 000 000", "Số tiền 15000000", "25000000đ", "25123456 đồng", "500k", "20 triệu", "12.345.678đ", "12.345.678 đ", "Số tiền 12.345.678", "Số tiền: 12345678", "Tổng 12 345 678", "SỐ TIỀN 12345678", "25123456 ĐỒNG", "Chuyển 12500001₫",
            "Họp 01.01.2027 lúc 14:30", "01-01-2027", "2027-06-30", "01/01/2027 14:30", "01.01.2027 14.30", "Họp năm 2026 2027",
            "Mã đơn DH20270101001", "SPXVN012345678901", "OTP 482913", "https://shopee.vn/a-i.12345678.987654321", "zalo.me/0987654321",
            "10.762622, 106.660172", "a0123456789@gmail.com", "", "abc",
        )) check(text)
        check("Chuyển 10.000.000 vào 0123456789", "0123456789")
        check("CK 2.000.000 stk 19020000000 TCB", "19020000000")
    }

    @Test fun `reads no more than the start of a long text`() {
        check("x ".repeat(3000) + "0123456789")
        check("x".repeat(1994) + " 0123456789")
        check("x".repeat(1_980) + "\nSTK 9704 1234 5678 9012")
        // A full history is read when its panel opens.
        val start = System.nanoTime()
        for (part in listOf("x", "a.", "1 ", "1,", "1a", "stk ", "- ", "a1.", "0123 ")) repeat(80) { ClipNumbers.find("$it" + part.repeat(2_000)) }
        val millis = (System.nanoTime() - start) / 1_000_000
        println("full histories: $millis ms")
        assertTrue("$millis ms", millis < 5_000)
    }

    // Money may go where the number says: a part of it, or more than it, must not be offered.
    @Test fun `never gives a part of a number nor one run into its neighbour`() {
        val random = Random(5)
        val words = listOf("Nguyễn Văn A", "VCB", "STK", "ck giúp em", "TK", "nhé", "MB Bank", "Tran Thi B", "gửi", "2 cái", "2 CÁI", "500.000", "- 500k", "lúc 9h", "")
        fun <T> List<T>.any() = this[random.nextInt(size)]
        var given = 0
        val wrong = mutableListOf<String>()
        repeat(20_000) {
            val digits = (0 until 8 + random.nextInt(12)).joinToString("") { random.nextInt(10).toString() }
            val mark = listOf("", "", " ", " ", "  ", "\u00a0", ".", "-", "\u2013").any()
            val written = if (mark.isEmpty()) digits else digits.chunked(listOf(3, 4, 4).any()).joinToString(mark)
            val text = words.any() + listOf(" ", "\n", ": ").any() + written + listOf(" ", "\n", ", ").any() + words.any()
            val found = ClipNumbers.find(text)
            if (found == listOf(digits)) given++ else if (found.isNotEmpty()) wrong += "$text -> $found"
        }
        assertEquals(wrong.take(10).joinToString("\n"), 0, wrong.size)
        assertTrue("$given", given > 16_000)
    }

    @Test fun `gives only whole numbers beside a phone number or letters without a space`() {
        val random = Random(7)
        fun digits(n: Int) = (0 until n).joinToString("") { random.nextInt(10).toString() }
        fun written(digits: String) = listOf(digits, digits.chunked(4).joinToString(" "), digits.chunked(3).joinToString(" "))[random.nextInt(3)]
        val wrong = mutableListOf<String>()
        var given = 0
        repeat(10_000) {
            val phone = "09" + digits(8)
            val account = digits(8 + random.nextInt(9))
            val spoken = listOf(phone, phone.chunked(4).let { (a, b, c) -> "$a ${b.take(3)} ${b.drop(3)}$c" })[random.nextInt(2)]
            val texts = listOf("$spoken $account", "$account $spoken", "STK $account $spoken", "${written(account)}TCB", "TCB${written(account)}", "STK ${written(account)}/a")
            for (text in texts) {
                val found = ClipNumbers.find(text)
                given += found.size
                if (found.any { it != phone && it != account }) wrong += "$text -> $found"
            }
        }
        assertEquals(wrong.take(10).joinToString("\n"), 0, wrong.size)
        assertTrue("$given", given > 40_000)
    }
}
