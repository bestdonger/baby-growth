package com.family.babygrowth.data

import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException

internal class AndroidDns(private val delegate: Dns = Dns.SYSTEM) : Dns {
    override fun lookup(hostname: String): List<InetAddress> = try {
        delegate.lookup(hostname)
    } catch (denied: SecurityException) {
        // Android 拒绝解析时，异步 OkHttp 只会把 IOException 交给请求的失败回调。
        throw UnknownHostException("系统拒绝网络访问").apply { initCause(denied) }
    }
}
