package com.youngsu.daeriledger.report

import android.content.Context
import com.youngsu.daeriledger.data.CallSpots
import com.youngsu.daeriledger.data.MySpot
import com.youngsu.daeriledger.data.PlaceNormalizer
import com.youngsu.daeriledger.data.Ride
import com.youngsu.daeriledger.data.RideCallPlaces
import com.youngsu.daeriledger.data.SpotLocator
import com.youngsu.daeriledger.data.TownCoords
import com.youngsu.daeriledger.location.LastKnownGps
import com.youngsu.daeriledger.settings.AppSettings

/**
 * 콜에 적힌 지명(`사우동`, `정자동먹자골목`)을 지도 좌표로 바꾼다.
 *
 * **추가 비용이 드는 지도·지오코딩 API 는 쓰지 않는다.** 앱이 이미 들고 있는 것만 쓴다:
 *  1. **장부에 저장된 실제 GPS 좌표** — 자동 콜카드가 배차·완료 순간의 마지막 위치로 남긴 값 (v1.1.1).
 *     있으면 지오코딩을 아예 건너뛰고 그 자리에 그린다.
 *  2. 내가 저장한 콜밭(`my_spots`, 좌표 포함)
 *  3. 앱에 내장된 콜밭 목록 1,500곳 (`callspots.tsv`) — 이름뿐 아니라 **주소 글자**로도 찾는다 (v1.1.5)
 *  4. 그래도 없으면 기기 `Geocoder` (앱 개발자에게 과금되지 않는 안드로이드 기본 기능)
 *
 * ## 동명이인 문제 (사용자 제보, v1.1.1)
 * `역북동 → 남사`(용인 남사읍) 콜의 `남사` 를 Geocoder 로 찾았더니 **경상남도 남사**가 잡혀 지도가
 * 한반도 전체로 축소됐다. `정자동 → 중동` 은 용인 중동이 출발지에 더 가깝다고 부천 중동을 건너뛰었다.
 * 그래서
 *  - 기준점(그 콜의 출발지 · 같은 날 먼저 찾은 좌표들의 중심) 주변 **±1도 박스를 1차로** 찾고,
 *  - 후보를 **최대 10개** 받아(v1.1.22, 예전 5개) [PlacePick.choose] 로 고른다 —
 *    요금이 크지 않은데 120km 넘게 떨어진 후보는 버리고, **다음 콜 출발지 힌트**에 가까운 후보를 우선한다.
 *
 * ## 기준점 규칙 (사용자 지시, 2026-12-12 · v1.1.5)
 * `"그렇지 출발은 내위치기준 도착지는다음콜기준ㅎ"`
 *  - **출발지**는 내가 그때 있는 자리(직전 콜의 도착지, 첫 콜이면 기기의 마지막 위치)에서 가장 가까운 후보.
 *  - **도착지**는 같은 날 **다음 콜의 출발지**(그 좌표가 있으면 그 좌표)에 가까운 후보.
 *    `정자동 → 중동` 다음 콜이 부천 `상동`이면 부천 중동을 고른다. 마지막 콜은 이 콜의 출발지를 기준으로.
 *
 * ## 붙여 쓴 지명 (사용자 제보, 2026-12-12 · v1.1.5)
 * `여주가남 → 서초` 콜의 `여주가남` 이 충청/전라 남부로 튀었다(`"여주태평리였느레ㅎㅎ"`).
 * `시·군 + 읍·면·동` 이 붙어 있으면 [PlacePick.regionSplits] 로 나눠 `여주 가남`·`여주 가남읍` 처럼
 * 다시 찾고, 내장 콜밭의 **주소 글자**(`경기 여주시 가남읍 태평로`)에서 두 조각이 함께 나오는 자리를
 * 먼저 쓴다 — 그러면 네트워크 없이도 여주 가남읍에 찍힌다.
 *
 * ## 같은 이름, 다른 동네 (사용자 제보, v1.1.8)
 * `청담동 → 화정동`(카카오T 카드에 `경기 고양 덕양구 화정동`) 콜이 **안산 화정동**에 찍혔다
 * (`"여기화정이 고양시화정이거든"`). 이유는 두 가지였다.
 *  1. 내장 콜밭 목록의 `경기 안산시 단원구 화정동 316-2` 줄을, 이름이 아니라 **동 이름만 같다**고
 *     먼저 집어 왔다 (지오코딩까지 가지도 않았다). 이제 주소 꼴 이름은 동 이름만으로 쓰지 않는다
 *     ([SpotLocator.isAddressName]).
 *  2. 장부에는 v1.0.45 부터 `화정동` 처럼 **짧은 지역명만** 들어가 콜카드의 `경기 고양 덕양구` 가 사라진다.
 *     그래서 자동 콜카드 원문([callPlaces])이 있으면 그 글로 찾는다 — 장부 카드는 지금처럼 짧게 둔다.
 *
 * ## 잘못 찍힌 저장 GPS (실기기 제보, v1.1.17)
 * 2026-12-14 동선 지도에서 ① `정자동` 이 **별내동** 자리에 찍혔다 — `정자동 → 별내동` 콜의
 * `fromGps` 에 **도착지 GPS**(운행 완료 화면을 처음 읽은 순간의 위치)가 저장돼 있었다.
 * 저장된 GPS 라도 그 칸의 **지명과 어울리는지** 먼저 견준다: 그 지명의 후보(내 콜밭·내장 콜밭·기기
 * Geocoder, 동명이인 포함)가 하나라도 있으면 **가장 가까운 후보**와 [GPS_NAME_KM] 안에 있어야 쓴다.
 * 넘게 떨어져 있으면 도착지·나중에 열린 화면의 위치로 보고 버린 뒤 지명으로 찾는다 — 장부(DB)의
 * 좌표를 고치지 않아도 리포트가 바로 맞는 자리에 그린다. 후보를 하나도 못 찾았을 때(오프라인·미등록)만
 * 저장된 GPS 를 그대로 믿는다.
 *
 * ## 넓은 읍·면에서 10km 안이면 다 믿던 문제 (실기기 제보, v1.1.18)
 * 2026-12-15 03:48 `④ 구갈동 → 포곡읍`(카카오T, 01:31 · 5.0km · 28,000원)의 `포곡읍` 이 **구갈동 바로
 * 북쪽**(기흥구 보정동·수지 방향, 약 37.31/127.11)에 찍혔다 (`"포곡이 에버랜드쪽인데이상하게나와서"`).
 * 진짜 포곡읍은 구갈동에서 **동쪽 9km** 이고(내장 콜밭 `둔전사거리` 37.269953/127.218429), 북쪽 그 자리는
 * 도착지가 아니다. 원인은 v1.1.17 이 남겨 둔 **거리 기준 하나뿐인 검증**이다 — `포곡읍` 처럼 넓은 읍은
 * 후보(둔전리·에버랜드 쪽)가 8~9km 에 걸쳐 있어, 손님을 내려 준 뒤 북쪽으로 달린 자리에서 읽은 도착지 GPS 가
 * "가장 가까운 후보에서 10km 안"이라 그대로 통과했다. 그래서 저장 좌표가 후보에서 [GPS_TRUST_KM] 보다
 * 멀면 **그 좌표의 실제 주소([SpotLocator.addressOf])를 읽어** 지명의 동·읍·면과 견준다 — 주소가 딴 동네면
 * 버리고 지명으로 찾고, 같은 동네면 8km 떨어져 있어도 그대로 쓴다. 주소를 못 읽으면(오프라인) 지금까지처럼
 * [GPS_NAME_KM] 거리 기준으로 돌아간다.
 *
 * ## 판교 `시흥동` 이 서울 금천구로 찍힌 문제 (실기기 제보, v1.1.22)
 * 2026-12-16 동선 지도에서 ③ `시흥동 → 비전동`(평택)의 출발지가 **서울 금천구 시흥동**(독산동 옆)에 찍혔다
 * (`"시흥동이판교시흥동인데 독산동옆시흥동으로잡혔아"` · `"카카온데 비었을리가없지않나"`). 진짜는 **성남시 수정구
 * 시흥동(판교)** 이고, 카카오T 콜이라 배차 순간의 출발지 GPS 도 남아 있었다. GPS 를 버린 이유는 세 가지다:
 *  1. 내장 콜밭 `callspots.tsv` 에 `시흥동` 이라는 콜밭이 **없다**(금천·성남 모두) → 1차 검사가 늘 비어 있다.
 *  2. 기기 Geocoder 후보를 **5건만** 받는데 `시흥동` 은 금천구 쪽 결과가 여러 건 나와 **성남 수정구 후보가
 *     목록에 아예 들어오지 않는다** → "가장 가까운 후보"가 금천(20km 밖).
 *  3. 그래서 마지막 수단인 **역변환 주소 확인**([addressOf])까지 가야 하는데, 이 조회가 앞선 지오코딩과
 *     **같은 시간 예산**([geocodeBudgetMillis])을 나눠 쓰던 탓에 콜이 많은 날은 예산이 먼저 바닥나 `null`
 *     을 돌려줬다 → 거리 기준(10km)으로 떨어져 **정상 GPS 가 버려지고** 금천 후보가 그려졌다.
 *
 * 그래서 v1.1.22 에서는
 *  - 후보를 **10건씩** 받고,
 *  - **역변환 주소를 거리보다 먼저** 본다 — 주소에 그 칸 지명의 동·읍·면이 있으면 거리와 상관없이 그 GPS 를 쓴다
 *    ([addressBudgetMillis] 로 예산을 따로 준다),
 *  - GPS 가 없을 때는 **이웃 정류지(직전 도착지·다음 출발지)의 시·군 이름을 붙여** 다시 묻는다
 *    ([regionQualifiedCandidates], `성남시 시흥동`) — 동명이인이 많은 동도 후보에 남는다,
 *  - **출발지**는 요금과 상관없이 "내가 그때 있는 자리"에서 가장 가까운 후보를 쓴다 ([PlacePick.choose] 의
 *    `preferNearby`). 예전에는 3.5만 원 이상 콜이면 12km 안 후보를 일부러 미뤄 출발지가 먼 동명이인으로 갈 수 있었다.
 *
 * ## 12/18 실기기 제보 — `양재동 → 대장동` 이 강북으로, `4 문정동` 이 하남으로 (v1.1.31)
 * 사용자 제보(2026-12-19 12:07, `"대장동이 강북으로잡혔데"`):
 *  - ② `양재동 → 대장동`(카카오T · 46,000원 · 다음 콜 출발지 `판교동`)의 도착지가 성남시 분당구 대장동
 *    (양재동 약 11km)이 아니라 서울 도심 쪽에 찍혔다. **요금 3.5만 원 이상이면 출발지 12km 안 후보를
 *    아예 지우던** 규칙이 다음 콜 출발지 힌트와 견주기도 전에 진짜 대장동을 지운 탓이다 →
 *    [PlacePick.choose] 가 **힌트를 12km 규칙보다 먼저** 본다.
 *  - ④ `문정동 → 죽전동` 의 출발지 `문정동` 이 송파구가 아니라 하남시 쪽에 찍혀 운행 거리가 25.7km
 *    (송파 문정동~수지 죽전동 직선 약 18km)로 부풀었다. 직전 도착지 `학암동` 이 하남시라서 시·군을 붙여
 *    `하남시 문정동` 을 물었고, 없는 조합이라 기기 Geocoder 가 돌려준 **하남시의 아무 자리**를 그대로 썼다
 *    → 시·군을 붙여 찾은 후보는 역변환 주소로 그 동·읍·면이 맞는지 확인한다 ([verifiedByName]).
 *
 * ## 12/21 실기기 제보 — `내정로107번길` 출발지가 충남 아산으로 (v1.1.34)
 * 사용자 제보(2026-12-21 23:57, `"내가 분당 정자동에서 장호원갔다가 장호원안에서 여기 아산을 왔는데
 * 이렇게 되어 있네"`, `attachments/2026-12-21/54385`): 12월 21일 동선 지도에서 ① `내정로107번길`
 * (성남시 분당구 정자동 = 첫 콜 출발지)이 **충남 아산 쪽**에 찍혀 ① → 경유지 `정자동` → `장호원` 으로
 * 선이 크게 꺾였고 운행 거리가 178.4km 로 부풀었다. ② `이천사동 → 설화고등학교`(아산) 는 제대로 찍혔다.
 *  - **원인 1 — 첫 콜 기준점이 ‘지금 기기 위치’**: 리포트를 볼 때(23:57) 기기의 마지막 위치는 이미 도착지인
 *    아산이었다. [anchor] 가 장부에 남은 그날 GPS 보다 기기 위치를 우선해, 첫 콜 출발지를 아산 기준으로 찾았다.
 *  - **원인 2 — 도로명 지명은 주소로도 못 거른다**: `내정로107번길` 에는 동 이름이 없어 [addressVerdict]
 *    가 판단을 미룬다(null). 그래서 시·군을 붙여 물은 `아산시 내정로107번길`(없는 도로)에 대해 기기
 *    Geocoder 가 돌려준 **아산 어딘가**를 [verifiedByName] 이 통과시켰고, 기준점(아산)에 가깝다는
 *    [isCloserToAnchors] 판정으로 진짜 후보(분당 정자동)를 밀어냈다.
 *    이제 도로명 지명(`내정로107번길`·`수레실길` — [PlacePick.isRoadName])은 역변환 주소에 **그 도로
 *    이름이 그대로 있을 때만** 시·군 보완·재시도 결과를 받아들인다.
 *  - 경유지 `정자동` 은 내장 콜밭에서 분당으로 제대로 찾아졌다 — 꺾인 꼭짓점은 그 경유지다.
 *
 * ## 12/22 실기기 제보 — v1.1.34 뒤에도 `내정로107번길` 이 이천시로 (v1.1.35)
 * 사용자 제보(2026-12-22 00:30, `"내정로는 분당 정자동인데, 백현동은 판교였고. 그런데 이렇게 돼 있네, 또."`,
 * `attachments/2026-12-22/54391`): v1.1.34 를 덮어 설치하고 12/21 동선 지도를 다시 열었더니 ① `내정로107번길`
 * 이 충남 아산에서 **경기 이천시**(② `이천사동` 옆)로 옮겨 갔다. 보라 선은 여전히
 * `이천(①) → 분당(경유 `백현동`, 판교) → 장호원` 삼각형이고 운행 142.7km.
 *  - **원인 1 (Rule A)** — 이 콜은 `내정로107번길 → 백현동 → 장호원` 이다. 출발지 GPS 가 없어 v1.1.34 의
 *    [firstValidDayGps] 가 콜 순서대로 **도착지(장호원) 또는 다음 콜 출발지(이천사동) GPS** 를 첫 기준점으로
 *    잡았다 — 둘 다 이천시라 기준점이 이천이 됐고, 시·군 보완 질의가 `이천시 내정로107번길`(없는 도로)이 되어
 *    기기 Geocoder 의 이천 fuzzy 가 기준점에 가깝다는 이유로 뽑혔다.
 *  - **원인 2 (Rule B)** — v1.1.34 의 도로명 확인은 [verifiedByName] 에만 있었고, **기본 후보**(`base` →
 *    [PlacePick.choose]) 와 역변환을 못 읽은 경우(`addressOf == null` → 통과)에는 걸리지 않았다. 또 시·군 보완
 *    질의는 기준점·힌트(둘 다 이천)의 시·군만 물어, 같은 콜 경유지 `백현동`(판교 = 성남시)의 시·구를 묻지 않았다.
 *    그래서 `이천시 내정로107번길` fuzzy 가 주소 확인을 못 받은 채로 (기본 후보 또는 주소를 못 읽은 보완 후보로)
 *    채택됐다.
 *  - 이제 (Rule A) 경유지가 있는 콜은 **경유지를 먼저 찾아 출발지의 로컬 기준점**으로 쓰고([resolveViaFirst]),
 *    (Rule B) 도로명 지명은 **모든 경로**(기본 후보·시·군 보완·재시도)에서 역변환 주소에 그 도로 이름이 있을
 *    때만 채택하며 주소를 못 읽은 후보는 확인된 후보를 밀어내지 못한다([checkCandidate]). 시·군 보완 질의는
 *    경유지의 시·구(`성남시 분당구 내정로107번길`)도 함께 묻는다. (Rule C) 캐시에 남은 도로명 좌표도 주소
 *    확인에 실패하면 버리고 다시 찾는다([dropStaleCache] — 앱에 디스크 지오코드 캐시는 없다).
 *
 * ## 12/22 실기기 제보 — v1.1.35 뒤 도착지 `장호원` 이 수원 구운동(서수원)으로 (v1.1.36)
 * 사용자 제보(2026-12-22 01:11, `attachments/2026-12-22/54396`): v1.1.35 덮어 설치 후 12/21 동선 지도에서
 *  ① `내정로107번길`(분당 정자동) · 경유 `백현동`(판교) · ② `이천사동 → 설화고등학교` 는 모두 제자리로 돌아왔는데,
 *  콜 ①의 도착지 `장호원` 이 **경기 수원시 권선구 구운동(서수원)** 에 찍혔다 — 거기서 `② 이천사동` 까지 공차
 *  `46.2km` 가 그려졌다 (운행 81.1km · 공차 46.2km · 총 127.4km).
 *  - **원인 — 접미사 없는 동네 이름 `장호원` 이 사업장 fuzzy 에 잡힘**: `장호원`(경기 이천시 장호원읍)을 찾을 때
 *    기기 Geocoder 가 같은 글자가 들어간 **사업장**(`장호원숯불갈비` · 수원시 권선구 구운동, 37.2675/126.9759)을
 *    후보로 돌려준다. v1.1.35 에서 기준점이 이천(37.27/127.44)에서 분당 정자동(37.37/127.11)으로 옮겨지자,
 *    출발지 기준 [PlacePick.choose] 가 그 사업장(분당에서 18km)을 진짜 장호원읍(분당에서 52km)보다 가깝다고 골랐다 —
 *    다음 콜 이천사동 힌트와의 거리 차이(14.8km ↔ 18.3km)가 여유 [PlacePick.HINT_MARGIN_KM] 5km 를 넘지 못해
 *    힌트도 이기지 못했고, 요금 3.5만 원 이상 규칙으로도 둘 다 "먼 후보" 로 남았다.
 *  - **왜 주소 확인을 못했나**: v1.1.35 의 [checkCandidate] 는 동·읍·면 글자로 끝나는 이름(`정자동`·`포곡읍`)과
 *    도로명(`내정로107번길`)만 걸렸고, `장호원` 은 `PlaceNormalizer.dongOf` 가 빈 글자라 판정을 `UNKNOWN` 으로 미뤘다
 *    ([addressVerdict] 도 같은 이유로 `null` → `!= false` 통과). 게다가 역변환 첫 줄에는 사업장 이름이
 *    글이 있어 (`장호원숯불갈비, 14, 구운동, 권선구, 수원시, 경기도`) 글자 포함 검사도 믿을 수 없었다.
 *  - 이제 (1) [PlacePick.isBareTownName] — 접미사 없이 쓴 동네 이름(2~4글자, `장호원`·`원시`·`여주가남`)은
 *    주소의 **동네 이름**([PlacePick.townMatchesName]: `장호원` ↔ `장호원읍` ✓, ↔ `구운동` ✗)으로 견주고,
 *    (2) 기본 후보([PlacePick.choose] 결과)도 [checkCandidate] 로 확인해 `REJECTED` 면 다른 기본 후보를,
 *    보완 질의(`이천시 장호원`)의 **확인된** 후보를 먼저 쓴다 ([doGeocode]).
 *    (3) 읍·면 아래 `리` 이름(`이천사동` → `사동` ↔ `대월면 사동리`)도 [PlacePick.addressHasTown] 으로 확인한다.
 *    (4) 모두 주소와 다르면 마지막 후보를 버리지 않고 그대로 쓴다 (`pickedRejected` — 오프라인 동작 유지).
 *
 * ## 12/22 실기기 제보 — v1.1.36 뒤에도 `장호원` 이 수원 구운동(서수원)으로 (v1.1.37)
 * 사용자 제보(2026-12-22 01:52, `attachments/2026-12-22/54407`): v1.1.36(77) 을 덮어 설치하고 다시 열어도
 * 12/21 동선 지도가 v1.1.35 와 소수점까지 같았다 — 운행 81.1km · 공차 46.2km · 총 127.4km.
 *  - **영구 캐시는 없었다**: 앱이 지명→좌표를 DB·SharedPreferences·파일에 남기는 곳이 없다. 장부 DB 의
 *    좌표 칸은 콜카드가 남긴 실제 GPS 뿐이고, [ReportPlaceResolver] 의 캐시는 리포트 한 벌(인스턴스) 안에서만
 *    산다. [RouteMapStore] 도 메모리 한 벌이라 덮어 설치하면 프로세스가 새로 떠서 비어 있다. 그래도
 *    `GEOCODE_CACHE_VERSION` 을 올리고, 버전이 바뀐 첫 리포트 화면에서 [invalidateStaleCaches] 로 남은
 *    캐시를 한 번 비운다.
 *  - **진짜 원인 — 역변환 주소 확인이 안 되는 순간 사업장 fuzzy 가 그대로 남았다**: v1.1.36 은 `장호원`
 *    같은 접미사 없는 동네 이름을 역변환 주소([addressOf])의 동네 이름과 견줬는데, 기기 역변환은
 *    도로명·시 단위만 주거나(한국 Android Geocoder 특성) 예산([addressBudgetMillis] 4초)이 먼저 바닥난다.
 *    그러면 [checkCandidate] 가 `UNKNOWN`(판단 보류)을 돌려 REJECTED 가 되지 않고, 이름 그대로의 질의
 *    (`장호원`)에 섞여 온 사업장(`장호원숯불갈비` · 수원 구운동, 기준점 분당에서 18km)이 진짜
 *    장호원읍(52km · 다음 콜 힌트 이천사동에서 15km)을 거리만으로 이겼다. 기본 후보가 모두 REJECTED
 *    였을 때도 마지막 후보를 그대로 쓰는 `pickedRejected` 폴백이 사업장 좌표를 되돌려 놓을 수 있었다.
 *  - 이제 (1) 접미사 없는 동네 이름은 **행정 이름 꼴 질의**(`장호원읍` — [candidatesByKind] 의 titled)의
 *    후보를 먼저 고르고, 이름 그대로의 질의(`장호원` — plain)는 그 결과가 없을 때만 본다.
 *    (2) 다음 콜 힌트는 **힌트 거리끼리** 견준다([PlacePick.hintPrefers]) — 장호원읍 14.8km ↔ 사업장 49.1km.
 *    (3) 주소가 딴 곳이라고 읽힌(REJECTED) 후보는 마지막 후보여도 쓰지 않고 null 로 둔다 — 오프라인처럼
 *    주소를 아예 못 읽은 UNKNOWN 일 때만 지금처럼 후보를 쓴다.
 *    (4) 캐시에 남은 접미사 없는 동네 이름 좌표도 주소가 딴 곳이면 버리고 다시 찾는다([dropStaleCache]).
 *
 * ## 12/26 실기기 제보 — v1.1.42 뒤 ③~⑥번 도착지가 통째로 사라지고 `공차 71.2km` (v1.1.43)
 * 사용자 제보(2026-12-27 04:12, `attachments/2026-12-27/55075`): v1.1.42 를 덮어 설치한 뒤 12/26 동선 지도가
 * `콜 6건 · 운행 39.1km · 공차 71.2km · 총 110.3km` 로 바뀌었다 — ① `정자동` 은 분당으로 제대로 갔는데
 * ③ `쌍령동` → 명일동 · ④ `길동` → 파주읍 · ⑤ `금촌동` → 법원읍 · ⑥ `문산읍` → 도착지 의 **도착지 핀과 유료 실선이
 * 사라지고**, 그 자리가 회색 `공차 이동` 점선으로 이어졌다. 원인은 세 가지가 겹친 것이다:
 *  1. 지오코딩 시간 예산이 **6초**뿐이었다([GEOCODE_BUDGET_MILLIS]). 출발지는 콜카드가 남긴 GPS 로 바로 풀리지만,
 *     GPS 가 없는 도착지(`명일동`·`파주읍`·`법원읍`…)는 지오코딩을 타야 하는데, v1.1.42 의 동 이름 확인
 *     ([embeddedTown] · [strictTown])과 `상세:` 폴백이 앞쪽 콜에서 조회를 늘려 예산이 뒤쪽 도착지에 닿기 전에 바닥났다.
 *  2. 예산이 바닥나 **시도조차 못 한** 지명의 `null` 을 `remember(key, null)` 로 캐시에 확정해 버렸다.
 *  3. 역변환 예산([ADDRESS_BUDGET_MILLIS] 4초)이 바닥나면 [checkCandidate] 가 `UNKNOWN` 을 돌려주는데,
 *     동 이름이 박힌 긴 지명의 확인([strictTown])이 그 `UNKNOWN` 을 `REJECTED` 로 바꿔 정상 후보까지 버렸다.
 *
 * 이제 (1) 두 예산을 늘리고(지오코딩 25초 · 역변환 15초 — 리포트는 워커 스레드라 화면은 멈추지 않는다),
 * (2) 예산에 막혀 못 찾은 `null` 은 캐시에 박지 않으며(재시도·다른 경로 허용),
 * (3) 역변환 예산 소진은 `UNKNOWN` 과 다른 [PlaceCheck.UNAVAILABLE] 로 돌려 정상 후보를 버리지 않는다.
 * 규칙을 바꾸지 않았으므로 [GEOCODE_CACHE_VERSION] 은 올리지 않는다 — 정상 좌표 캐시는 유지한다.
 *
 * ## 1/1 동선 지도 — `광주탄벌길`·`용인양지로63번길` 도착지가 사라졌다 (v1.1.58)
 * 사용자 제보(2027-01-02 02:00, `attachments/2027-01-02/56089`·`56091`): 1월 1일 리포트 7건 중
 * ① `정자동 → 광주탄벌길`(로지 · 20:29 · 40,000원)은 지도에 핀·선이 하나도 없고, ② `송정동 → 용인양지로63번길`
 * (콜마너 · 21:12 · 40,000원)은 `② 송정동` 점만 찍히고 도착지·선이 없었다.
 * - **진짜 도로는 `탄벌길`(경기도 광주시 탄벌동) · `양지로63번길`(경기도 용인시 처인구 양지읍)** 인데,
 *   콜 앱이 시·군 이름을 도로명 앞에 붙여(`광주`+`탄벌길`, `용인`+`양지로63번길`) 보냈다.
 *   [PlacePick.isRoadName] 이 도로명으로 보고 [PlacePick.roadInAddress] 로 주소를 견줄 때 `광주탄벌길`·`용인양지로63번길`
 *   **글자 그대로**를 찾았는데, 그 글자는 어떤 주소에도 없다(`경기도 광주시 탄벌길 …`). 그래서 Geocoder 가
 *   `광주 탄벌길` 같은 질의로 진짜 도로를 돌려줘도 주소 확인에서 REJECTED 되어 사라졌다.
 * - ① 의 출발지 `정자동` 은 제대로 분당 정자동으로 찾아졌다 — 다만 ⑦ `정자동 → 왕곡동` 의 출발지와 **같은 자리**라
 *   나중에 그려지는 ⑦ 핀에 덮여(⑦ 핀 뒤편에 ① 의 보라 테두리가 살짝 보인다) ① 번호가 보이지 않았다.
 *   도착지가 없으니 ① 선도 그려지지 않았다([DayReportCalc.Row.drawable]). ② 도 출발지만 찾고 도착지가 null 이었다.
 * - 이제 (1) 도로명 앞 시·군·생활권 접두어를 떼어(`광주탄벌길` → `광주` + `탄벌길`) [PlacePick.roadToken] 이
 *   뗀 도로 이름으로 주소를 견주고, 그 단서를 [PlacePick.adminHints] 에 넣어 지역을 가리며,
 *   접두어가 없거나 떼고 나면 도로 꼴이 아니면(`성남대로` → `대로`, `내정로107번길`) 아무것도 바꾸지 않는다.
 * - (2) 기본 조회가 비거나 주소로 거부되면 [roadHintCandidates] 가 그 시·군의 시·도·구 이름을 붙인 질의
 *   (`광주시 탄벌길` · `경기 광주시 탄벌길` · `용인시 처인구 양지로63번길` …)를 묻고, 역변환 주소로 확인된 후보만 쓴다.
 * - (3) Geocoder 가 아무것도 못 주면(지하·비행기모드·예산 소진) [roadTownPoint] 가 도로 뿌리(`탄벌`·`양지`)와
 *   같은 이름의 법정동·읍·면을 내장표에서 찾아 그 자리(`광주시 탄벌동` · `용인시 양지면`)로 그린다.
 * - ① 이 찾아지면 20:29 정자동 → 21:12 광주 송정동 → 21:12 이후 양지로 이어지는 실제 동선(탄벌동~송정동은 ~2.7km 이웃)과
 *   자연스럽게 이어진다.
 *
 * 같은 지명은 한 번만 찾도록 캐시한다. 네트워크(Geocoder)를 타므로 **워커 스레드에서만** 부른다.
 */
class ReportPlaceResolver(
    private val context: Context,
    private val mySpots: List<MySpot>,
    private val geocodeBudgetMillis: Long = GEOCODE_BUDGET_MILLIS,
    /**
     * 좌표 → **시·군 이름** (v1.1.22) — 이웃 정류지의 행정 이름을 붙여 지명을 다시 물을 때 쓴다.
     * 기본은 기기 `Geocoder` 역변환([SpotLocator.geocodeRegion]). 테스트는 정해진 시·군을 넣는다.
     */
    private val regionOf: (lat: Double, lng: Double) -> String? = { lat, lng ->
        runCatching { SpotLocator.geocodeRegion(context, lat, lng) }.getOrNull()
    },
    /** 기기의 **마지막 위치** — 첫 콜 출발지의 기준점 (위치 권한이 없으면 null) */
    private val deviceFix: GeoPoint? = runCatching { LastKnownGps.read(context) }.getOrNull()
        ?.let { GeoPoint(it.first, it.second) },
    /**
     * 장부 기록 id → **콜카드가 읽힌 원문 지명** (v1.1.8).
     *
     * 장부(`rides`)에는 `화정동` 처럼 짧은 지역명만 들어가는데(v1.0.45), 같은 이름의 동네가 여러 시에 있어
     * 짧은 글자만으로는 어느 `화정동` 인지 가릴 수 없다. 자동 콜카드로 들어온 기록이면 그 화면에 적혀 있던
     * `경기 고양 덕양구 화정동` 이 남아 있어([com.youngsu.daeriledger.data.RideCallPlaces]) 그 글로 찾는다.
     * 장부 표(DB)는 그대로 두고 이미 모아 둔 글자만 읽으므로 기록 손실도 DB 판올림도 없다.
     */
    private val callPlaces: Map<Long, RideCallPlaces> = emptyMap(),
    /**
     * 이름 → 후보 좌표 (v1.1.8) — 기본은 기기 `Geocoder`(기준점 박스 + 전국).
     * 테스트는 정해진 후보를 넣어 **동명이인 고르기**를 그대로 확인한다.
     */
    private val lookup: (query: String, ref: GeoPoint?) -> List<Pair<Double, Double>> = { query, ref ->
        val out = ArrayList<Pair<Double, Double>>(16)
        if (ref != null) {
            // v1.1.22 — 5건으로는 `시흥동` 처럼 한 동네 결과가 여러 건인 이름에서 다른 시의 동명이인이 목록에
            //  아예 들어오지 않는다(판교 시흥동 → 금천 시흥동). 10건씩 받아 고를 후보를 남긴다.
            out.addAll(
                SpotLocator.geocodeBox(
                    context, query, ref.lat, ref.lng, PlacePick.BOX_DEGREES,
                    limit = CANDIDATE_LIMIT
                )
            )
        }
        out.addAll(SpotLocator.geocodeCandidates(context, query, CANDIDATE_LIMIT))
        out
    },
    /**
     * 좌표 → **주소 글자** (v1.1.18) — 기본은 기기 `Geocoder` 역변환([SpotLocator.addressOf]).
     *
     * 저장된 GPS 가 그 칸의 지명 자리에 있는지 거리로만 가릴 수 없을 때(넓은 읍·면) 쓴다.
     * 테스트는 정해진 주소를 넣어 **다른 동네 GPS 를 버리는지**를 그대로 확인한다.
     */
    private val reverse: (lat: Double, lng: Double) -> String? = { lat, lng ->
        runCatching { SpotLocator.addressOf(context, lat, lng) }.getOrNull()
    },
    /**
     * 역변환(주소·시·군) 조회 예산 (ms, v1.1.43 — 생성자로 빼 테스트가 예산 소진을 그대로 흉내 낼 수 있게).
     * 기본값은 [ADDRESS_BUDGET_MILLIS] 15초 — 앞 지오코딩 예산과 따로 센다.
     */
    private val addressBudgetMillis: Long = ADDRESS_BUDGET_MILLIS,
    /** 시간 재기 — 테스트가 지오코딩·역변환이 느린 상황을 그대로 흉내 낼 수 있게 시계를 바꿔 끼운다 (v1.1.43) */
    private val clock: () -> Long = { System.currentTimeMillis() },
    /**
     * 내장 **법정동·읍·면 좌표표** (v1.1.53) — 기본 `null` 이면 `res/raw/towns.tsv` ([TownCoords.all]) 를 쓴다.
     * 테스트는 정해진 표를 넣거나 `emptyList()` 로 격리해 **기기 지오코딩 규칙만** 확인한다.
     */
    private val towns: List<TownCoords.Town>? = null
) {
    private val cache = HashMap<String, GeoPoint?>()
    private val builtIn by lazy { CallSpots.all(context) }

    /** 법정동 좌표표 조회표 (v1.1.53) — 내장표는 앱 전체에서 한 벌, 주입한 표는 그 목록으로 한 번만 만든다 */
    private val townIndex by lazy {
        val injected = towns
        if (injected == null) TownCoords.index(context) else TownCoords.build(injected)
    }
    private var geocodeSpent = 0L

    /**
     * 시·군·구 단서가 있는 원문으로 찾았지만 확인된 자리를 못 찾아 **일부러 비워 둔** 장부의 짧은 지명 (v1.1.52).
     *
     * 실기기 12/28 ③ `용인구갈동 → 고산동`(콜마너)에서 `resolveFor("광주고산동…")` 가 의정부 고산동을
     * 단서(`광주`)로 잘 막아 `null` 을 돌려줬는데, 직후 [DayReportCalc.build] 가 `coordsOf == null` 이라며
     * **장부의 짧은 지명 `고산동` 으로 한 번 더** [resolve] 를 불렀다. 그 두 번째 길에는 단서가 없어
     * 의정부시 고산동(48.3km)이 그대로 다시 채택됐다. 이제 그런 짧은 지명은 [isBlocked] 로 표시해
     * `build` 가 2차 폴백을 다시 묻지 않는다.
     */
    private val deliberatelyBlocked = HashSet<String>()

    /**
     * 마지막 지오코딩이 **예산에 막혀** 시도조차 못 했거나 결과 없이 끊겼는지 (v1.1.43).
     * 이때의 `null` 은 "없는 지명"이 아니라 "아직 몰랐다"이므로 캐시에 확정하지 않는다([remember]).
     */
    private var geocodeStarved = false

    /**
     * 역변환(주소·시군)에 쓴 시간 (v1.1.22) — 앞 지오코딩 예산([geocodeBudgetMillis])과 **따로** 센다.
     *
     * 예전에는 한 예산을 같이 써서, 콜이 많은 날은 저장 GPS 를 검증할 때쯤 예산이 바닥나 주소를 못 읽고
     * 거리 기준으로 떨어졌다 — 판교 `시흥동` GPS 가 금천 후보(20km 밖) 때문에 버려진 직접 원인이다.
     */
    private var addressSpent = 0L

    /** 좌표(반올림 키) → 역변환 시·군 이름 (v1.1.22) — 같은 자리를 콜마다 다시 묻지 않는다 */
    private val regionByPoint = HashMap<String, String?>()

    /**
     * 한 지명 = 한 자리 (v1.1.11).
     *
     * 같은 이름이 콜마다 **다른 길**로 풀리면 한 리포트 안에서 같은 동네가 두 군데에 그려진다.
     * 실기기 제보(2026-12-14): 12/13 동선 지도에서 ⑤ `양재동 → 학암동` 의 도착지가 하남 **미사** 쪽에,
     * ⑥ `학암동 → 행당동` 의 출발지가 하남 **학암동(위례)** 에 찍혔다 — ⑥ 의 배차 화면 GPS 는
     * 실제로 학암동에 있었는데, ⑤ 의 도착지는 GPS 없이 **이름으로 찾은 좌표**(저장한 콜밭·지오코딩)를
     * 쓴 탓이다 (`"이제발견했네학암동이 틀리네"`).
     *
     * 그래서 그날 **실제 GPS** 가 한 자리로 모이는 이름은 그 좌표를 대표로 삼고,
     * 이름으로 찾아 둔 좌표가 그와 멀면 GPS 쪽으로 바로잡는다 — 엉뚱한 한 점이 동선을 끊지 않는다.
     */
    private val pinned = HashMap<String, GeoPoint>()

    /** 이름 → 그날 그 이름으로 찍힌 실제 GPS (배차·완료 화면에서 남은 것) */
    private val gpsByName = HashMap<String, MutableList<GeoPoint>>()

    /** 이름 → 로컬 후보 좌표 (v1.1.17) — 저장 GPS 가 그 지명 자리에 있는지 확인할 때만 쓴다 */
    private val localCandidatesByName = HashMap<String, List<PlacePick.Candidate>>()

    /** 이름 → 기기 Geocoder 후보 (v1.1.17) — 주소가 딴 동네라고 읽혔을 때만 한 번 찾아 둔다 (v1.1.51) */
    private val lookupCandidatesByName = HashMap<String, List<PlacePick.Candidate>>()

    /** 좌표(반올림 키) → 역변환 주소 (v1.1.18) — 같은 좌표를 콜마다 다시 묻지 않는다 (결과 없음도 기억) */
    private val addressByPoint = HashMap<String, String?>()

    /** 지금까지 찾은 좌표들 — 다음 지명의 기준점(중심)이 된다 */
    private val resolved = ArrayList<PlacePick.Candidate>()

    /**
     * 첫 콜의 기준점 — [prime] 이 그날 기록의 **가장 이른 실제 GPS** 로 바꿔 준다 (v1.1.34).
     * GPS 가 하나도 없는 날은 기기의 마지막 위치([deviceFix])를 쓴다.
     */
    private var anchor: GeoPoint? = deviceFix

    /** 이름 → 좌표 (캐시 우선) */
    fun resolve(name: String?): GeoPoint? {
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return null
        if (cache.containsKey(key)) {
            val hit = cache[key]
            // v1.1.35 (Rule C) — 도로명인데 주소에 그 도로가 없다고 확인된 캐시는 지우고 다시 찾는다
            // v1.1.37 — 접미사 없는 동네 이름(장호원)이 주소가 딴 곳으로 확인된 캐시도 마찬가지
            if (hit == null || !dropStaleCache(key, hit)) return hit
        }
        geocodeStarved = false
        val here = nowPoint()
        // v1.1.53 — 내 콜밭·내장 콜밭 다음, 지오코딩 앞에서 전국 법정동 좌표표로 먼저 찾는다
        val point = fromMySpots(key) ?: fromBuiltIn(key)
            ?: townPoint(key, ref = here, hint = null, fareWon = 0, preferNearby = false)
            ?: geocodeSmart(key, fareWon = 0, hint = null, ref = here)
            // v1.1.58 — 시·군 접두어가 붙은 도로명(`광주탄벌길`)은 지오코딩이 실패해도 도로 뿌리와 같은 동·읍·면으로
            ?: roadTownPoint(key, ref = here, hint = null, fareWon = 0, preferNearby = false)
        if (point != null) return remember(key, point)
        val starved = geocodeStarved
        // v1.1.42 — `정자동백궁프라자1차지하1층` 처럼 동 이름이 박힌 긴 지명이 다른 동네로 풀리거나 못 찾았으면
        //  이름 안의 동네(`정자동`)로 찾는다 — 내장 콜밭의 분당 정자동으로 떨어진다
        val town = embeddedTown(key)
        if (town.isNotEmpty() && PlacePick.squeeze(town) != PlacePick.squeeze(key)) {
            // v1.1.50 — 주소 꼴 이름이면 시·군·구 단서로 내장 콜밭 주소에서 먼저 찾는다
            builtInAddressPoint(key)?.let { return remember(key, it) }
            // v1.1.51 — 붙여 쓴 시·군·구 단서(`광주고산동…`)가 있으면 `광주 고산동` 처럼 시·군을 붙여 먼저 찾는다
            //  — 동 이름(`고산동`)만으로 찾으면 의정부시 고산동 같은 동명이인에 찍힌다
            val hintedNames = PlacePick.hintTownQueries(key, town)
            hintedNames.forEach { hintName ->
                knownOrFind(hintName, fareWon = 0, hint = null, ref = nowPoint(), preferNearby = false)
                    ?.let { return remember(key, it) }
            }
            if (hintedNames.isEmpty()) {
                val byTown = knownOrFind(town, fareWon = 0, hint = null, ref = nowPoint(), preferNearby = false)
                if (byTown != null) return remember(key, byTown)
            }
        }
        // v1.1.43 — 예산에 막혀 못 찾은 것이라면 실패를 캐시에 확정하지 않는다 (다른 경로·재시도 허용)
        if (starved || geocodeStarved) return null
        return remember(key, null)
    }

    /**
     * 캐시에 남은 **도로명 좌표**가 역변환 주소의 도로 이름과 맞지 않으면 지운다 (v1.1.35 · Rule C).
     *
     * 앱에는 디스크(DB·SharedPreferences) 지오코드 캐시가 없다 — 장부 DB 에 남는 좌표는 콜카드가 남긴
     * 실제 GPS 뿐이고 지명→좌표 결과는 [ReportPlaceResolver] 인스턴스(리포트 한 번) 안에서만 산다.
     * 그래도 같은 화면 안에서 저장 콜밭·다른 경로로 먼저 굳은 이천/아산 좌표가 다시 나오지 않도록,
     * 도로명 지명은 캐시에서 꺼낼 때 한 번 더 주소로 견준다. 주소를 못 읽었으면(UNKNOWN) 그대로 둔다.
     */
    private fun dropStaleCache(key: String, point: GeoPoint): Boolean {
        // v1.1.37 — 도로명뿐 아니라 접미사 없는 동네 이름(`장호원`)도 주소가 딴 곳이면 버린다
        // v1.1.42 — `정자동백궁프라자1차지하1층` 처럼 동 이름이 박힌 긴 지명도 같다
        if (!PlacePick.isRoadName(key) && !PlacePick.isBareTownName(key) && embeddedTown(key).isEmpty()) {
            return false
        }
        if (checkCandidate(key, point) != PlaceCheck.REJECTED) return false
        cache.remove(key)
        return true
    }

    /**
     * 장부 기록의 좌표 — **저장된 실제 GPS 를 최우선**으로 쓴다 (v1.1.1).
     * GPS 가 없거나 **그 칸의 지명과 너무 멀리 떨어진**(잘못 찍힌) 칸만 지명으로 찾는다 (v1.1.17).
     */
    fun coordsOf(ride: Ride, slot: DayReportCalc.Slot): GeoPoint? {
        // v1.1.17 — 저장된 GPS 도 **그 칸의 지명과 어울릴 때만** 믿는다 (도착지 GPS 가 출발지에 찍힌 값)
        val own = validGpsOf(ride, slot)
        // 한 지명 = 한 자리 (v1.1.11) — 그 이름의 대표 좌표가 따로 있으면 그것을 쓴다
        val name = placeNameOf(ride, slot)
        val pin = pinned[name]
        if (pin != null && (own == null || run {
                PlacePick.distanceKm(own.lat, own.lng, pin.lat, pin.lng) > SAME_NAME_KM
            })
        ) {
            return pin
        }
        // GPS 를 버렸으면 [prime] 이 찾아 둔 지명 좌표를 쓴다 (지오코딩을 다시 타지 않는다)
        return own ?: cachedPoint(name)
    }

    /**
     * 하루 기록을 **콜 순서대로 미리 풀어** 캐시에 채운다 (v1.1.1 → v1.1.5 기준점 정리).
     *
     * 콜 순서대로 한 번만 훑으면서
     *  - **출발지**는 내가 있는 자리(직전 콜 도착지 · 첫 콜이면 기기 마지막 위치)를 기준으로,
     *  - **도착지**는 다음 콜의 출발지(저장 GPS·콜밭·이미 찾은 좌표)를 힌트로,
     * 고른다. 도착지를 찾으면 그 자리가 다음 콜의 '내 위치'가 된다 — 실제로 운행한 순서 그대로다.
     */
    fun prime(rides: List<Ride>, cutoffHour: Int = 12) {
        val ordered = rides.sortedBy { DayReportCalc.shiftMinutes(it.timeMillis, cutoffHour) }
        // v1.1.34 — 첫 콜 기준점은 **그날 기록의 가장 이른 실제 GPS** 부터 본다.
        //  기기의 마지막 위치는 '리포트를 보고 있는 지금' 어디인지라, 하루를 다 돌고 도착지(아산)에 있을 때 보면
        //  첫 콜 출발지(`내정로107번길`, 분당 정자동)가 아산 기준으로 찾아진다 (2026-12-21 제보).
        //  v1.1.17 — 지명과 어울리지 않는 저장 GPS(도착지가 출발지에 찍힌 것)는 기준점으로도 쓰지 않는다
        firstValidDayGps(ordered)?.let { anchor = it }
        var here: GeoPoint? = anchor
        // 저장된 GPS 가 지명과 어울리면 지오코딩을 아예 건너뛴다 (v1.1.1) — 이름에는 그 좌표를 기억해 둔다
        fun gpsOf(ride: Ride, slot: DayReportCalc.Slot): GeoPoint? = validGpsOf(ride, slot)
        fun cachedOrNull(name: String, point: GeoPoint?): GeoPoint? {
            if (point == null) return null
            if (name.isNotBlank() && !cache.containsKey(name.trim())) remember(name.trim(), point)
            return point
        }
        ordered.forEachIndexed { index, ride ->
            // 한 지명 = 한 자리 (v1.1.11) — 그날 실제 GPS 를 이름별로 모아 둔다
            rememberGps(ride.fromPlace, gpsOf(ride, DayReportCalc.Slot.FROM))
            rememberGps(ride.toPlace, gpsOf(ride, DayReportCalc.Slot.TO))
            // v1.1.35 (Rule A) — 경유지가 있는 콜은 경유지를 **먼저** 찾아 출발지의 로컬 기준점으로 쓴다.
            //  출발지 GPS 가 없을 때 도착지·다음 콜 GPS(12/21 ① 은 둘 다 이천)를 기준점으로 잡으면
            //  도로명 출발지(`내정로107번길`)가 그 시의 fuzzy 로 끌려간다 — 같은 콜 경유지(`백현동`, 판교)를 먼저 본다.
            val ownFromGps = gpsOf(ride, DayReportCalc.Slot.FROM)
            val viaFirst = if (ownFromGps == null && ride.viaPlace.isNotBlank()) {
                resolveViaFirst(ride)
            } else null
            // 출발 — 내가 있는 자리 기준
            //  v1.1.8 — 장부의 짧은 지명(`화정동`)에 콜카드 원문(`경기 고양 덕양구 화정동`)이 있으면 그것으로 찾는다
            val from = cachedOrNull(ride.fromPlace, ownFromGps)
                ?: resolveFor(
                    callPlaceOf(ride, DayReportCalc.Slot.FROM) ?: ride.fromPlace,
                    ride.gross,
                    hint = null,
                    ref = viaFirst ?: here ?: referencePoint(),
                    alias = ride.fromPlace,
                    // v1.1.22 — 출발지는 요금과 상관없이 **내가 그때 있는 자리**에서 가까운 후보다
                    preferNearby = true,
                    // v1.1.35 (Rule B) — 경유지의 시·구(`성남시 분당구 내정로107번길`)도 함께 묻는다
                    localAnchors = listOfNotNull(viaFirst),
                    // v1.1.42 — 원문의 `상세:` 공식 주소 — 긴 건물 이름이 다른 동네로 풀리면 이 주소로 다시 찾는다
                    detail = callDetailOf(ride, DayReportCalc.Slot.FROM)
                )
            // 도착 — 다음 콜 출발지 기준
            val next = ordered.getOrNull(index + 1)
            val nextFrom = next?.let {
                knownPoint(it.fromPlace) ?: validGpsOf(it, DayReportCalc.Slot.FROM)
            }
            // 경유지와 도착지가 한 콜에 같이 있으면 **같은 시로 묶이는 짝**을 먼저 본다 (`원시 → 성곡동`)
            if (ride.viaPlace.isNotBlank() && !cache.containsKey(ride.toPlace.trim()) &&
                !cache.containsKey(ride.viaPlace.trim())
            ) {
                pairFor(ride, nextFrom)?.let { pair ->
                    remember(ride.viaPlace.trim(), GeoPoint(pair.first.lat, pair.first.lng))
                    remember(ride.toPlace.trim(), GeoPoint(pair.second.lat, pair.second.lng))
                }
            }
            val to = cachedOrNull(ride.toPlace, gpsOf(ride, DayReportCalc.Slot.TO))
                ?: resolveFor(
                    callPlaceOf(ride, DayReportCalc.Slot.TO) ?: ride.toPlace,
                    ride.gross,
                    hint = nextFrom,
                    ref = from ?: here ?: referencePoint(),
                    alias = ride.toPlace,
                    detail = callDetailOf(ride, DayReportCalc.Slot.TO)
                )
            resolveFor(
                callPlaceOf(ride, DayReportCalc.Slot.VIA) ?: ride.viaPlace,
                ride.gross,
                hint = to ?: from,
                ref = from ?: here,
                alias = ride.viaPlace,
                detail = callDetailOf(ride, DayReportCalc.Slot.VIA)
            )
            // 도착지를 찾았으면 다음 콜은 그 자리에서 시작한다
            here = to ?: validGpsOf(ride, DayReportCalc.Slot.TO) ?: from ?: here
        }
        // 다 풀고 나서 — 같은 이름이 두 군데로 그려지지 않게 GPS 좌표로 한 번 맞춘다 (v1.1.11)
        pinGpsNames()
    }

    /**
     * 그날 기록에 저장된 실제 GPS 중 **가장 이른 것** — 콜 순서대로 출발지 → 도착지 (v1.1.34).
     *
     * 첫 콜 출발지의 기준점(‘내가 그때 있던 자리’)은 지금 기기 위치가 아니라 이 좌표다.
     * 기기 위치는 하루가 끝난 뒤의 자리(도착지)라, 멀리 간 날에는 첫 콜을 엉뚱한 동네로 끌어간다.
     */
    private fun firstValidDayGps(ordered: List<Ride>): GeoPoint? {
        ordered.forEach { ride ->
            validGpsOf(ride, DayReportCalc.Slot.FROM)?.let { return it }
            validGpsOf(ride, DayReportCalc.Slot.TO)?.let { return it }
        }
        return null
    }

    /**
     * 경유지([ride.viaPlace])를 출발지보다 **먼저** 찾는다 — 출발지의 로컬 기준점으로 쓰기 위해서다 (v1.1.35 · Rule A).
     *
     * 12/21 ① `내정로107번길 → 백현동(판교) → 장호원`: 출발지 GPS 가 없어 기준점이 이천(도착지·다음 콜)으로
     * 잡히자 `이천시 내정로107번길` fuzzy 가 채택됐다. 같은 콜의 경유지 `백현동` 은 판교에 한 곳뿐이라
     * 이름만으로 한 자리로 모인다 — 그 자리를 기준점으로 삼으면 출발지가 분당 정자동으로 바로 잡힌다.
     *
     * 저장한 콜밭·내장 콜밭에 있으면 네트워크 없이, 없으면 **전국 후보가 한 권역**(첫 후보에서
     * [VIA_CLUSTER_KM] 안)으로 모일 때만 먼저 쓴다. 동명이인이 여럿이면 null — 기존처럼 출발지·도착지 뒤에 찾는다.
     */
    private fun resolveViaFirst(ride: Ride): GeoPoint? {
        val viaName = callPlaceOf(ride, DayReportCalc.Slot.VIA) ?: ride.viaPlace
        val key = viaName.trim()
        if (key.isEmpty()) return null
        cache[key]?.let { return it }
        fromMySpots(key)?.let { return rememberVia(ride, key, it) }
        fromBuiltIn(key)?.let { return rememberVia(ride, key, it) }
        if (geocodeSpent >= geocodeBudgetMillis) {
            geocodeStarved = true
            return null
        }
        val started = clock()
        // 기준점을 주지 않는다 — 지금 기준점(이천)이 도로명 출발지를 끌고 간 그 자리다. 이름만으로 한곳인지 본다
        val raw = runCatching { lookup(key, null) }.getOrDefault(emptyList())
        geocodeSpent += clock() - started
        val candidates = raw.filter { PlacePick.plausible(it.first, it.second) }
            .map { PlacePick.Candidate(it.first, it.second) }
            .distinctBy { "${it.lat},${it.lng}" }
        val first = candidates.firstOrNull() ?: return null
        val oneCluster = candidates.all {
            PlacePick.distanceKm(it.lat, it.lng, first.lat, first.lng) <= VIA_CLUSTER_KM
        }
        if (!oneCluster) return null
        return rememberVia(ride, key, GeoPoint(first.lat, first.lng))
    }

    /** 먼저 찾은 경유지를 장부의 짧은 지명으로도 기억한다 (v1.1.35) */
    private fun rememberVia(ride: Ride, key: String, point: GeoPoint): GeoPoint {
        remember(key, point, ride.viaPlace)
        return point
    }

    /** 이름별로 그날 실제 GPS 를 모아 둔다 (v1.1.11) */
    private fun rememberGps(name: String, point: GeoPoint?) {
        if (point == null) return
        val key = name.trim()
        if (key.isEmpty()) return
        val list = gpsByName.getOrPut(key) { ArrayList(2) }
        if (list.none { PlacePick.distanceKm(it.lat, it.lng, point.lat, point.lng) <= SAME_NAME_KM }) {
            list.add(point)
        }
    }

    /**
     * 이름별 GPS 가 **한 자리로 모이는** 지명만 대표 좌표로 삼는다 (v1.1.11).
     *
     * 같은 이름이 실제로 두 동네(동명이인)인 날은 GPS 끼리도 멀어 손대지 않는다 — 그런 날은
     * 콜카드 원문([callPlaceOf])이 시·구를 붙여 가른다. 한 자리로 모이는데 이름으로 찾은 좌표가
     * 멀면 그쪽이 틀린 것이므로 GPS 로 바로잡고, 같은 이름을 쓰는 다른 콜도 같은 자리로 그린다.
     */
    private fun pinGpsNames() {
        gpsByName.forEach { (name, points) ->
            val anchor = points.firstOrNull() ?: return@forEach
            val onePlace = points.all {
                PlacePick.distanceKm(it.lat, it.lng, anchor.lat, anchor.lng) <= SAME_NAME_KM
            }
            if (!onePlace) return@forEach
            pinned[name] = anchor
            val known = cache[name]
            if (known == null ||
                PlacePick.distanceKm(known.lat, known.lng, anchor.lat, anchor.lng) > SAME_NAME_KM
            ) {
                cache[name] = anchor
            }
        }
    }

    /** 이름의 좌표를 **지오코딩 없이** 알 수 있으면 (캐시·내 콜밭·내장 콜밭) — 다음 콜 힌트로 쓴다 */
    private fun knownPoint(name: String?): GeoPoint? {
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return null
        return cachedPoint(key) ?: fromMySpots(key) ?: fromBuiltIn(key)
    }

    /** 한 콜의 경유지–도착지가 같은 권역으로 묶이는 짝 — 없으면 null */
    private fun pairFor(ride: Ride, hint: GeoPoint?): Pair<PlacePick.Candidate, PlacePick.Candidate>? {
        if (geocodeSpent >= geocodeBudgetMillis) {
            geocodeStarved = true
            return null
        }
        val started = clock()
        val pair = runCatching {
            val ref = referencePoint() ?: anchor
            val viaCandidates = candidatesOf(ride.viaPlace, ref)
            val toCandidates = candidatesOf(ride.toPlace, ref)
            PlacePick.choosePair(
                viaCandidates = viaCandidates,
                toCandidates = toCandidates,
                refLat = ref?.lat,
                refLng = ref?.lng,
                hintLat = hint?.lat,
                hintLng = hint?.lng,
                fareWon = ride.gross
            )
        }.getOrNull()
        geocodeSpent += clock() - started
        return pair
    }

    /**
     * 이름의 후보들 — 기준점 박스 + 전국, 행정 접미사가 생략된 지명은 `원시동`·`원시읍`·`원시면` 도 함께,
     * 붙여 쓴 `시·군+읍·면·동` 은 나눈 이름(`여주 가남읍`)도 함께 (v1.1.5).
     * Geocoder 를 여러 번 부르므로 워커 스레드에서만 쓴다.
     */
    private fun candidatesOf(name: String, ref: GeoPoint? = referencePoint() ?: anchor): List<PlacePick.Candidate> {
        val out = LinkedHashMap<String, PlacePick.Candidate>()
        fun add(list: List<Pair<Double, Double>>) {
            list.forEach { (lat, lng) ->
                if (PlacePick.plausible(lat, lng)) out["$lat,$lng"] = PlacePick.Candidate(lat, lng)
            }
        }
        val queries = ArrayList<String>(PlacePick.nameVariants(name))
        PlacePick.regionSplits(name).forEach { split -> queries.addAll(PlacePick.splitQueries(split)) }
        // v1.1.51 — 붙여 쓴 시·군·구(`광주고산동.오포자이디오브4블록405동`)도 시·군을 붙여 다시 묻는다
        //  (`광주 고산동`·`광주시 고산동`). 원문 하나만 물으면 기기 Geocoder 가 의정부 고산동만 돌려줬다
        val town = embeddedTown(name)
        if (town.isNotEmpty()) queries.addAll(PlacePick.hintTownQueries(name, town))
        queries.distinct().forEach { variant -> add(lookup(variant, ref)) }
        return out.values.toList()
    }

    /**
     * 접미사 없이 쓴 동네 이름(`장호원`)의 후보를 **질의 꼴**로 나눠 모은다 (v1.1.37).
     *
     * - `titled` — 이름에 행정 접미사를 붙이거나 시·군을 나눠 만든 질의(`장호원읍`·`장호원동`·`여주 가남읍`)
     *   결과. 질의 자체가 행정구역 이름 꼴이다.
     * - `plain` — 사용자가 쓴 이름 그대로의 질의(`장호원`). 같은 글자가 든 사업장
     *   (`장호원숯불갈비` · 수원 구운동)이 fuzzy 로 섞여 들어와, 기준점에 가깝다는 이유로 진짜 읍을 이긴다.
     *
     * 실기기 제보(2026-12-22)에서 v1.1.36 은 이 둘을 한 더미로 두고 가장 가까운 후보를 골랐다 —
     * 주소 확인(역변환)이 UNKNOWN 으로 돌아오면 사업장 fuzzy 가 그대로 남았다. 이제 [doGeocode] 는
     * `titled` 를 먼저 보고, `plain` 은 `titled` 후보가 없을 때만 본다.
     *
     * @return (titled, plain) — 같은 좌표는 먼저 담긴 쪽이 이긴다
     */
    private fun candidatesByKind(
        name: String,
        ref: GeoPoint?
    ): Pair<List<PlacePick.Candidate>, List<PlacePick.Candidate>> {
        val titled = LinkedHashMap<String, PlacePick.Candidate>()
        val plain = LinkedHashMap<String, PlacePick.Candidate>()
        fun add(out: MutableMap<String, PlacePick.Candidate>, list: List<Pair<Double, Double>>) {
            list.forEach { (lat, lng) ->
                if (PlacePick.plausible(lat, lng)) out.putIfAbsent("$lat,$lng", PlacePick.Candidate(lat, lng))
            }
        }
        val bare = name.trim()
        PlacePick.nameVariants(name).forEach { variant ->
            if (variant.trim() == bare) add(plain, lookup(variant, ref)) else add(titled, lookup(variant, ref))
        }
        PlacePick.regionSplits(name).forEach { split ->
            PlacePick.splitQueries(split).forEach { q -> add(titled, lookup(q, ref)) }
        }
        return titled.values.toList() to plain.values.toList()
    }

    /**
     * 장부에 짧게 적힌 지명(`화정동`)을 **콜카드가 읽힌 원문**(`경기 고양 덕양구 화정동`)으로 넓힌다 (v1.1.8).
     *
     * 원문이 없거나, 짧은 지명을 담고 있지 않으면(다른 콜을 읽은 줄) `null` — 부르는 쪽이 장부 글자를 쓴다.
     */
    private fun callPlaceOf(ride: Ride, slot: DayReportCalc.Slot): String? {
        val short = when (slot) {
            DayReportCalc.Slot.FROM -> ride.fromPlace
            DayReportCalc.Slot.VIA -> ride.viaPlace
            DayReportCalc.Slot.TO -> ride.toPlace
        }.trim()
        val call = callPlaces[ride.id] ?: return null
        val full = when (slot) {
            DayReportCalc.Slot.FROM -> call.from
            DayReportCalc.Slot.VIA -> call.via
            DayReportCalc.Slot.TO -> call.to
        }.trim()
        if (short.isEmpty() || full.isEmpty()) return null
        val tightShort = PlacePick.squeeze(short)
        val tightFull = PlacePick.squeeze(full)
        if (tightShort.isEmpty() || tightFull == tightShort) return null
        // 원문이 장부의 짧은 지명을 담고 있을 때만 쓴다 — 다른 콜의 글자로 점을 옮기지 않는다
        if (!tightFull.contains(tightShort)) return null
        // v1.1.42 — 예전 버전이 `seen_calls` 에 그대로 남긴 원문(`경유/ 정자동백궁프라자1차지하1층>이매동106-6> 상세:…`)을
        //  지오코딩에 그대로 넘기면 기기 Geocoder 가 서울 도심을 돌려준다(실기기 제보 2026-12-27
        //  `"분당정자시작이었는데"`). `경유/`·`>` 사슬·`상세:`·`,` 꼬리를 정리한 **한 곳 이름**만 돌려준다.
        val query = PlaceNormalizer.callQueryPlace(full)
        if (query.isEmpty() || PlacePick.squeeze(query) == tightShort) return null
        return query
    }

    /**
     * 콜카드 원문 같은 줄에 붙어 있던 `상세:` **공식 주소** (v1.1.42) — 없으면 null.
     *
     * 예) `경유/ 정자동백궁프라자1차지하1층>이매동106-6> 상세:경기 성남시 분당구 정자동 159-1 백궁프라자1차`
     * → `경기 성남시 분당구 정자동 159-1 백궁프라자1차`.
     * 긴 건물 이름(`정자동백궁프라자1차지하1층`)이 다른 동네로 풀리거나 못 찾았을 때
     * 이 주소로 한 번 더 찾는다([resolveFallback]).
     */
    private fun callDetailOf(ride: Ride, slot: DayReportCalc.Slot): String? {
        val call = callPlaces[ride.id] ?: return null
        val full = when (slot) {
            DayReportCalc.Slot.FROM -> call.from
            DayReportCalc.Slot.VIA -> call.via
            DayReportCalc.Slot.TO -> call.to
        }.trim()
        if (full.isEmpty()) return null
        return PlaceNormalizer.callDetailAddress(full).takeIf { it.isNotEmpty() }
    }

    /**
     * 이름 안에 **행정동이 박혀 있는 긴 지명**의 동네 이름 (v1.1.42) — 아니면 빈 글자.
     *
     * - `정자동백궁프라자1차지하1층` → `정자동`
     * - `이매동106-6` → `이매동`
     * - `경기 성남시 분당구 정자동 159-1 백궁프라자1차` → `정자동`
     * - `역삼동 역삼아이파크207동` → `역삼동`
     * - `정자동`(동 이름 하나뿐) → 빈 글자 — 이건 예전부터 [PlaceNormalizer.dongOf] 으로 다룬다
     *
     * 실기기 제보(2026-12-27): `정자동백궁프라자1차지하1층` 에는 동 이름이 앞머리에 분명히 적혀 있는데도
     * `dongOf` 가 빈 글자를 돌려줘(낱말 전체가 `동` 으로 끝나지 않아서) 주소 확인([checkCandidate])이
     * `UNKNOWN` 으로 미뤄졌고, 기기 Geocoder 가 돌려준 **서울 도심** 좌표가 그대로 채택됐다.
     * 이제 이런 이름은 반드시 주소가 그 동네라고 **확인(CONFIRMED)** 될 때만 쓴다.
     */
    /**
     * **주소 꼴 이름의 시·군·구 단서 + 동네 이름으로 내장 콜밭 주소 글자에서 찾는다** (v1.1.50).
     *
     * `경기 남양주시 다산동 4152-1` → 단서 `[경기, 남양주시]` + 동네 `다산동` → 내장 콜밭
     * `경기 남양주시 다산동 4152-1`(`다산동 셔틀`, 37.605791/127.156949)을 네트워크 없이 찾는다.
     * 기기 Geocoder 가 `다산동` 이 들어간 질의에 서울 중구 다산동만 돌려줘도(또는 예산이 바닥나도)
     * 남양주 다산동으로 떨어진다. 주소 꼴 이름(시·군·구 단서 + 박힌 동네)에만 쓰므로
     * 일반 `화정동`(안산·고양) 을 콜밭 주소로 가로채지는 않는다 (v1.1.8 규칙 유지).
     */
    private fun builtInAddressPoint(name: String): GeoPoint? {
        val hints = PlacePick.adminHints(name)
        if (hints.isEmpty()) return null
        val town = embeddedTown(name)
        if (town.isEmpty()) return null
        val stems = PlacePick.adminStems(hints)
        if (stems.isEmpty()) return null
        val tightTown = PlacePick.squeeze(town)
        val hits = builtIn.filter { spot ->
            val text = PlacePick.squeeze(spot.name + " " + spot.area + " " + spot.city + " " + spot.tip)
            text.contains(tightTown) && stems.all { text.contains(it) }
        }
        if (hits.isEmpty()) return null
        val ref = referencePoint() ?: anchor
        val picked = PlacePick.choose(
            candidates = hits.map { PlacePick.Candidate(it.lat, it.lng) },
            refLat = ref?.lat,
            refLng = ref?.lng,
            hintLat = null,
            hintLng = null,
            fareWon = 0
        ) ?: return null
        return GeoPoint(picked.lat, picked.lng)
    }

    private fun embeddedTown(name: String?): String {
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return ""
        val squeezed = PlacePick.squeeze(key)
        val dong = PlaceNormalizer.dongOf(key)
        if (dong.isNotEmpty() && PlacePick.squeeze(dong) != squeezed) return dong
        val lead = PlacePick.leadingTown(key)
        if (lead.isNotEmpty()) return PlaceNormalizer.dongOf(lead).ifEmpty { lead }
        return ""
    }

    private fun resolveFor(
        name: String?,
        fareWon: Int,
        hint: GeoPoint?,
        ref: GeoPoint? = null,
        /** 찾은 좌표를 **장부의 짧은 지명**으로도 기억할 이름 (v1.1.8) */
        alias: String? = null,
        /** 출발지처럼 "내가 있는 자리"를 묻는 칸 — 가장 가까운 후보를 쓴다 (v1.1.22) */
        preferNearby: Boolean = false,
        /**
         * 기준점·힌트 밖에 시·군·구 재질의에 함께 쓸 자리 (v1.1.35) — 출발지의 경우 같은 콜 경유지.
         * 예) 경유지 `백현동`(판교) → `성남시 분당구 내정로107번길` 도 함께 묻는다.
         */
        localAnchors: List<GeoPoint> = emptyList(),
        /** 콜카드 원문에 붙어 있던 `상세:` 공식 주소 (v1.1.42) — 긴 건물 이름이 안 되면 이 주소로 찾는다 */
        detail: String? = null
    ): GeoPoint? {
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return null
        if (cache.containsKey(key)) {
            val hit = cache[key]
            // v1.1.35 (Rule C) — 도로명인데 주소에 그 도로가 없다고 확인된 캐시는 지우고 다시 찾는다
            if (hit == null || !dropStaleCache(key, hit)) return hit
        }
        geocodeStarved = false
        // v1.1.53 — 내 콜밭·내장 콜밭 다음, 지오코딩 앞에서 전국 법정동 좌표표로 먼저 찾는다
        var point = fromMySpots(key) ?: fromBuiltIn(key)
            ?: townPoint(key, ref, hint, fareWon, preferNearby)
            ?: geocodeSmart(key, fareWon, hint, ref, preferNearby, localAnchors)
            // v1.1.58 — 지오코딩이 실패해도 접두어로 뗀 도로 뿌리(`탄벌`·`양지`)와 같은 동·읍·면이 내장표에 있으면 그 자리로
            ?: roadTownPoint(key, ref, hint, fareWon, preferNearby)
        var starved = geocodeStarved
        // v1.1.42 — 정제한 콜카드 원문(긴 건물 이름 등)으로 못 찾았거나 주소가 다른 동네라 버렸으면
        //  `상세:` 공식 주소 → 이름 안의 동네 → 장부의 짧은 지명(alias) 순서로 확실한 자리를 찾는다.
        //  그래도 `정자동` 처럼 콜밭에 있는 동네 이름은 내장 콜밭 좌표로 반드시 찾는다.
        if (point == null) {
            point = resolveFallback(key, detail, alias, fareWon, hint, ref, preferNearby, localAnchors)
            starved = starved || geocodeStarved
        }
        // v1.1.52 — 시·군·구 단서가 있는 원문(`광주고산동…` → `광주`)으로 찾았는데 확인된 자리를 못 얻었으면
        //  장부의 짧은 지명(`고산동`)도 "일부러 비운 칸"으로 표시한다 — DayReportCalc.build 가 단서 없는
        //  짧은 이름으로 pointOf 2차 폴백(resolver.resolve("고산동"))을 다시 불러 의정부 고산동을 채택하지 못하게.
        if (point == null && PlacePick.adminHints(key).isNotEmpty()) {
            val aliasKey = alias?.trim().orEmpty()
            if (aliasKey.isNotEmpty()) deliberatelyBlocked.add(aliasKey)
        }
        // v1.1.43 — 지오코딩 예산에 막혀 못 찾은 실패는 캐시에 박지 않는다 — 뒤에서 다시 찾을 수 있게
        if (point == null && starved) return null
        return remember(key, point, alias)
    }

    /**
     * 긴 지명·콜카드 원문으로 좌표를 못 얻었을 때의 차선책 (v1.1.42).
     *
     * ① 원문에 붙어 있던 `상세:` 공식 주소 — 가장 정확한 자리다
     * ② 이름 안에 박힌 동네 이름(`정자동백궁프라자1차지하1층` → `정자동`) — 내 콜밭·내장 콜밭·지오코딩
     * ③ 장부의 짧은 지명(`alias`, 보통 이미 ② 와 같은 동네 이름)
     *
     * 어느 것도 못 찾으면 null — 부모가 엉뚱한 좌표를 지어내지 않는다.
     */
    private fun resolveFallback(
        key: String,
        detail: String?,
        alias: String?,
        fareWon: Int,
        hint: GeoPoint?,
        ref: GeoPoint?,
        preferNearby: Boolean,
        localAnchors: List<GeoPoint>
    ): GeoPoint? {
        geocodeStarved = false
        var starvedAny = false
        val detailKey = detail?.trim().orEmpty()
        if (detailKey.isNotEmpty() && PlacePick.squeeze(detailKey) != PlacePick.squeeze(key)) {
            // 주소는 콜밭 이름 맞춤(앞머리 겹침)이 아니라 지오코딩으로만 찾는다 — 주소 확인(checkCandidate) 포함
            val fromDetail = geocodeSmart(detailKey, fareWon, hint, ref, preferNearby, localAnchors)
            if (fromDetail != null) return fromDetail
            starvedAny = starvedAny || geocodeStarved
        }
        val town = embeddedTown(key)
        // v1.1.51 — 이름에 시·군·구 단서(`광주고산동…` → `광주`)가 있으면 동 이름(`고산동`)만으로는 찾지 않는다 —
        //  단서를 버리고 동 이름만 물으면 의정부시 고산동 같은 동명이인이 잡힌다. 시·군을 붙여 확인될 때만 쓴다.
        val hinted = PlacePick.hintTownQueries(key, town)
        val hintsWithTown = hinted.isNotEmpty()
        if (town.isNotEmpty() && PlacePick.squeeze(town) != PlacePick.squeeze(key)) {
            // v1.1.50 — 주소 꼴 이름(`경기 남양주시 다산동 …`)이면 시·군·구 단서로 내장 콜밭 주소에서 먼저 찾는다
            builtInAddressPoint(key)?.let { return it }
            // v1.1.51 — 힌트가 있으면 `광주 고산동`·`광주시 고산동` 처럼 시·군을 붙여 먼저 찾는다
            hinted.forEach { hintName ->
                knownOrFind(hintName, fareWon, hint, ref, preferNearby, localAnchors)?.let { return it }
                starvedAny = starvedAny || geocodeStarved
            }
            if (!hintsWithTown) {
                knownOrFind(town, fareWon, hint, ref, preferNearby, localAnchors)?.let { return it }
                starvedAny = starvedAny || geocodeStarved
            }
        }
        val aliasKey = alias?.trim().orEmpty()
        if (aliasKey.isNotEmpty() && aliasKey != key && aliasKey != town && !hintsWithTown) {
            knownOrFind(aliasKey, fareWon, hint, ref, preferNearby, localAnchors)?.let { return it }
            starvedAny = starvedAny || geocodeStarved
        }
        geocodeStarved = starvedAny
        return null
    }

    /**
     * 이 장부 칸이 **단서 있는 원문으로 찾았지만 확인된 자리를 못 찾아 일부러 비워 둔 칸**인지 (v1.1.52).
     *
     * 예) 콜카드 원문 `광주고산동.오포자이디오브4블록405동|` 은 시·군 단서(`광주`)로 후보를 가렸는데
     * 확인된 자리를 얻지 못해 `null` 이 됐다. 그렇다고 장부의 짧은 지명 `고산동` 만으로 다시 찾으면
     * 의정부시 고산동 같은 동명이인이 찍힌다 — [DayReportCalc.build] 는 이 칸에 한해 `pointOf` 2차 폴백을 묻지 않는다.
     * 원문 자체가 없는 일반·수동 콜(단서 없음)은 false 라 종전처럼 짧은 지명으로 찾는다.
     */
    fun isBlocked(ride: Ride, slot: DayReportCalc.Slot): Boolean {
        val name = placeNameOf(ride, slot)
        return name.isNotEmpty() && name in deliberatelyBlocked
    }

    /** 테스트용 — 이 이름의 결과가 이미 캐시에 "확정"됐는지 (null 실패를 박았는지 확인한다, v1.1.43) */
    internal fun isCachedForTest(name: String): Boolean = cache.containsKey(name.trim())

    /** 캐시 → 내 콜밭 → 내장 콜밭 → 지오코딩 순으로 한 이름을 찾아 캐시에 남긴다 (v1.1.42) */
    private fun knownOrFind(
        name: String,
        fareWon: Int,
        hint: GeoPoint?,
        ref: GeoPoint?,
        preferNearby: Boolean,
        localAnchors: List<GeoPoint> = emptyList()
    ): GeoPoint? {
        geocodeStarved = false
        val key = name.trim()
        if (key.isEmpty()) return null
        if (cache.containsKey(key)) {
            val hit = cache[key]
            if (hit == null || !dropStaleCache(key, hit)) return hit
        }
        // v1.1.53 — 내 콜밭·내장 콜밭 다음, 지오코딩 앞에서 전국 법정동 좌표표로 먼저 찾는다
        val point = fromMySpots(key) ?: fromBuiltIn(key)
            ?: townPoint(key, ref, hint, fareWon, preferNearby)
            ?: geocodeSmart(key, fareWon, hint, ref, preferNearby, localAnchors)
            ?: roadTownPoint(key, ref, hint, fareWon, preferNearby)
        return remember(key, point, starved = geocodeStarved)
    }

    /**
     * **내장 법정동·읍·면 좌표표**에서 지명을 찾는다 (v1.1.53) — 지오코딩(네트워크)을 타지 않는다.
     *
     * 실기기 제보(2026-12-29): 12/28 하루 리포트 ③ `용인구갈동 → 고산동`(콜마너 · 50,000원)이
     * 경기도 광주시 고산동이 아니라 의정부시 고산동(48.3km)으로 찍혔다. v1.1.51·52 가 단서(`광주`)로
     * 의정부 후보는 막았지만, 지하·비행기모드처럼 **기기 Geocoder 가 아무것도 못 주면** 핀은 그대로 비었다.
     * 이제 동·읍·면 이름 5,070곳의 좌표를 앱에 들고 있어, 지오코딩이 실패해도 정확한 자리를 바로 찾는다.
     *
     * 1. 도로명(`언남로29번길`)은 표에 없으므로 건드리지 않는다 → `null`
     * 2. 이름 안의 동·읍·면([embeddedTown], `광주고산동.오포…` → `고산동`) 또는 이름 자체가 동 하나(`고산동`)면
     *    [TownCoords.Index.find] — 같은 이름이 없으면 `~가` 접두 그룹(`성수동` → 성수동1가/2가)
     * 3. 이름에 시·도·시·군·구 단서([PlacePick.adminHints], `광주`·`경기`·`남양주시`)가 있으면 그에 맞는 행만 남긴다.
     *    **단서가 있는데 맞는 행이 0이면 `null`** — `부산시 고산동` 처럼 표에 없는 조합을 다른 동네로 지어내지 않는다
     * 4. 한 행이면 즉시 그 좌표 (지오코딩 시간 예산 0)
     * 5. 여러 행이면 동명이인(`화정동`·`정자동`·`시흥동`) — 기존 [PlacePick.choose] 규칙 그대로
     *    (기준점·다음 콜 힌트·요금·출발지 preferNearby)으로 고르고, 120km 밖뿐이면 `null`
     */
    internal fun townPoint(
        name: String?,
        ref: GeoPoint?,
        hint: GeoPoint?,
        fareWon: Int,
        preferNearby: Boolean
    ): GeoPoint? {
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return null
        if (PlacePick.isRoadName(key)) return null
        val index = townIndex
        if (index.isEmpty) return null
        // 시·도·시·군·구·동을 띄어 쓰지 않고 붙여 쓴 전체 이름(`경기광주시고산동`)은 통째로 찾는다
        index.exact(key)?.let { return GeoPoint(it.lat, it.lng) }
        val squeezed = PlacePick.squeeze(key)
        val town = embeddedTown(key).ifEmpty {
            if (squeezed.endsWith("동") || squeezed.endsWith("읍") || squeezed.endsWith("면")) squeezed else ""
        }
        if (town.isEmpty()) return null
        var rows = index.find(town)
        if (rows.isEmpty()) return null
        val hints = PlacePick.adminHints(key)
        if (hints.isNotEmpty()) {
            rows = rows.filter { row -> hints.all { TownCoords.matchesHint(row, it) } }
            // 단서가 있는데 맞는 행이 0이면 다른 동네 좌표를 지어내지 않는다
            if (rows.isEmpty()) return null
        }
        if (rows.size == 1) return GeoPoint(rows[0].lat, rows[0].lng)
        val picked = PlacePick.choose(
            candidates = rows.map { PlacePick.Candidate(it.lat, it.lng) },
            refLat = (ref ?: nowPoint())?.lat,
            refLng = (ref ?: nowPoint())?.lng,
            hintLat = hint?.lat,
            hintLng = hint?.lng,
            fareWon = fareWon,
            preferNearby = preferNearby
        ) ?: return null
        return GeoPoint(picked.lat, picked.lng)
    }

    private fun remember(key: String, point: GeoPoint?, alias: String? = null, starved: Boolean = false): GeoPoint? {
        // v1.1.43 — 예산에 막혀 못 찾은 실패(null)는 "없는 지명"이 아니다 — 캐시에 박지 않는다
        if (point == null && starved) return null
        cache[key] = point
        // 콜카드 원문으로 **찾았을 때만** 장부의 짧은 지명으로도 같은 자리를 기억한다 (v1.1.8)
        //  — 리포트 표·지도는 `화정동` 같은 장부 글자로 다시 물어보기 때문이다.
        //  원문으로 못 찾았으면 짧은 지명으로 다시 찾을 수 있게 비워 둔다
        val aliasKey = alias?.trim().orEmpty()
        if (point != null && aliasKey.isNotEmpty() && aliasKey != key && !cache.containsKey(aliasKey)) {
            cache[aliasKey] = point
        }
        if (point != null && resolved.none { it.lat == point.lat && it.lng == point.lng }) {
            resolved.add(PlacePick.Candidate(point.lat, point.lng))
        }
        return point
    }

    private fun cachedPoint(name: String?): GeoPoint? {
        val key = name?.trim().orEmpty()
        val point = cache[key]
        // v1.1.35 (Rule C) — 캐시에 남은 도로명 좌표가 주소의 도로 이름과 다르면 버린다
        if (point != null && dropStaleCache(key, point)) return null
        return point
    }

    /** 장부 한 칸의 **지명** — 출발지·도착지·경유 (v1.1.17) */
    private fun placeNameOf(ride: Ride, slot: DayReportCalc.Slot): String = when (slot) {
        DayReportCalc.Slot.FROM -> ride.fromPlace
        DayReportCalc.Slot.TO -> ride.toPlace
        DayReportCalc.Slot.VIA -> ride.viaPlace
    }.trim()

    /** 장부 한 칸에 저장된 **GPS** — 경유지는 저장하지 않는다 */
    private fun storedGps(ride: Ride, slot: DayReportCalc.Slot): GeoPoint? = when (slot) {
        DayReportCalc.Slot.FROM -> ride.fromGps?.let { GeoPoint(it.first, it.second) }
        DayReportCalc.Slot.TO -> ride.toGps?.let { GeoPoint(it.first, it.second) }
        DayReportCalc.Slot.VIA -> null
    }

    /**
     * 저장된 GPS 가 **그 칸의 지명 자리**에 있는지 확인한 좌표 — 아니면 null (v1.1.17).
     *
     * 견줄 지명은 콜카드 원문([callPlaceOf], `경기 고양 덕양구 화정동`)이 있으면 그것과 장부의 짧은 지명
     * 둘 다다 — 원문으로는 후보가 없고 짧은 지명(`정자동`)으로는 후보가 있는 경우에도 잘못된 GPS 를 가려낸다.
     */
    private fun validGpsOf(ride: Ride, slot: DayReportCalc.Slot): GeoPoint? {
        val own = storedGps(ride, slot) ?: return null
        val names = LinkedHashSet<String>(2)
        callPlaceOf(ride, slot)?.trim()?.takeIf { it.isNotEmpty() }?.let { names.add(it) }
        placeNameOf(ride, slot).takeIf { it.isNotEmpty() }?.let { names.add(it) }
        if (names.isEmpty()) return own
        return validGps(own, names)
    }

    /**
     * 저장된 좌표가 **그 칸의 지명 자리**에 있는지 판정한다 — 맞으면 그 좌표, 아니면 null (v1.1.17 → v1.1.18).
     *
     * ① 앱이 이미 가진 후보(내 콜밭·내장 콜밭)에서 [GPS_TRUST_KM] 안이면 그대로 믿는다 — `정자동`·`역삼동`
     * 같은 대부분은 여기서 끝나 네트워크를 타지 않는다.
     *
     * ② 그래도 멀면 그 좌표의 **실제 주소**를 읽어([addressOf]) 지명의 동·읍·면과 견준다 (v1.1.18) — 넓은
     * 읍·면(`포곡읍`, 후보가 8~9km 떨어져 있음)은 거리만으로는 다른 동네를 가릴 수 없기 때문이다.
     * 주소가 딴 동네라고 읽히면(대표적인 잘못 저장된 GPS) 버린다.
     *
     * ③ **v1.1.51 — GPS 우선.** 주소를 못 읽었으면(오프라인·Geocoder 없음·예산 소진) 지명을 지오코딩하지
     * 않고 저장 GPS 를 믿는다. 예전에는 지명 후보를 Geocoder 로 한 번 더 받아 거리로 견줬는데, 그 호출이
     * 다른 동네 후보를 데려와 정상 GPS 를 버리게 했다. 앱이 이미 가진 후보([nearestLocalKm])에서
     * [GPS_NAME_KM] 넘게 떨어진 경우만 다른 동네로 본다.
     *
     * **v1.1.22 순서**: 주소 확인을 거리보다 앞으로 — 후보 목록에 그 동네가 없어도 주소에 그 동·읍·면이 있으면 그 자리다.
     */
    private fun validGps(point: GeoPoint, names: Collection<String>): GeoPoint? {
        // ① 후보 바로 옆이면 그대로 믿는다 — 대부분의 동 이름은 여기서 끝난다 (네트워크 없음)
        val local = nearestLocalKm(point, names)
        if (local != null && local <= GPS_TRUST_KM) return point
        // ② 그 자리의 **실제 주소**가 그 지명의 동·읍·면인지 먼저 확인한다 (v1.1.22 — 거리보다 앞)
        val verdict = addressOf(point)?.let { area -> addressVerdict(area, names) }
        if (verdict == true) return point
        if (verdict == false) {
            // v1.1.51 — 주소가 딴 동네라고 읽혔을 때만 지명 후보를 한 번 받아 **바로 옆**인지 본다
            //  (`이천사동` ↔ 역변환 `대월면 사동리` — 동 이름 표기가 달라 sameDong 이 놓친 경우).
            //  여기서도 아니면 버린다 — 그대로 반환하지 않는다
            val withNetwork = nearestNetworkKm(point, names)
            return if (withNetwork != null && withNetwork <= GPS_TRUST_KM) point else null
        }
        // ③ v1.1.51 — 주소를 못 읽었으면(오프라인·예산 소진) 지명을 지오코딩하지 않고 저장 GPS 를 1순위로 믿는다.
        //  앱이 이미 가진 후보에서 [GPS_NAME_KM] 넘게 떨어진 경우만 다른 동네로 본다.
        if (local == null) return point
        return if (local <= GPS_NAME_KM) point else null
    }

    /**
     * 좌표의 역변환 주소 — 같은 좌표는 한 번만 묻고 기억한다 (v1.1.18).
     *
     * v1.1.22 부터는 앞 지오코딩 예산과 **따로** [addressBudgetMillis] 를 쓴다 — 지오코딩을 많이 한 날에도
     * 저장 GPS 검증이 주소를 못 읽어 엉뚱한 이름 후보로 떨어지는 일이 없게.
     */
    private fun addressOf(point: GeoPoint): String? {
        val key = String.format(java.util.Locale.US, "%.4f,%.4f", point.lat, point.lng)
        if (addressByPoint.containsKey(key)) return addressByPoint[key]
        if (addressSpent >= addressBudgetMillis) return null
        val started = clock()
        val area = runCatching { reverse(point.lat, point.lng) }.getOrNull()
        addressSpent += clock() - started
        addressByPoint[key] = area
        return area
    }

    /**
     * 역변환 주소가 아직 없는데 예산([addressBudgetMillis])이 바닥나 **읽지 못한** 자리인지 (v1.1.43).
     *
     * 예전에는 예산 소진과 "주소를 읽었는데 동네가 없다"를 모두 `UNKNOWN` 하나로 뭉쳐, 동 이름이 박힌
     * 긴 지명([strictTown])이 정상 후보까지 `REJECTED` 로 버렸다 — 12/26 실기기에서 뒤쪽 도착지들이 사라진
     * 원인 중 하나다. 예산 소진은 [PlaceCheck.UNAVAILABLE] 로 따로 표시해 판단을 미룬다.
     */
    private fun addressStarved(point: GeoPoint): Boolean {
        val key = String.format(java.util.Locale.US, "%.4f,%.4f", point.lat, point.lng)
        return !addressByPoint.containsKey(key) && addressSpent >= addressBudgetMillis
    }

    /**
     * 좌표의 **시·군 이름** (`성남시`) — 이웃 정류지 이름을 붙여 지명을 다시 묻는 데 쓴다 (v1.1.22).
     * 같은 좌표는 한 번만 묻고 [addressBudgetMillis] 를 함께 쓴다.
     */
    private fun regionAt(point: GeoPoint): String? {
        val key = String.format(java.util.Locale.US, "%.3f,%.3f", point.lat, point.lng)
        if (regionByPoint.containsKey(key)) return regionByPoint[key]
        if (addressSpent >= addressBudgetMillis) return null
        val started = clock()
        val region = runCatching { regionOf(point.lat, point.lng) }.getOrNull()
            ?.trim()?.takeIf { it.isNotEmpty() }
        addressSpent += clock() - started
        regionByPoint[key] = region
        return region
    }

    /**
     * 역변환 주소가 그 지명 자리인지 — `true` 그 자리 · `false` 다른 동네 · `null` 견줄 수 없음 (v1.1.18).
     *
     * 주소 글자에 지명이 그대로 들어 있으면(`포곡읍` ⊂ `경기도 용인시 처인구 포곡읍 전대리 …`) 그 자리이고,
     * 아니면 **동·읍·면 이름**으로 견준다. 주소의 동네도, 지명의 동네도 알 수 없으면(`여주가남` 처럼 붙여 쓴
     * 지명) 판단하지 않고 `null` 을 돌려 거리 기준으로 넘긴다 — 멀쩡한 GPS 를 버리지 않기 위해서다.
     */
    private fun addressVerdict(area: String, names: Collection<String>): Boolean? {
        val tightArea = PlacePick.squeeze(area)
        if (tightArea.isEmpty()) return null
        names.forEach { name ->
            val tight = PlacePick.squeeze(name)
            if (tight.isNotEmpty() && (tightArea.contains(tight) || tight.contains(tightArea))) return true
            if (PlaceNormalizer.dongOf(name).isNotEmpty() && PlaceNormalizer.sameDong(area, name)) return true
        }
        if (PlaceNormalizer.dongOf(area).isEmpty()) return null
        // 주소의 동네는 아는데 그 지명의 동네와 다르다 — 다른 곳이다 (보정동 ≠ 포곡읍)
        return if (names.any { PlaceNormalizer.dongOf(it).isNotEmpty() }) false else null
    }

    /** 지명 후보 중 저장 좌표에서 **가장 가까운 거리** (km) — 앱이 이미 가진 후보(내 콜밭·내장 콜밭)만, 후보가 없으면 null */
    private fun nearestLocalKm(point: GeoPoint, names: Collection<String>): Double? {
        var nearest: Double? = null
        names.forEach { name ->
            localCandidates(name).forEach { candidate ->
                val km = PlacePick.distanceKm(point.lat, point.lng, candidate.lat, candidate.lng)
                val best = nearest
                if (best == null || km < best) nearest = km
            }
        }
        return nearest
    }

    /**
     * 주소가 딴 동네라고 읽혔을 때만 쓰는 거리 확인 — 기기 Geocoder 후보까지 (v1.1.51).
     * GPS 1순위 원칙상 이 호출은 주소가 "딴 동네"라고 한 경우에만 한다.
     */
    private fun nearestNetworkKm(point: GeoPoint, names: Collection<String>): Double? {
        var nearest: Double? = null
        names.forEach { name ->
            val candidates = ArrayList<PlacePick.Candidate>(localCandidates(name))
            candidates.addAll(lookupCandidates(name))
            candidates.forEach { candidate ->
                val km = PlacePick.distanceKm(point.lat, point.lng, candidate.lat, candidate.lng)
                val best = nearest
                if (best == null || km < best) nearest = km
            }
        }
        return nearest
    }

    /** 기기 `Geocoder` 후보 — 시간 예산([geocodeBudgetMillis]) 안에서 한 지명당 한 번만 (v1.1.17) */
    private fun lookupCandidates(name: String): List<PlacePick.Candidate> {
        val key = name.trim()
        if (key.isEmpty()) return emptyList()
        lookupCandidatesByName[key]?.let { return it }
        val out = LinkedHashMap<String, PlacePick.Candidate>()
        fun add(lat: Double, lng: Double) {
            if (!PlacePick.plausible(lat, lng)) return
            out["$lat,$lng"] = PlacePick.Candidate(lat, lng)
        }
        val ref = referencePoint() ?: anchor
        val queries = ArrayList<String>(PlacePick.nameVariants(key))
        PlacePick.regionSplits(key).forEach { split -> queries.addAll(PlacePick.splitQueries(split)) }
        val town = embeddedTown(key)
        if (town.isNotEmpty()) queries.addAll(PlacePick.hintTownQueries(key, town))
        queries.distinct().forEach { query ->
            if (geocodeSpent >= geocodeBudgetMillis) return@forEach
            val started = clock()
            lookup(query, ref).forEach { (lat, lng) -> add(lat, lng) }
            geocodeSpent += clock() - started
        }
        val list = out.values.toList()
        // 빈 결과도 기억한다 — 같은 지명으로 콜마다 지오코딩을 다시 타지 않게 (결과 없음도 답이다)
        lookupCandidatesByName[key] = list
        return list
    }

    /**
     * 한 지명이 가리킬 수 있는 **로컬 후보** — 동명이인까지 (v1.1.17).
     *
     * 내가 저장한 콜밭 → 내장 콜밭(이름이 서로를 담는 곳·붙여 쓴 지명은 주소 두 조각).
     * 저장 GPS 가 진짜 그 동네에 있는지 견주는 데만 쓰므로 어느 하나를 **고르지 않고** 전부 모은다.
     */
    private fun localCandidates(name: String): List<PlacePick.Candidate> {
        val key = name.trim()
        if (key.isEmpty()) return emptyList()
        localCandidatesByName[key]?.let { return it }
        val out = LinkedHashMap<String, PlacePick.Candidate>()
        fun add(lat: Double?, lng: Double?) {
            if (lat == null || lng == null) return
            if (!PlacePick.plausible(lat, lng)) return
            out["$lat,$lng"] = PlacePick.Candidate(lat, lng)
        }
        mySpots.forEach { spot ->
            if (spot.hasLocation && savedSpotMatches(spot.name, key)) add(spot.lat, spot.lng)
        }
        builtIn.forEach { spot ->
            if (SpotLocator.looseNameMatch(spot, key)) add(spot.lat, spot.lng)
        }
        PlacePick.regionSplits(key).forEach { split ->
            builtIn.forEach { spot ->
                val text = PlacePick.squeeze(spot.name + " " + spot.area + " " + spot.city + " " + spot.tip)
                if (text.contains(split.head) && text.contains(split.tail)) add(spot.lat, spot.lng)
            }
        }
        val list = out.values.toList()
        localCandidatesByName[key] = list
        return list
    }

    /** 저장한 콜밭 이름이 그 지명과 같은 곳으로 볼 수 있는지 — [fromMySpots] 와 같은 규칙 (v1.1.17) */
    private fun savedSpotMatches(saved: String, name: String): Boolean {
        if (PlaceNormalizer.samePlace(saved, name)) return true
        val a = saved.replace(" ", "")
        val b = name.replace(" ", "")
        if (a.isEmpty() || b.isEmpty() || !(a.contains(b) || b.contains(a))) return false
        if (PlaceNormalizer.isBareAreaName(name)) {
            return a.contains(b) || PlaceNormalizer.dongOf(saved) == PlaceNormalizer.dongOf(name)
        }
        return true
    }

    private fun fromMySpots(name: String): GeoPoint? {
        val exact = mySpots.firstOrNull { it.hasLocation && PlaceNormalizer.samePlace(it.name, name) }
        if (exact?.lat != null && exact.lng != null) return GeoPoint(exact.lat, exact.lng)
        // 저장한 이름이 서로를 담고 있어도 같은 곳으로 본다 (`정자동` ↔ `정자동먹자골목`).
        //  단 동 이름 하나뿐인 지명(`삼성동`)은 그 동이 같은 콜밭만 쓴다 — 저장한 `삼성`(상일동)이
        //  강남 `삼성동` 을 가로채 상일동에 찍히던 것을 막는다 (v1.1.11)
        val loose = mySpots.firstOrNull { spot ->
            spot.hasLocation && run {
                val a = spot.name.replace(" ", "")
                val b = name.replace(" ", "")
                if (!(a.isNotEmpty() && b.isNotEmpty() && (a.contains(b) || b.contains(a)))) return@run false
                if (PlaceNormalizer.isBareAreaName(name)) {
                    // 저장한 이름이 그 동 이름을 **담고 있을 때만** (`정자동 먹자골목` ← `정자동`)
                    return@run a.contains(b) || PlaceNormalizer.dongOf(spot.name) == PlaceNormalizer.dongOf(name)
                }
                true
            }
        }
        return if (loose?.lat != null && loose.lng != null) GeoPoint(loose.lat, loose.lng) else null
    }

    /**
     * 내장 콜밭에서 찾기 — ① 이름이 같은 곳 ② **붙여 쓴 지명을 나눠 주소에서 두 조각이 함께 나오는 곳** (v1.1.5).
     *
     * ②는 네트워크 없이 끝난다: `여주가남` → `여주` + `가남` → 주소가 `경기 여주시 가남읍 태평로 …` 인
     * 콜밭(`태평버스정류소`)의 좌표를 쓴다. 그날 다른 콜이 이미 잡아 둔 권역([referencePoint])에
     * 가장 가까운 곳을 고르므로, 같은 이름이 여러 시·군에 있어도 엉뚱한 곳으로 가지 않는다.
     */
    private fun fromBuiltIn(name: String): GeoPoint? {
        // ① 이름이 **같은** 콜밭 — 네트워크 없이 바로 (주소 꼴 이름은 글자가 같을 때만, v1.1.8)
        //  v1.1.42 — **질의 자체가 주소**(`경기 성남시 분당구 정자동 159-1 …` · `서울 강남 청담동`)면 콜밭 이름 맞춤을 건너뛰고 지오코딩에 맡긴다.
        //   `samePlace(spot.area, 이름)` 의 앞머리 겹침(`경기 성남시` ⊂ `경기 성남시 분당구 정자동 …`)이
        //   그 시의 **아무 콜밭이나** 같은 이름으로 만들어 버렸다 — 실기기 12/26 `정자동` 이 그렇게 판교역으로 끌려갔다.
        if (SpotLocator.isAddressName(name) || PlacePick.isAddressQuery(name)) return null
        SpotLocator.exactSpot(builtIn, name)?.let { return GeoPoint(it.lat, it.lng) }
        val ref = referencePoint() ?: anchor
        // ② 이름이 서로를 담는 콜밭 — 여럿이면 **기준점에 가까운 곳** (첫 줄을 그냥 집지 않는다, v1.1.8)
        //    주소를 이름으로 담은 줄(`경기 안산시 단원구 화정동 316-2`)은 여기에 오지 않는다
        val byName = builtIn.filter { spot -> SpotLocator.looseNameMatch(spot, name) }
        if (byName.isNotEmpty()) {
            val picked = PlacePick.choose(
                candidates = byName.map { PlacePick.Candidate(it.lat, it.lng) },
                refLat = ref?.lat,
                refLng = ref?.lng,
                hintLat = null,
                hintLng = null,
                fareWon = 0
            )
            if (picked != null) return GeoPoint(picked.lat, picked.lng)
        }
        val splits = PlacePick.regionSplits(name)
        if (splits.isEmpty()) return null
        splits.forEach { split ->
            val hits = builtIn.filter { spot ->
                val text = PlacePick.squeeze(spot.name + " " + spot.area + " " + spot.city + " " + spot.tip)
                text.contains(split.head) && text.contains(split.tail)
            }
            if (hits.isEmpty()) return@forEach
            val candidates = hits.map { PlacePick.Candidate(it.lat, it.lng) }
            val picked = PlacePick.choose(
                candidates = candidates,
                refLat = ref?.lat,
                refLng = ref?.lng,
                hintLat = null,
                hintLng = null,
                fareWon = 0
            ) ?: return@forEach
            return GeoPoint(picked.lat, picked.lng)
        }
        return null
    }

    /**
     * 후보 좌표가 그 지명 자리인지 주소로 본 결과 (v1.1.35 → v1.1.43 `UNAVAILABLE`).
     * - `UNAVAILABLE` — 역변환 예산이 바닥나 **읽지 못했다**. `UNKNOWN`(읽었지만 견줄 수 없다)과 달리
     *   동 이름이 박힌 긴 지명([strictTown])도 이때는 후보를 버리지 않는다.
     */
    private enum class PlaceCheck { CONFIRMED, REJECTED, UNKNOWN, UNAVAILABLE }

    /**
     * 후보 좌표가 이 지명 자리인지 역변환 주소로 판정한다 (v1.1.35 · Rule B).
     *  - `CONFIRMED`: 주소에 그 지명(이름·동 이름·도로 이름)이 있다
     *  - `REJECTED` : 주소를 읽었는데 다른 곳이다 (그 도로 이름이 없다 · 동이 다르다)
     *  - `UNKNOWN`  : 주소를 못 읽었거나(오프라인·예산 소진) 견줄 거리가 없다 — 판단 보류
     *
     * 도로명(`내정로107번길`)은 동 이름이 없어 [addressVerdict] 로는 가릴 수 없다 — 주소에
     * **그 도로 이름**(`PlacePick.roadInAddress`)이 있어야 그 자리다. `경기도 이천시 중리동 100`
     * 처럼 도로 이름이 없는 주소는 `REJECTED` 다.
     *
     * v1.1.36 — **접미사 없이 쓴 동네 이름**([PlacePick.isBareTownName], `장호원` = 장호원읍)도 같은 이유로
     * 동 이름이 없어(동글자 포함 검사만으로는) 거를 수 없었다. 게다가 기기 역변환 첫 줄에는 사업장 이름이
     * 글이 있어(`장호원숯불갈비, 14, 구운동, 권선구, 수원시, 경기도`) `장호원` 글자가 그대로 들어 있다 —
     * 그래서 글자 포함이 아니라 **주소의 동네 이름**([PlaceNormalizer.dongOf] → `구운동`)과 견준다.
     * `장호원` ↔ `장호원읍` ✓ · `장호원` ↔ `구운동` ✗(사업장 fuzzy). 동네 토막이 없는 주소(도로명만)일 때만
     * 글자로 견준다.
     */
    private fun checkCandidate(name: String, point: GeoPoint): PlaceCheck {
        // v1.1.43 — 예산 소진으로 주소를 못 읽은 것과 "읽었는데 다른 동네"를 가른다
        if (addressStarved(point)) return PlaceCheck.UNAVAILABLE
        val area = addressOf(point) ?: return PlaceCheck.UNKNOWN
        val tightArea = PlacePick.squeeze(area)
        val tightName = PlacePick.squeeze(name)
        // v1.1.50 — 이름에 시·도·시·군·구가 적혀 있으면(`경기 남양주시 다산동 …`) 역변환 주소가 **그 행정 지역**인지 먼저 본다.
        //  예전에는 동 이름(`다산동`)만 견주어 서울 중구 다산동 후보도 "확인됨"이 되어, 출발지에 가까운 서울이 그려졌다
        //  (실기기 2026-12-29 `창곡동 → 다산동`, 사용자: `"창곡에서다산이 남양주다"` · `"주소있는건주소로매치안돼?"`).
        //  역변환 주소에 시·군·구가 아예 없으면(행정 글자 못 읽음) 종전처럼 동 이름으로 견준다.
        val hints = PlacePick.adminHints(name)
        if (hints.isNotEmpty() && PlacePick.areaHasAdmin(area) && !PlacePick.regionMatchesHint(area, hints)) {
            return PlaceCheck.REJECTED
        }
        if (PlacePick.isRoadName(name)) {
            return if (PlacePick.roadInAddress(name, area)) PlaceCheck.CONFIRMED else PlaceCheck.REJECTED
        }
        // v1.1.36 — 접미사 없는 동네 이름(`장호원`·`원시`·`여주가남`)은 주소의 **동네 이름**과 견준다
        if (PlacePick.isBareTownName(name)) {
            val town = PlaceNormalizer.dongOf(area)
            if (town.isEmpty()) {
                return if (tightName.isNotEmpty() && tightArea.contains(tightName)) PlaceCheck.CONFIRMED
                else PlaceCheck.UNKNOWN
            }
            return if (PlacePick.townMatchesName(name, town)) PlaceCheck.CONFIRMED else PlaceCheck.REJECTED
        }
        if (tightName.isNotEmpty() && tightArea.contains(tightName)) return PlaceCheck.CONFIRMED
        // v1.1.42 — `정자동백궁프라자1차지하1층` 처럼 동 이름이 **박힌 긴 지명**은 [embeddedTown] 으로 동네를 꺼낸다
        val town = embeddedTown(name).ifEmpty { PlaceNormalizer.dongOf(name) }
        if (town.isNotEmpty()) {
            if (PlaceNormalizer.sameDong(area, town)) return PlaceCheck.CONFIRMED
            if (PlaceNormalizer.dongOf(area).isNotEmpty()) {
                // 읍·면 아래 `리` 이름(`이천사동` → `사동` ↔ `대월면 사동리`)도 같은 동네다 (v1.1.36)
                if (PlacePick.addressHasTown(area, town)) return PlaceCheck.CONFIRMED
                return PlaceCheck.REJECTED
            }
        }
        return PlaceCheck.UNKNOWN
    }

    /**
     * 시·군을 붙여 찾은 후보가 **그 지명이 실제로 있는 자리**인지 역변환 주소로 확인한다 (v1.1.31).
     *
     * 실기기 제보(2026-12-19 `양재동 → 대장동` 리포트): ④ `문정동 → 죽전동` 의 출발지 `문정동` 이
     * 서울 송파구 문정동(진짜: 직전 도착지 하남 학암동에서 3.7km)이 아니라 **하남시 풍산지구 쪽**에 찍혀
     * 운행 거리가 25.7km(실제 직선 ~18km)로 부풀었다. 직전 도착지 `학암동` 이 하남시라서 시·군을 붙여
     * `하남시 문정동` 을 물었고, 없는 조합이라 기기 Geocoder 가 그 시의 아무 자리(하남시 덕풍동)를
     * 돌려줬는데, 예전에는 그 결과를 그대로 썼다. 주소에 그 동·읍·면이 없으면 버린다 — 주소를
     * 못 읽으면(오프라인) 예전처럼 그대로 믿는다.
     *
     * v1.1.34 — **도로명 지명**([PlacePick.isRoadName], `내정로107번길`·`수레실길`)은 동 이름이 없어서
     * [addressVerdict] 가 `null`(판단 미룸)을 돌려준다. 그런데 시·군을 붙여 물은 `아산시 내정로107번길`
     * 처럼 **없는 도로**라도 기기 Geocoder 는 그 시의 아무 자리를 fuzzy 로 돌려주므로, 그 주소에
     * **그 도로 이름이 그대로 있어야만** 받는다 (2026-12-21 ① `내정로107번길` → 아산 제보).
     *
     * v1.1.35 — 도로명은 주소를 **못 읽었을 때에도 받지 않는다**([checkCandidate] == CONFIRMED 만).
     *  역변환 예산이 떨어졌거나 역변환이 실패하면 v1.1.34 검사는 그냥 통과시켰고, 12/22 실기기에서
     *  `이천시 내정로107번길` fuzzy 가 그 틈으로 들어와 ① 을 이천시에 찍었다.
     *
     * v1.1.36 — 사업장 이름에 지명 글자가 들어 있는 fuzzy(`장호원숯불갈비` = 수원 구운동)를 거르도록
     *  접미사 없는 동네 이름도 [checkCandidate] 로 주소의 동네 이름과 견준다.
     */
    private fun verifiedByName(name: String, candidates: List<PlacePick.Candidate>): List<PlacePick.Candidate> {
        if (candidates.isEmpty()) return candidates
        if (PlacePick.isRoadName(name)) {
            return candidates.filter { c ->
                checkCandidate(name, GeoPoint(c.lat, c.lng)) == PlaceCheck.CONFIRMED
            }
        }
        // v1.1.42 — 이름 안에 동네가 박힌 긴 지명(`정자동백궁프라자1차지하1층`)은 주소로 그 동네가 확인될 때만 받는다
        val strict = embeddedTown(name).isNotEmpty()
        // v1.1.52 — 시·군·구 단서가 있는 이름(`광주고산동…`)은 역변환 예산 소진(UNAVAILABLE)도 통과시키지 않는다
        val hasAdminHints = PlacePick.adminHints(name).isNotEmpty()
        return candidates.filter { c ->
            val verdict = checkCandidate(name, GeoPoint(c.lat, c.lng))
            when {
                verdict == PlaceCheck.CONFIRMED -> true
                // v1.1.43 — 역변환 예산 소진으로 못 읽은 것뿐이면(오프라인 UNKNOWN 과 같은 처지) 버리지 않는다
                //  — 단, 시·군·구 단서가 있는 이름은 예외다 (v1.1.52)
                verdict == PlaceCheck.UNAVAILABLE -> !hasAdminHints
                strict -> false
                else -> verdict != PlaceCheck.REJECTED
            }
        }
    }

    /**
     * 시·군을 붙여 다시 물은 후보([candidate])가 기본 후보([picked])를 이길 자격이 있는지 (v1.1.35).
     *
     * 주소로 **확인된**(CONFIRMED) 후보만, 확인되지 않은(UNKNOWN) 기본 후보를 이길 수 있다.
     * 기본 후보가 주소로 확인됐는데 보완 후보가 확인되지 않았으면 보완 후보는 버린다 —
     * `장호원`(이천)을 경유지 `백현동`(판교) 기준으로 찾을 때 `성남시 분당구 장호원` fuzzy 가
     * 훨씬 가깝다는 이유만으로 이기지 못하게. 둘 다 확인되지 않으면(오프라인) 가까운 쪽 그대로다.
     */
    private fun canOverrideByName(name: String, candidate: GeoPoint, picked: GeoPoint?): Boolean {
        if (picked == null) return true
        if (checkCandidate(name, candidate) == PlaceCheck.CONFIRMED) return true
        return checkCandidate(name, picked) != PlaceCheck.CONFIRMED
    }

    /**
     * 시·군을 붙여 찾은 후보가 기존 후보보다 **기준점·다음 정류지에 가까운지** (v1.1.22).
     *
     * 둘 중 가까운 쪽 거리로 견주고 1km 여유를 둔다 — 같은 동네의 다른 지점 차이로 뒤집히지 않게.
     */
    private fun isCloserToAnchors(
        point: GeoPoint,
        picked: GeoPoint?,
        ref: GeoPoint,
        hint: GeoPoint?
    ): Boolean {
        fun anchorKm(p: GeoPoint): Double {
            val atRef = PlacePick.distanceKm(p.lat, p.lng, ref.lat, ref.lng)
            val atHint = hint?.let { PlacePick.distanceKm(p.lat, p.lng, it.lat, it.lng) } ?: Double.MAX_VALUE
            return minOf(atRef, atHint)
        }
        if (picked == null) return true
        return anchorKm(point) + 1.0 < anchorKm(picked)
    }

    /**
     * **이웃 정류지의 시·군·구 이름을 붙여** 찾은 후보 (v1.1.22) — `성남시 시흥동`.
     *
     * 동명이인이 많은 동은 한 동네 결과가 Geocoder 결과 여러 건을 채워, 다른 시의 같은 동이 후보 목록에
     * 아예 들어오지 않는다(판교 `시흥동` → 서울 금천구 것만). 직전 도착지·다음 출발지의 시·군을 알면
     * `성남시 시흥동` 으로 물어 그 동네 후보를 확보할 수 있다. 시간 예산이 남았을 때만 묻는다.
     *
     * v1.1.35 — 기준점·힌트 말고 [localAnchors](경유지)의 시·군·구도 함께 묻는다.
     *  12/21 ① `내정로107번길` 출발지를 물을 때 기준점·힌트가 둘 다 이천이어도, 경유지 `백현동` 이 판교라면
     *  `성남시 분당구 내정로107번길` 을 물어 진짜 분당 도로 후보를 확보한다.
     */
    private fun regionQualifiedCandidates(
        name: String,
        ref: GeoPoint,
        hint: GeoPoint?,
        localAnchors: List<GeoPoint> = emptyList()
    ): List<PlacePick.Candidate> {
        val anchors = (localAnchors + listOfNotNull(ref, hint))
            .mapNotNull { point -> regionAt(point)?.let { it to point } }
            .distinctBy { PlacePick.squeeze(it.first) }
            .take(3)
        if (anchors.isEmpty()) return emptyList()
        val out = LinkedHashMap<String, PlacePick.Candidate>()
        anchors.forEach { (region, point) ->
            val query = PlacePick.qualified(region, name) ?: return@forEach
            if (PlacePick.squeeze(query) == PlacePick.squeeze(name)) return@forEach
            addLookup(out, query, point)
        }
        return out.values.toList()
    }

    // ============================================================ v1.1.58 — 시·군 접두어가 붙은 도로명
    // 실기기 제보(2027-01-02 02:00, 1/1 동선 지도): ① `정자동 → 광주탄벌길`(로지) · ② `송정동 → 용인양지로63번길`(콜마너)의
    // 도착지 핀·선이 빠졌다. 진짜 도로는 `경기도 광주시 탄벌길 …`(탄벌동) · `경기도 용인시 처인구 양지읍 양지로63번길 …` 인데
    // 콜 앱이 시·군을 도로명 앞에 붙여 보낸 글자(`광주`+`탄벌길`, `용인`+`양지로63번길`)에는 어느 주소에도 그 도로가 없다.
    // v1.1.58 부터 (1) 접두어를 뗀 도로 이름으로 주소를 견주고([PlacePick.roadToken] · [PlacePick.roadInAddress]) ·
    // 단서를 [PlacePick.adminHints] 에 넣어 지역을 가리며 (2) 내장 법정동 표에서 이 시·군의 시·도·구 이름을 붙인
    // 질의(`경기 광주시 탄벌길` · `용인시 처인구 양지로63번길`)를 한 번 더 묻고 (3) 지오코딩이 실패해도 도로 뿌리와
    // 같은 이름의 동·읍·면([roadTownPoint], `탄벌동` · `양지면`)이 내장표에 있으면 그 자리로 그린다.

    /**
     * 접두어를 뗀 도로명([PlacePick.roadSplit])을 **그 시·군의 시·도·구 이름을 붙인 질의**로 다시 묻는다 (v1.1.58).
     *
     * `광주탄벌길` → `광주시 탄벌길` · `경기 광주시 탄벌길` · `광주 탄벌길` · `경기도 광주시 탄벌길`
     * `용인양지로63번길` → `용인시 처인구 양지로63번길` · `용인시 기흥구 …` · `용인시 수지구 …` · `경기 용인시 처인구 …` ·
     * `용인시 양지로63번길` · `용인 양지로63번길`
     *
     * 띄어 쓰지 않고 붙여 보낸 이름(`용인양지로63번길`)은 그 글자 그대로는 기기 Geocoder 가 찾기 어렵다.
     * 결과는 반드시 역변환 주소로 확인한다([verifiedByName] → [checkCandidate] → [PlacePick.roadInAddress]) —
     * 없는 도로에 대한 fuzzy 는 받지 않는다.
     */
    internal fun roadHintQueries(name: String?): List<String> {
        val split = PlacePick.roadSplit(name) ?: return emptyList()
        val road = split.road
        val hint = split.hint
        val out = LinkedHashSet<String>()
        val admin = hint in PlacePick.AREA_STEMS
        // 내장 법정동 표에서 이 시·군·생활권에 속한 시·도 · 시·군·구
        val hinted = townIndex.towns.filter { TownCoords.matchesHint(it, hint) }
        val sggMatch = hinted.filter { PlacePick.squeeze(it.sgg).startsWith(hint) }
        val source = if (sggMatch.isNotEmpty()) sggMatch else hinted
        val regions = source.map { it.sido to it.sgg }.distinct()
        if (regions.isNotEmpty() && regions.size <= 5) {
            regions.take(4).forEach { (_, sgg) -> out.add("$sgg $road") }
            regions.firstOrNull()?.let { (sido, sgg) -> out.add("$sido $sgg $road") }
        }
        if (admin) {
            out.add("${hint}시 $road")
            out.add("$hint $road")
            // `광주` 는 광주광역시와 이름이 겹친다 — 도를 붙인 질의도 함께 (v1.1.52 와 같은 이유)
            if (regions.size == 1) regions.firstOrNull()?.let { (sido, _) -> out.add("${sido}도 ${hint}시 $road") }
        } else {
            out.add("$hint $road")
        }
        out.removeAll {
            PlacePick.squeeze(it) == PlacePick.squeeze(name) || PlacePick.squeeze(it) == PlacePick.squeeze(road)
        }
        return out.toList()
    }

    /** [roadHintQueries] 로 물은 도로명 후보 — 기본 후보가 없거나 주소로 거부됐을 때만 쓴다 (v1.1.58) */
    private fun roadHintCandidates(name: String, ref: GeoPoint?): List<PlacePick.Candidate> {
        if (!PlacePick.isRoadName(name)) return emptyList()
        val queries = roadHintQueries(name)
        if (queries.isEmpty()) return emptyList()
        val out = LinkedHashMap<String, PlacePick.Candidate>()
        queries.forEach { query -> addLookup(out, query, ref) }
        return out.values.toList()
    }

    /**
     * 접두어를 뗀 도로 뿌리와 **같은 이름의 법정동·읍·면**을 내장표에서 찾는다 (v1.1.58) — 지오코딩 없이.
     *
     * - `광주탄벌길` → 광주시 **탄벌동** (37.41730 / 127.23640)
     * - `용인양지로63번길` → 용인시 **양지면** (37.24195 / 127.28867)
     *
     * 지하·비행기모드·시간 예산 소진으로 기기 Geocoder 가 아무것도 못 줄 때도 핀이 비지 않게 한다.
     * 도로 이름 뿌리([PlacePick.roadStem], `탄벌`·`양지`)가 그 시·군의 동·읍·면 뿌리와 **같을 때만** 쓰므로
     * (`내정로107번길` 의 `내정` 같은 이름은 표에 없다) 엉뚱한 동네를 지어내지 않는다.
     */
    internal fun roadTownPoint(
        name: String?,
        ref: GeoPoint?,
        hint: GeoPoint?,
        fareWon: Int,
        preferNearby: Boolean
    ): GeoPoint? {
        val split = PlacePick.roadSplit(name) ?: return null
        val index = townIndex
        if (index.isEmpty) return null
        val stem = PlacePick.roadStem(split.road)
        if (stem.length < 2) return null
        val hinted = index.towns.filter { TownCoords.matchesHint(it, split.hint) }
        val sggMatch = hinted.filter { PlacePick.squeeze(it.sgg).startsWith(split.hint) }
        val pool = if (sggMatch.isNotEmpty()) sggMatch else hinted
        val rows = pool.filter { townRoot(it.town) == stem }
        if (rows.isEmpty()) return null
        if (rows.size == 1) return GeoPoint(rows[0].lat, rows[0].lng)
        val point = ref ?: nowPoint()
        val picked = PlacePick.choose(
            candidates = rows.map { PlacePick.Candidate(it.lat, it.lng) },
            refLat = point?.lat,
            refLng = point?.lng,
            hintLat = hint?.lat,
            hintLng = hint?.lng,
            fareWon = fareWon,
            preferNearby = preferNearby
        ) ?: return null
        return GeoPoint(picked.lat, picked.lng)
    }

    /** 동·읍·면 이름의 뿌리 — `탄벌동` → `탄벌`, `양지면` → `양지`, `광교1동` → `광교` */
    private fun townRoot(town: String): String {
        val t = PlacePick.squeeze(town)
        val cut = t.indexOfFirst { it.isDigit() }
        val head = if (cut > 0) t.substring(0, cut) else t
        val tail = listOf("동", "읍", "면", "리").firstOrNull { head.endsWith(it) }
        return if (tail != null) head.dropLast(1) else head
    }

    /** 이 지명이 기준점·다음 정류지에서 멀리 떨어져 **다시 물어볼 만한지** (v1.1.22) */
    private fun needsRegionHelp(point: GeoPoint, ref: GeoPoint, hint: GeoPoint?): Boolean {
        val atRef = PlacePick.distanceKm(point.lat, point.lng, ref.lat, ref.lng)
        if (atRef <= NEAR_PICK_KM) return false
        if (hint != null && PlacePick.distanceKm(point.lat, point.lng, hint.lat, hint.lng) <= NEAR_PICK_KM) {
            return false
        }
        return true
    }

    /** 지오코딩 결과를 후보 목록에 담는다 — 시간도 함께 센다 (v1.1.22) */
    private fun addLookup(
        out: LinkedHashMap<String, PlacePick.Candidate>,
        query: String,
        ref: GeoPoint?
    ) {
        if (geocodeSpent >= geocodeBudgetMillis) return
        val started = clock()
        val found = runCatching { lookup(query, ref) }.getOrDefault(emptyList())
        geocodeSpent += clock() - started
        found.forEach { (lat, lng) ->
            if (PlacePick.plausible(lat, lng)) out["$lat,$lng"] = PlacePick.Candidate(lat, lng)
        }
    }

    /** 지금까지 찾은 좌표들의 중심 — 아직 없으면 null */
    private fun referencePoint(): GeoPoint? =
        PlacePick.center(resolved)?.let { GeoPoint(it.lat, it.lng) }

    /** 지금 기준으로 삼을 자리 — 같은 날 찾은 좌표들의 중심, 없으면 기기 위치 */
    private fun nowPoint(): GeoPoint? = referencePoint() ?: anchor

    /**
     * 기기 Geocoder — 무료지만 느릴 수 있어 전체 시간을 [geocodeBudgetMillis] 로 묶는다.
     * 시간을 다 쓰면 그 뒤로는 시도하지 않는다(리포트가 지오코딩 때문에 늘어지지 않게).
     */
    private fun geocodeSmart(
        name: String,
        fareWon: Int,
        hint: GeoPoint?,
        ref: GeoPoint?,
        preferNearby: Boolean = false,
        localAnchors: List<GeoPoint> = emptyList()
    ): GeoPoint? {
        // v1.1.43 — 예산이 바닥나 **시도조차 못 한** 경우는 "없는 지명"이 아니다 — [geocodeStarved] 로 알린다
        if (geocodeSpent >= geocodeBudgetMillis) {
            geocodeStarved = true
            return null
        }
        geocodeStarved = false
        val started = clock()
        val point = runCatching { doGeocode(name, fareWon, hint, ref, preferNearby, localAnchors) }.getOrNull()
        geocodeSpent += clock() - started
        // 검색 도중 예산이 바닥나 결과 없이 끝났으면 이 null 도 확정하지 않는다
        if (point == null && geocodeSpent >= geocodeBudgetMillis) geocodeStarved = true
        return point
    }

    private fun doGeocode(
        name: String,
        fareWon: Int,
        hint: GeoPoint?,
        refIn: GeoPoint?,
        preferNearby: Boolean = false,
        localAnchors: List<GeoPoint> = emptyList()
    ): GeoPoint? {
        val ref = refIn ?: nowPoint()
        // v1.1.52 — 이름에 시·군·구 단서(`광주고산동…` → `광주`)가 있으면 역변환 예산이 바닥나 주소를 못 읽은
        //  UNAVAILABLE 도 "확인된 후보"가 아니다 — 의정부 고산동 같은 동명이인을 그대로 통과시키지 않는다.
        val hasAdminHints = PlacePick.adminHints(name).isNotEmpty()
        fun pick(candidates: List<PlacePick.Candidate>): GeoPoint? = PlacePick.choose(
            candidates = candidates,
            refLat = ref?.lat,
            refLng = ref?.lng,
            hintLat = hint?.lat,
            hintLng = hint?.lng,
            fareWon = fareWon,
            preferNearby = preferNearby
        )?.let { GeoPoint(it.lat, it.lng) }

        if (ref == null) {
            // 기준점이 없을 때(위치도 콜밭도 없음)는 Geocoder 관련도 순 첫 후보 — 튀는 값만 피한다
            val candidates = lookup(name, null)
                .filter { (lat, lng) -> PlacePick.plausible(lat, lng) }
                .map { (lat, lng) -> PlacePick.Candidate(lat, lng) }
            val first = candidates.firstOrNull() ?: return null
            val firstPoint = GeoPoint(first.lat, first.lng)
            // v1.1.42 — 동 이름이 박힌 긴 지명(`정자동백궁프라자1차지하1층`)도 주소로 확인되는 후보만
            val road = PlacePick.isRoadName(name)
            val townInName = if (road) "" else embeddedTown(name)
            if (road || PlacePick.isBareTownName(name) || townInName.isNotEmpty() || hasAdminHints) {
                // v1.1.35 (Rule B) — 기준점이 없어도 도로명은 주소에 그 도로가 있는 후보만
                // v1.1.36 — 접미사 없는 동네 이름(`장호원`)도 주소의 동네 이름과 맞는 후보만
                // v1.1.52 — 시·군·구 단서가 있는 이름은 CONFIRMED 일 때만 (예산 소진 UNAVAILABLE 도 안 받는다)
                candidates.firstOrNull { checkCandidate(name, GeoPoint(it.lat, it.lng)) == PlaceCheck.CONFIRMED }
                    ?.let { return GeoPoint(it.lat, it.lng) }
                if (checkCandidate(name, firstPoint) == PlaceCheck.REJECTED) return null
                if (townInName.isNotEmpty() || hasAdminHints) return null
            }
            return firstPoint
        }

        val roadName = PlacePick.isRoadName(name)
        // v1.1.36 — 역변환 주소로 견줄 수 있는 지명: 도로명 · 접미사 없는 동네 이름(`장호원` = 장호원읍)
        val bareTown = !roadName && PlacePick.isBareTownName(name)
        // v1.1.42 — `정자동백궁프라자1차지하1층`·`이매동106-6` 처럼 **동·읍·면 이름이 박혀 있는 긴 지명**
        //  (실기기 제보 2026-12-27 `"분당정자시작이었는데"` — 서울 도심에 찍힌 원인)
        val townInName = if (!roadName && !bareTown) embeddedTown(name) else ""
        val strictTown = townInName.isNotEmpty()
        val checkable = roadName || bareTown || strictTown
        // v1.1.42 — 이름 안에 동네가 박힌 긴 지명은 역변환 주소가 **그 동네라고 확인(CONFIRMED)** 될 때만 쓴다.
        //  주소를 못 읽었거나(UNKNOWN) 동네가 없는 주소면 다른 동네와 마찬가지로 버린다 — 그러면 부른 쪽이
        //  `상세:` 주소→동네 이름(`정자동`)→내장 콜밭 순서의 차선책([resolveFallback])으로 확실한 자리를 찾는다.
        fun verify(point: GeoPoint): PlaceCheck {
            val verdict = checkCandidate(name, point)
            // v1.1.52 — 시·군·구 단서가 있는 이름은 역변환 예산이 바닥나 주소를 못 읽었어도(UNAVAILABLE)
            //  확인된 후보가 아니다 — 단서(`광주`)가 있는데 확인을 못 받은 의정부 후보를 통과시키지 않는다
            if (hasAdminHints && verdict == PlaceCheck.UNAVAILABLE) return PlaceCheck.REJECTED
            // v1.1.58 — 시·군 접두어가 붙은 도로명(`광주탄벌길`·`용인양지로63번길`)은 역변환 주소에서 그 도로 이름이
            //  확인(CONFIRMED)될 때만 쓴다 — 주소를 못 읽었(UNKNOWN)는데 fuzzy 를 받아들이지 않는다
            if (roadName && hasAdminHints && verdict == PlaceCheck.UNKNOWN) return PlaceCheck.REJECTED
            return if (strictTown && verdict == PlaceCheck.UNKNOWN) PlaceCheck.REJECTED else verdict
        }

        // 1·2차 — 기준점 박스 + 전국 후보 10개 (접미사 생략 지명·붙여 쓴 시군 지명은 나눈 이름도 함께)
        //  v1.1.37 — 접미사 없는 동네 이름은 **행정 이름 꼴 질의**(`장호원읍`·`여주 가남읍` — titled)를 먼저 보고,
        //  이름 그대로의 질의(`장호원` — plain)는 titled 결과가 없을 때만 본다. 사업장 fuzzy
        //  (`장호원숯불갈비` · 수원 구운동)는 주로 plain 질의에 섞여 오고, 주소 확인(역변환)이 UNKNOWN 으로
        //  돌아오면 그것이 기준점에 가까운 이유로 진짜 장호원읍을 이기는 직접 원인이었다.
        val titledBase: List<PlacePick.Candidate>
        val plainBase: List<PlacePick.Candidate>
        if (bareTown) {
            val kinds = candidatesByKind(name, ref)
            titledBase = kinds.first
            plainBase = kinds.second
        } else {
            titledBase = emptyList()
            plainBase = candidatesOf(name, ref)
        }
        val base = (titledBase + plainBase).distinctBy { it.lat to it.lng }
        fun isTitled(point: GeoPoint): Boolean =
            titledBase.any { it.lat == point.lat && it.lng == point.lng }
        // titled 후보가 남아 있을 때는 그 안에서 먼저 고른다 — fuzzy 가 섞인 plain 을 먼저 보지 않는다
        fun pickRemaining(remaining: List<PlacePick.Candidate>): GeoPoint? =
            if (bareTown) {
                pick(remaining.filter { c -> titledBase.any { it.lat == c.lat && it.lng == c.lng } })
                    ?: pick(remaining)
            } else pick(remaining)

        var picked: GeoPoint? = if (bareTown) {
            pick(titledBase) ?: pick(plainBase)
        } else {
            pick(base)
        }
        var pickedConfirmed = false
        // 행정 이름 꼴 질의(titled)에서 고른 후보인지 — 주소 확인이 안 돼도(UNKNOWN) fuzzy 보다 믿는다 (v1.1.37)
        var pickedPreferred = picked != null && isTitled(picked!!)
        // 주소가 딴 곳이라고 읽힌(REJECTED) 후보뿐이었는지 — 이제 그 후보를 그대로 쓰지 않는다 (v1.1.37)
        var pickedRejected = false
        // v1.1.35 (Rule B) — **기본 후보도** 역변환 주소로 확인한다.
        //  예전에는 시·군 보완 후보·재시도만 verifiedByName 을 거쳐, 기준점(이천)에 가장 가까운
        //  기본 후보(주소에 그 도로가 없는 fuzzy)가 그대로 반환됐다.
        // v1.1.36 — 접미사 없는 동네 이름도 같다: `장호원` 에 대해 기기 Geocoder 가 사업장
        //  (`장호원숯불갈비` = 수원 구운동)을 가까우니 먼저 고르면, 주소의 동네 이름과 맞지 않아 버린다.
        if (checkable && picked != null) {
            when (verify(picked!!)) {
                // v1.1.43 — 예산 소진이면 판단을 미룬다 (정상 후보를 버리지 않는다)
                // v1.1.52 — 시·군·구 단서가 있는 이름은 위 verify 가 UNAVAILABLE 을 REJECTED 로 돌려준다
                PlaceCheck.UNAVAILABLE -> {}
                PlaceCheck.REJECTED -> {
                    // 버린 후보 대신 **주소로 확인되는** 기본 후보가 있으면 그걸 쓴다 (확인 시도는 몇 번만)
                    val firstPick = picked!!
                    val remaining = base
                        .filter { !(it.lat == firstPick.lat && it.lng == firstPick.lng) }
                        .toMutableList()
                    var found: GeoPoint? = null
                    var tries = 0
                    // v1.1.50 — 주소 꼴 이름은 같은 동의 다른 시 후보가 여럿일 수 있어 확인을 더 해 본다
                    val maxTries = if (PlacePick.adminHints(name).isNotEmpty()) ROAD_CHECK_TRIES + 3 else ROAD_CHECK_TRIES
                    while (remaining.isNotEmpty() && tries < maxTries) {
                        val next = pickRemaining(remaining) ?: break
                        val check = verify(next)
                        if (check == PlaceCheck.REJECTED) {
                            remaining.removeAll { it.lat == next.lat && it.lng == next.lng }
                            tries++
                            continue
                        }
                        found = next
                        pickedConfirmed = check == PlaceCheck.CONFIRMED
                        break
                    }
                    if (found != null) {
                        picked = found
                        pickedPreferred = isTitled(found)
                    } else {
                        // v1.1.37 — 주소가 딴 곳이라고 읽힌(REJECTED) 후보는 마지막 후보여도 쓰지 않는다.
                        //  예전에는 `pickedRejected` 로 사업장 fuzzy(서수원)를 그대로 남겼다 — 주소를 아예
                        //  못 읽은 오프라인(UNKNOWN)과는 다르다. 보완 질의·재시도로 넘긴다.
                        picked = null
                        pickedPreferred = false
                        pickedRejected = true
                    }
                }
                PlaceCheck.CONFIRMED -> pickedConfirmed = true
                PlaceCheck.UNKNOWN -> {}
            }
        }
        if (picked != null && !pickedRejected && !needsRegionHelp(picked, ref, hint)) return picked

        // 2.5차 (v1.1.22) — 이웃 정류지 + (v1.1.35) 경유지의 **시·군·구를 붙여** 다시 묻는다 (`성남시 시흥동`).
        //  `시흥동` 처럼 한 동네 결과가 여러 건인 지명은 다른 시의 동명이인 후보가 목록에 아예 없어서,
        //  거리로는 엉뚱한 시(서울 금천구)가 가장 가깝게 나온다. 판교 시흥동 출발지 제보가 이 경우다.
        //  v1.1.31 — 붙여 물은 결과는 **그 지명이 실제로 있는 자리인지** 역변환 주소로 확인한다.
        //  (`하남시 문정동` → 없는 조합이라 기기 Geocoder 가 하남시 덕풍동 같은 아무 자리를 돌려준다)
        //  v1.1.58 — 도로명 앞에 시·군 접두어가 붙어 있으면(`광주탄벌길`·`용인양지로63번길`) 뗀 도로 이름에
        //  그 시·군의 시·도·구 이름을 붙인 질의([roadHintCandidates])도 함께 묻는다
        val extraPool = regionQualifiedCandidates(name, ref, hint, localAnchors) + roadHintCandidates(name, ref)
        val extra = verifiedByName(name, extraPool.distinctBy { it.lat to it.lng })
        if (extra.isNotEmpty()) {
            if (roadName) {
                // v1.1.35 — 주소로 확인된(CONFIRMED) 도로명 후보만 기본 후보를 이긴다.
                //  확인된 분당 후보가 있으면 확인을 못 받은 이천 fuzzy 가 가깝다는 이유로 이기지 못한다.
                pick(extra)?.let { point ->
                    if (picked == null || !pickedConfirmed || isCloserToAnchors(point, picked, ref, hint)) {
                        return point
                    }
                }
            } else {
                // v1.1.36 — 주소로 확인된(CONFIRMED) 보완 후보(`이천시 장호원` → 장호원읍)가 있으면
                //  그것을 먼저 본다. 기준점에 가까운 사업장 fuzzy 를 뽑던 `pick(base + extra)` 에 맡기지 않는다.
                val confirmed = extra.filter { c ->
                    verify(GeoPoint(c.lat, c.lng)) == PlaceCheck.CONFIRMED
                }
                if (confirmed.isNotEmpty()) {
                    pick(confirmed)?.let { point ->
                        if (picked == null || pickedRejected || !pickedConfirmed ||
                            isCloserToAnchors(point, picked, ref, hint)
                        ) {
                            return point
                        }
                    }
                } else if (picked != null && !pickedRejected) {
                    // v1.1.37 — 보완 후보가 주소로 확인되지 않았고(UNKNOWN) 지금 고른 후보가 행정 이름 꼴
                    //  질의에서 나온 믿을 만한 후보면 fuzzy(plain) 로 밀어내지 않는다.
                    val keepPreferred = bareTown && pickedPreferred && !pickedConfirmed
                    if (!keepPreferred) {
                        pick(base + extra)?.let { point ->
                            if (isCloserToAnchors(point, picked, ref, hint) && canOverrideByName(name, point, picked)) {
                                return point
                            }
                        }
                    }
                }
            }
        }
        picked?.let { return it }

        // 3차 — 시·군 / 읍·면 접미사를 붙여 다시 (남사 → 용인시 남사 / 남사읍)
        val region = regionAt(ref)
        val retries = listOfNotNull(PlacePick.qualified(region, name), PlacePick.withAreaSuffix(name))
        for (query in retries.distinct()) {
            if (query == name) continue
            val retryPoint = pick(verifiedByName(name, candidatesOf(query, ref)))
            if (retryPoint != null) return retryPoint
        }
        // 그래도 권역 밖뿐이면 그리지 않는다 — 엉뚱한 점 하나로 지도가 한반도로 축소되던 문제를 막는다
        return null
    }

    companion object {
        /**
         * **지명→좌표 규칙 버전** (v1.1.37) — 규칙이 바뀌면 올린다.
         *
         * 앱에 지명→좌표를 디스크에 남기는 곳은 없다(장부 DB 좌표는 콜카드 GPS 뿐). 그래도
         * 덮어 설치 뒤 첫 리포트 화면에서 [invalidateStaleCaches] 가 이 값을 보고 한 번 비운다.
         * v1.1.42 — 동 이름이 박힌 긴 지명(`정자동백궁프라자1차지하1층`) 주소 확인·콜카드 원문 정제 규칙.
         * v1.1.43 — 규칙(좌표를 고르는 법)은 그대로 두고 예산·실패 캐시만 고쳤으므로 **버전을 올리지 않는다** —
         *  또 올리면 멀쩡히 찾아 둔 좌표 캐시까지 한 번 더 날리게 된다. 예산 소진으로 못 찾은 `null` 은
         *  이제 캐시에 남지 않으므로([remember]) 다시 열면 그 자리만 새로 찾는다.
         * v1.1.50 — 이름에 적힌 시·군·구([PlacePick.adminHints])로 후보의 역변환 주소를 먼저 거르는 **규칙**이 바뀌었다
         *  (`창곡동 → 다산동` 서울 중구 오매칭). 3 → 4.
         * v1.1.51 — 붙여 쓴 시·군·구 접두어(`광주고산동…`)를 단서로 꺼내([PlacePick.gluedHints]) 주소를 거르고
         *  `광주 고산동` 질의로 다시 찾는 **규칙**이 바뀌었다 (`구갈동 → 고산동` 의정부 고산동 오매칭). 4 → 5.
         * v1.1.52 — 시·군·구 단서가 있는 이름은 역변환 예산 소진(UNAVAILABLE)도 통과시키지 않고,
         *  `광주`(광역시와 겹치는 시·군)는 도를 붙인 `경기 광주시 고산동` 질의도 함께 묻는다. 5 → 6.
         * v1.1.53 — 지오코딩 앞에 **내장 법정동 좌표표**(`towns.tsv`, 5,070곳)를 먼저 보는 규칙이 바뀌었다. 6 → 7.
         * v1.1.58 — 도로명 앞 시·군 접두어(`광주탄벌길` → `광주` + `탄벌길`)를 떼어 주소와 견주고([PlacePick.roadToken] ·
         *  [PlacePick.adminHints]) 접두어 시·군 이름을 붙인 질의([roadHintQueries])·도로 뿌리와 같은 동·읍·면의 내장표
         *  조회([roadTownPoint])를 붙인 **규칙**이 바뀌었다. 7 → 8.
         */
        const val GEOCODE_CACHE_VERSION = 8

        /**
         * 지오코딩 규칙 버전이 바뀐 첫 화면에서 남아 있던 캐시를 한 번 비운다 (v1.1.37).
         *
         * 앱을 덮어 설치하면 프로세스가 새로 떠서 메모리 캐시([RouteMapStore] · [ReportPlaceResolver] 의
         * 이름별 캐시)는 이미 비어 있다. 그러나 같은 프로세스 안에서 예전 규칙으로 만든 리포트가
         * 남아 있을 수 있으니, 저장해 둔 버전([AppSettings.geocodeCacheVersion])이 다르면
         * [RouteMapStore] 를 확실히 지우고 새 버전을 적어 둔다.
         */
        fun invalidateStaleCaches(context: Context) {
            val settings = AppSettings.get(context)
            if (settings.geocodeCacheVersion == GEOCODE_CACHE_VERSION) return
            RouteMapStore.clear()
            settings.geocodeCacheVersion = GEOCODE_CACHE_VERSION
        }

        /** 같은 이름의 좌표가 이 안쪽이면 같은 자리로 본다 (km) — 동 하나의 폭보다 넉넉하게 */
        const val SAME_NAME_KM = 1.5

        /**
         * 한 지명으로 기기 `Geocoder` 에서 받을 **후보 개수** (v1.1.22).
         *
         * 5건일 때는 `시흥동` 처럼 한 동네 결과가 여러 건인 이름에서 다른 시의 동명이인 후보가 목록에
         * 들어오지 못했다 — 판교 `시흥동` 출발지가 서울 금천구 `시흥동` 으로 그려진 직접 원인이다.
         */
        const val CANDIDATE_LIMIT = 10

        /**
         * 지명→좌표를 찾는 데 쓰는 하루 전체 시간 예산 (ms, v1.1.43 — 예전 6초).
         *
         * v1.1.1~1.1.42 는 6초뿐이라, 6콜(12지명)짜리 날 — 특히 동 이름이 박힌 긴 지명의 주소 확인까지
         * 겹친 날 — 은 뒤쪽 도착지가 예산에 막혀 통째로 비었다 (2026-12-27 04:12 실기기 12/26 리포트
         * `콜 6건 · 운행 39.1km · 공차 71.2km`). 리포트는 워커 스레드에서만 만들기 때문에 화면은 멈추지 않는다.
         */
        const val GEOCODE_BUDGET_MILLIS = 25_000L

        /**
         * 역변환(주소·시·군) 조회에 주는 시간 (ms, v1.1.22 4초 → v1.1.43 15초) — 앞 지오코딩과 따로 센다.
         * 저장 GPS 검증과 이웃 시·군 보완, 동 이름이 박힌 긴 지명의 주소 확인이 지오코딩에 굶지 않게 한다.
         */
        const val ADDRESS_BUDGET_MILLIS = 15_000L

        /**
         * 지명 후보가 기준점·다음 정류지에서 이보다 멀면 **시·군을 붙여 다시 묻는다** (km, v1.1.22).
         * 같은 시·군 안의 동은 대개 8km 안에 있다.
         */
        const val NEAR_PICK_KM = 8.0

        /**
         * 저장된 GPS 가 지명 후보에서 이보다 멀면 **잘못 찍힌 좌표**로 본다 (km, v1.1.17).
         * 동 하나·한 권역은 넉넉히 들어가고, 다른 시로 넘어간 위치(정자동 ↔ 별내동 ~30km)는 걸러진다.
         * v1.1.18 부터는 **주소를 못 읽었을 때(오프라인)만** 쓰는 기준이다 — 넓은 읍·면은 후보가 8~9km
         * 떨어져 있어 이 기준만으로는 다른 동네를 걸러 내지 못한다(아래 [GPS_TRUST_KM]).
         */
        const val GPS_NAME_KM = 10.0

        /**
         * 저장된 GPS 를 **묻지도 따지지도 않고** 믿는 거리 (km, v1.1.18).
         *
         * 이 안쪽이면 그 동네의 콜밭·후보 바로 옆이므로 주소를 묻지 않는다(네트워크 0).
         * 넘으면 역변환 주소로 그 지명의 동·읍·면과 견준다 — `④ 구갈동 → 포곡읍` 의 도착지 GPS
         * (기흥구 보정동 쪽, 포곡읍 후보에서 ~8km)가 10km 기준을 통과하던 것을 주소로 가려낸다.
         */
        const val GPS_TRUST_KM = 3.0

        /**
         * 경유지를 출발지보다 먼저 쓸 때, 전국 후보가 **한 권역**으로 보는 거리 (km, v1.1.35).
         *
         * `백현동`(판교)처럼 한 동 안의 여러 지오코딩 결과는 2~3km 안에 모인다 — 여러 시에 걸친
         * 동명이인은 이 안에 모이지 않아 경유지로 먼저 쓰지 않는다.
         */
        const val VIA_CLUSTER_KM = 10.0

        /**
         * 주소로 버린 기본 후보 자리에 다른 기본 후보를 확인해 보는 최대 횟수 (v1.1.35).
         * 후보마다 역변환을 타므로 예산을 아끼려고 몇 번만 본다.
         */
        const val ROAD_CHECK_TRIES = 3
    }
}
