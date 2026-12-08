// Adapted from Shizuku, Apache-2.0. See assets/licenses/wireless-adb.
package com.whale.ime.ui.guard.adb

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.conscrypt.Conscrypt
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAKeyGenParameterSpec
import java.security.spec.RSAPublicKeySpec
import java.util.Date
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLContext
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

internal class AdbIdentity(private val prefs: SharedPreferences) {
    private val privateKey = loadOrCreate()
    private val publicKey = KeyFactory.getInstance("RSA")
        .generatePublic(RSAPublicKeySpec(privateKey.modulus, RSAKeyGenParameterSpec.F4)) as RSAPublicKey

    // adbd displays this comment in its list of paired devices.
    val adbPublicKey: ByteArray = encodePublicKey(publicKey)
    val tls: SSLContext by lazy {
        val owner = X500Name("CN=XiaoBaiLongIME")
        val cert = X509v3CertificateBuilder(
            owner, BigInteger.ONE, Date(0), Date(4_102_444_800_000L),
            owner, SubjectPublicKeyInfo.getInstance(publicKey.encoded),
        ).build(JcaContentSignerBuilder("SHA256withRSA").build(privateKey))
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(cert.encoded)) as X509Certificate
        SSLContext.getInstance("TLSv1.3", Conscrypt.newProvider()).apply {
            init(arrayOf(ClientKey(certificate, privateKey)), arrayOf(loopbackTrust), null)
        }
    }

    private fun loadOrCreate(): RSAPrivateKey {
        val store = androidKeyStore()
        val secret = store.getKey(KEY_ALIAS, null) as? SecretKey ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).apply {
                init(KeyGenParameterSpec.Builder(
                    KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build())
            }.generateKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val encoded = prefs.getString(ENCRYPTED_KEY, null)
        if (encoded != null) {
            val encrypted = Base64.decode(encoded, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, encrypted, 0, IV_BYTES))
            val plaintext = cipher.doFinal(encrypted, IV_BYTES, encrypted.size - IV_BYTES)
            return try {
                KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(plaintext)) as RSAPrivateKey
            } finally {
                plaintext.fill(0)
            }
        }
        val key = KeyPairGenerator.getInstance("RSA").apply {
            initialize(RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
        }.generateKeyPair().private as RSAPrivateKey
        cipher.init(Cipher.ENCRYPT_MODE, secret)
        val plaintext = key.encoded
        try {
            val encrypted = cipher.iv + cipher.doFinal(plaintext)
            check(prefs.edit().putString(ENCRYPTED_KEY, Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit())
        } finally {
            plaintext.fill(0)
        }
        return key
    }

    private class ClientKey(
        private val certificate: X509Certificate,
        private val privateKey: PrivateKey,
    ) : X509ExtendedKeyManager() {
        override fun chooseClientAlias(types: Array<out String>, issuers: Array<out Principal>?, socket: Socket?) =
            if ("RSA" in types) ALIAS else null
        override fun getClientAliases(type: String?, issuers: Array<out Principal>?) =
            if (type == "RSA") arrayOf(ALIAS) else null
        override fun getCertificateChain(alias: String?) = if (alias == ALIAS) arrayOf(certificate) else null
        override fun getPrivateKey(alias: String?) = if (alias == ALIAS) privateKey else null
        override fun getServerAliases(type: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun chooseServerAlias(type: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
    }

    companion object {
        const val PAIRED_DEVICE_NAME = "XiaoBaiLongIME@Android"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        // The persisted alias must continue to decrypt the existing pairing identity after upgrade.
        private const val KEY_ALIAS = "whale_ime_wireless_adb"
        private const val ALIAS = "adb"
        private const val IV_BYTES = 12
        private const val ENCRYPTED_KEY = "identity"

        private fun androidKeyStore() = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

        fun forget(prefs: SharedPreferences) {
            check(prefs.edit().remove(ENCRYPTED_KEY).commit())
            androidKeyStore().deleteEntry(KEY_ALIAS)
        }

        // Android's adbd uses a self-signed certificate. Sockets are bound to this device's
        // loopback address. Pairing authenticates the channel via a code and TLS exporter.
        @SuppressLint("TrustAllX509TrustManager")
        private val loopbackTrust = object : X509TrustManager {
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }

        private fun encodePublicKey(key: RSAPublicKey): ByteArray {
            val base = BigInteger.ONE.shiftLeft(32)
            val modulus = key.modulus
            val n0inv = modulus.mod(base).modInverse(base).negate()
            val rr = BigInteger.ONE.shiftLeft(4096).mod(modulus)
            val buffer = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(64)
            buffer.putInt(n0inv.toInt())
            for (value in listOf(modulus, rr)) {
                repeat(64) { index -> buffer.putInt(value.shiftRight(index * 32).toInt()) }
            }
            buffer.putInt(key.publicExponent.toInt())
            return Base64.encode(buffer.array(), Base64.NO_WRAP) + " $PAIRED_DEVICE_NAME\u0000".toByteArray()
        }
    }
}
