package com.termux.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import kotlin.concurrent.thread

class PhoneLabActivity : Activity() {

    private val root by lazy { PhoneRootBroker(this) }
    private lateinit var status: TextView
    private lateinit var controls: LinearLayout
    private val buttons = ArrayList<Button>()
    private val ink = Color.rgb(31, 35, 58)

    private fun dp(n: Int): Int = (n * resources.displayMetrics.density).toInt()

    private fun label(text: String, size: Float, bold: Boolean = false): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(ink)
            if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
        }
    }

    private fun action(label: String, fn: () -> Unit) {
        val btn = Button(this).apply {
            text = label
            isAllCaps = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(12), 0)
            minHeight = dp(52)
            setOnClickListener { fn() }
        }
        buttons.add(btn)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(6)
        }
        controls.addView(btn, lp)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AntigravityEngine.initPaths(this)
        title = "Atelier Android"
        window.statusBarColor = ink

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(246, 246, 251))
        }
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(24))
        }
        scroll.addView(controls)
        setContentView(scroll)

        controls.addView(label("Atelier Android", 30f, bold = true))

        val secRoot = label("Tester le téléphone", 18f, bold = true).apply {
            setPadding(0, dp(20), 0, dp(5))
        }
        controls.addView(secRoot)
        controls.addView(
            label(
                "Chaque lecture privilégiée demande ton accord. Le Hub utilise le même outil depuis le chat.",
                15f
            )
        )
        action("Vérifier les droits root") { runTool("identity") }
        action("Diagnostiquer Root Demo") { runTool("demo-diagnose") }

        val secStudio = label("Studio LSPosed", 18f, bold = true).apply {
            setPadding(0, dp(22), 0, dp(5))
        }
        controls.addView(secStudio)
        controls.addView(
            label(
                "Compile les sources modifiables de Root Demo et de son module « Mode test ». Aucun module ne sera installé ni activé.",
                15f
            )
        )
        action("Compiler l’appli et le module") { runTool("build-demo") }

        status = label("Prêt. Aucune opération en cours.", 15f).apply {
            setPadding(dp(12), dp(14), dp(12), dp(14))
            setTextIsSelectable(true)
            accessibilityLiveRegion = TextView.ACCESSIBILITY_LIVE_REGION_POLITE
            setBackgroundColor(Color.rgb(229, 232, 244))
        }
        val statusLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(20)
        }
        controls.addView(status, statusLp)

        action("Ouvrir le Hub Antigravity") {
            startActivity(Intent(this, AntigravityMainActivity::class.java))
            finish()
        }
    }

    private fun runTool(op: String) {
        buttons.forEach { it.isEnabled = false }
        status.text = if (op == "build-demo") {
            "Compilation locale en cours…"
        } else {
            "En attente de ta confirmation…"
        }
        thread(start = true, isDaemon = true) {
            val resultText = runCatching {
                val bin = File(applicationInfo.nativeLibraryDir, "libphone_root.so").absolutePath
                val proc = ProcessBuilder(bin, op).redirectErrorStream(true).start()
                val line = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use {
                    it.readLine()?.take(440)
                }
                proc.waitFor()
                line ?: "Aucun résultat."
            }.getOrElse {
                "Erreur : outil local indisponible."
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                status.text = resultText
                buttons.forEach { it.isEnabled = true }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        root.resume()
    }

    override fun onPause() {
        root.pause()
        super.onPause()
    }
}
