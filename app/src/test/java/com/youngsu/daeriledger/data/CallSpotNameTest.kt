package com.youngsu.daeriledger.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 공용 콜밭 서버로 보내는 출발지 — **장부 카드는 짧게, 서버는 상세하게** (v1.0.54).
 *
 * 실기기 2026-12-03 23:15: `shortArea` 로 `정자동` 까지만 줄여 보내는 바람에 건물·상호가 있는 콜도
 * `lvl=dong`(500m 동네 핫스팟)에만 쌓였다. 이제 앞 기호·태그만 뗀 상세 이름을 보내
 * `정자동 힐튼호텔서울판교` 는 `pin`(50m 정밀 핀), `백현동` 은 `dong` 이 된다.
 */
class CallSpotNameTest {

    @Test
    fun `서버로는 앞 기호와 결제 태그만 떼고 상세 출발지를 보낸다`() {
        // 실기기 제보 그대로
        assertEquals("화성월문리산장어전복한우", CallSpotName.detailed("♥법/화성월문리산장어전복한우"))
        assertEquals("분당백현.판교알파리움205동", CallSpotName.detailed("법]분당백현.판교알파리움205동"))
        assertEquals("만세구 향남읍 행정리", CallSpotName.detailed("ⓥ\\만세구 향남읍 행정리"))
        assertEquals("분당정자", CallSpotName.detailed("●카드]정장)분당정자"))
        // 건물·상호는 절대 줄이지 않는다 — 정밀 핀의 근거다
        assertEquals("정자동 힐튼호텔서울판교", CallSpotName.detailed("정자동 힐튼호텔서울판교"))
        assertEquals("경기 용인 수지구 풍덕천동", CallSpotName.detailed("경기 용인 수지구 풍덕천동 ..."))
        // 앞의 요금·표 기호와 뜻 없는 숫자 머리만 뗀다
        assertEquals("이의동 1379", CallSpotName.detailed("24ⓚ■\\이의동 1379"))
        assertNull(CallSpotName.detailed("   "))
        assertNull(CallSpotName.detailed(null))
    }

    @Test
    fun `건물·상호가 남아 있으면 pin, 동 이름만이면 dong`() {
        assertEquals("pin", CallSpotName.levelOf(CallSpotName.detailed("정자동 힐튼호텔서울판교")!!))
        assertEquals("pin", CallSpotName.levelOf(CallSpotName.detailed("♥법/화성월문리산장어전복한우")!!))
        assertEquals("dong", CallSpotName.levelOf(CallSpotName.detailed("백현동")!!))
        assertEquals("dong", CallSpotName.levelOf(CallSpotName.detailed("분당동")!!))
        assertEquals("dong", CallSpotName.levelOf(CallSpotName.detailed("경기도 성남시 분당구 정자동")!!))
        // `경기` 같은 시도 약칭이 앞에 붙어도 동 이름만이면 동네 핫스팟이다 (v1.0.54)
        assertEquals("dong", CallSpotName.levelOf(CallSpotName.detailed("경기 성남시 분당구 정자동")!!))
        assertEquals("dong", CallSpotName.levelOf(CallSpotName.detailed("서울 강남구 청담동")!!))
        // 앞 기호·태그를 떼지 않았다면 동 이름만인데도 지점으로 올라갔을 글자들
        assertEquals("dong", CallSpotName.levelOf(CallSpotName.detailed("●카드]정장)정자동")!!))
    }

    @Test
    fun `장부 카드에 보이는 이름은 예전처럼 짧다`() {
        // 서버 이름과 표시 이름은 다르다 — 장부·카드는 동 이름만
        assertEquals("정자동", PlaceNormalizer.shortArea("정자동 힐튼호텔서울판교"))
        assertEquals("화성월문리산장어전복한우", PlaceNormalizer.shortArea("♥법/화성월문리산장어전복한우"))
        assertTrue(CallSpotName.detailed("정자동 힐튼호텔서울판교")!!.length > "정자동".length)
    }
}
