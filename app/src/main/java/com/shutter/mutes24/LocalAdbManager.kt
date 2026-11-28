package com.shutter.mutes24

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbStream
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.conscrypt.Conscrypt
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date

class LocalAdbManager private constructor(context: Context) : AbsAdbConnectionManager() {

    private val privateKeyObj: PrivateKey
    private val certificateObj: Certificate

    init {
        api = Build.VERSION.SDK_INT
        ensureConscrypt()
        val (key, cert) = loadOrCreateIdentity(context.applicationContext)
        privateKeyObj = key
        certificateObj = cert
    }

    override fun getPrivateKey(): PrivateKey = privateKeyObj

    override fun getCertificate(): Certificate = certificateObj

    override fun getDeviceName(): String = "ShutterMuteS24"

    fun runUnlockAll(context: Context): Result<String> = runCatching {
        val svcComp = "${BuildConfig.APPLICATION_ID}/${CameraMuteAccessibilityService::class.java.name}"
        val commands = listOf(
            "settings put system csc_pref_camera_forced_shuttersound_key 0",
            "cmd notification allow_dnd ${BuildConfig.APPLICATION_ID}",
            "appops set ${BuildConfig.APPLICATION_ID} REQUEST_INSTALL_PACKAGES allow",
            "dumpsys deviceidle whitelist +${BuildConfig.APPLICATION_ID}",
            "CUR=\$(settings get secure enabled_accessibility_services); " +
                "if [ -z \"\$CUR\" ] || [ \"\$CUR\" = \"null\" ]; then " +
                "settings put secure enabled_accessibility_services $svcComp; " +
                "elif echo \"\$CUR\" | grep -q \"$svcComp\"; then true; " +
                "else settings put secure enabled_accessibility_services \"\$CUR:$svcComp\"; fi; " +
                "settings put secure accessibility_enabled 1",
            "echo FINAL_KEY=\$(settings get system csc_pref_camera_forced_shuttersound_key)"
        )
        val combined = commands.joinToString("; ")
        val out = execShell(combined)
        val unlocked = ShutterController.isSystemForcedSoundUnlocked(context)
        if (unlocked || out.contains("FINAL_KEY=0")) {
            "잠금 해제 및 자동 무음 권한 설정이 완료되었습니다!"
        } else {
            throw IllegalStateException("명령은 실행되었으나 설정값이 반영되지 않았습니다. ($out)")
        }
    }

    fun runRestoreForcedSound(context: Context): Result<String> = runCatching {
        val out = execShell(
            "settings put system csc_pref_camera_forced_shuttersound_key 1; " +
                "echo FINAL_KEY=\$(settings get system csc_pref_camera_forced_shuttersound_key)"
        )
        if (!ShutterController.isSystemForcedSoundUnlocked(context) || out.contains("FINAL_KEY=1")) {
            "강제 셔터음이 원래대로 복원되었습니다."
        } else {
            throw IllegalStateException("복원 확인 실패 ($out)")
        }
    }

    fun pairAndUnlock(context: Context, host: String, pairingPort: Int, pairingCode: String): Result<String> =
        runCatching {
            val cleanCode = pairingCode.filter { it.isDigit() }
            if (cleanCode.length != 6) {
                throw IllegalArgumentException("페어링 코드는 숫자 6자리여야 합니다.")
            }
            val paired = pair(host, pairingPort, cleanCode)
            if (!paired) {
                throw IllegalStateException("페어링에 실패했습니다. 6자리 코드와 포트 번호를 다시 확인해 주세요.")
            }
            connectAndUnlock(context).getOrThrow()
        }

    fun connectAndUnlock(context: Context): Result<String> = runCatching {
        ensureConnected(context)
        runUnlockAll(context).getOrThrow()
    }

    fun connectAndRestore(context: Context): Result<String> = runCatching {
        ensureConnected(context)
        runRestoreForcedSound(context).getOrThrow()
    }

    private fun ensureConnected(context: Context) {
        if (isConnected) return
        val connected = autoConnect(context.applicationContext, 10_000L)
        if (!connected && !isConnected) {
            throw IllegalStateException("무선 디버깅에 연결할 수 없습니다. '무선 디버깅'이 켜져 있는지 확인해 주세요.")
        }
    }

    private fun execShell(command: String): String {
        val stream: AdbStream = openStream("shell:")
        return try {
            val out = stream.openOutputStream()
            val inp = stream.openInputStream()
            out.write("$command\nexit\n".toByteArray(Charsets.UTF_8))
            out.flush()
            BufferedReader(InputStreamReader(inp, Charsets.UTF_8)).use { reader ->
                val sb = StringBuilder()
                var line = reader.readLine()
                while (line != null) {
                    sb.append(line).append('\n')
                    line = reader.readLine()
                }
                sb.toString().trim()
            }
        } finally {
            try {
                stream.close()
            } catch (_: Throwable) {
            }
        }
    }

    companion object {
        @Volatile
        private var instance: LocalAdbManager? = null

        fun getInstance(context: Context): LocalAdbManager {
            return instance ?: synchronized(this) {
                instance ?: LocalAdbManager(context.applicationContext).also { instance = it }
            }
        }

        private fun ensureConscrypt() {
            try {
                if (Security.getProvider("Conscrypt") == null) {
                    Security.insertProviderAt(Conscrypt.newProvider(), 1)
                }
            } catch (_: Throwable) {
                // Ignore if already installed
            }
        }

        private fun loadOrCreateIdentity(context: Context): Pair<PrivateKey, Certificate> {
            val dir = File(context.filesDir, "adb_keys").apply { mkdirs() }
            val keyFile = File(dir, "adb.pk8")
            val certFile = File(dir, "adb.der")

            if (keyFile.exists() && certFile.exists()) {
                try {
                    val keyBytes = keyFile.readBytes()
                    val privateKey = KeyFactory.getInstance("RSA")
                        .generatePrivate(PKCS8EncodedKeySpec(keyBytes))
                    val cert = CertificateFactory.getInstance("X.509")
                        .generateCertificate(certFile.inputStream())
                    return privateKey to cert
                } catch (_: Throwable) {
                    keyFile.delete()
                    certFile.delete()
                }
            }

            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048, SecureRandom())
            val keyPair = kpg.generateKeyPair()

            val now = System.currentTimeMillis()
            val notBefore = Date(now - 24L * 60L * 60L * 1000L)
            val notAfter = Date(now + 25L * 365L * 24L * 60L * 60L * 1000L)
            val subject = X500Name("CN=ShutterMuteS24")
            val serial = BigInteger(64, SecureRandom())

            val certBuilder = JcaX509v3CertificateBuilder(
                subject,
                serial,
                notBefore,
                notAfter,
                subject,
                keyPair.public
            )
            val signer = JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)
            val holder = certBuilder.build(signer)
            val cert = JcaX509CertificateConverter().getCertificate(holder)

            keyFile.writeBytes(keyPair.private.encoded)
            certFile.writeBytes(cert.encoded)
            return keyPair.private to cert
        }
    }
}
