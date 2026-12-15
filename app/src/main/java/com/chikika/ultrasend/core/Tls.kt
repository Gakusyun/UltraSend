package com.chikika.ultrasend.core

import java.net.Socket
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

/**
 * LocalSend peers authenticate each other with self-signed certificates and pin
 * the SHA-256 fingerprint of the certificate, never a PKI chain. Hostnames are
 * irrelevant because peers are addressed by IP.
 */
object Tls {

    /** Only TLS 1.2 and 1.3 are allowed; filtered against what the device supports. */
    val ALLOWED_PROTOCOLS = arrayOf("TLSv1.3", "TLSv1.2")

    fun allowedProtocols(supported: Array<String>): Array<String> {
        val enabled = ALLOWED_PROTOCOLS.filter { it in supported }
        return if (enabled.isEmpty()) supported.copyOf() else enabled.toTypedArray()
    }

    fun serverContext(identity: DeviceIdentity): SSLContext {
        val trust = permissiveTrustManager(null)
        return SSLContext.getInstance("TLS").apply {
            init(identity.keyManagers(), arrayOf<TrustManager>(trust), null)
        }
    }

    /**
     * Client context that accepts self-signed peer certificates but, when
     * [expectedFingerprint] is set, rejects a certificate with any other
     * fingerprint during the handshake.
     */
    fun clientContext(identity: DeviceIdentity, expectedFingerprint: String?): Pair<SSLContext, X509TrustManager> {
        val trust = permissiveTrustManager(expectedFingerprint)
        val context = SSLContext.getInstance("TLS").apply {
            init(identity.keyManagers(), arrayOf<TrustManager>(trust), null)
        }
        return context to trust
    }

    private fun permissiveTrustManager(expectedFingerprint: String?): X509TrustManager =
        object : X509ExtendedTrustManager() {
            private val expected = expectedFingerprint?.uppercase()

            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                chain?.firstOrNull()?.checkValidity()
            }

            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
                checkClientTrusted(chain, authType)
            }

            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
                checkClientTrusted(chain, authType)
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val cert = chain?.firstOrNull() ?: throw CertificateException("No server certificate")
                cert.checkValidity()
                if (expected != null) {
                    val actual = sha256Hex(cert.encoded)
                    if (actual != expected) {
                        throw CertificateException("Server fingerprint mismatch: expected $expected, got $actual")
                    }
                }
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
                checkServerTrusted(chain, authType)
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
                checkServerTrusted(chain, authType)
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

}

fun SSLSession.peerFingerprintOrNull(): String? = runCatching {
    (peerCertificates.firstOrNull() as? X509Certificate)?.let { sha256Hex(it.encoded) }
}.getOrNull()

fun SSLSocket.peerFingerprintOrNull(): String? = runCatching {
    (session.peerCertificates.firstOrNull() as? X509Certificate)?.let { sha256Hex(it.encoded) }
}.getOrNull()