# Bodycam Mobile v7.0 — 26 Maps + Tactical AI + Native GLB Engine (Android APK)

Финальная сборка **Bodycam Mobile v7.0** (`Kotlin + OpenGL ES 3.0 + glTF 2.0 .glb`) с автосборкой `.apk` через **GitHub Actions**.

## Все 26 тактических карт (7 страниц в меню выбора карт)
1. `01 // INDUSTRIAL COMPLEX` — промышленный комплекс с эстакадами
2. `02 // RESIDENTIAL BLOCK` — многоквартирный жилой дом
3. `03 // NIGHT CITY BLOCK` — ночной дождливый городской квартал
4. `04 // UNDERGROUND PARKING` — многоуровневая подземная парковка
5. `05 // OFFICE COMPLEX` — офисный комплекс с переговорными и серверной
6. `06 // COUNTRYSIDE ESTATE` — загородный объект с гаражом и двором
7. `07 // ABANDONED HOSPITAL` — заброшенная больница
8. `08 // METRO STATION` — станция метро с двумя составами
9. `09 // CARGO FREIGHTER` — грузовое судно под ночным дождём
10. `10 // DEEP BUNKER` — подземный бункер с реактором и гермодверями
11. `11 // HIGH-RISE SITE` — недостроенная высотка
12. `12 // MAX-SEC PRISON` — тюрьма строгого режима с ярусами камер и мостиком
13. `13 // CARGO TERMINAL` — грузовой терминал аэропорта
14. `14 // DEAD SHOPPING MALL` — заброшенный двухэтажный торговый центр
15. `15 // NIGHT RAIL YARD` — ночная сортировочная ж/д станция под дождём
16. `16 // OFFSHORE OIL RIG` — морская нефтедобывающая платформа в шторм
17. `17 // POLICE PRECINCT` — полицейский участок с камерами и допросной
18. `18 // TURBINE HALL` — машинный зал электростанции с 6 турбинами
19. `19 // FLOODED SEWERS` — затопленные коллекторы со шлюзами
20. `20 // CENTRAL BANK` — центральный банк с кассами и хранилищем
21. `21 // ABANDONED HOTEL` — заброшенный отель с номерами и мезонином
22. `22 // AIRFIELD HANGAR` — военный аэродром с двойным ангаром и КПП
23. `23 // BIOLAB FACILITY` — биолаборатория с карантинными боксами
24. `24 // UNDERGROUND CLUB` — подземный ночной клуб с VIP-балконом
25. `25 // DRYDOCK SHIPYARD` — дождливый сухой док и верфь
26. `26 // BLACKSITE SERVERS` — секретный подземный дата-центр

По умолчанию работает последовательное открытие карт по мере прохождения; в меню выбора карт также есть переключатель **`ALL: OFF / ON`** для свободного доступа ко всем 26 картам сразу.

## Сборка APK через GitHub Actions
1. Распакуй `BodycamMobile_v7_26Maps_APK_GitHubActions.zip` в корень репозитория (включая `app/src/main/assets/models/` и `.github/workflows/build-apk.yml`).
2. Запусти **Actions → Build BodycamMobile v7.0 (26 Maps) APK** и скачай `BodycamMobile-v7.0.apk` из **Artifacts**.
