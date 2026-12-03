# Plan paczek Polski

16 województw w UI, wspólne pliki siatki 1° × 1°. To plan, nie katalog do publikacji.
Granice wejściowe: obszary ekstraktów Geofabrik; nie są dokładnymi granicami administracyjnymi.
Każdy region obejmuje pełny prostokąt z marginesem routingu 12% (minimum 0,03°).

Łącznie: **112 plików**, wymagane pełne źródło bbox S/W/N/E: `[48, 12, 56, 26]`.

## Szacunki, nie zmierzone rozmiary

Ekstrapolacja z 8,38 MB / 3462 km² w Beskidach. Rzeczywista gęstość, duplikacja granic i obszary morskie zmienią wynik.
Wartości nie są obietnicą górnego limitu. Dla całego zestawu prostokątnego uwzględniono także obszary sąsiednich państw.

| Region | Pliki | Szacunek MB |
| --- | ---: | ---: |
| Dolnośląskie | 20 | 377 |
| Kujawsko-pomorskie | 10 | 180 |
| Łódzkie | 12 | 224 |
| Lubelskie | 16 | 301 |
| Lubuskie | 9 | 164 |
| Małopolskie | 8 | 154 |
| Mazowieckie | 24 | 442 |
| Opolskie | 9 | 171 |
| Podkarpackie | 16 | 308 |
| Podlaskie | 12 | 214 |
| Pomorskie | 15 | 261 |
| Śląskie | 12 | 228 |
| Świętokrzyskie | 8 | 151 |
| Warmińsko-mazurskie | 18 | 320 |
| Wielkopolskie | 20 | 369 |
| Zachodniopomorskie | 20 | 352 |

Razem unikalne pliki (bez wielokrotnego liczenia regionów): około **2062 MB**.

Nie sumować wierszy: sąsiednie województwa współdzielą pliki.
Pojedynczy plik: w tej ekstrapolacji około 17–20 MB; cel roboczy 10–50 MB wymaga pomiaru.

Pełny buforowany prostokąt ma większy zakres niż sama Polska. Sam poland.osm.pbf nie daje dowodu jego pokrycia.
Przed budową potrzebny spójny zestaw danych przygranicznych lub kompletne źródło większego obszaru.
Nie publikować regions.json z fikcyjnymi rozmiarami ani SHA; katalog powstaje dopiero z gotowych paczek.
