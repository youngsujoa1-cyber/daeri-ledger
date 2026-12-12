package com.youngsu.daeriledger.report

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.youngsu.daeriledger.util.BizTime
import java.io.File
import java.time.LocalDate

/**
 * 리포트 PNG 를 **저장·공유**한다.
 *
 * · 공유: `cacheDir/reports` 에 PNG 로 써 두고 FileProvider 로 넘긴다 (카카오톡·단톡방·드라이브 등)
 * · 저장: Android 10+ 는 MediaStore(`Pictures/대리장부`)라 권한이 필요 없고,
 *   그 아래 버전은 앱 전용 사진 폴더에 쓴다 (권한 요구 없이 안전한 쪽을 택한다)
 */
object ReportExport {

    private const val FOLDER = "대리장부"
    private const val AUTHORITY_SUFFIX = ".fileprovider"

    fun fileName(day: LocalDate): String = "대리장부-${BizTime.dayKey(day)}-운행리포트.png"

    /** 공유용 파일 — 캐시에 쓰고 FileProvider 주소를 돌려준다 */
    fun cacheUri(context: Context, bitmap: Bitmap, day: LocalDate): Uri? {
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, fileName(day))
        runCatching {
            file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }.onFailure { return null }
        return runCatching {
            FileProvider.getUriForFile(context, context.packageName + AUTHORITY_SUFFIX, file)
        }.getOrNull()
    }

    fun share(context: Context, bitmap: Bitmap, day: LocalDate): Boolean {
        val uri = cacheUri(context, bitmap, day) ?: return false
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "${BizTime.dayTitle(day)} 운행 리포트")
            putExtra(Intent.EXTRA_TEXT, "${BizTime.dayTitle(day)} 하루 운행 리포트 — 대리장부")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            context.startActivity(Intent.createChooser(send, "운행 리포트 공유"))
        }.isSuccess
    }

    /**
     * 갤러리에 저장하고, 사용자에게 보여 줄 위치 문구를 돌려준다. 실패하면 null.
     */
    fun saveToGallery(context: Context, bitmap: Bitmap, day: LocalDate): String? {
        val name = fileName(day)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$FOLDER")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "갤러리 · Pictures/$FOLDER 에 저장했어요"
            }.getOrNull()
        } else {
            runCatching {
                val dir = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir,
                    FOLDER
                ).apply { mkdirs() }
                val file = File(dir, name)
                file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
                "앱 사진 폴더에 저장했어요 · ${file.absolutePath}"
            }.getOrNull()
        }
    }
}
