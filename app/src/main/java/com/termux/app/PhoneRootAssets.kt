package com.termux.app

import android.content.Context
import android.system.Os
import java.io.File
import java.io.FileOutputStream

object PhoneRootAssets {

    fun provision(ctx: Context, home: File) {
        val localBinDir = File(home, ".local/bin")
        localBinDir.mkdirs()
        val toolLink = File(localBinDir, "phone-root")
        val nativeBin = File(ctx.applicationInfo.nativeLibraryDir, "libphone_root.so")
        if (nativeBin.isFile) {
            val currentTarget = runCatching { Os.readlink(toolLink.absolutePath) }.getOrNull()
            if (currentTarget != nativeBin.absolutePath) {
                runCatching {
                    val tmpLink = File(localBinDir, "phone-root.tmp")
                    runCatching { Os.remove(tmpLink.absolutePath) }
                    Os.symlink(nativeBin.absolutePath, tmpLink.absolutePath)
                    if (!tmpLink.renameTo(toolLink)) {
                        runCatching { Os.remove(tmpLink.absolutePath) }
                    }
                }
            }
        }

        for (relRoot in listOf(".gemini/antigravity/skills", ".agents/skills")) {
            val skillFile = File(home, "$relRoot/phone-root/SKILL.md")
            if (!skillFile.exists()) {
                skillFile.parentFile?.mkdirs()
                ctx.assets.open("phone/SKILL.md").use { input ->
                    FileOutputStream(skillFile).use { output ->
                        input.copyTo(output)
                    }
                }
            }
        }
    }
}
