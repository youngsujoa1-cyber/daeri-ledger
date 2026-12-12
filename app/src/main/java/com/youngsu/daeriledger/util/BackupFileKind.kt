package com.youngsu.daeriledger.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.youngsu.daeriledger.data.BackupKind

/**
 * 백업 파일 형식 알아보기 — 설정의 `백업 복원 / 타 앱 가져오기` 한 메뉴에서 고른 파일이
 * **우리 앱 JSON 백업**인지, **대리 가계부(dcb_teras) .zip/.db** 인지 가른다 (v1.0.51).
 *
 * 사용자: `\"따로 다운받지 않아도 됩니다! ... Google Drive → 백업 파일(.json / dcb_teras.zip / .db)을
 * 누르시면 바로 복원됩니다\"` — 파일을 고르면 확장자로 먼저 가르고, 확장자가 없으면 앞 몇 바이트로 알아본다.
 * (Google Drive·다운로드 폴더는 파일 이름이 없거나 `.bin` 으로 오는 경우가 있다.)
 */
object BackupFileKind {

    /** 파일 종류 */
    enum class Kind {
        /** 우리 앱 JSON 백업 — [com.youngsu.daeriledger.data.BackupManager] 의 `restoreJson` */
        JSON,

        /** 대리 가계부 백업(.zip) 또는 SQLite DB(.db) — `importDcbBackup` */
        OTHER,

        /** 알아볼 수 없는 파일 */
        UNKNOWN;

        companion object {
            /** [BackupKind] 의 판별 결과를 이 화면의 이름으로 옮긴다 */
            fun of(kind: BackupKind.Kind): Kind = when (kind) {
                BackupKind.Kind.JSON -> JSON
                BackupKind.Kind.DCB -> OTHER
                BackupKind.Kind.UNKNOWN -> UNKNOWN
            }
        }
    }

    /**
     * 확장자로 가른다 — 대소문자·앞뒤 공백을 가리지 않는다.
     * 판별 규칙은 [BackupKind] 한 곳에 있다 (v1.1.0 병합 — 무료 앱과 Pro 앱의 같은 코드를 합쳤다).
     */
    fun ofName(name: String?): Kind = Kind.of(BackupKind.fromName(name))

    /**
     * 앞부분 몇 바이트로 가른다 — 확장자를 못 믿을 때.
     *
     * - ZIP: `PK` (0x50 0x4B)
     * - SQLite: `SQLite format 3`
     * - JSON: BOM·공백을 건너뛰고 처음 글자가 `{` 또는 `[`
     */
    fun ofHeader(header: ByteArray?): Kind = Kind.of(BackupKind.fromHeader(header))

    /** 이름 → (모르면) 앞부분 순서로 가른다. 파일을 못 열면 이름만으로 판단한다 */
    fun resolve(context: Context, uri: Uri): Kind = resolve(context, uri, headerBytes = 16)

    /** 테스트에서 바이트를 직접 넣을 수 있는 형태 */
    fun resolve(context: Context, uri: Uri, headerBytes: Int): Kind {
        val name = displayName(context, uri)
        val byName = ofName(name)
        if (byName != Kind.UNKNOWN) return byName
        val header = readHeader(context, uri, headerBytes)
        val byHeader = ofHeader(header)
        return if (byHeader != Kind.UNKNOWN) byHeader else byName
    }

    /** 파일 선택기가 준 표시 이름 — 없으면 null */
    fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
            }
    }.getOrNull() ?: uri.lastPathSegment

    /** 파일 앞 [size] 바이트만 읽는다 */
    private fun readHeader(context: Context, uri: Uri, size: Int): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(size)
            val read = input.read(buffer)
            if (read <= 0) null else buffer.copyOf(read)
        }
    }.getOrNull()
}
