package com.youngsu.daeriledger.ui.widget

import android.view.View
import com.youngsu.daeriledger.data.PaymentType
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.ServiceType
import com.youngsu.daeriledger.databinding.ItemRideBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * 오늘 운행 카드의 `출발 → 도착` 한 줄 (v1.0.54).
 *
 * 실기기 2026-12-03 23:15 (`50544`): 출발지가 길면 한 줄이 `법/화성월문리산장어전복한우...` 로 잘려
 * 도착지(`수지성복자이2차`)가 아예 보이지 않았다. 이제 지명은 **칸마다 따로** 그려
 *  - 두 곳 다 짧으면 예전처럼 나란히 붙고,
 *  - 한 줄 폭이 모자라면 **짧은 도착지는 끝까지 보이고 긴 출발지만 줄어든다**.
 *
 * Robolectric 은 실제 글자 폭을 재지 못하므로(네이티브 런타임 없음), 폭이 모자라는 상황은
 * 줄의 자연 폭보다 좁게 다시 재어 만든다 — 그때 어느 칸이 줄어드는지가 이 테스트의 핵심이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
class RouteRowUiTest {

    private fun activity() = Robolectric.buildActivity(
        com.youngsu.daeriledger.ui.MainActivity::class.java
    ).create().get()

    private fun ride(
        from: String,
        to: String,
        via: String = "",
        id: Long = 1L,
        gross: Int = 45_000
    ) = Ride(
        id = id,
        businessDay = LocalDate.of(2026, 12, 3),
        timeMillis = 1_000L,
        platformId = "kakao",
        service = ServiceType.DAERI,
        payment = PaymentType.CARD,
        gross = gross,
        feePercent = 20.0,
        feeAmount = gross / 5,
        tip = 0,
        insuranceAmount = 0,
        fromPlace = from,
        viaPlace = via,
        toPlace = to
    )

    /** 카드를 화면 폭(393dp)으로 재고 그린다 — RecyclerView 안에서와 같은 조건 */
    private fun bind(binding: ItemRideBinding, ride: Ride) {
        RideCardBinder.bind(binding, ride) {}
        val card = binding.root
        card.measure(
            View.MeasureSpec.makeMeasureSpec(393 * 3, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        card.layout(0, 0, card.measuredWidth, card.measuredHeight)
    }

    private fun naturalWidth(tv: android.widget.TextView): Int {
        tv.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        return tv.measuredWidth
    }

    @Test
    fun `긴 출발지여도 도착지가 끝까지 보인다`() {
        val binding = ItemRideBinding.inflate(activity().layoutInflater)
        bind(binding, ride("♥법/화성월문리산장어전복한우", "수지성복자이2차"))

        val row = binding.routeRow
        val places = row.placeViews()
        assertEquals("출발·도착 두 칸이어야 해요", 2, places.size)
        // 앞 기호·`법/` 태그는 떼고 지명만 보인다
        assertEquals("화성월문리산장어전복한우", places[0].text.toString())
        assertEquals("수지성복자이2차", places[1].text.toString())
        // 카드 폭 안에서 두 칸이 모두 자리를 잡고 도착지가 밖으로 밀리지 않는다
        assertTrue("도착지 칸이 사라졌어요", places[1].measuredWidth > 0)
        assertTrue("도착지가 카드 밖으로 밀렸어요", places[1].right <= binding.root.measuredWidth)

        // 이제 한 줄 폭을 **모자라게** 주고 다시 잰다 — 실기기에서 출발지가 길어 생긴 상황
        val naturalFrom = naturalWidth(places[0])
        val naturalTo = naturalWidth(places[1])
        row.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val full = row.measuredWidth
        row.measure(
            View.MeasureSpec.makeMeasureSpec(full - 4, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        assertEquals("도착지는 말줄임되면 안 돼요", naturalTo, places[1].measuredWidth)
        assertTrue(
            "출발지가 줄어야 해요 shown=${places[0].measuredWidth} natural=$naturalFrom",
            places[0].measuredWidth < naturalFrom
        )
        assertTrue("도착지가 줄 폭 안에 남아야 해요", places[1].right <= full)
    }

    @Test
    fun `두 지명이 짧으면 나란히 붙는다`() {
        val binding = ItemRideBinding.inflate(activity().layoutInflater)
        bind(binding, ride("정자동", "역삼역", id = 2L, gross = 20_000))

        val row = binding.routeRow
        val places = row.placeViews()
        val arrows = row.arrowViews()
        assertEquals("정자동 → 역삼역", row.routeLabel())
        assertEquals(1, arrows.size)
        assertEquals("짧은 출발지는 그대로 보여야 해요", naturalWidth(places[0]), places[0].measuredWidth)
        assertEquals("짧은 도착지는 그대로 보여야 해요", naturalWidth(places[1]), places[1].measuredWidth)
        assertTrue("화살표가 출발지 뒤에 있어야 해요", arrows[0].left >= places[0].right)
        assertTrue("화살표가 도착지 앞에 있어야 해요", arrows[0].right <= places[1].left)
    }

    @Test
    fun `경유지가 있으면 세 칸으로 그린다`() {
        val binding = ItemRideBinding.inflate(activity().layoutInflater)
        bind(binding, ride("정자동", "역삼역", via = "판교역", id = 3L, gross = 30_000))

        assertEquals("정자동 → 판교역 → 역삼역", binding.routeRow.routeLabel())
        assertEquals(3, binding.routeRow.placeViews().size)
        assertEquals(2, binding.routeRow.arrowViews().size)
    }

    @Test
    fun `경로가 없으면 플랫폼 이름을 보여 준다`() {
        val binding = ItemRideBinding.inflate(activity().layoutInflater)
        bind(binding, ride("", "", id = 4L, gross = 15_000))

        assertEquals("카카오T", binding.routeRow.routeLabel())
        assertEquals(View.GONE, binding.platformText.visibility)
    }

    @Test
    fun `둘 다 긴 주소여도 양쪽 지명이 함께 보인다`() {
        val binding = ItemRideBinding.inflate(activity().layoutInflater)
        bind(binding, ride("경기 용인 수지구 풍덕천동 미가훠궈양", "수지성복자이2차아파트정문", id = 5L))

        val places = binding.routeRow.placeViews()
        assertEquals(2, places.size)
        assertTrue("출발지 칸이 사라졌어요", places[0].measuredWidth > 0)
        assertTrue("도착지 칸이 사라졌어요", places[1].measuredWidth > 0)
        assertTrue("도착지가 카드 밖으로 밀렸어요", places[1].right <= binding.root.measuredWidth)
    }
}
