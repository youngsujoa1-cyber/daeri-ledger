# 오픈소스·제3자 자료 고지 (대리장부)

대리장부 앱에 포함된 제3자 자료와 그 라이선스입니다.

## 내장 법정동 좌표표 — `app/src/main/res/raw/towns.tsv` (v1.1.53)

- 자료: **dongnae-kr 2026.11.2** — https://pypi.org/project/dongnae-kr/
- 원본: 배포 패키지(sdist) 안의 `dongnae_kr/data/dongnaeKR_261102.csv` (기준연월 2026-11-02, 법정동 5,070 + 리 15,168행)
- 가공: 법정동·읍·면 5,070행만 남겨(리 행 제외) 6열 탭 구분 파일로 변환 —
  `시도short / 시군구 / 읍면동 / 위도 / 경도 / 반경km` (좌표 5자리 반올림, 시도는 짧은 이름 `경기`·`서울`…)
- 라이선스: **MIT License**

```
MIT License

Copyright (c) 2025 Nash Do It Right

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
