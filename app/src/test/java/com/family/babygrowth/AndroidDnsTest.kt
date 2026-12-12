package com.family.babygrowth

import com.family.babygrowth.data.AndroidDns
import okhttp3.Dns
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

class AndroidDnsTest {
    @Test fun permissionDenialIsReportedAsNetworkFailure() {
        val denied = SecurityException()
        val dns = AndroidDns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = throw denied
        })
        val failure = assertThrows(UnknownHostException::class.java) { dns.lookup("example.invalid") }
        assertSame(denied, failure.cause)
    }
}
