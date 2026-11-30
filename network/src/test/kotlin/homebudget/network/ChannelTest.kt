package homebudget.network

import java.io.*
import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class ChannelTest {
    @Test fun ticketsExpireAndRejectReuseAfterSuccessOrFiveFailures() {
        val ticket = PairingTicket.issue(1000)
        assertEquals(24, ticket.code.length)
        assertTrue(ticket.consume(ticket.code, 1001))
        assertFalse(ticket.consume(ticket.code, 1002))
        val expired = PairingTicket.issue(1000)
        assertFalse(expired.consume(expired.code, 181000))
        val blocked = PairingTicket.issue(1000)
        repeat(5) { assertFalse(blocked.consume("wrong", 1001)) }
        assertFalse(blocked.consume(blocked.code, 1002))
    }
    @Test fun framesRoundTripAndRejectOverflow() {
        val output = ByteArrayOutputStream()
        val value = "sample".toByteArray()
        Channel.write(DataOutputStream(output), value)
        assertArrayEquals(value, Channel.read(DataInputStream(output.toByteArray().inputStream())))
        val invalid = ByteArrayOutputStream()
        DataOutputStream(invalid).writeInt(Channel.MAX_FRAME + 1)
        assertThrows(IllegalArgumentException::class.java) { Channel.read(DataInputStream(invalid.toByteArray().inputStream())) }
    }
    @Test fun jsonEnvelopeRejectsDeepNestingAndKeepsBracesInsideStrings() {
        val value = """{"label":"[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[[["}"""
        assertEquals(value, Channel.checkedJson(value))
        assertThrows(IllegalArgumentException::class.java) { Channel.checkedJson("[".repeat(21) + "]".repeat(21)) }
        assertThrows(IllegalArgumentException::class.java) { Channel.checkedJson("""{"unterminated":"[""") }
    }

    @Test fun onlyPrivateAndLinkLocalAddressesAccepted() {
        assertTrue(Channel.local(InetAddress.getByName("192.168.9.2")))
        assertTrue(Channel.local(InetAddress.getByName("fd00::abcd")))
        assertFalse(Channel.local(InetAddress.getByName("8.8.8.8")))
        assertFalse(Channel.local(InetAddress.getByName("127.0.0.1")))
    }
}
