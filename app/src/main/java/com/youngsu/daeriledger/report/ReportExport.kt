package com.youngsu.daeriledger.report

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.youngsu.daeriledger.util.AppShare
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

    /** 공유 글에 함께 보내는 내려받기 주소 (v1.1.2) — 앱 공유하기 문구와 같은 규칙으로 패키지에서 만든다 */
    val PLAY_STORE_URL: String = AppShare.playStoreUrl()

    /**
     * 공유 글 (v1.1.9) — 리포트 한 줄 + 내려받기 안내 + 링크.
     *
     * 링크는 **한 줄에 혼자** 둔다: 카카오톡·문자 앱이 그 줄을 그대로 눌러 열 수 있게.
     * 사용자: `"대리장부 리포트공유할때 플레이스토어링크도같이가면안돼?"`
     */
    fun shareText(day: LocalDate): String = buildString {
        appendLine("대리장부 — ${BizTime.dayTitle(day)} 하루 운행 리포트")
        appendLine("대리운전 수입 장부 · 플레이 스토어에서 받기")
        append(PLAY_STORE_URL)
    }

    fun fileName(day: LocalDate): String = "대리장부-${BizTime.dayKey(day)}-운행리포트.png"

    /** 공유용 파일 — 캐시에 쓰고 FileProvider 주소를 돌려준다 */
    fun cacheUri(context: Context, bitmap: Bitmap, day: LocalDate): Uri? {
        val file = cacheFile(context, bitmap, day) ?: return null
        return runCatching {
            FileProvider.getUriForFile(context, context.packageName + AUTHORITY_SUFFIX, file)
        }.getOrNull()
    }

    /**
     * 공유용 PNG 파일 — `cacheDir/reports` 에 쓴다 (v1.1.10).
     *
     * 공유 시트는 이 파일의 `content://` 주소를 쓰고, 카카오톡 공식 공유는 **이 파일 자체**를
     * 카카오에 올린다([KakaoReportShare]).
     */
    fun cacheFile(context: Context, bitmap: Bitmap, day: LocalDate): File? {
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, fileName(day))
        val ok = runCatching {
            file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }.isSuccess
        return file.takeIf { ok }
    }

    fun share(context: Context, bitmap: Bitmap, day: LocalDate): Boolean {
        val uri = cacheUri(context, bitmap, day) ?: return false
        val text = shareText(day)
        // 글과 이미지를 같이 넘긴다 — 이미지(intent)와 글(EXTRA_TEXT)을 둘 다 읽는 앱이 있어,
        //  clipData 에도 두 가지를 함께 담아 앱 따라 글이 사라지지 않게 한다.
        val clip = ClipData.newPlainText("대리장부 운행 리포트", text).apply {
            addItem(ClipData.Item(uri))
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "${BizTime.dayTitle(day)} 운행 리포트")
            putExtra(Intent.EXTRA_TEXT, text)
            clipData = clip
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
