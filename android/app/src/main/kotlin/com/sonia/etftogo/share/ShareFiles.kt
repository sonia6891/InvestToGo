package com.sonia.etftogo.share

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream

/**
 * The share sheet with a file (iPhone `ShareLink(item: url)` / `ShareLink(item: image)`): 備份檔「儲存或分享備份」, 復原副本
 * 「分享」, 怪獸月報「分享」 and LEVEL×UP「分享這一刻」.
 *
 * The file is written to `cacheDir/shared/` (the only folder `res/xml/share_paths.xml` opens), handed out through
 * androidx.core's `FileProvider` (authority `<applicationId>.share`, not exported, per-URI read grants) and sent with
 * `Intent.ACTION_SEND` + `EXTRA_STREAM` inside `Intent.createChooser` (the Android Sharesheet). Each share first empties
 * the folder, so at most one file waits there.
 *
 * Checked 2026-12-12: https://developer.android.com/training/sharing/send (binary content: ACTION_SEND, EXTRA_STREAM,
 * the most specific MIME type, FileProvider with per-URI permissions, `createChooser`),
 * https://developer.android.com/training/secure-file-sharing/setup-sharing (`<provider>` with `exported="false"`,
 * `grantUriPermissions="true"`, `<cache-path>` in the paths file) and
 * https://developer.android.com/reference/androidx/core/content/FileProvider.
 */
object ShareFiles {
    /** The sub-folder of the cache the provider opens (`share_paths.xml`). */
    const val folder = "shared"

    /** The provider's authority; the manifest says `${applicationId}.share`. */
    fun authority(packageName: String): String = "$packageName.share"

    /** The most specific MIME type for the name's extension (the Sharesheet guide asks for it; never 星號/星號). */
    fun mime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "json" -> "application/json"
        "png" -> "image/png"
        "csv" -> "text/csv"
        else -> "application/octet-stream"
    }

    /** A plain file name: no folders, nothing that would leave `shared/`. */
    fun safeName(name: String): String {
        val plain = name.substringAfterLast('/').substringAfterLast('\\').replace("\u0000", "").trim()
        return if (plain.isEmpty() || plain == "." || plain == "..") "存股獸" else plain
    }

    /** 怪獸月報's picture: 「存股獸怪獸月報-2026年10月.png」. */
    fun reportName(heading: String, title: String): String = "存股獸$heading-${title.replace(" ", "")}.png"

    /** LEVEL×UP's picture: 「存股獸-LV.5.png」. */
    fun levelUpName(level: Int): String = "存股獸-LV.$level.png"

    /** Writes [name] with [write] into `cacheDir/shared/` (emptied first) and opens the Sharesheet. Null, or the failure. */
    fun share(context: Context, name: String, write: (OutputStream) -> Unit): String? = try {
        val dir = File(context.cacheDir, folder).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, safeName(name))
        file.outputStream().use(write)
        val uri = FileProvider.getUriForFile(context, authority(context.packageName), file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(mime(file.name))
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // ClipData carries the grant to the Sharesheet itself, so it can show the picture as a preview.
        send.clipData = ClipData.newRawUri(file.name, uri)
        context.startActivity(Intent.createChooser(send, null))
        null
    } catch (_: ActivityNotFoundException) {
        null
    } catch (e: Exception) {
        e.message ?: "這個檔案分享不出去。"
    }

    fun shareBytes(context: Context, name: String, bytes: ByteArray): String? = share(context, name) { it.write(bytes) }

    fun sharePicture(context: Context, name: String, picture: Bitmap): String? =
        share(context, name) { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
