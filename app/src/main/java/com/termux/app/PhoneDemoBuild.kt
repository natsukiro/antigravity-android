package com.termux.app

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import org.jf.smali.Smali
import org.jf.smali.SmaliOptions
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object PhoneDemoBuild {
    private const val ALIAS = "local.demo.signer.v1"

    private fun signer(): ApkSigner.SignerConfig {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        if (!ks.containsAlias(ALIAS)) {
            val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
            kpg.initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                    .build()
            )
            kpg.generateKeyPair()
        }
        val entry = ks.getEntry(ALIAS, null) as KeyStore.PrivateKeyEntry
        val cert = entry.certificate as X509Certificate
        return ApkSigner.SignerConfig.Builder("fixture", entry.privateKey, listOf(cert)).build()
    }

    private fun assetTree(ctx: Context, path: String, dst: File) {
        val list = ctx.assets.list(path) ?: emptyArray()
        if (list.isEmpty()) {
            dst.parentFile?.mkdirs()
            ctx.assets.open(path).use { input ->
                FileOutputStream(dst).use { output ->
                    input.copyTo(output)
                }
            }
            return
        }
        dst.mkdirs()
        for (child in list) {
            assetTree(ctx, "$path/$child", File(dst, child))
        }
    }

    @Synchronized
    fun build(ctx: Context): String {
        require(Build.VERSION.SDK_INT >= 28)
        val buildId = "build-" + UUID.randomUUID().toString().take(8)
        val labRoot = File(AntigravityEngine.HOME_DIR, "projects/phone-lab")
        labRoot.mkdirs()
        val outDir = File(labRoot, buildId)
        check(outDir.mkdir())

        val signerConfig = signer()
        val extBase = ctx.getExternalFilesDir(null)
        val extOut = extBase?.let { File(it, "phone-lab/$buildId") }

        fun putEntry(zos: ZipOutputStream, name: String, input: InputStream) {
            zos.putNextEntry(ZipEntry(name))
            input.copyTo(zos)
            zos.closeEntry()
        }

        for (target in listOf("demo", "module")) {
            val projectDir = File(labRoot, target)
            if (!projectDir.exists()) {
                assetTree(ctx, "phone/projects/$target", projectDir)
            }
            val dexFile = File(outDir, "$target.dex")
            val opts = SmaliOptions().apply {
                apiLevel = 28
                jobs = 1
                outputDexFile = dexFile.absolutePath
            }
            check(Smali.assemble(opts, listOf(File(projectDir, "smali").absolutePath))) { "ASSEMBLY" }

            val unsignedApk = File(outDir, "$target-unsigned.apk")
            val signedApk = File(outDir, "$target.apk")

            ZipOutputStream(BufferedOutputStream(FileOutputStream(unsignedApk), 8192)).use { zos ->
                ZipInputStream(ctx.assets.open("phone/templates/$target.zip")).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        if (entry.name == "AndroidManifest.xml" || entry.name == "resources.arsc") {
                            putEntry(zos, entry.name, zis)
                        }
                    }
                }
                FileInputStream(dexFile).use { dexIn ->
                    putEntry(zos, "classes.dex", dexIn)
                }
                if (target == "module") {
                    FileInputStream(File(projectDir, "assets/xposed_init")).use { xposedIn ->
                        putEntry(zos, "assets/xposed_init", xposedIn)
                    }
                }
            }

            ApkSigner.Builder(listOf(signerConfig))
                .setInputApk(unsignedApk)
                .setOutputApk(signedApk)
                .setMinSdkVersion(28)
                .setV1SigningEnabled(false)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(false)
                .setV4SigningEnabled(false)
                .build()
                .sign()

            val verifyResult = ApkVerifier.Builder(signedApk)
                .setMinCheckedPlatformVersion(28)
                .build()
                .verify()
            check(verifyResult.isVerified) { "SIGNATURE" }
        }

        if (extOut != null && extOut.mkdirs()) {
            for (apkName in listOf("demo.apk", "module.apk")) {
                File(outDir, apkName).copyTo(File(extOut, apkName))
            }
        }
        return buildId
    }
}
