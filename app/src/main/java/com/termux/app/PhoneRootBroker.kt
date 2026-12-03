package com.termux.app

import android.app.Activity
import android.app.AlertDialog
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class PhoneRootBroker(private val activity: Activity) {

    private val main = Handler(Looper.getMainLooper())
    private var prompt: AlertDialog? = null

    private val visible: Boolean
        get() = current.get() === this

    fun resume() {
        current.set(this)
        ensureServer()
    }

    fun pause() {
        current.compareAndSet(this, null)
        prompt?.dismiss()
    }

    private fun handle(c: LocalSocket) {
        c.soTimeout = 3000
        val op = c.inputStream.read()
        if (!visible) {
            reply(c, "CANCELLED Écran quitté. Aucune opération exécutée.")
            return
        }
        if (op == 3) {
            val res = runCatching { PhoneDemoBuild.build(activity.applicationContext) }
            val msg = res.fold(
                onSuccess = { id -> "OK Sources et APK vérifiés : ~/projects/phone-lab/$id/ (demo.apk, module.apk)." },
                onFailure = { err -> "ERROR Compilation locale : ${err.javaClass.simpleName}. Aucun APK installé." }
            )
            reply(c, msg)
            return
        }
        if (op !in 1..2) {
            reply(c, "DENIED Opération inconnue.")
            return
        }
        if (consent(op)) {
            reply(c, execute(op))
        } else {
            reply(c, "CANCELLED Aucune commande root exécutée.")
        }
    }

    private fun reply(c: LocalSocket, msg: String) {
        c.outputStream.write("$msg\n".toByteArray(Charsets.UTF_8))
        c.outputStream.flush()
    }

    private fun consent(op: Int): Boolean {
        val latch = CountDownLatch(1)
        val approved = AtomicBoolean(false)
        val timedOut = AtomicBoolean(false)
        val dialogRef = AtomicReference<AlertDialog?>()

        main.post {
            if (!visible || activity.isFinishing || activity.isDestroyed || timedOut.get()) {
                latch.countDown()
                return@post
            }
            val desc = if (op == 1) {
                "Lire l’identifiant utilisateur effectif avec id -u. Aucune donnée personnelle ne sera lue."
            } else {
                "Lire uniquement le motif de la dernière fin de processus de l’application de démonstration com.agy.demo. Aucun journal brut ne sera partagé."
            }
            val dialog = AlertDialog.Builder(activity)
                .setTitle("Autoriser cette opération root ?")
                .setMessage("$desc\n\nLe résultat reviendra au terminal ou au chat qui a fait la demande.")
                .setNegativeButton("Annuler") { _, _ -> }
                .setPositiveButton("Autoriser une fois") { _, _ ->
                    if (!timedOut.get() && visible) {
                        approved.set(true)
                    }
                }
                .setOnDismissListener {
                    prompt = null
                    latch.countDown()
                }
                .create()

            dialogRef.set(dialog)
            prompt = dialog
            dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            dialog.show()
            if (Build.VERSION.SDK_INT >= 31) {
                dialog.window?.setHideOverlayWindows(true)
            }
            for (which in listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE)) {
                dialog.getButton(which)?.filterTouchesWhenObscured = true
            }
        }

        if (!latch.await(55L, TimeUnit.SECONDS)) {
            timedOut.set(true)
            main.post { dialogRef.get()?.dismiss() }
            return false
        }
        return approved.get()
    }

    private fun execute(op: Int): String {
        val cmd = if (op == 1) {
            "/system/bin/id -u"
        } else {
            "test \"$(/system/bin/id -u)\" = 0 || exit 1; /system/bin/dumpsys activity exit-info com.agy.demo"
        }
        return try {
            val suCandidates = listOf(
                "/system/bin/su",
                "/system/xbin/su",
                "/system_ext/bin/su",
                "/sbin/su",
                "/debug_ramdisk/su",
                "/su/bin/su"
            )
            var proc: java.lang.Process? = null
            for (suPath in suCandidates) {
                val pb = ProcessBuilder(suPath, "-c", cmd).directory(File("/"))
                pb.environment().apply {
                    clear()
                    put("PATH", "/system/bin:/system/xbin")
                    put("LANG", "C")
                }
                proc = try {
                    pb.start()
                } catch (_: IOException) {
                    null
                }
                if (proc != null) break
            }
            if (proc == null) {
                return "UNAVAILABLE Autorise Antigravity Root (com.agy.rt) dans ton gestionnaire superutilisateur, puis réessaie."
            }
            proc.outputStream.close()
            val stdout = ByteArrayOutputStream()
            val outReader = thread(start = true, isDaemon = true) {
                runCatching {
                    proc.inputStream.use { input ->
                        val buf = ByteArray(2048)
                        while (true) {
                            val r = input.read(buf)
                            if (r < 0) break
                            val keep = minOf(r, 16384 - stdout.size())
                            if (keep > 0) stdout.write(buf, 0, keep)
                        }
                    }
                }
            }
            thread(start = true, isDaemon = true) {
                runCatching {
                    proc.errorStream.use { err ->
                        val buf = ByteArray(1024)
                        while (err.read(buf) >= 0) {
                            // drain stderr
                        }
                    }
                }
            }

            val deadline = SystemClock.elapsedRealtime() + 30_000L
            var exitCode: Int? = null
            while (SystemClock.elapsedRealtime() < deadline && exitCode == null) {
                try {
                    exitCode = proc.exitValue()
                } catch (_: IllegalThreadStateException) {
                    Thread.sleep(60L)
                }
            }
            if (exitCode == null) {
                if (Build.VERSION.SDK_INT >= 26) {
                    proc.destroyForcibly()
                } else {
                    proc.destroy()
                }
                return "TIMEOUT Autorisation root non confirmée."
            }
            outReader.join(1000L)
            if (exitCode == 0 && !outReader.isAlive) {
                val outText = stdout.toString("UTF-8").trim()
                if (op == 1) {
                    return if (outText == "0") "OK UID 0" else "DENIED Le processus n’a pas renvoyé UID 0."
                }
                val match = Regex("\\breason=(\\d{1,3})\\b").find(outText)
                val reason = match?.groupValues?.getOrNull(1)
                if (reason == null) {
                    "OK UID 0 ; aucun motif de fin de processus confirmé pour com.agy.demo."
                } else {
                    "OK UID 0 ; com.agy.demo : motif Android de fin de processus = $reason."
                }
            } else {
                "DENIED Le gestionnaire root n’a pas autorisé l’opération."
            }
        } catch (_: Exception) {
            "ERROR Le gestionnaire root n’a pas pu exécuter cette opération."
        }
    }

    companion object {
        const val NAME = "com.agy.rt.phone.v1"
        private val current = AtomicReference<PhoneRootBroker?>()
        private val occupied = AtomicBoolean(false)

        @Volatile
        private var listener: LocalServerSocket? = null

        @Synchronized
        private fun ensureServer() {
            if (listener != null) return
            val server = runCatching { LocalServerSocket(NAME) }.getOrNull() ?: return
            listener = server
            thread(start = true, isDaemon = true, name = "phone-root-listener") {
                try {
                    while (true) {
                        val client = runCatching { server.accept() }.getOrNull() ?: break
                        val sameUid = runCatching { client.peerCredentials.uid == Process.myUid() }.getOrDefault(false)
                        if (!sameUid) {
                            runCatching { client.close() }
                            continue
                        }
                        val broker = current.get()
                        if (broker == null || !occupied.compareAndSet(false, true)) {
                            runCatching {
                                client.use { c ->
                                    c.outputStream.write(
                                        "BUSY Garder Antigravity au premier plan et réessayer.\n".toByteArray(Charsets.UTF_8)
                                    )
                                }
                            }
                        } else {
                            thread(start = true, isDaemon = true, name = "phone-root-action") {
                                try {
                                    client.use { c -> broker.handle(c) }
                                } catch (_: Exception) {
                                } finally {
                                    occupied.set(false)
                                }
                            }
                        }
                    }
                } finally {
                    synchronized(this) {
                        if (listener === server) listener = null
                    }
                    runCatching { server.close() }
                }
            }
        }
    }
}
