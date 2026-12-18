package com.sonia.etftogo.ui.backup

import android.content.Context
import android.net.Uri
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState.STATE_CANCELED
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState.STATE_FAILED
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.sonia.etftogo.core.importing.Box
import com.sonia.etftogo.core.importing.PDFText
import com.sonia.etftogo.core.importing.ScreenshotImport
import com.sonia.etftogo.core.importing.TextBox
import com.sonia.etftogo.core.support.AppDataError
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Reads a screenshot's text on this phone (iPhone `ScreenshotReader`, which uses Apple's Vision): Google ML Kit's Chinese
 * text recognition, the unbundled model that Google Play services keeps on the phone
 * (developers.google.com/ml-kit/vision/text-recognition/v2/android). Recognition runs on the device; nothing is
 * uploaded. Each recognised line becomes a [TextBox] in Vision's normalised coordinates (origin at the bottom left), so
 * core [ScreenshotImport.lines] groups them into rows exactly as on iPhone. ML Kit has no switch for language
 * correction, so iPhone's two passes (corrected and plain, `combine`) are one here.
 */
object ScreenshotReader {
    suspend fun lines(context: Context, uri: Uri): List<String> {
        val image = withContext(Dispatchers.IO) {
            try { InputImage.fromFilePath(context, uri) } catch (_: Exception) { throw AppDataError("這張圖片讀不出來。") }
        }
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try {
            ensureModel(context, recognizer)
            val result = suspendCancellableCoroutine { cont ->
                recognizer.process(image)
                    .addOnSuccessListener { cont.resume(it) }
                    .addOnFailureListener { cont.resumeWithException(it) }
            }
            val width = image.width.toDouble().takeIf { it > 0 } ?: return emptyList()
            val height = image.height.toDouble().takeIf { it > 0 } ?: return emptyList()
            val boxes = result.textBlocks.flatMap { block ->
                block.lines.mapNotNull { line ->
                    val r = line.boundingBox ?: return@mapNotNull null
                    TextBox(line.text, normalised(r.left, r.top, r.right, r.bottom, width, height))
                }
            }
            return ScreenshotImport.lines(boxes)
        } finally {
            recognizer.close()
        }
    }

    /**
     * The unbundled model is fetched by Google Play services: at install from Play (the manifest's
     * `com.google.mlkit.vision.DEPENDENCIES`), otherwise on first use. Waits for it here, so the first screenshot is
     * read instead of failing with "Waiting for the text optional module to be downloaded"
     * (developers.google.com/android/guides/module-install-apis). A failed download leaves `process` to fail as before.
     */
    private suspend fun ensureModel(context: Context, recognizer: TextRecognizer) {
        val client = ModuleInstall.getClient(context)
        val available = try {
            suspendCancellableCoroutine { cont ->
                client.areModulesAvailable(recognizer)
                    .addOnSuccessListener { cont.resume(it.areModulesAvailable()) }
                    .addOnFailureListener { cont.resume(false) }
            }
        } catch (_: Exception) { false }
        if (available) return
        suspendCancellableCoroutine { cont ->
            var done = false
            fun finish() { if (!done) { done = true; cont.resume(Unit) } }
            val listener = object : InstallStatusListener {
                override fun onInstallStatusUpdated(update: ModuleInstallStatusUpdate) {
                    val state = update.installState
                    if (state == STATE_COMPLETED || state == STATE_FAILED || state == STATE_CANCELED) {
                        client.unregisterListener(this)
                        finish()
                    }
                }
            }
            val request = ModuleInstallRequest.newBuilder().addApi(recognizer).setListener(listener).build()
            client.installModules(request)
                .addOnSuccessListener { if (it.areModulesAlreadyInstalled()) { client.unregisterListener(listener); finish() } }
                .addOnFailureListener { client.unregisterListener(listener); finish() }
            cont.invokeOnCancellation { client.unregisterListener(listener) }
        }
    }

    /** A pixel rectangle (origin at the top left) as Vision's normalised box (origin at the bottom left). */
    fun normalised(left: Int, top: Int, right: Int, bottom: Int, width: Double, height: Double): Box =
        Box(left / width, 1 - bottom / height, (right - left) / width, (bottom - top) / height)
}

/**
 * The text of a PDF the person picked, read on this phone (iPhone `PDFText.read`, which uses PDFKit). Android's own
 * `PdfRenderer.Page.getTextContents()` needs API 35 (or S Extensions 13 through `PdfRendererPreV`, Android 11–14),
 * and the app runs from API 28, so the text comes from PdfBox-Android (Apache 2.0). The file is never uploaded or
 * kept; the password opens it once and is not kept.
 */
object PdfTextReader {
    @Volatile private var ready = false

    /**
     * Reads up to [maxPages] pages, stopping once [limit] UTF-16 units are in. [byLine] sorts the text by position
     * (one visual line at a time), as iPhone's line selections, for layouts whose plain text puts each column apart.
     * Throws [PDFText.Failure]. Blocking: call it off the main thread.
     */
    fun read(context: Context, data: ByteArray, password: String?, limit: Int, maxPages: Int = 300, byLine: Boolean = false): PDFText.Extract {
        if (!ready) { PDFBoxResourceLoader.init(context.applicationContext); ready = true }
        val document = try {
            PDDocument.load(data, password ?: "")
        } catch (_: InvalidPasswordException) {
            throw PDFText.Failure(if (password.isNullOrEmpty()) PDFText.Problem.LOCKED else PDFText.Problem.WRONG_PASSWORD)
        } catch (_: Throwable) {
            throw PDFText.Failure(PDFText.Problem.UNREADABLE)
        }
        document.use { doc ->
            val count = doc.numberOfPages
            val stripper = PDFTextStripper().apply { sortByPosition = byLine; lineSeparator = "\n" }
            val pages = mutableListOf<String>()
            var total = 0
            for (index in 0 until minOf(count, maxPages)) {
                stripper.startPage = index + 1
                stripper.endPage = index + 1
                val text = try { PDFText.tidy(stripper.getText(doc)) } catch (_: Exception) { "" }
                pages.add(text)
                total += text.length
                if (total >= limit) break
            }
            val result = PDFText.clip(pages, limit, count)
            if (result.text.isEmpty()) throw PDFText.Failure(PDFText.Problem.NO_TEXT)
            return result
        }
    }
}
