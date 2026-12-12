package com.youngsu.daeriledger.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 미니 아이콘 자리 계산 — 화면 밖으로 나가지 않고 가장자리에 붙는지 */
class EdgeSnapTest {

    private val screenW = 1080
    private val screenH = 2340
    private val icon = 120 // 40dp @ 3x

    @Test
    fun `왼쪽에 있으면 왼쪽 가장자리에 붙는다`() {
        val (x, _) = EdgeSnap.snap(x = 200, y = 900, iconSize = icon, screenWidth = screenW, screenHeight = screenH, margin = 24)
        assertEquals(24, x)
    }

    @Test
    fun `오른쪽에 있으면 오른쪽 가장자리에 붙는다`() {
        val (x, _) = EdgeSnap.snap(x = 700, y = 900, iconSize = icon, screenWidth = screenW, screenHeight = screenH, margin = 24)
        assertEquals(screenW - icon - 24, x)
    }

    @Test
    fun `화면 아래로 넘치면 위로 당긴다`() {
        val (_, y) = EdgeSnap.snap(
            x = 0, y = 4000, iconSize = icon,
            screenWidth = screenW, screenHeight = screenH, margin = 24, navigationInset = 90
        )
        assertEquals(screenH - icon - 24 - 90, y)
    }

    @Test
    fun `상태 표시줄 위로 올라가지 않는다`() {
        val (_, y) = EdgeSnap.snap(
            x = 0, y = -50, iconSize = icon,
            screenWidth = screenW, screenHeight = screenH, margin = 24, statusBarInset = 72
        )
        assertEquals(96, y)
    }

    @Test
    fun `화면이 줄어들면(refit) 안으로 다시 앉힌다`() {
        val (x, y) = EdgeSnap.refit(
            x = 1000, y = 2300, iconSize = icon,
            screenWidth = 720, screenHeight = 1280, margin = 16
        )
        assertEquals(720 - icon - 16, x)
        assertEquals(1280 - icon - 16, y)
    }

    @Test
    fun `오른쪽에 붙은 아이콘의 팝업은 왼쪽으로 펼친다`() {
        assertTrue(EdgeSnap.isOnRight(x = 900, iconSize = icon, screenWidth = screenW))
        assertFalse(EdgeSnap.isOnRight(x = 24, iconSize = icon, screenWidth = screenW))
        val (x, _) = EdgeSnap.popupPosition(
            iconX = 936, iconY = 900, iconSize = icon, popupWidth = 700, popupHeight = 600,
            screenWidth = screenW, screenHeight = screenH, margin = 24
        )
        assertTrue(x < 936)
        assertTrue(x >= 24)
    }

    @Test
    fun `팝업도 화면 밖으로 나가지 않는다`() {
        val (x, y) = EdgeSnap.popupPosition(
            iconX = 24, iconY = 20, iconSize = icon, popupWidth = 700, popupHeight = 600,
            screenWidth = screenW, screenHeight = screenH, margin = 24
        )
        assertEquals(24 + icon + 24, x)
        assertTrue(y >= 24)
    }

    // ---------------------------------------------- v1.0.35 낱개 스티커 배치

    @Test
    fun `낱개 스티커는 가장자리로 튀지 않고 끌어다 둔 자리에 머문다`() {
        val (x, y) = EdgeSnap.clamp(
            x = 480, y = 700, iconSize = icon,
            screenWidth = screenW, screenHeight = screenH, margin = 24
        )
        // 예전 snap() 은 가까운 가장자리로 붙였지만, 이제 손이 둔 자리 그대로
        assertEquals(480, x)
        assertEquals(700, y)
    }

    @Test
    fun `낱개 스티커도 화면 밖으로는 나가지 않는다`() {
        val (left, top) = EdgeSnap.clamp(
            x = -300, y = -300, iconSize = icon,
            screenWidth = screenW, screenHeight = screenH, margin = 24
        )
        assertEquals(24, left)
        assertEquals(24, top)

        val (right, bottom) = EdgeSnap.clamp(
            x = 5000, y = 9000, iconSize = icon,
            screenWidth = screenW, screenHeight = screenH, margin = 24
        )
        assertEquals(screenW - icon - 24, right)
        assertEquals(screenH - icon - 24, bottom)
    }

    @Test
    fun `처음 켜면 오른쪽 가장자리에 겹치지 않게 차례로 놓인다`() {
        val step = 156 // 52dp @ 3x
        val taken = ArrayList<IntArray>()
        val pro = EdgeSnap.landingSlot(
            occupied = taken, iconSize = icon, screenWidth = screenW, screenHeight = screenH,
            startY = 900, step = step, margin = 24
        )
        taken.add(intArrayOf(pro.first, pro.second, icon, icon))
        assertEquals(screenW - icon - 24, pro.first)

        val slots = (1..5).map { index ->
            val slot = EdgeSnap.landingSlot(
                occupied = taken, iconSize = icon, screenWidth = screenW, screenHeight = screenH,
                startY = pro.second + step * index, step = step, margin = 24
            )
            taken.add(intArrayOf(slot.first, slot.second, icon, icon))
            slot
        }
        // 모두 화면 안에 있고 오른쪽에 붙어 있으며, 서로 겹치지 않는다
        for (slot in slots) {
            assertTrue("x=${slot.first} 가 화면 밖이에요", slot.first in 24..(screenW - icon - 24))
            assertTrue("y=${slot.second} 가 화면 밖이에요", slot.second in 24..(screenH - icon - 24))
        }
        val all = taken.toList()
        for (i in all.indices) for (j in i + 1 until all.size) {
            val a = all[i]
            val b = all[j]
            val overlap = a[0] < b[0] + b[2] && a[0] + a[2] > b[0] &&
                a[1] < b[1] + b[3] && a[1] + a[3] > b[1]
            assertFalse("${i}번과 ${j}번 스티커가 겹쳐요", overlap)
        }
    }

    @Test
    fun `바닥까지 차면 다른 열로 비켜서 겹치지 않게 놓는다`() {
        val step = 156
        val taken = ArrayList<IntArray>()
        // 화면 전체를 오른쪽 열부터 촘촘히 채운다
        for (col in 0 until 4) {
            var y = 24
            while (y <= screenH - icon - 24) {
                taken.add(intArrayOf(screenW - icon - 24 - col * (icon + 36), y, icon, icon))
                y += step
            }
        }
        val (x, slotY) = EdgeSnap.landingSlot(
            occupied = taken, iconSize = icon, screenWidth = screenW, screenHeight = screenH,
            startY = screenH - icon - 24, step = step, margin = 24
        )
        assertTrue(x in 24..(screenW - icon - 24))
        assertTrue(slotY in 24..(screenH - icon - 24))
    }

    // ------------------------------------- v1.0.37 회전·겹침·간격

    @Test
    fun `아이콘이 커져도 기본 배치 간격은 아이콘 + 여백 이상이다`() {
        // 68dp @ 3x = 204px — 예전 고정 52dp(156px) 간격보다 아이콘이 컸다
        val big = 204
        assertEquals(big + 30, EdgeSnap.landingStep(iconSize = big, spacing = 156, minGap = 30))
        // 작은 아이콘은 기존 52dp 간격 그대로
        assertEquals(156, EdgeSnap.landingStep(iconSize = 120, spacing = 156, minGap = 30))
    }

    @Test
    fun `68dp 아이콘을 여섯 개 놓아도 서로 붙지 않는다`() {
        val big = 204
        val step = EdgeSnap.landingStep(big, 156, 30)
        val taken = ArrayList<IntArray>()
        repeat(6) { index ->
            val slot = EdgeSnap.landingSlot(
                occupied = taken, iconSize = big, screenWidth = screenW, screenHeight = screenH,
                startY = 600 + index * step, step = step, margin = 24, minGap = 30
            )
            taken.add(intArrayOf(slot.first, slot.second, big, big))
        }
        for (i in taken.indices) for (j in i + 1 until taken.size) {
            val a = taken[i]
            val b = taken[j]
            val apart = a[1] + a[3] + 30 <= b[1] || b[1] + b[3] + 30 <= a[1] ||
                a[0] + a[2] + 30 <= b[0] || b[0] + b[2] + 30 <= a[0]
            assertTrue("${i}번과 ${j}번이 너무 붙어 있어요", apart)
        }
    }

    @Test
    fun `회전으로 한 자리에 몰린 스티커는 떨어져 화면 안에 남는다`() {
        // 세로에서 아래쪽에 있던 자리가 가로 화면(높이 1080)에 당겨지며 한 점에 몰린 상황
        val step = EdgeSnap.landingStep(icon, 156, 30)
        val crushed = List(5) { 936 to 900 }
        val settled = EdgeSnap.separate(crushed, icon, 2340, 1080, step, margin = 24)

        assertEquals("스티커 수는 그대로", 5, settled.size)
        for ((x, y) in settled) {
            assertTrue("x=$x 가 화면 밖", x in 24..(2340 - icon - 24))
            assertTrue("y=$y 가 화면 밖", y in 24..(1080 - icon - 24))
        }
        for (i in settled.indices) for (j in i + 1 until settled.size) {
            val a = settled[i]
            val b = settled[j]
            val overlap = a.first < b.first + icon && a.first + icon > b.first &&
                a.second < b.second + icon && a.second + icon > b.second
            assertFalse("$i 번과 $j 번이 겹쳐요", overlap)
        }
    }

    @Test
    fun `겹치지 않는 스티커는 회전 정리에서도 제자리에 남는다`() {
        val spots = listOf(936 to 300, 780 to 300, 624 to 300)
        assertEquals(spots, EdgeSnap.separate(spots, icon, screenW, screenH, 156, margin = 24))
    }

    @Test
    fun `화면 밖으로 나간 스티커도 회전 정리에서 안으로 들어온다`() {
        val (x, y) = EdgeSnap.separate(
            positions = listOf(3000 to 9000), iconSize = icon,
            screenWidth = 2340, screenHeight = 1080, step = 156, margin = 24
        ).single()
        assertEquals(2340 - icon - 24, x)
        assertEquals(1080 - icon - 24, y)
    }
}
