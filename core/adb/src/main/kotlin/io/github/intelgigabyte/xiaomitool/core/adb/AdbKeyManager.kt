package io.github.intelgigabyte.xiaomitool.core.adb

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.hilt.android.qualifiers.ApplicationContext
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Generates and persists an RSA-2048 ADB keypair + self-signed X.509 certificate.
 * The PKCS#8 private key is encrypted at rest using a hardware-backed AES-256-GCM key
 * stored inside AndroidKeyStore so re-pairing is not needed across restarts.
 */
@Singleton
class AdbKeyManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val lock = Any()
    @Volatile private var cachedKey: PrivateKey? = null
    @Volatile private var cachedCert: Certificate? = null

    fun getOrCreateKeyPair(): Pair<PrivateKey, Certificate> {
        val existingKey = cachedKey
        val existingCert = cachedCert
        if (existingKey != null && existingCert != null) {
            return existingKey to existingCert
        }

        return synchronized(lock) {
            val k = cachedKey
            val c = cachedCert
            if (k != null && c != null) return@synchronized k to c

            val loaded = runCatching { loadPersisted() }.getOrNull()
            if (loaded != null) {
                cachedKey = loaded.first
                cachedCert = loaded.second
                return@synchronized loaded
            }

            val generated = generateAndPersist()
            cachedKey = generated.first
            cachedCert = generated.second
            generated
        }
    }

    private fun keyDir(): File = File(context.filesDir, "adb_keys").apply { mkdirs() }
    private fun keyBlobFile(): File = File(keyDir(), "adb_key.enc")
    private fun certFile(): File = File(keyDir(), "adb_cert.der")

    private fun getOrCreateAesKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).apply {
            init(spec)
        }.generateKey()
    }

    private fun loadPersisted(): Pair<PrivateKey, Certificate>? {
        val blobFile = keyBlobFile()
        val crtFile = certFile()
        if (!blobFile.exists() || !crtFile.exists()) return null

        val rawBlob = blobFile.readBytes()
        if (rawBlob.size <= GCM_IV_LEN + 16) return null

        val iv = rawBlob.copyOfRange(0, GCM_IV_LEN)
        val ciphertext = rawBlob.copyOfRange(GCM_IV_LEN, rawBlob.size)

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, getOrCreateAesKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        val pkcs8Bytes = cipher.doFinal(ciphertext)
        val privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(pkcs8Bytes))

        val certBytes = crtFile.readBytes()
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certBytes))

        return privateKey to cert
    }

    private fun generateAndPersist(): Pair<PrivateKey, Certificate> {
        val kpg = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048, SecureRandom())
        }
        val keyPair = kpg.generateKeyPair()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60 * 60 * 1000)
        val notAfter = Date(now + 30L * 365 * 24 * 60 * 60 * 1000)
        val serial = BigInteger(64, SecureRandom()).abs().max(BigInteger.ONE)
        val subject = X500Name("CN=XiaomiTool China,O=intelgigabyte")

        val certBuilder = JcaX509v3CertificateBuilder(
            subject,
            serial,
            notBefore,
            notAfter,
            subject,
            keyPair.public,
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)
        val cert = JcaX509CertificateConverter().getCertificate(certBuilder.build(signer))

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, getOrCreateAesKey())
        }
        val iv = cipher.iv
        val encryptedKey = cipher.doFinal(keyPair.private.encoded)
        val blob = ByteArray(iv.size + encryptedKey.size)
        System.arraycopy(iv, 0, blob, 0, iv.size)
        System.arraycopy(encryptedKey, 0, blob, iv.size, encryptedKey.size)

        keyBlobFile().writeBytes(blob)
        certFile().writeBytes(cert.encoded)

        return keyPair.private to cert
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "xiaomitool_adb_rsa_wrapper_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LEN = 12
        private const val GCM_TAG_BITS = 128
    }
}
