package com.kzplayer.app

import android.content.Context
import androidx.media3.datasource.HttpDataSource
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

object KzHttpDataSource {
    fun factory(
        ctx: Context,
        userAgent: String,
        allowCrossProtocolRedirects: Boolean = true,
        headers: Map<String, String> = emptyMap()
    ): HttpDataSource.Factory {
        return if (DnsPref.current(ctx) == DnsPref.SYSTEM) {
            val f = androidx.media3.datasource.DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(allowCrossProtocolRedirects)
                .setUserAgent(userAgent)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(30000)
            if (headers.isNotEmpty()) {
                try { f.setDefaultRequestProperties(headers) } catch (e: Throwable) {}
            }
            f
        } else {
            val f = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(buildStreamClient())
                .setUserAgent(userAgent)
            if (headers.isNotEmpty()) {
                try { f.setDefaultRequestProperties(headers) } catch (e: Throwable) {}
            }
            f
        }
    }

    private fun buildStreamClient(): OkHttpClient {
        return try {
            val trustAll = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
            }
            val ssl = SSLContext.getInstance("TLS")
            ssl.init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
            OkHttpClient.Builder()
                .sslSocketFactory(ssl.socketFactory, trustAll)
                .hostnameVerifier(HostnameVerifier { _, _ -> true })
                .dns(DohDns)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .protocols(listOf(Protocol.HTTP_1_1))
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
        } catch (_: Exception) {
            OkHttpClient.Builder()
                .dns(DohDns)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .protocols(listOf(Protocol.HTTP_1_1))
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
        }
    }
}
