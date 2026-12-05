package com.matali.kadran

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.FileProvider
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.install.InstallLauncher
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import java.io.File

/** Saatle ilgili küçük yardımcılar. */
object Watch {
    /** Eklenmiş saatlerden önce bağlı olanı, yoksa ilkini döndürür. */
    fun current(): GBDevice? {
        val devices = runCatching { GBApplication.app().deviceManagerInstance.devices }.getOrNull().orEmpty()
        return devices.firstOrNull { it.isInitialized } ?: devices.firstOrNull { it.isConnected } ?: devices.firstOrNull()
    }

    fun ready(device: GBDevice?) = device != null && device.isInitialized

    /** Verilen dosyayı saate yükleme ekranını açar. */
    fun install(activity: Activity, uri: Uri): Boolean {
        val device = current()
        if (!ready(device)) {
            Toast.makeText(activity, R.string.kadran_install_need_connection, Toast.LENGTH_LONG).show()
            return false
        }
        val intent = InstallLauncher.createIntent(activity, device!!, listOf(uri), Bundle.EMPTY)
        if (intent == null) {
            Toast.makeText(activity, R.string.kadran_file_not_compatible, Toast.LENGTH_LONG).show()
            return false
        }
        activity.startActivity(intent)
        return true
    }

    /** Kadranın .hwt dosyasını üretir ve paylaşılabilir adresini döndürür. Arka planda çağrılmalı. */
    fun buildFile(context: Context, style: FaceStyle): Uri {
        val dir = File(context.filesDir, "kadranlar").apply { mkdirs() }
        dir.listFiles()?.filter { it.name.startsWith(style.id + "_") }?.forEach { it.delete() }
        val title = if (style.revision > 1) "${style.name} ${style.revision}" else style.name
        val spec = FaceRenderer.build(context, style)
        val file = HwtBuilder.write(spec, title, File(dir, "${style.id}_${style.revision}.hwt"))
        return FileProvider.getUriForFile(context, context.packageName + ".screenshot_provider", file)
    }
}
