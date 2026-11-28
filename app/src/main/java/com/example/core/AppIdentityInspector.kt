package com.example.core

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

data class AppSigningIdentity(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val certSubject: String,
    val certIssuer: String,
    val sha256Fingerprint: String,
    val sha1Fingerprint: String
)

object AppIdentityInspector {

    fun inspect(context: Context): AppSigningIdentity {
        val appContext = context.applicationContext ?: context
        val pm = appContext.packageManager
        val pkgName = appContext.packageName
        val appName = runCatching {
            val appInfo = appContext.applicationInfo
            pm.getApplicationLabel(appInfo).toString()
        }.getOrDefault("CoreLens")

        var versionName = "1.0"
        var versionCode = 0L
        var subject = "Unavailable"
        var issuer = "Unavailable"
        var sha256 = "Unavailable"
        var sha1 = "Unavailable"

        runCatching {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    pkgName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(
                    pkgName,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        PackageManager.GET_SIGNING_CERTIFICATES
                    } else {
                        PackageManager.GET_SIGNATURES
                    }
                )
            }

            versionName = pkgInfo.versionName ?: "1.0"
            versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }

            val rawCertBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signingInfo = pkgInfo.signingInfo
                val sigs = if (signingInfo?.hasMultipleSigners() == true) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo?.signingCertificateHistory
                }
                sigs?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.signatures?.firstOrNull()?.toByteArray()
            }

            if (rawCertBytes != null) {
                sha256 = digestHex(rawCertBytes, "SHA-256")
                sha1 = digestHex(rawCertBytes, "SHA-1")
                val x509 = CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(rawCertBytes)) as? X509Certificate
                if (x509 != null) {
                    subject = x509.subjectX500Principal?.name ?: "Unknown"
                    issuer = x509.issuerX500Principal?.name ?: "Unknown"
                }
            }
        }

        return AppSigningIdentity(
            appName = appName,
            packageName = pkgName,
            versionName = versionName,
            versionCode = versionCode,
            certSubject = subject,
            certIssuer = issuer,
            sha256Fingerprint = sha256,
            sha1Fingerprint = sha1
        )
    }

    private fun digestHex(bytes: ByteArray, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm).digest(bytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }
}
