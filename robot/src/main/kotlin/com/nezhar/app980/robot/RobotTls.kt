package com.nezhar.app980.robot

import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

const val ROBOT_PORT = 8883

class CertificateChangedException :
    CertificateException("The robot's certificate has changed. Pair it again if you trust this network.")

/**
 * Robots use self-signed certificates and dated cipher suites, so normal validation can't work.
 * The certificate seen while pairing is pinned instead.
 */
internal object RobotTls {
    class Connection(val socket: SSLSocket, val fingerprint: String)

    fun open(host: String, port: Int, pinned: String?, timeoutMs: Int): Connection =
        try {
            handshake(host, port, pinned, timeoutMs, legacy = false)
        } catch (e: SSLException) {
            if (generateSequence<Throwable>(e) { it.cause }.any { it is CertificateChangedException }) throw e
            // Some firmware rejects a hello that offers newer versions.
            handshake(host, port, pinned, timeoutMs, legacy = true)
        }

    private fun handshake(host: String, port: Int, pinned: String?, timeoutMs: Int, legacy: Boolean): Connection {
        val trust = PinningTrustManager(pinned)
        val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        val plain = Socket()
        try {
            plain.connect(InetSocketAddress(host, port), timeoutMs)
            plain.soTimeout = timeoutMs
            val socket = context.socketFactory.createSocket(plain, host, port, true) as SSLSocket
            socket.enabledCipherSuites = socket.supportedCipherSuites.filter(::usable).toTypedArray()
            if (legacy) socket.enabledProtocols = arrayOf("TLSv1.2")
            socket.startHandshake()
            return Connection(socket, checkNotNull(trust.seen))
        } catch (e: Exception) {
            plain.close()
            throw e
        }
    }

    private fun usable(suite: String): Boolean =
        suite.startsWith("TLS_") && listOf("_anon_", "_NULL_", "_PSK_", "_RC4_", "_DES_", "EXPORT", "RENEGOTIATION", "FALLBACK")
            .none { it in suite }

    private class PinningTrustManager(private val pinned: String?) : X509TrustManager {
        var seen: String? = null

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val hash = MessageDigest.getInstance("SHA-256").digest(chain[0].encoded)
                .joinToString("") { "%02x".format(it) }
            if (pinned != null && pinned != hash) throw CertificateChangedException()
            seen = hash
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
            throw CertificateException("Not a server")

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
