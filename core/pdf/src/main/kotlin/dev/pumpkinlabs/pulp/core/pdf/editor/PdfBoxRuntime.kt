package dev.pumpkinlabs.pulp.core.pdf.editor

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfOpenException
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSource
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URI

data class PdfEncryptionSpec(
    val userPassword: String,
    val ownerPassword: String,
    val allowPrinting: Boolean = true,
    val allowCopying: Boolean = true,
    val allowAnnotations: Boolean = true,
    val allowModification: Boolean = true,
) {
    init {
        require(userPassword.isNotEmpty()) { "A user password is required" }
        require(ownerPassword.isNotEmpty()) { "An owner password is required" }
    }
}

class PdfEditException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Shared PDFBox-Android setup. PDFBox is used for structural editing, forms and flattening. */
object PdfBoxRuntime {
    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    initialized = true
                }
            }
        }
    }

    private fun memory(context: Context): MemoryUsageSetting {
        val dir = File(context.cacheDir, "pdfbox-work").apply { mkdirs() }
        return MemoryUsageSetting.setupMixed(24L * 1024L * 1024L).setTempDir(dir)
    }

    fun sourceFor(location: String): PdfSource {
        val trimmed = location.trim()
        return when {
            trimmed.startsWith("content://") -> PdfSource.ContentUri(trimmed)
            trimmed.startsWith("file://") -> {
                val path = runCatching { URI(trimmed).path }.getOrNull() ?: trimmed.removePrefix("file://")
                PdfSource.LocalFile(File(path))
            }
            trimmed.startsWith("/") -> PdfSource.LocalFile(File(trimmed))
            else -> PdfSource.ContentUri(trimmed)
        }
    }

    fun load(context: Context, source: PdfSource, password: String?): PDDocument {
        init(context)
        val mem = memory(context)
        return try {
            when (source) {
                is PdfSource.Bytes -> PDDocument.load(source.bytes.inputStream(), password, mem)
                is PdfSource.LocalFile -> PDDocument.load(source.file, password, mem)
                is PdfSource.ContentUri -> {
                    val uri = Uri.parse(source.uri)
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: throw PdfEditException("The document could not be opened for editing")
                    stream.use { PDDocument.load(it, password, mem) }
                }
            }
        } catch (e: PdfEditException) {
            throw e
        } catch (e: IOException) {
            val msg = e.message.orEmpty()
            val passwordIssue = msg.contains("password", true) || msg.contains("encrypt", true)
            val kind = when {
                passwordIssue && password == null -> OpenErrorKind.PASSWORD_REQUIRED
                passwordIssue -> OpenErrorKind.INVALID_PASSWORD
                else -> OpenErrorKind.CORRUPT
            }
            throw PdfOpenException(kind, if (kind == OpenErrorKind.CORRUPT) "This PDF could not be parsed for editing" else msg, e)
        } catch (e: RuntimeException) {
            throw PdfEditException("This PDF could not be edited safely: ${e.message ?: "unsupported structure"}", e)
        }
    }

    fun loadLocation(context: Context, location: String, password: String?): PDDocument =
        load(context, sourceFor(location), password)

    fun loadFile(context: Context, file: File, password: String?): PDDocument =
        load(context, PdfSource.LocalFile(file), password)

    /** Saves [doc] to [to] with optional AES-256 encryption. The caller owns and closes [to]. */
    fun save(doc: PDDocument, to: OutputStream, encryption: PdfEncryptionSpec? = null) {
        if (doc.isEncrypted) {
            // Exports are new documents: remove the source security handler before optionally
            // applying the user's requested encryption policy.
            runCatching { doc.setAllSecurityToBeRemoved(true) }
        }
        if (encryption != null) {
            val permissions = AccessPermission()
            permissions.setCanPrint(encryption.allowPrinting)
            permissions.setCanExtractContent(encryption.allowCopying)
            permissions.setCanModifyAnnotations(encryption.allowAnnotations)
            permissions.setCanFillInForm(encryption.allowAnnotations)
            permissions.setCanModify(encryption.allowModification)
            permissions.setCanAssembleDocument(encryption.allowModification)
            permissions.setCanExtractForAccessibility(encryption.allowCopying)
            permissions.setCanPrintFaithful(encryption.allowPrinting)
            permissions.setCanPrintDegraded(encryption.allowPrinting)
            val policy = StandardProtectionPolicy(encryption.ownerPassword, encryption.userPassword, permissions)
            policy.setEncryptionKeyLength(256)
            policy.setPreferAES(true)
            doc.protect(policy)
        }
        doc.save(to)
        to.flush()
    }

    fun saveToFile(doc: PDDocument, file: File, encryption: PdfEncryptionSpec? = null) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { out -> save(doc, out, encryption) }
    }

    fun inputStream(context: Context, location: String): java.io.InputStream? {
        return when (val source = sourceFor(location)) {
            is PdfSource.ContentUri -> context.contentResolver.openInputStream(Uri.parse(source.uri))
            is PdfSource.LocalFile -> if (source.file.exists()) FileInputStream(source.file) else null
            is PdfSource.Bytes -> source.bytes.inputStream()
        }
    }
}
