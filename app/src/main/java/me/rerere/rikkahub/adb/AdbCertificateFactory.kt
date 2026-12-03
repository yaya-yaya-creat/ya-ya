package me.rerere.rikkahub.adb

import android.util.Log
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.math.BigInteger
import java.security.KeyPair
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import java.util.Random

private const val TAG = "AdbCertificate"

/**
 * 生成 ADB 需要的自签 X.509 证书。
 *
 * ADB 协议本身不校验证书内容（认证靠 RSA 签名挑战 + 公钥指纹），
 * 证书只是无线调试 TLS 链路的占位。但 TLS 握手要求证书结构合法、
 * 签名能被验证，所以还是要真造一个。
 *
 * 用 BouncyCastle：DSH Go 也是这套（dex 里有 JcaX509v3CertificateBuilder）。
 * 手拼 DER 太容易出错，BC 一行就能生成。
 */
object AdbCertificateFactory {

    fun create(keyPair: KeyPair): Certificate {
        val subject = X500Name("CN=RikkaHub ADB")
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 86400_000L)
        // ADB 的证书不需要长期有效，10 年足够
        val notAfter = Date(now + 10L * 365 * 86400_000L)
        val serial = BigInteger(64, Random())

        val builder = JcaX509v3CertificateBuilder(
            subject,
            serial,
            notBefore,
            notAfter,
            subject,
            keyPair.public,
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)
        val certHolder = builder.build(signer)

        val cf = CertificateFactory.getInstance("X.509")
        val cert = cf.generateCertificate(certHolder.encoded.inputStream()) as X509Certificate
        Log.d(TAG, "certificate generated: " + cert.subjectX500Principal.name)
        return cert
    }
}
