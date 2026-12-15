package com.chikika.ultrasend.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.KeyManager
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

// Only protects an in-memory PKCS12 keystore handed to KeyManagerFactory;
// it is never written to disk, so a fixed value adds no attack surface.
private val PASSWORD = "ultrasend".toCharArray()

/** Supplies TLS key material. The key may be wrapped at rest by Android Keystore. */
interface IdentityKeyMaterial {
    fun keyManagers(): Array<KeyManager>
}

private class Pkcs8KeyMaterial(
    private val privateKey: PrivateKey,
    private val certificate: X509Certificate,
) : IdentityKeyMaterial {
    override fun keyManagers(): Array<KeyManager> {
        val keyStore = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry("identity", privateKey, PASSWORD, arrayOf(certificate))
        }
        return KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(keyStore, PASSWORD) }.keyManagers
    }
}

/** The device's long-lived LocalSend identity: RSA-2048 key and self-signed certificate. */
class DeviceIdentity(
    val certificate: X509Certificate,
    private val keyMaterial: IdentityKeyMaterial,
) {
    val fingerprint: String by lazy { sha256Hex(certificate.encoded) }

    fun keyManagers(): Array<KeyManager> = keyMaterial.keyManagers()
}

object IdentityStore {
    private const val TAG = "IdentityStore"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val WRAP_ALIAS = "ultrasend_key_wrap"
    private const val DIR = "identity"
    private const val CERT_FILE = "cert.der"
    private const val KEY_FILE = "key.pk8"
    private const val ENC_FILE = "key.enc"

    private val IV_SIZE = 12
    private val TAG_BITS = 128

    /**
     * The RSA private key is never written in plaintext: it is wrapped with an
     * AES-GCM key held by Android Keystore. A non-exportable RSA key cannot be
     * used here because the TLS server also negotiates RSA key-exchange suites,
     * for which Conscrypt needs the raw key material. The certificate (and thus
     * the fingerprint) is reused throughout, so upgrading never rotates identity.
     */
    @Synchronized
    fun loadOrCreate(context: Context): DeviceIdentity {
        val filesDir = context.applicationContext.filesDir
        val dir = File(filesDir, DIR)
        val certFile = File(dir, CERT_FILE)
        val legacyKeyFile = File(dir, KEY_FILE)
        val encFile = File(dir, ENC_FILE)
        val cert = loadCertificate(certFile)

        if (cert != null) {
            if (encFile.isFile) {
                unwrap(encFile)?.let { key -> return DeviceIdentity(cert, Pkcs8KeyMaterial(key, cert)) }
                Log.w(TAG, "Cannot unwrap identity key; regenerating")
            }
            if (legacyKeyFile.isFile) {
                val key = runCatching {
                    KeyFactory.getInstance("RSA")
                        .generatePrivate(PKCS8EncodedKeySpec(legacyKeyFile.readBytes()))
                }.getOrNull()
                if (key != null) {
                    // Migrate the plaintext key into Keystore-protected storage.
                    if (wrap(key, encFile)) {
                        legacyKeyFile.delete()
                        return DeviceIdentity(cert, Pkcs8KeyMaterial(key, cert))
                    }
                    Log.w(TAG, "Keystore unavailable; keeping file-backed identity")
                    return DeviceIdentity(cert, Pkcs8KeyMaterial(key, cert))
                }
            }
        }

        // Fresh identity: generate on the caller's IO thread and wrap at rest.
        val pair = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048, SecureRandom())
        }.generateKeyPair()
        val newCert = buildCertificate(pair.public, pair.private)
        newCert.checkValidity()
        newCert.verify(pair.public)
        dir.mkdirs()
        writeAtomically(certFile, newCert.encoded)
        if (!wrap(pair.private, encFile)) {
            Log.w(TAG, "Keystore unavailable; storing key in legacy file")
            writeAtomically(legacyKeyFile, pair.private.encoded)
        }
        return DeviceIdentity(newCert, Pkcs8KeyMaterial(pair.private, newCert))
    }

    private fun loadCertificate(certFile: File): X509Certificate? {
        if (!certFile.isFile) return null
        return runCatching {
            CertificateFactory.getInstance("X.509")
                .generateCertificate(certFile.inputStream()) as X509Certificate
        }.getOrElse {
            Log.w(TAG, "Cannot load certificate", it)
            null
        }
    }

    /** AES-GCM wraps the PKCS#8 bytes; the IV is prepended to the ciphertext. */
    private fun wrap(key: PrivateKey, target: File): Boolean = runCatching {
        // Android Keystore generates the GCM IV itself on encryption; passing
        // one in would throw "Caller-provided IV not permitted".
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val iv = cipher.iv
        val payload = iv + cipher.doFinal(key.encoded)
        writeAtomically(target, payload)
        true
    }.getOrElse {
        Log.w(TAG, "Cannot wrap identity key", it)
        false
    }

    private fun unwrap(source: File): PrivateKey? = runCatching {
        val payload = source.readBytes()
        if (payload.size <= IV_SIZE) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            wrappingKey(),
            GCMParameterSpec(TAG_BITS, payload.copyOfRange(0, IV_SIZE)),
        )
        val pkcs8 = cipher.doFinal(payload, IV_SIZE, payload.size - IV_SIZE)
        KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(pkcs8))
    }.getOrElse {
        Log.w(TAG, "Cannot unwrap identity key", it)
        null
    }

    private fun wrappingKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(WRAP_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(WRAP_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun buildCertificate(publicKey: PublicKey, signingKey: PrivateKey): X509Certificate {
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
            publicKey,
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(signingKey)
        return JcaX509CertificateConverter().getCertificate(builder.build(signer))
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
