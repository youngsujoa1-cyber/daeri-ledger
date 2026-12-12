package com.youngsu.daeriledger.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 앱 이름·패키지로 대리 앱을 알아보는 규칙 — 사용자가 실제 쓰는 다섯 앱이 모두 걸리는지 확인한다.
 * (홈 화면 스크린샷: 기사님 핸들포유 · TMAP 대리 기사님 · 콜마너분할 · 카카오T 대리 기사용 · 로지분할)
 */
class CallProgramsTest {

    @Test
    fun `실제 쓰는 다섯 앱을 이름과 패키지로 알아본다`() {
        assertEquals("handle", CallPrograms.programIdFor("com.handleforyou.driver2", "기사님 핸들포유"))
        assertEquals("tmap", CallPrograms.programIdFor("com.tmapmobility.drive.driver", "TMAP 대리 기사님"))
        assertEquals("colmaner", CallPrograms.programIdFor("com.callmanerdriver2sharp1", "콜마너분할"))
        assertEquals("kakao", CallPrograms.programIdFor("com.kakao.wheel.driver", "카카오T 대리 기사용"))
        assertEquals("roji", CallPrograms.programIdFor("com.logisoft.Logi4", "로지분할"))
    }

    @Test
    fun `분할 앱은 패키지가 달라도 이름으로 잡는다`() {
        assertTrue(CallPrograms.looksLikeCallApp("com.some.dual.smart", "로지분할"))
        assertTrue(CallPrograms.looksLikeCallApp("com.cmnp.dual", "콜마너분할"))
        assertEquals("roji", CallPrograms.programIdFor("com.some.dual.smart", "로지분할"))
        assertEquals("colmaner", CallPrograms.programIdFor("com.cmnp.dual", "콜마너분할"))
    }

    @Test
    fun `핸들포유는 핸들로 묶는다`() {
        assertEquals("handle", CallPrograms.programIdFor("com.handlemobile.gisa", "핸들포유"))
        assertEquals("handle", CallPrograms.programIdFor("com.handleforyou.app", "기사님 핸들포유"))
    }

    @Test
    fun `손님용 내비 앱을 대리 콜 앱으로 잘못 잡지 않는다`() {
        // 티맵(손님용 내비)은 `대리·기사·분할` 같은 낱말이 이름에 없다
        assertFalse(CallPrograms.looksLikeCallApp("com.skt.tmap.ku", "티맵"))
        assertFalse(CallPrograms.looksLikeCallApp("com.kakao.taxi", "카카오 T"))
        assertFalse(CallPrograms.looksLikeCallApp("com.android.chrome", "Chrome"))
        assertFalse(CallPrograms.looksLikeCallApp("com.sec.android.app.camera", "카메라"))
    }

    @Test
    fun `이름을 모르는 앱은 null 이고 표시 이름을 그대로 쓴다`() {
        assertNull(CallPrograms.programIdFor("com.example.unknown", "알 수 없는 앱"))
        assertEquals("알 수 없는 앱", CallPrograms.labelFor("com.example.unknown", "알 수 없는 앱"))
        assertEquals("대리 앱", CallPrograms.labelFor(null, null))
    }

    @Test
    fun `대리장부 원본·가족 앱은 이름에 대리가 있어도 콜 앱이 아니다`() {
        assertTrue(CallPrograms.isOwnApp("com.youngsu.daeriledger"))
        assertTrue(CallPrograms.isOwnApp("com.youngsu.daeriledger.pro"))
        assertTrue(CallPrograms.isOwnApp("com.youngsu.future"))
        // 이름에 `대리` 가 있고 패키지에 `daeriledger` 가 있어도 걸리지 않는다
        assertFalse(CallPrograms.looksLikeCallApp("com.youngsu.daeriledger", "대리장부"))
        assertFalse(CallPrograms.looksLikeCallApp("com.youngsu.daeriledger.pro", "대리장부 Pro"))
        // 다른 사람의 가계부 앱은 그대로 본다
        assertFalse(CallPrograms.isOwnApp("com.other.daeriledger"))
    }

    @Test
    fun `홈·시스템UI·설정·메신저·브라우저는 읽지 않는다`() {
        listOf(
            "com.sec.android.app.launcher",
            "com.android.systemui",
            "com.android.settings",
            "com.kakao.talk",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.chrome"
        ).forEach { assertTrue("$it 은 막혀야 해요", CallPrograms.isBlockedApp(it)) }
        // 런처 계열은 패키지 이름으로도 막힌다
        assertTrue(CallPrograms.isBlockedApp("com.google.android.apps.nexuslauncher"))
        assertFalse(CallPrograms.isBlockedApp("com.kakao.wheel.driver"))
        assertFalse(CallPrograms.isBlockedApp("com.callmanerdriver2sharp1"))
    }

    @Test
    fun `기본 목록에는 카카오·티맵·로지·콜마너가 들어 있다`() {
        assertTrue(CallPrograms.DEFAULT_PACKAGES.contains("com.kakao.wheel.driver"))
        assertTrue(CallPrograms.DEFAULT_PACKAGES.contains("com.tmapmobility.drive.driver"))
        assertTrue(CallPrograms.DEFAULT_PACKAGES.any { it.contains("logisoft") })
        assertTrue(CallPrograms.DEFAULT_PACKAGES.any { it.contains("callmaner") })
    }

    @Test
    fun `일반 티맵 내비는 스티커에도 감시에도 잡히지 않는다`() {
        // 실기기 어플 스티커에 일반 티맵(T 로고)이 같이 떠서 스티커 자리를 차지했다 (v1.0.35)
        assertTrue(CallPrograms.isBlockedApp("com.skt.tmap.ku"))
        assertFalse(CallPrograms.looksLikeCallApp("com.skt.tmap.ku", "T map"))
        // 대리 기사님 앱은 그대로 살아 있다
        assertTrue(CallPrograms.looksLikeCallApp("com.tmapmobility.drive.driver", "TMAP 대리 기사님"))
        assertFalse(CallPrograms.isBlockedApp("com.tmapmobility.drive.driver"))
    }

    @Test
    fun `호출앱기사를 대리 콜 앱으로 알아본다`() {
        // 실기기 앱 폴더에 있던 `호출앱기사`(CALL APP DRIVER)
        assertTrue(CallPrograms.looksLikeCallApp("com.callapp.driver", "호출앱기사"))
        assertEquals("callapp", CallPrograms.programIdFor("com.callapp.driver", "호출앱기사"))
        assertTrue(CallPrograms.looksLikeCallApp("com.x.y", "CALL APP DRIVER"))
    }

    @Test
    fun `SMART DUAL 같은 분할 보조 앱도 스티커·화면 읽기 대상에 넣는다`() {
        // 실기기 스티커 캡처: SMART DUAL 안에서 로지·카카오를 나눠 띄워 쓴다
        assertTrue(CallPrograms.looksLikeCallApp("com.smartdual.app", "SMART DUAL"))
        assertTrue(CallPrograms.looksLikeCallApp("com.example.dual", "스마트 듀얼"))
        // 어느 대리 앱인지 알 수 없으니 프로그램은 정하지 않는다 — CallIntake 가 기본값으로 둔다
        assertNull(CallPrograms.programIdFor("com.smartdual.app", "SMART DUAL"))
    }

    @Test
    fun `콜마너·로지·핸들포유 표기가 조금 달라도 잡는다`() {
        assertEquals("colmaner", CallPrograms.programIdFor("com.callmanerdriver2sharp1", "CALL MANER"))
        assertEquals("roji", CallPrograms.programIdFor("com.logisoft.Logi4", "로지 분할"))
        assertEquals("handle", CallPrograms.programIdFor("com.handlemobile.gisa", "핸들 포유"))
    }

    @Test
    fun `다른 회사의 어플 스티커 앱은 감시하지 않는다`() {
        assertFalse(CallPrograms.looksLikeCallApp("com.other.sticker", "어플 스티커"))
        assertFalse(CallPrograms.looksLikeCallApp("com.other.sticker", "어플스티커"))
    }

    // ============================================================
    // v1.0.44 — 고른 목록 없이 주요 대리 앱을 모두 자동 감지한다
    // ============================================================

    @Test
    fun `로지 1,2,3 과 D1~D4, 분할을 모두 로지로 잡는다`() {
        listOf(
            "com.logisoft.Logi1" to "로지1",
            "com.logisoft.Logi2" to "로지 2",
            "com.logisoft.Logi3" to "로지3",
            "com.logisoft.LogiD1" to "로지D1",
            "com.logisoft.LogiD2" to "로지D2",
            "com.logisoft.LogiD3" to "로지D3",
            "com.logisoft.LogiD4" to "로지D4",
            "com.logisoft.dual" to "로지분할"
        ).forEach { (pkg, label) ->
            assertTrue("$label 은 콜 앱이어야 해요", CallPrograms.looksLikeCallApp(pkg, label))
            assertEquals("$label 프로그램", "roji", CallPrograms.programIdFor(pkg, label))
        }
    }

    @Test
    fun `콜마너 1,2,3 과 분할을 모두 콜마너로 잡는다`() {
        listOf(
            "com.callmanerdriver2sharp1" to "콜마너1",
            "com.callmanerdriver2sharp2" to "콜마너 2",
            "com.callmanerdriver2sharp3" to "콜마너3",
            "com.cmnp.dual" to "콜마너분할"
        ).forEach { (pkg, label) ->
            assertTrue("$label 은 콜 앱이어야 해요", CallPrograms.looksLikeCallApp(pkg, label))
            assertEquals("$label 프로그램", "colmaner", CallPrograms.programIdFor(pkg, label))
        }
    }

    @Test
    fun `카카오T 대리, 티맵 대리, 아이콘을 모두 잡는다`() {
        assertTrue(CallPrograms.looksLikeCallApp("com.kakao.wheel.driver", "카카오T 대리 기사용"))
        assertEquals("kakao", CallPrograms.programIdFor("com.kakao.wheel.driver", "카카오T 대리 기사용"))
        assertTrue(CallPrograms.looksLikeCallApp("com.tmapmobility.drive.driver", "티맵 대리"))
        assertEquals("tmap", CallPrograms.programIdFor("com.tmapmobility.drive.driver", "티맵 대리"))
        // `아이콘` 은 이름에 대리·기사가 없어도 프로그램 이름만으로 잡는다 (v1.0.44)
        assertTrue(CallPrograms.looksLikeCallApp("com.icondriver.app", "아이콘"))
        assertEquals("icon", CallPrograms.programIdFor("com.icondriver.app", "아이콘"))
    }

    // ============================================================ v1.0.45
    // 사용자: `"핸들은 그럼 앱 감지에서 빼자ㅎ"` — FLAG_SECURE 로 콜 목록 글자를 안 내준다

    @Test
    fun `핸들포유는 콜 감지에서 빼되 스티커와 수수료 계산에는 남는다`() {
        // 콜 화면 자동 감지 대상은 아니다
        assertFalse(CallPrograms.looksLikeCallApp("com.handle4u.driver", "핸들포유 기사용"))
        assertFalse(CallPrograms.looksLikeCallApp("com.handleforyou.driver", "기사님 핸들포유"))
        assertTrue(CallPrograms.isNoCaptureApp("com.handle4u.driver", "핸들포유 기사용"))
        // 프로그램 이름(수수료 계산)은 그대로 `handle`
        assertEquals("handle", CallPrograms.programIdFor("com.handle4u.driver", "핸들포유 기사용"))
        // 스티커로는 계속 쓸 수 있다
        assertTrue(CallPrograms.isStickerOnlyApp("com.handle4u.driver", "핸들포유 기사용"))
    }

    @Test
    fun `로지 D1·D2·D3 와 콜마너분할 패키지를 기본 목록에 넣었다`() {
        assertEquals("로지D1", CallPrograms.labelFor("com.logisoft.Logi4"))
        assertEquals("로지D2", CallPrograms.labelFor("com.logisoft.Logi5"))
        assertEquals("로지D3", CallPrograms.labelFor("com.logisoft.Logi6"))
        assertEquals("콜마너분할", CallPrograms.labelFor("com.jway.partition"))
        assertEquals("콜마너2", CallPrograms.labelFor("com.callmanerdriver2sharp2"))
        assertTrue(CallPrograms.looksLikeCallApp("com.jway.partition", "콜마너분할"))
    }

    @Test
    fun `일반 내비와 지도는 브랜드가 같아도 콜 앱으로 잡지 않는다`() {
        // 패키지가 알려진 내비 앱
        assertFalse(CallPrograms.looksLikeCallApp("com.locnall.KimGiSa", "카카오내비"))
        assertFalse(CallPrograms.looksLikeCallApp("com.skt.tmap.ku", "T map"))
        assertFalse(CallPrograms.looksLikeCallApp("com.nhn.android.nmap", "네이버지도"))
        assertFalse(CallPrograms.looksLikeCallApp("com.google.android.apps.maps", "지도"))
        // 패키지를 모르는 내비 앱도 이름(내비·지도·맵)으로 거른다
        assertFalse(CallPrograms.looksLikeCallApp("com.unknown.navi", "카카오내비"))
        assertFalse(CallPrograms.looksLikeCallApp("com.unknown.tmap", "티맵"))
        assertFalse(CallPrograms.looksLikeCallApp("com.unknown.map", "네이버 지도"))
        // 대리 앱은 그대로 살아 있다
        assertTrue(CallPrograms.looksLikeCallApp("com.tmapmobility.drive.driver", "TMAP 대리 기사님"))
        assertTrue(CallPrograms.looksLikeCallApp("com.kakao.wheel.driver", "카카오T 대리"))
    }

    @Test
    fun `브라우저와 메신저는 콜 앱으로 잡지 않는다`() {
        listOf(
            "com.android.chrome" to "Chrome",
            "com.sec.android.app.sbrowser" to "Samsung Internet",
            "com.naver.whale" to "Naver Whale",
            "org.mozilla.firefox" to "Firefox",
            "com.kakao.talk" to "카카오톡",
            "org.telegram.messenger" to "Telegram",
            "com.whatsapp" to "WhatsApp",
            "com.instagram.android" to "Instagram"
        ).forEach { (pkg, label) ->
            assertFalse("$label 은 콜 앱이 아니에요", CallPrograms.looksLikeCallApp(pkg, label))
        }
        // 카카오 브랜드라도 브라우저·메신저·일반 앱이면 `대리·기사` 낱말이 없어 걸리지 않는다
        assertFalse(CallPrograms.looksLikeCallApp("com.kakao.taxi", "카카오 T"))
        assertFalse(CallPrograms.looksLikeCallApp("com.kakao.story", "카카오스토리"))
        // 로지텍 같은 일반 브랜드는 `로지` 가 들어가도 콜 앱이 아니다
        assertFalse(CallPrograms.looksLikeCallApp("com.logitech.gaming", "로지텍 G HUB"))
    }

    // ============================================================ v1.0.56
    // 사용자(2026-12-04 06:59): `"우리가가지고있는종류다넣자"` · `"감지목록에넣어줘"`
    //  — 대구사랑·대구시민·대구세종·트리콜·수퍼드라이버·오픈마일·별대리 7종을 자동 감지에 넣는다

    @Test
    fun `v1_0_56 - 지역 대리 앱 7종을 앱 이름으로 알아본다`() {
        listOf(
            "대구사랑" to "daegusarang",
            "대구사랑 대리운전" to "daegusarang",
            "대구사랑 기사앱" to "daegusarang",
            "대구시민" to "daegucitizen",
            "대구시민 대리운전" to "daegucitizen",
            "대구시민 기사용앱" to "daegucitizen",
            "대구세종" to "daegusejong",
            "대구세종 대리운전" to "daegusejong",
            "트리콜" to "trincall",
            "트리콜 대리운전" to "trincall",
            "트리콜 드라이버" to "trincall",
            "수퍼드라이버" to "superdrive",
            "슈퍼드라이버" to "superdrive",
            "오픈마일" to "openmile",
            "오픈마일 탁송기사" to "openmile",
            "별대리" to "byuldaeri",
            "별대리 대리운전" to "byuldaeri"
        ).forEach { (label, id) ->
            assertTrue("$label 은 콜 앱이어야 해요", CallPrograms.looksLikeCallApp("com.unknown.regional", label))
            assertEquals("$label 프로그램", id, CallPrograms.programIdFor("com.unknown.regional", label))
        }
    }

    @Test
    fun `v1_0_56 - 지역 대리 앱을 패키지 이름으로도 알아본다`() {
        // 플레이스토어에서 확인한 실제 패키지 (2026-12-04)
        listOf(
            "ddriver.qtec.com.dsarang" to "대구사랑 기사앱",
            "ddriver.qtec.com.ddiver" to "대구시민 기사용앱",
            "com.qtech.activity" to "대구시민대리운전(기사앱)",
            "com.threecall.tmobile" to "트리콜 드라이버",
            "net.roads.roadwork" to "오픈마일 탁송기사",
            "com.ywmobile.app.byuldaeri" to "대리운전 별대리"
        ).forEach { (pkg, label) ->
            assertTrue("$pkg 은 콜 앱이어야 해요", CallPrograms.looksLikeCallApp(pkg, label))
        }
        // 사내 APK·지역판은 패키지가 달라도 이름으로 잡는다
        assertEquals("daegusarang", CallPrograms.programIdFor("com.daegusarang.driver", null))
        assertEquals("trincall", CallPrograms.programIdFor("com.tricall.driver", null))
        assertEquals("openmile", CallPrograms.programIdFor("net.roads.roadwork", null))
        assertEquals("byuldaeri", CallPrograms.programIdFor("com.ywmobile.app.byuldaeri", null))
        assertEquals("daegucitizen", CallPrograms.programIdFor("ddriver.qtec.com.ddiver", null))
        // 스토어에서 확인한 이름도 그대로 보여 준다
        assertEquals("대구사랑 기사앱", CallPrograms.labelFor("ddriver.qtec.com.dsarang"))
        assertEquals("트리콜 드라이버", CallPrograms.labelFor("com.threecall.tmobile"))
    }

    @Test
    fun `v1_0_56 - 지역 앱 이름이 들어간 일반 앱은 콜 앱이 아니다`() {
        // `superdriver` 패키지를 쓰는 게임 — 이름이 게임이면 콜 앱으로 잡지 않는다
        assertFalse(CallPrograms.looksLikeCallApp("com.driver.superdriver", "GTB 6"))
        // 일반 내비는 그대로 걸러진다
        assertFalse(CallPrograms.looksLikeCallApp("com.unknown.navi", "대구 지도"))
        assertFalse(CallPrograms.looksLikeCallApp("com.sec.android.app.launcher", "대구사랑"))
    }

    // ============================================================ v1.0.57
    // 2026-12-05 실기기 캡처 — 대구세종 앱의 화면 머리글은 `세종연합`, 아래 브랜드 줄은 `SEJONG`

    @Test
    fun `v1_0_57 - 세종연합 이름과 화면 머리글로 대구세종을 알아본다`() {
        listOf("세종연합", "세종연합 대리운전", "함께하는 세종연합", "SEJONG 대리").forEach { label ->
            assertTrue("$label 은 콜 앱이어야 해요", CallPrograms.looksLikeCallApp("com.unknown.regional", label))
            assertEquals("$label 프로그램", "daegusejong", CallPrograms.programIdFor("com.unknown.regional", label))
        }
        // 패키지에 `sejong` 이 들어 있으면 알아본다
        assertEquals("daegusejong", CallPrograms.programIdFor("com.sejong.driver", null))
        // 앱 이름으로 프로그램을 못 정해도 화면 머리글이 `세종연합` 이면 대구세종
        assertEquals(
            "daegusejong",
            CallPrograms.programIdForScreen(listOf("세종연합 V.120 코인: 115,720원(1H)", "배 차 요 청"))
        )
        assertEquals(
            "daegusejong",
            CallPrograms.programIdForScreen(listOf("고객에게전화(볼륨업)", "SEJONG"))
        )
        // 다른 앱 화면의 `세종`(지명)만으로는 잡지 않는다
        assertNull(CallPrograms.programIdForScreen(listOf("세종시청 → 정부세종청사", "요금 20,000원")))
        assertNull(CallPrograms.programIdForScreen(listOf("카카오T 대리", "정자동 → 역삼역")))
    }

    @Test
    fun `v1_0_57 - 세종 지도 앱은 콜 앱이 아니다`() {
        assertFalse(CallPrograms.looksLikeCallApp("com.unknown.map", "세종 지도"))
        assertFalse(CallPrograms.looksLikeCallApp("com.sec.android.app.launcher", "세종연합"))
    }
}
