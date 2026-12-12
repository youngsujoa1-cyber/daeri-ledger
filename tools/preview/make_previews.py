"""대리장부 Pro 미리보기 PNG 생성 — 실제 화면 구성(색·문구·배치)을 그대로 옮겨 그린다.

- downloads/daeri-ledger-pro-calls.png : 떴던 콜 화면 (잡은 콜 / 떴던 콜 두 탭, 장부 등록)
- downloads/daeri-ledger-pro-auto.png  : 설정의 자동 콜카드 · 어플 스티커 구역
- downloads/daeri-ledger-pro-sticker.png: 콜 앱 화면 위의 어플 스티커 + 미니 팝업

색은 app/src/main/res/values-night/colors.xml(다크 팔레트)과 같다.
"""
from PIL import Image, ImageDraw, ImageFont

OUT = "/workspace/downloads"
FONT_R = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.otf"

S = 3  # 393x852dp -> 1179x2556px
W, H = 393 * S, 852 * S

BG = "#0F141B"
SURFACE = "#161D26"
SURFACE_ALT = "#1B2430"
SURFACE_HIGH = "#232E3B"
OUTLINE = "#2C3846"
TEXT = "#F2F6FA"
TEXT2 = "#9AA9BA"
TEXT3 = "#6B7A8B"
ACCENT = "#FFC24B"
ACCENT_DIM = "#4A3A12"
ON_ACCENT = "#241A00"
PROFIT = "#46D98A"
PROFIT_DIM = "#123525"
CHART = "#4C8DF0"
CHART_DIM = "#1C2C42"
CORAL = "#FF5A5A"
DIVIDER = "#222C38"

_font_cache = {}


def font(size_dp, bold=False):
    key = (size_dp, bold)
    if key not in _font_cache:
        _font_cache[key] = ImageFont.truetype(FONT_R, int(size_dp * S))
    return _font_cache[key]


def blend(fg, alpha, bg):
    """#RRGGBB + 알파(0~255) 를 배경색 위에 얹은 RGB — 반투명 창 색을 그대로 흉내 낸다"""
    fa = alpha / 255.0
    f = tuple(int(fg.lstrip("#")[i:i + 2], 16) for i in (0, 2, 4))
    b = tuple(int(bg.lstrip("#")[i:i + 2], 16) for i in (0, 2, 4))
    return tuple(int(round(f[i] * fa + b[i] * (1 - fa))) for i in range(3))


def px(v):
    return int(round(v * S))


def text(d, xy, s, size_dp=13, color=TEXT, bold=False, anchor="la"):
    d.text(
        (px(xy[0]), px(xy[1])),
        s,
        font=font(size_dp, bold),
        fill=color,
        anchor=anchor,
        stroke_width=1 if bold else 0,
        stroke_fill=color,
    )


def rrect(d, box, radius, fill=None, outline=None, width=1):
    d.rounded_rectangle(
        [px(box[0]), px(box[1]), px(box[2]), px(box[3])],
        radius=px(radius),
        fill=fill,
        outline=outline,
        width=px(width) if outline else 0,
    )


def switch(d, x, y, on, w=42, h=23):
    track = ACCENT if on else SURFACE_HIGH
    rrect(d, (x, y, x + w, y + h), h / 2, fill=track, outline=None)
    cx = x + w - h / 2 if on else x + h / 2
    d.ellipse(
        [px(cx - 9), px(y + h / 2 - 9), px(cx + 9), px(y + h / 2 + 9)],
        fill="#FFFFFF" if on else "#7D8B9B",
    )


def pill(d, x, y, label, fg, bg, size_dp=10.5, padx=8, pady=4, bold=True):
    w = d.textlength(label, font=font(size_dp, bold)) / S + padx * 2
    h = size_dp * 1.9 + pady
    rrect(d, (x, y, x + w, y + h), h / 2, fill=bg)
    text(d, (x + w / 2, y + h / 2), label, size_dp, fg, bold, anchor="mm")
    return w


def card(d, top, height):
    rrect(d, (18, top, 375, top + height), 18, fill=SURFACE_ALT, outline=OUTLINE, width=1)


def status_bar(d, clock="4:47"):
    text(d, (18, 14), clock, 12, TEXT, True)
    # 배터리 (이모지 대신 직접 그린다)
    bx, by = W / S - 40, 17
    rrect(d, (bx, by, bx + 22, by + 11), 3, fill=None, outline=TEXT2, width=1)
    rrect(d, (bx + 2, by + 2, bx + 16, by + 9), 1.5, fill=TEXT2)
    rrect(d, (bx + 23, by + 3.5, bx + 25, by + 7.5), 1, fill=TEXT2)
    text(d, (bx - 6, by + 6), "87", 9.5, TEXT2, anchor="rm")


def app_icon(d, cx, cy, size, color, letter):
    """앱 아이콘 자리 — 실제 아이콘 대신 앱 색과 첫 글자로 표시"""
    rrect(d, (cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2), size * 0.28, fill=color)
    text(d, (cx, cy + size * 0.02), letter, size * 0.52, "#FFFFFF", True, anchor="mm")


def sticker_bubble(d, cx, cy, size, badge=None):
    """대리장부 Pro 스티커 (반투명 다크 + 금색 테두리 + 핸들 글리프)"""
    rrect(d, (cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2), size / 2,
          fill=blend("#1C232E", 230, "#0B0F14"), outline=blend("#FFC24B", 140, "#0B0F14"), width=1)
    r = size * 0.26
    d.ellipse([px(cx - r), px(cy - r), px(cx + r), px(cy + r)], outline=ACCENT, width=px(1.1))
    d.ellipse([px(cx - r * 0.35), px(cy - r * 0.35), px(cx + r * 0.35), px(cy + r * 0.35)], fill=ACCENT)
    if badge:
        bx, by = cx + size * 0.38, cy - size * 0.38
        d.ellipse([px(bx - 8), px(by - 8), px(bx + 8), px(by + 8)], fill=CORAL, outline=BG, width=px(1.2))
        text(d, (bx, by), str(badge), 8.5, "#FFFFFF", True, anchor="mm")


# ------------------------------------------------------------------ 1. 떴던 콜
def draw_calls():
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)
    status_bar(d)

    # 상단 바
    text(d, (30, 40), "‹", 26, TEXT2, False)
    text(d, (60, 44), "떴던 콜", 17, TEXT, True)
    text(d, (60, 70), "확인 후 등록 · 장부 등록을 눌러야 기록돼요", 10, TEXT3)
    text(d, (W / S - 18, 52), "전체 비우기", 11, TEXT2, True, anchor="ra")

    # 탭
    tab_y = 100
    text(d, (98, tab_y), "잡은 콜 2", 13, TEXT, True, anchor="ma")
    text(d, (294, tab_y), "떴던 콜 5", 13, TEXT3, True, anchor="ma")
    d.rectangle([px(58), px(tab_y + 22), px(138), px(tab_y + 25)], fill=ACCENT)
    d.rectangle([px(18), px(tab_y + 25), px(375), px(tab_y + 26)], fill=DIVIDER)

    # 검색
    rrect(d, (18, 140, 375, 176), 14, fill=SURFACE, outline=OUTLINE, width=1)
    d.ellipse([px(30), px(153), px(40), px(163)], outline=TEXT3, width=px(1.2))
    d.line([px(39), px(162), px(44), px(167)], fill=TEXT3, width=px(1.2))
    text(d, (50, 158), "출발지 · 도착지 · 프로그램 검색", 12.5, TEXT3, anchor="lm")

    # 기간 칩
    x = 18
    for label, on in (("오늘", True), ("3일", False), ("전체", False)):
        w = d.textlength(label, font=font(12.5, True)) / S + 26
        rrect(d, (x, 188, x + w, 224), 14, fill=ACCENT_DIM if on else SURFACE,
              outline=ACCENT if on else OUTLINE, width=1)
        text(d, (x + w / 2, 206), label, 12.5, ACCENT if on else TEXT2, True, anchor="mm")
        x += w + 8

    text(d, (20, 238), "장부에 넣을 콜 2건 · 등록 완료 0건", 11, TEXT2)

    # 카드 1 — 대기 (장부 등록)
    top = 262
    card(d, top, 104)
    text(d, (32, top + 14), "02:31", 11, TEXT2, True)
    pill(d, 70, top + 11, "배차", CHART, CHART_DIM)
    text(d, (W / S - 32, top + 20), "45,000원", 17, PROFIT, True, anchor="ra")
    text(d, (32, top + 38), "정자동 → 역삼역", 15, TEXT, True)
    text(d, (32, top + 68), "카카오T 대리 · 대리", 11, TEXT3)
    text(d, (W / S - 158, top + 68), "삭제", 11, TEXT3, anchor="ra")
    # 장부 등록 버튼
    rrect(d, (W / S - 132, top + 60, W / S - 28, top + 92), 14, fill=ACCENT_DIM)
    text(d, (W / S - 80, top + 76), "장부 등록", 12, ACCENT, True, anchor="mm")

    # 카드 2 — 운행 완료, 아직 등록 전
    top = 376
    card(d, top, 104)
    text(d, (32, top + 14), "03:12", 11, TEXT2, True)
    pill(d, 70, top + 11, "운행 완료", PROFIT, PROFIT_DIM)
    text(d, (W / S - 32, top + 20), "38,000원", 17, PROFIT, True, anchor="ra")
    text(d, (32, top + 38), "수내역 → 판교역", 15, TEXT, True)
    text(d, (32, top + 68), "로지분할 · 대리", 11, TEXT3)
    text(d, (W / S - 158, top + 68), "삭제", 11, TEXT3, anchor="ra")
    rrect(d, (W / S - 132, top + 60, W / S - 28, top + 92), 14, fill=ACCENT_DIM)
    text(d, (W / S - 80, top + 76), "장부 등록", 12, ACCENT, True, anchor="mm")

    # 카드 3 — 이미 등록됨
    top = 490
    card(d, top, 104)
    text(d, (32, top + 14), "22:48", 11, TEXT2, True)
    pill(d, 70, top + 11, "배차", CHART, CHART_DIM)
    pill(d, 108, top + 11, "자동 입력", PROFIT, PROFIT_DIM)
    text(d, (W / S - 32, top + 20), "52,000원", 17, PROFIT, True, anchor="ra")
    text(d, (32, top + 38), "정자동 → 강남역", 15, TEXT, True)
    text(d, (32, top + 68), "콜마너분할 · 대리", 11, TEXT3)
    text(d, (W / S - 158, top + 68), "삭제", 11, TEXT3, anchor="ra")
    rrect(d, (W / S - 138, top + 60, W / S - 28, top + 92), 14, fill=PROFIT_DIM)
    text(d, (W / S - 83, top + 76), "등록됨 ✓", 12, PROFIT, True, anchor="mm")

    # 확인 후 등록 안내 카드
    top = 620
    rrect(d, (18, top, 375, top + 96), 16, fill=SURFACE_ALT, outline=ACCENT, width=1)
    text(d, (32, top + 14), "확인 후 등록 (기본)", 12.5, ACCENT, True)
    text(d, (32, top + 36), "배차·운행 완료로 읽혀도 장부에 바로 넣지 않아요.", 10.5, TEXT2)
    text(d, (32, top + 52), "여기 쌓인 콜 중 실제로 운행한 콜만 `장부 등록` 을 누르고,", 10.5, TEXT2)
    text(d, (32, top + 68), "잡았다가 취소한 콜은 `삭제` 로 넘기면 장부에 섞이지 않아요.", 10.5, TEXT2)

    # 하단 내비 (오늘·달력·콜밭·통계·설정)
    d.rectangle([0, px(784), W, px(785)], fill=DIVIDER)
    labels = ("오늘", "달력", "콜밭", "통계", "설정")
    for i, label in enumerate(labels):
        cx = 39 + i * 79
        color = ACCENT if i == 0 else "#7D8B9B"
        d.ellipse([px(cx - 5), px(797), px(cx + 5), px(807)], fill=color)
        text(d, (cx, 814), label, 10, color, True, anchor="ma")

    img.save(f"{OUT}/daeri-ledger-pro-calls.png")
    print("saved calls")


# ------------------------------------------------------------- 2. 자동 콜카드 설정
def draw_auto_settings():
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)
    status_bar(d)

    text(d, (18, 36), "설정", 20, TEXT, True)

    def section(title, y):
        text(d, (20, y), title, 12, TEXT2, True)

    def note_line(txt, y):
        text(d, (20, y), txt, 10.2, TEXT3)

    def status_card(y, title, state, on, sub):
        """켜짐/꺼짐 배지만 있는 카드 — 스위치 없이 상태만 보여 준다"""
        rrect(d, (18, y, 375, y + 76), 16, fill=SURFACE_ALT, outline=OUTLINE, width=1)
        text(d, (32, y + 13), title, 14, TEXT, True)
        pill(d, 300, y + 10, state, PROFIT if on else TEXT3, PROFIT_DIM if on else SURFACE_HIGH)
        text(d, (32, y + 35), sub, 10.2, TEXT2)
        return y + 82

    def big_button(y, label, filled=False, height=50):
        rrect(d, (18, y, 375, y + height), 16, fill=ACCENT if filled else SURFACE_HIGH)
        text(d, (W / S / 2, y + height / 2), label, 15 if filled else 14,
             ON_ACCENT if filled else TEXT, True, anchor="mm")
        return y + height + 8

    def switch_row(y, title, sub, on):
        rrect(d, (18, y, 375, y + 50), 15, fill=SURFACE_ALT, outline=OUTLINE, width=1)
        text(d, (32, y + 9), title, 13.5, TEXT)
        text(d, (32, y + 28), sub, 10.2, TEXT2)
        switch(d, 318, y + 14, on)
        return y + 55

    y = 68
    section("자동 콜카드", y)
    y += 22
    y = status_card(y, "접근성 서비스", "켜짐", True,
                    "콜 앱 화면을 읽고 있어요 · 읽기만 하고 누르지 않아요")
    y = big_button(y, "떴던 콜 목록 보기 · 1건")
    y = switch_row(y, "배차되면 자동 입력", "기본 꺼짐 · 켜면 배차 순간 바로 장부에 넣어요", False)
    note_line("배차 알림이 오지 않으면 `세부 설정 → 알림` 권한을 확인하세요.", y + 6)
    y += 34

    section("어플 스티커", y)
    y += 22
    y = status_card(y, "어플 스티커", "켜짐", True,
                    "콜 앱 화면 위에 떠 있어요 · 탭하면 그 앱으로 넘어가요")
    y = big_button(y, "앱 고르기 · 5개")
    y = big_button(y, "위치 고정 OFF")
    y = big_button(y, "어플 스티커 시작", filled=True, height=54)

    # 세부 설정 — 접혀 있는 줄
    rrect(d, (18, y, 375, y + 50), 15, fill=SURFACE_ALT, outline=OUTLINE, width=1)
    text(d, (32, y + 9), "세부 설정", 13.5, TEXT)
    text(d, (32, y + 28), "자주 안 쓰는 설정 · 알림·아이콘·제어", 10.2, TEXT2)
    chev = "›"
    text(d, (W / S - 34, y + 21), chev, 16, TEXT3, False, anchor="ra")

    # 하단 내비
    d.rectangle([0, px(806), W, px(807)], fill=DIVIDER)
    labels = ("오늘", "달력", "콜밭", "통계", "설정")
    for i, label in enumerate(labels):
        cx = 39 + i * 79
        color = ACCENT if i == 4 else "#7D8B9B"
        d.ellipse([px(cx - 5), px(818), px(cx + 5), px(828)], fill=color)
        text(d, (cx, 834), label, 10, color, True, anchor="ma")

    img.save(f"{OUT}/daeri-ledger-pro-auto.png")
    print("saved auto")


# ------------------------------------------------------------- 3. 어플 스티커
def sticker_app(d, cx, cy, size, color="#2F6B4F", letter="L", alpha=255):
    """앱 스티커 — 동그란 반투명 바탕 안에 앱 아이콘 (v1.0.35: 정사각 창 = 완전한 원)"""
    d.ellipse(
        [px(cx - size / 2), px(cy - size / 2), px(cx + size / 2), px(cy + size / 2)],
        fill=blend("#101419", min(alpha, 166), "#0B0F14"),
        outline=blend("#FFFFFF", 60, "#0B0F14"),
        width=px(0.8),
    )
    inner = size * 0.6
    rrect(d, (cx - inner / 2, cy - inner / 2, cx + inner / 2, cy + inner / 2), inner * 0.28,
          fill=color)
    text(d, (cx, cy + inner * 0.02), letter, inner * 0.5, "#FFFFFF", True, anchor="mm")


def arrow(d, x1, y1, x2, y2, color="#FFC24B"):
    """끌어서 옮긴다는 표시 — 점선 + 화살촉"""
    steps = 9
    for i in range(steps):
        if i % 2:
            continue
        ax = x1 + (x2 - x1) * i / steps
        ay = y1 + (y2 - y1) * i / steps
        bx = x1 + (x2 - x1) * (i + 1) / steps
        by = y1 + (y2 - y1) * (i + 1) / steps
        d.line([px(ax), px(ay), px(bx), px(by)], fill=color, width=px(1.1))
    d.line([px(x2 - 7), px(y2 - 4), px(x2), px(y2)], fill=color, width=px(1.1))
    d.line([px(x2 - 6), px(y2 + 5), px(x2), px(y2)], fill=color, width=px(1.1))


def draw_sticker():
    img = Image.new("RGB", (W, H), "#0B0F14")
    d = ImageDraw.Draw(img)
    status_bar(d)

    # 콜 앱(카카오T 대리) 화면 흉내
    rrect(d, (0, 34, W / S, 96), 0, fill="#1A2028")
    text(d, (16, 52), "카카오T 대리", 15, TEXT, True)
    text(d, (W / S - 16, 56), "기사님", 11, TEXT3, anchor="ra")

    rrect(d, (14, 112, 262, 470), 20, fill=SURFACE_ALT, outline="#2E3947", width=1)
    text(d, (30, 130), "콜", 13, TEXT3, True)
    text(d, (30, 154), "45,000원", 30, TEXT, True)
    text(d, (30, 205), "출발", 10.5, TEXT3)
    text(d, (30, 220), "성남시 분당구 정자동 7", 13.5, TEXT, True)
    d.line([px(30), px(252), px(246), px(252)], fill=DIVIDER, width=px(1))
    text(d, (30, 266), "도착", 10.5, TEXT3)
    text(d, (30, 281), "서울 강남구 역삼동 123-45", 13.5, TEXT, True)
    text(d, (30, 316), "3.2km · 약 12분", 10.5, TEXT3)

    rrect(d, (30, 352, 246, 396), 16, fill="#F9E000")
    text(d, (138, 374), "콜 받기", 14, "#241A00", True, anchor="mm")
    rrect(d, (30, 406, 246, 446), 14, fill=SURFACE_HIGH)
    text(d, (138, 426), "거절", 12.5, TEXT2, True, anchor="mm")
    text(d, (30, 456), "배차완료 · 카카오T 대리", 10, CHART, True)

    # 낱개로 흩어 놓은 스티커 — 한 줄로 묶여 있지 않다 (v1.0.35)
    sticker_bubble(d, 334, 250, 44, badge=2)
    text(d, (334, 284), "대리장부", 8.5, ACCENT, True, anchor="ma")

    sticker_app(d, 330, 330, 38, "#123C6B", "T")   # TMAP 대리 기사님
    sticker_app(d, 296, 392, 38, "#3A3413", "K")   # 카카오T 대리 기사용
    sticker_app(d, 340, 452, 38, "#2F6B4F", "L")   # 로지분할
    sticker_app(d, 292, 512, 38, "#3B3355", "C")   # 콜마너분할
    sticker_app(d, 338, 570, 38, "#123C3A", "H")   # 핸들포유 기사용

    # `하나씩 끌어서 옮긴다` 는 표시
    arrow(d, 254, 452, 306, 452)
    text(d, (280, 436), "끌어서 하나씩", 8.5, ACCENT, True, anchor="ma")

    # 범례
    top = 626
    rrect(d, (18, top, 375, top + 186), 16, fill=SURFACE_ALT, outline=OUTLINE, width=1)
    text(d, (32, top + 14), "어플 스티커 사용법", 12.5, TEXT, True)
    sticker_bubble(d, 44, top + 44, 26)
    text(d, (70, top + 34), "대리장부 스티커 · 탭하면 `잡은 콜 / 떴던 콜` 빠른 목록", 9.8, TEXT2)
    text(d, (70, top + 47), "새 콜이 잡히면 배지 숫자와 짧은 칩이 잠깐 떠요", 9.2, TEXT3)
    sticker_app(d, 44, top + 82, 24, "#2F6B4F", "L")
    text(d, (70, top + 72), "앱 스티커 · 탭하면 그 앱으로 바로 전환", 9.8, TEXT2)
    text(d, (70, top + 85), "로지분할 · 콜마너분할 · TMAP 대리 · 카카오T · 핸들포유 · 호출앱기사", 9.0, TEXT3)
    d.ellipse([px(38), px(top + 110), px(50), px(top + 122)], outline=ACCENT, width=px(1.4))
    text(d, (70, top + 110), "아이콘 하나하나 따로 끌어서 원하는 자리에 (자리는 기억돼요)", 9.8, TEXT2)
    text(d, (70, top + 123), "손을 떼도 가장자리로 튀지 않고, 화면 밖으로만 안 나가요", 9.0, TEXT3)
    text(d, (32, top + 146), "크기 · 투명도 — 설정의 `크기 · 투명도` 에서 슬라이더로 바로 조절", 9.2, TEXT3)
    text(d, (32, top + 162), "위치 고정 — 켜 두면 끌어도 움직이지 않고 탭만 받아요", 9.2, TEXT3)

    img = img.crop((0, 0, W, px(824)))
    img.save(f"{OUT}/daeri-ledger-pro-sticker.png")
    print("saved sticker")


def draw_sticker_style():
    """`크기 · 투명도` 창 — 미리보기 + 슬라이더 두 개 (v1.0.35)"""
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)
    status_bar(d)

    # 뒤 화면 (콜 앱) — 어둡게
    rrect(d, (0, 34, W / S, H / S), 0, fill="#0C1016")
    text(d, (16, 52), "카카오T 대리", 15, TEXT3, True)

    # 다이얼로그 카드
    top, left, right = 120, 16, 377
    rrect(d, (left, top, right, top + 470), 22, fill=SURFACE_ALT, outline=OUTLINE, width=1)
    text(d, (left + 20, top + 18), "크기 · 투명도", 16, TEXT, True)

    # 미리보기
    pv_top = top + 52
    rrect(d, (left + 16, pv_top, right - 16, pv_top + 132), 18, fill="#1B2430", outline="#3A4A5E", width=1)
    cx = (left + right) / 2
    sticker_bubble(d, cx - 30, pv_top + 66, 62)
    sticker_app(d, cx + 34, pv_top + 66, 52, "#2F6B4F", "L")

    text(d, (cx, pv_top + 148), "보통 44dp · 투명도 100%", 12, ACCENT, True, anchor="ma")

    def slider(y, label, value_label, frac):
        text(d, (left + 20, y), label, 13, TEXT, True)
        text(d, (right - 20, y), value_label, 12, TEXT2, anchor="ra")
        ty = y + 30
        rrect(d, (left + 20, ty, right - 20, ty + 4), 2, fill=OUTLINE)
        rrect(d, (left + 20, ty, left + 20 + (right - left - 40) * frac, ty + 4), 2, fill=ACCENT)
        tx = left + 20 + (right - left - 40) * frac
        d.ellipse([px(tx - 9), px(ty - 7), px(tx + 9), px(ty + 11)], fill="#E9EEF5", outline="#8FA0B3", width=px(1))

    slider(top + 240, "투명도", "100%", 1.0)
    slider(top + 316, "크기", "44dp", 0.33)
    text(d, (left + 20, top + 390), "슬라이더를 움직이면 바로 저장되고, 지금 떠 있는", 10.5, TEXT3)
    text(d, (left + 20, top + 406), "스티커에도 바로 바뀝니다.", 10.5, TEXT3)

    rrect(d, (right - 92, top + 430, right - 20, top + 458), 12, fill=ACCENT_DIM)
    text(d, (right - 56, top + 444), "확인", 12, ACCENT, True, anchor="mm")

    img = img.crop((0, 0, W, px(640)))
    img.save(f"{OUT}/daeri-ledger-pro-sticker-style.png")
    print("saved sticker style")


if __name__ == "__main__":
    draw_calls()
    draw_auto_settings()
    draw_sticker()
    draw_sticker_style()
