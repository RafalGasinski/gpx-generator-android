# Porównanie pamięci: zwarta mapa węzłów

Ta sama paczka Beskidy, te same domyślne pinezki, szuter wyłączony.
Dwa osobne procesy testowe HotSpot JVM, po 512 MiB sterty. Nie jest to Android.
Produkcja nie wywołuje GC; histogramy narzędzia profilującego żądają GC,
żeby porównać żywe obiekty. Zachowanie GC i rozmiary obiektów na ART mogą być inne.

| Stan | Przed (MiB) | Po (MiB) | Zmiana (MiB) |
| --- | ---: | ---: | ---: |
| Baza procesu | 7.80 | 7.80 | +0.00 |
| Dane z paczki | 69.56 | 69.55 | -0.01 |
| Graf i dane źródłowe | 167.64 | 181.80 | +14.16 |
| Graf po zwolnieniu źródła | 158.83 | 138.43 | -20.40 |
| Graf i wynik po GC | 159.24 | 138.84 | -20.40 |

## Zakres zmiany

Tylko mapa węzłów w gotowym OsmRoadGraph: HashMap<Long, GeoPoint> zastąpiona
niezmienną CompactLongMap. Klucze w LongArray, punkty nadal współdzielone,
lookup przez otwarte adresowanie. Osobne IntArray zapisuje dokładną kolejność
iteracji źródła. Nie zmieniono krawędzi, map sąsiedztwa, geometrii, kosztów,
obszaru, snapowania ani A*. Źródło jest kopiowane po budowie krawędzi, więc
pierwsza szerokość używana do obliczeń jest taka sama jak poprzednio.

## Wynik i ograniczenia

Trwały graf jest mniejszy o około 20,4 MiB na tej JVM. W czasie konwersji
chwilowo istnieją obie mapy: stan graf+źródło wzrósł o około 14,2 MiB.
Dlatego trzeba sprawdzić także maksimum podczas budowania na telefonie.
Obserwowany szczyt sterty w fazie routingu: 235.21 → 232.27 MiB. Nie jest to
pomiar samych żywych danych: zawiera nieposprzątane obiekty. Pojedynczy
przebieg i próbkowanie nie dają gwarancji takiego samego spadku maksimum na ART.

Pojedyncze czasy na JVM, bez histogramów w mierzonych etapach:

| Etap | Przed (ms) | Po (ms) |
| --- | ---: | ---: |
| Odczyt | 882.9 | 870.0 |
| Budowa grafu z konwersją mapy | 255.6 | 295.1 |
| Dopasowanie i A* | 634.0 | 698.0 |

To pojedyncze przebiegi, nie statystyczny benchmark wydajności. Nie obiecujemy
przyspieszenia; celem etapu jest mniejszy koszt pamięci przy tej samej trasie.

565 761 węzłów, 941 164 krawędzie; dystans dokładnie 100,58715812394955 km.
Potwierdzono dokładną zgodność wszystkich 4428 punktów z referencyjnym GPX.
Mapy zachowują kolejność również dla kolizji hashy i kubełków drzewiastych
źródłowego HashMap. Testy obejmują pełny zakres Long, braki, puste mapy,
zgodność widoków/equality/hashCode oraz niezależność kopii od zmian źródła.

Na telefonie: ta sama obecna paczka i pinezki, przed pierwszym przebiegiem
uruchomić ponownie proces aplikacji. Porównać przed/po/maksimum/limit i czasy.
Nie trzeba ponownie importować paczki. Format i zawartość pliku się nie zmieniły.


## Etap 2 — graf, dane źródłowe i stan A* (2026-11-30)

Zniesiono produkcyjne odmowy na podstawie sztywnego zapasu 32 MiB.
Wcześniej zwalniamy źródłową mapę węzłów, współdzielimy indeks sąsiedztwa,
listy krawędzi mają dokładne pojemności, a A* używa tablic prymitywnych.

| Pomiar HotSpot JVM 512 MiB | Przed | Po |
| --- | ---: | ---: |
| Graf ze źródłem po GC | 181,92 MiB | 125,25 MiB |
| Sam graf po GC | 138,47 MiB | 112,25 MiB |
| Próbkowane maksimum fazy routingu | 272,81 MiB | 181,28 MiB |

Domyślna trasa i pozostałe scenariusze lokalne przeszły także przy limicie
JVM 256 MiB. Wszystkie 4428 punktów GPX i dystans identyczne. 203 testy
jednostkowe, test paczki i profil przeszły.

W osobnym pełnym przebiegu bez wymuszania GC sampler pokazał 239,51/256 MiB
(odczyt, graf, routing i XML referencji). To inny pomiar od samego routingu
powyżej; obejmuje również obiekty czekające na GC. Nie jest to wynik telefonu.
Dwa przebiegi budowania grafu kosztowały na tej JVM 520 ms zamiast 264 ms;
telefon i całkowity szczyt na ART trzeba sprawdzić.

Raporty: .artifacts/memory-profile-before-stage2/report.json i
.artifacts/memory-profile/report.json. Szczegóły w docs/TESTING.md.
