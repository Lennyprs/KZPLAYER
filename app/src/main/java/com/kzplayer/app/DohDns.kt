package com.kzplayer.app

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// v149 : resolveur DNS-over-HTTPS (RFC 8484, format binaire "wire").
object DohDns : okhttp3.Dns {
    @Volatile private var appContext: Context? = null

    private val DNS_MSG_MEDIA = "application/dns-message".toMediaType()
    private const val CACHE_TTL_MS = 5L * 60L * 1000L
    private const val TYPE_A = 1
    private const val TYPE_AAAA = 28
    private const val CLASS_IN = 1

    private val cache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()

    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun init(ctx: Context) { appContext = ctx.applicationContext }

    fun clearCache() { cache.clear() }

    override fun lookup(hostname: String): List<InetAddress> {
        val ctx = appContext ?: return okhttp3.Dns.SYSTEM.lookup(hostname)
        val provider = DnsPref.current(ctx)
        if (provider == DnsPref.SYSTEM) return okhttp3.Dns.SYSTEM.lookup(hostname)

        val endpoint = DnsPref.endpointFor(ctx, provider)
        if (endpoint.isBlank() || !endpoint.startsWith("http")) {
            return okhttp3.Dns.SYSTEM.lookup(hostname)
        }

        val dohHost = try { URI(endpoint).host?.lowercase() } catch (_: Exception) { null }
        if (dohHost != null && hostname.lowercase() == dohHost) {
            return okhttp3.Dns.SYSTEM.lookup(hostname)
        }

        val now = System.currentTimeMillis()
        val cached = cache[hostname]
        if (cached != null && cached.first > now) {
            return cached.second
        }

        val ipv4 = mutableListOf<InetAddress>()
        val ipv6 = mutableListOf<InetAddress>()
        try {
            try { ipv4.addAll(query(hostname, TYPE_A, endpoint)) } catch (_: Exception) {}
            if (ipv4.isEmpty()) {
                try { ipv6.addAll(query(hostname, TYPE_AAAA, endpoint)) } catch (_: Exception) {}
            }
        } catch (_: Exception) {}

        val ips = if (ipv4.isNotEmpty()) ipv4 else ipv6
        if (ips.isNotEmpty()) {
            cache[hostname] = (now + CACHE_TTL_MS) to ips
            return ips
        }

        if (cached != null && cached.second.isNotEmpty()) {
            return cached.second
        }

        return try { okhttp3.Dns.SYSTEM.lookup(hostname) } catch (e: Exception) { throw e }
    }

    private fun query(hostname: String, qtype: Int, endpoint: String): List<InetAddress> {
        val packet = buildQueryPacket(hostname, qtype)
        val req = Request.Builder()
            .url(endpoint)
            .post(packet.toRequestBody(DNS_MSG_MEDIA))
            .header("Accept", "application/dns-message")
            .header("Content-Type", "application/dns-message")
            .build()
        return dohClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use emptyList<InetAddress>()
            val body = resp.body ?: return@use emptyList<InetAddress>()
            parseResponse(body.bytes(), qtype)
        }
    }

    private fun buildQueryPacket(hostname: String, qtype: Int): ByteArray {
        val buf = ByteArrayOutputStream()
        val dos = DataOutputStream(buf)
        dos.writeShort(0)
        dos.writeShort(0x0100)
        dos.writeShort(1)
        dos.writeShort(0)
        dos.writeShort(0)
        dos.writeShort(0)
        for (label in hostname.split('.')) {
            if (label.isEmpty()) continue
            val bytes = label.toByteArray(Charsets.UTF_8)
            if (bytes.size > 63) throw IllegalArgumentException("label > 63")
            dos.writeByte(bytes.size)
            dos.write(bytes)
        }
        dos.writeByte(0)
        dos.writeShort(qtype)
        dos.writeShort(CLASS_IN)
        return buf.toByteArray()
    }

    private fun parseResponse(data: ByteArray, qtype: Int): List<InetAddress> {
        val dis = DataInputStream(ByteArrayInputStream(data))
        dis.readShort()
        dis.readShort()
        dis.readShort()
        val ancount = dis.readUnsignedShort()
        dis.readShort()
        dis.readShort()

        skipName(dis)
        dis.readShort()
        dis.readShort()

        val ips = mutableListOf<InetAddress>()
        repeat(ancount) {
            skipName(dis)
            val type = dis.readUnsignedShort()
            dis.readShort()
            dis.readInt()
            val rdlength = dis.readUnsignedShort()
            if (type == qtype && (type == TYPE_A || type == TYPE_AAAA)) {
                val rdata = ByteArray(rdlength)
                dis.readFully(rdata)
                try { ips.add(InetAddress.getByAddress(rdata)) } catch (_: Exception) {}
            } else {
                dis.skipBytes(rdlength)
            }
        }
        return ips
    }

    private fun skipName(dis: DataInputStream) {
        while (true) {
            val len = dis.readUnsignedByte()
            when {
                len == 0 -> return
                len >= 0xC0 -> { dis.readUnsignedByte(); return }
                else -> dis.skipBytes(len)
            }
        }
    }
}
