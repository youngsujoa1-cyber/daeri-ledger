package com.youngsu.daeriledger.data

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 내장 법정동 좌표표 (`res/raw/towns.tsv`, dongnae-kr 2026.11.2, MIT) — v1.1.53.
 *
 * 하루 운행 리포트가 기기 `Geocoder` 앞에서 쓰는 표다. 5,070행이 그대로 읽히는지, 이름·전체 키·`~가`
 * 접두 그룹 조회와 시·군·구 단서 견주기가 의도대로 동작하는지 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TownCoordsTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun `내장 법정동 좌표표는 5,070행을 읽는다`() {
        val all = TownCoords.all(context)
        assertEquals("towns.tsv 는 법정동·읍·면 5,070행이다", 5070, all.size)
        // 경기도 광주시 고산동 (37.37344 / 127.22186) — 의정부시 고산동과 별개 행으로 공존한다
        val gosan = all.filter { it.town == "고산동" }
        assertEquals(2, gosan.size)
        val gwangju = gosan.single { it.sgg == "광주시" }
        assertEquals("경기", gwangju.sido)
        assertEquals(37.37344, gwangju.lat, 0.00001)
        assertEquals(127.22186, gwangju.lng, 0.00001)
        val uijeongbu = gosan.single { it.sgg == "의정부시" }
        assertEquals(37.73049, uijeongbu.lat, 0.00001)
    }

    @Test
    fun `이름·전체 키·~가 접두 그룹으로 찾는다`() {
        val index = TownCoords.index(context)
        // byTown — 같은 이름 여러 행
        assertEquals(2, index.find("고산동").size)
        // byKey — 시·도·시·군·구·동을 붙여 쓴 전체 이름
        val keyed = index.exact("경기광주시고산동")
        assertNotNull("경기광주시고산동 키로 찾아야 한다", keyed)
        assertEquals("광주시", keyed!!.sgg)
        assertEquals(37.37344, keyed.lat, 0.00001)
        // ~가 접두 그룹 — `성수동` → 성수동1가/성수동2가
        val seongsu = index.find("성수동")
        assertEquals(listOf("성수동1가", "성수동2가"), seongsu.map { it.town })
        assertTrue(seongsu.all { it.sido == "서울" && it.sgg == "성동구" })
        // 표에 없는 이름은 빈 목록
        assertTrue(index.find("없는동테스트").isEmpty())
    }

    @Test
    fun `시·도·시·군·구 단서는 그 행의 자리에만 맞는다`() {
        val index = TownCoords.index(context)
        val gwangjuGosan = index.find("고산동").single { it.sgg == "광주시" }
        val uijeongbuGosan = index.find("고산동").single { it.sgg == "의정부시" }
        // 붙여 쓴 단서 `광주` 는 경기 광주시에만 맞는다 — 의정부시 고산동에는 맞지 않는다
        assertTrue(TownCoords.matchesHint(gwangjuGosan, "광주"))
        assertTrue(TownCoords.matchesHint(gwangjuGosan, "광주시"))
        assertTrue(TownCoords.matchesHint(gwangjuGosan, "경기도"))
        assertFalse(TownCoords.matchesHint(uijeongbuGosan, "광주"))
        assertFalse(TownCoords.matchesHint(uijeongbuGosan, "광주시"))
        assertTrue(TownCoords.matchesHint(uijeongbuGosan, "경기"))
        assertTrue(TownCoords.matchesHint(uijeongbuGosan, "의정부시"))
        // 두 글자 구 이름(`중구`)은 뿌리를 한 글자로 줄이지 않는다 — `무교동` 은 서울 중구
        val mugyo = index.find("무교동").single { it.sido == "서울" && it.sgg == "중구" }
        assertTrue(TownCoords.matchesHint(mugyo, "중구"))
        assertTrue(TownCoords.matchesHint(mugyo, "서울"))
        assertFalse(TownCoords.matchesHint(mugyo, "종로구"))
        assertFalse(TownCoords.matchesHint(mugyo, "부산"))
    }
}
