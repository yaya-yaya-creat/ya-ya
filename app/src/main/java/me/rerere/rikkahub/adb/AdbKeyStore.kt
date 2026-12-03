package me.rerere.rikkahub.adb

import android.content.Context
import android.util.Log
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec

private const val TAG = "AdbKeyStore"

/**
 * ADB 密钥与证书的本地持久化。
 *
 * ADB 的认证模型：客户端持有一对 RSA 密钥，首次连接把公钥交给 adbd，
 * 用户在系统里确认后 adbd 记住它，之后同一把私钥就能免确认连上。
 * 所以私钥必须跨进程存活，否则每次都要重新配对。
 *
 * 密钥存在应用私有目录。它不是敏感凭据 —— 只代表「本 App 自己」，
 * adbd 给它的权限和一个普通 adb shell 相同，且用户随时可以在
 * 开发者选项里撤销。
 */
class AdbKeyStore(private val context: Context) {

    private val keyFile = File(context.filesDir, "adb-key.pk8")
    private val certFile = File(context.filesDir, "adb-cert.der")

    /**
     * 读已有密钥；没有则生成。
     *
     * 证书用 libadb 的 AndroidPubkey 生成自签 X.509，
     * 因为 ADB 的无线调试链路是 TLS，握手时需要一个证书占位。
     */
    fun loadOrCreate(): Pair<PrivateKey, Certificate> {
        readFromDisk()?.let { return it }
        val (priv, cert) = generate()
        writeToDisk(priv, cert)
        return priv to cert
    }

    fun clear() {
        keyFile.delete()
        certFile.delete()
    }

    private fun readFromDisk(): Pair<PrivateKey, Certificate>? {
        if (!keyFile.exists() || !certFile.exists()) return null
        return runCatching {
            val priv = KeyFactory.getInstance("RSA")
                .generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
            val cert = certFile.inputStream().use {
                CertificateFactory.getInstance("X.509").generateCertificate(it)
            }
            priv to cert
        }.onFailure { Log.e(TAG, "read key failed", it) }.getOrNull()
    }

    private fun writeToDisk(priv: PrivateKey, cert: Certificate) {
        runCatching {
            keyFile.writeBytes(priv.encoded)
            certFile.writeBytes(cert.encoded)
        }.onFailure { Log.e(TAG, "save key failed", it) }
    }

    private fun generate(): Pair<PrivateKey, Certificate> {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom.getInstance("SHA1PRNG"))
        val kp = kpg.generateKeyPair()
        val cert = AdbCertificateFactory.create(kp)
        Log.d(TAG, "generated new ADB key")
        return kp.private to cert
    }
}
