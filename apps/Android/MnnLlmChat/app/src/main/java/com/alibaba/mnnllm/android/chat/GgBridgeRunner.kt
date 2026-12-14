// GG safe runner: hands Termux one validated action at a time, never a command the model wrote.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.alibaba.mnnllm.android.main.TermuxResultReceiver

/**
 * Runs a [GgBridgeRegistry.Result.Ok] in Termux. The arguments are handed over exactly as the
 * registry built them: the program path, the app's fixed flags, and the checked values. There is
 * no shell and no string building, so nothing in a value can turn into a second command.
 *
 * Everything the program prints comes back through [GgUntrusted.wrap] before it can reach the
 * model, and the run is written to the same audit log as the free-form runner.
 */
object GgBridgeRunner {

    private const val PERM = "com.termux.permission.RUN_COMMAND"
    private const val REQ = 79

    /** Set by the open chat screen: the card and the output stay in the chat and reach the model. */
    @Volatile
    var buttonHook: ((String) -> Unit)? = null

    fun display(ok: GgBridgeRegistry.Result.Ok): String = GgBridgeRegistry.oneLine(ok)

    /** The app's own fixed scripts. Their text ships in the APK; nothing here comes from the model. */
    private val SCRIPTS = listOf("gg_run.sh", "gg_net.sh", "gg_disk.sh", "gg_proc.sh")

    /** Returns an Arabic message when it did not start, or null when it went to Termux. */
    fun run(act: Activity, ok: GgBridgeRegistry.Result.Ok, source: String, onDone: (String) -> Unit): String? {
        if (GgCmdRunner.locked(act)) {
            GgCmdRunner.log(act, source, display(ok), "refused: locked")
            return "التنفيذ مقفول. افتحه من شاشة سجل الأوامر."
        }
        if (!permitted(act)) {
            ActivityCompat.requestPermissions(act, arrayOf(PERM), REQ)
            return "أندرويد هيسألك إذن تشغيل أوامر في Termux. اسمح وابعت الأمر تاني."
        }
        val program = ok.argv.firstOrNull() ?: return "الأمر فاضي."
        val rest = ok.argv.drop(1)
        val app = act.applicationContext
        return try {
            TermuxResultReceiver.listener = { text ->
                val exit = Regex("exit code (-?\\d+)").find(text)?.groupValues?.get(1) ?: ""
                val body = text.replaceFirst(Regex("^exit code -?\\d+\\n"), "")
                val wrapped = GgUntrusted.wrap(ok.action.label, exit, body, "")
                GgCmdRunner.log(app, source, display(ok), "result", exit, wrapped)
                onDone(wrapped)
            }
            val intent = Intent("com.termux.RUN_COMMAND")
            intent.setClassName("com.termux", "com.termux.app.RunCommandService")
            // timeout caps the run; the fixed wrapper re-checks the paths, then execs the program.
            intent.putExtra("com.termux.RUN_COMMAND_PATH", GgBridgeRegistry.BIN + "timeout")
            intent.putExtra(
                "com.termux.RUN_COMMAND_ARGUMENTS",
                (listOf(
                    ok.action.timeoutSec.toString(),
                    GgBridgeRegistry.BASH,
                    GgBridgeRegistry.WRAPPER,
                    ok.workdir,
                    program
                ) + rest).toTypedArray()
            )
            intent.putExtra("com.termux.RUN_COMMAND_WORKDIR", ok.workdir)
            intent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            intent.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            intent.putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL", "GG safe: " + ok.action.id)
            intent.putExtra("com.termux.RUN_COMMAND_COMMAND_DESCRIPTION", display(ok).take(200))
            intent.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pending(act))
            act.startService(intent)
            GgCmdRunner.log(act, source, display(ok), "sent")
            null
        } catch (e: Throwable) {
            GgCmdRunner.log(act, source, display(ok), "failed: " + (e.message ?: e.javaClass.simpleName))
            "مقدرتش أشغّل: " + (e.message ?: e.javaClass.simpleName) +
                ". في Termux فعّل allow-external-apps=true في ~/.termux/termux.properties وأعد تشغيله."
        }
    }

    /**
     * Writes the four fixed scripts into Termux and makes the GG folder. The command text is built
     * here from the APK's own assets, so it is fixed in the app and never comes from a model.
     */
    fun install(act: Activity, onDone: (String) -> Unit): String? {
        if (!permitted(act)) {
            ActivityCompat.requestPermissions(act, arrayOf(PERM), REQ)
            return "أندرويد هيسألك إذن تشغيل أوامر في Termux. اسمح وبعدها دوس تاني."
        }
        val sb = StringBuilder()
        sb.append("set -e; umask 077; mkdir -p \"")
            .append(GgBridgeRegistry.WORK_DIR).append("\" \"")
            .append(GgBridgeRegistry.SCRIPT_DIR).append("\"; ")
        for (name in SCRIPTS) {
            val b64 = asset64(act, "gg_scripts/" + name) ?: return "السكربت $name مش موجود في التطبيق."
            sb.append("printf '%s' '").append(b64).append("' | base64 -d > \"")
                .append(GgBridgeRegistry.SCRIPT_DIR).append("/").append(name).append("\"; ")
        }
        sb.append("chmod 700 \"").append(GgBridgeRegistry.SCRIPT_DIR).append("\"/*.sh; ")
        sb.append("echo \"GG scripts installed in ").append(GgBridgeRegistry.SCRIPT_DIR).append("\"")
        return runFixed(act, sb.toString(), "install scripts", onDone)
    }

    private fun asset64(act: Activity, path: String): String? = try {
        act.assets.open(path).use { input ->
            android.util.Base64.encodeToString(input.readBytes(), android.util.Base64.NO_WRAP)
        }
    } catch (e: Exception) {
        null
    }

    /** Runs one fixed, app-authored shell line (used only for installing the scripts). */
    private fun runFixed(act: Activity, line: String, label: String, onDone: (String) -> Unit): String? {
        val app = act.applicationContext
        return try {
            TermuxResultReceiver.listener = { text ->
                val exit = Regex("exit code (-?\\d+)").find(text)?.groupValues?.get(1) ?: ""
                GgCmdRunner.log(app, "bridge", label, "result", exit, text)
                onDone(GgUntrusted.wrap(label, exit, text, ""))
            }
            val intent = Intent("com.termux.RUN_COMMAND")
            intent.setClassName("com.termux", "com.termux.app.RunCommandService")
            intent.putExtra("com.termux.RUN_COMMAND_PATH", GgBridgeRegistry.BASH)
            intent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", line))
            intent.putExtra("com.termux.RUN_COMMAND_WORKDIR", GgBridgeRegistry.HOME)
            intent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            intent.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            intent.putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL", "GG: " + label)
            intent.putExtra("com.termux.RUN_COMMAND_COMMAND_DESCRIPTION", label)
            intent.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pending(act))
            act.startService(intent)
            GgCmdRunner.log(act, "bridge", label, "sent")
            null
        } catch (e: Throwable) {
            GgCmdRunner.log(act, "bridge", label, "failed: " + (e.message ?: e.javaClass.simpleName))
            "مقدرتش أشغّل: " + (e.message ?: e.javaClass.simpleName)
        }
    }

    private fun pending(act: Activity): android.app.PendingIntent {
        val ri = Intent(act, TermuxResultReceiver::class.java)
        val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or
            (if (android.os.Build.VERSION.SDK_INT >= 31) android.app.PendingIntent.FLAG_MUTABLE else 0)
        return android.app.PendingIntent.getBroadcast(act, 8, ri, flags)
    }

    private fun permitted(act: Activity): Boolean =
        ContextCompat.checkSelfPermission(act, PERM) == PackageManager.PERMISSION_GRANTED
}
