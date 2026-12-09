package com.chikika.ultrasend.core

import android.util.Log
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.security.auth.x500.X500Principal

/** Uppercase hex encoding, as used for fingerprints and file checksums. */
fun ByteArray.toHex(): String {
    val out = CharArray(size * 2)
    val digits = "0123456789ABCDEF"
    forEachIndexed { i, byte ->
        val v = byte.toInt() and 0xFF
        out[i * 2] = digits[v ushr 4]
        out[i * 2 + 1] = digits[v and 0x0F]
    }
    return String(out)
}

/** SHA-256 fingerprint of a certificate, uppercase hex, as used on the wire. */
fun sha256Hex(data: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(data).toHex()

/** The device's long-lived LocalSend identity: an RSA-2048 key and a self-signed certificate. */
class DeviceIdentity(
    val certificate: X509Certificate,
    val privateKey: PrivateKey,
) {
    val fingerprint: String by lazy { sha256Hex(certificate.encoded) }

    fun toKeyStore(): KeyStore {
        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(null, null)
        keyStore.setKeyEntry("identity", privateKey, PASSWORD, arrayOf(certificate))
        return keyStore
    }

    fun keyManagers(): Array<javax.net.ssl.KeyManager> {
        val factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        factory.init(toKeyStore(), PASSWORD)
        return factory.keyManagers
    }

    companion object {
        // Only protects an in-memory PKCS12 keystore handed to KeyManagerFactory;
        // it is never written to disk, so a fixed value adds no attack surface.
        private val PASSWORD = "ultrasend".toCharArray()
    }
}

object IdentityStore {
    private const val TAG = "IdentityStore"
    private const val DIR = "identity"
    private const val CERT_FILE = "cert.der"
    private const val KEY_FILE = "key.pk8"

    @Synchronized
    fun loadOrCreate(filesDir: File): DeviceIdentity {
        val dir = File(filesDir, DIR)
        val certFile = File(dir, CERT_FILE)
        val keyFile = File(dir, KEY_FILE)
        if (certFile.isFile && keyFile.isFile) {
            runCatching { load(certFile, keyFile) }.onSuccess { return it }
                .onFailure { Log.w(TAG, "Failed to load identity, regenerating", it) }
        }
        val identity = generate()
        dir.mkdirs()
        writeAtomically(certFile, identity.certificate.encoded)
        writeAtomically(keyFile, identity.privateKey.encoded)
        return identity
    }

    private fun load(certFile: File, keyFile: File): DeviceIdentity {
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(certFile.inputStream()) as X509Certificate
        val privateKey = KeyFactory.getInstance("RSA")
            .generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
        return DeviceIdentity(certificate, privateKey)
    }

    private fun generate(): DeviceIdentity {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048, SecureRandom())
        }.generateKeyPair()

        val name = X500Name(X500Principal("CN=LocalSend User").name)
        val serial = BigInteger(160, SecureRandom()).abs()
        // Same spirit as upstream: valid from the past until far in the future.
        val notBefore = Date(0)
        val notAfter = Date(TimeUnit.DAYS.toMillis(365 * 100))
        val builder = JcaX509v3CertificateBuilder(
            name,
            serial,
            notBefore,
            notAfter,
            name,
            keyPair.public,
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)
        val certificate = JcaX509CertificateConverter().getCertificate(builder.build(signer))
        certificate.checkValidity()
        certificate.verify(keyPair.public)
        return DeviceIdentity(certificate, keyPair.private)
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }
}
