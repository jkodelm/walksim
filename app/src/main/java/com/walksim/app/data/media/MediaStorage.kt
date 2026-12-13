package com.walksim.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.walksim.app.ui.common.Fmt
import java.io.File
import java.io.InputStream
import java.util.UUID

class MediaStorage(private val context: Context) {
    val photosDir: File get() = File(context.filesDir, "photos").apply { mkdirs() }
    private val captureDir: File get() = File(context.filesDir, "capture").apply { mkdirs() }

    fun file(name: String): File = File(photosDir, name)

    fun exists(name: String): Boolean = file(name).exists()

    fun newCaptureTarget(): Pair<File, Uri> {
        val f = File(captureDir, "${UUID.randomUUID()}.jpg")
        return f to FileProvider.getUriForFile(context, "${context.packageName}.files", f)
    }

    fun captureFile(path: String): File? = File(path).takeIf { it.parentFile == captureDir && it.exists() }

    fun exifLatLon(file: File): Pair<Double, Double>? = runCatching {
        val ll = ExifInterface(file).latLong ?: return null
        if (ll[0] == 0.0 && ll[1] == 0.0) null else ll[0] to ll[1]
    }.getOrNull()

    fun keepCapture(captured: File): String {
        removeGpsOrReencode(captured)
        val name = randomName("jpg")
        val target = file(name)
        if (!captured.renameTo(target)) {
            captured.copyTo(target, overwrite = true)
            captured.delete()
        }
        return name
    }

    fun saveToFolder(file: File, folderUri: String, takenAt: Long, latLon: Pair<Double, Double>?): Uri? {
        if (!file.exists()) return null
        val tmp = File(context.cacheDir, "fd_${UUID.randomUUID()}.jpg")
        return try {
            file.copyTo(tmp, overwrite = true)
            removeGpsOrReencode(tmp)
            if (latLon != null) {
                ExifInterface(tmp).apply { setLatLong(latLon.first, latLon.second); saveAttributes() }
            }
            val parent = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, Uri.parse(folderUri)) ?: return null
            val stamp = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
                .format(java.time.Instant.ofEpochMilli(takenAt).atZone(java.time.ZoneId.systemDefault()))
            val base = "WALKSIM_$stamp"
            var name = "$base.jpg"
            var n = 0
            while (parent.findFile(name) != null) name = "${base}_${++n}.jpg"
            val doc = parent.createFile("image/jpeg", name) ?: return null
            context.contentResolver.openOutputStream(doc.uri, "wt")?.use { out ->
                tmp.inputStream().use { it.copyTo(out) }
            } ?: return null
            doc.uri
        } catch (e: Exception) {
            null
        } finally {
            tmp.delete()
        }
    }

    fun writeDownload(file: File, out: java.io.OutputStream, latLon: Pair<Double, Double>? = null) {
        val prepared = prepareForDownload(file, latLon) ?: run {
            file.inputStream().use { it.copyTo(out) }
            return
        }
        try {
            prepared.inputStream().use { it.copyTo(out) }
        } finally {
            if (prepared != file) prepared.delete()
        }
    }

    fun writePhotosZip(photos: List<com.walksim.app.data.db.PhotoEntity>, out: java.io.OutputStream, latLonFor: (com.walksim.app.data.db.PhotoEntity) -> Pair<Double, Double>?) {
        java.util.zip.ZipOutputStream(out).use { zip ->
            photos.forEachIndexed { index, photo ->
                val src = file(photo.file)
                if (!src.exists()) return@forEachIndexed
                val prepared = prepareForDownload(src, latLonFor(photo)) ?: src
                try {
                    val entryName = "${index + 1}_${photo.takenAt}_${photo.id}.jpg"
                    zip.putNextEntry(java.util.zip.ZipEntry(entryName))
                    prepared.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                } finally {
                    if (prepared != src) prepared.delete()
                }
            }
        }
    }

    private fun prepareForDownload(src: File, latLon: Pair<Double, Double>?): File? {
        if (!src.exists()) return null
        if (latLon == null) return src
        val tmp = File(context.cacheDir, "dl_${UUID.randomUUID()}.jpg")
        return runCatching {
            src.copyTo(tmp, overwrite = true)
            val exif = ExifInterface(tmp)
            exif.setLatLong(latLon.first, latLon.second)
            exif.saveAttributes()
            tmp
        }.getOrElse {
            tmp.delete()
            null
        }
    }

    fun deleteFromGallery(galleryId: Long?) {
        if (galleryId == null) return
        val uri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, galleryId.toString())
        context.contentResolver.delete(uri, null, null)
    }

    data class ImportedPicture(val name: String, val latLon: Pair<Double, Double>? = null)

    fun importPicture(uri: Uri): ImportedPicture? {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: ""
        val ext = when (mime) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> null
        }
        return if (ext != null) {
            val name = randomName(ext)
            val target = file(name)
            resolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } } ?: return null
            val latLon = exifLatLon(target)
            removeGpsOrReencode(target)
            ImportedPicture(name, latLon)
        } else {
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val latLon = runCatching { ExifInterface(bytes.inputStream()).latLong?.takeIf { ll -> !(ll[0] == 0.0 && ll[1] == 0.0) }?.let { it[0] to it[1] } }.getOrNull()
            val bitmap = decodeSampled(bytes.inputStream(), 3000) ?: return null
            val oriented = applyOrientation(bitmap, ExifInterface(bytes.inputStream()))
            val name = randomName("jpg")
            file(name).outputStream().use { oriented.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            ImportedPicture(name, latLon)
        }
    }

    fun exifDate(uri: Uri): Long? = runCatching {
        val input = context.contentResolver.openInputStream(uri) ?: return@runCatching null
        input.use { ExifInterface(it).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let(Fmt::parseExifDate) }
    }.getOrNull()

    fun saveIncoming(name: String, data: InputStream) {
        val target = file(name)
        if (target.exists()) return
        target.outputStream().use { data.copyTo(it) }
        removeGpsOrReencode(target)
    }

    fun openForBackup(name: String): InputStream? {
        val src = file(name).takeIf { it.exists() } ?: return null
        val tmp = File(context.cacheDir, "bk_${UUID.randomUUID()}.${src.extension}")
        return runCatching {
            src.copyTo(tmp, overwrite = true)
            stripTags(tmp, GPS_TAGS + TIME_TAGS)
            object : java.io.FilterInputStream(tmp.inputStream()) {
                override fun close() {
                    try { super.close() } finally { tmp.delete() }
                }
            }
        }.getOrElse {
            tmp.delete()
            null
        }
    }

    fun delete(name: String?) {
        if (name != null) file(name).delete()
    }

    fun deleteAll() {
        photosDir.deleteRecursively()
        captureDir.deleteRecursively()
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun randomName(ext: String) = "${UUID.randomUUID().toString().replace("-", "")}.$ext"

    companion object {
        private val GPS_TAGS = listOf(
            ExifInterface.TAG_GPS_VERSION_ID, ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_SATELLITES, ExifInterface.TAG_GPS_STATUS, ExifInterface.TAG_GPS_MEASURE_MODE,
            ExifInterface.TAG_GPS_DOP, ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF,
            ExifInterface.TAG_GPS_TRACK, ExifInterface.TAG_GPS_TRACK_REF, ExifInterface.TAG_GPS_IMG_DIRECTION,
            ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.TAG_GPS_MAP_DATUM, ExifInterface.TAG_GPS_DEST_LATITUDE,
            ExifInterface.TAG_GPS_DEST_LATITUDE_REF, ExifInterface.TAG_GPS_DEST_LONGITUDE, ExifInterface.TAG_GPS_DEST_LONGITUDE_REF,
            ExifInterface.TAG_GPS_DEST_BEARING, ExifInterface.TAG_GPS_DEST_BEARING_REF, ExifInterface.TAG_GPS_DEST_DISTANCE,
            ExifInterface.TAG_GPS_DEST_DISTANCE_REF, ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_AREA_INFORMATION,
            ExifInterface.TAG_GPS_DIFFERENTIAL,
        )

        private val TIME_TAGS = listOf(
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        )

        fun removeGpsOrReencode(file: File) {
            val stripped = runCatching { stripTags(file, GPS_TAGS) }.isSuccess
            if (stripped) return
            val bitmap = runCatching { file.inputStream().use { decodeSampled(it, 4000) } }.getOrNull()
            if (bitmap == null) {
                file.delete()
                return
            }
            val oriented = runCatching { applyOrientation(bitmap, ExifInterface(file)) }.getOrDefault(bitmap)
            file.outputStream().use { oriented.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        }

        fun stripTags(file: File, tags: List<String>) {
            val exif = runCatching { ExifInterface(file) }.getOrNull() ?: return
            var changed = false
            for (tag in tags) if (exif.getAttribute(tag) != null) {
                exif.setAttribute(tag, null)
                changed = true
            }
            if (changed) exif.saveAttributes()
        }

        fun decodeSampled(input: InputStream, maxSide: Int): Bitmap? {
            val bytes = input.readBytes()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }

        fun applyOrientation(bitmap: Bitmap, exif: ExifInterface): Bitmap {
            val m = Matrix()
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
                else -> return bitmap
            }
            return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
        }
    }
}
