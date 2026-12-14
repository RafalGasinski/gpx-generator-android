# Paczki dróg OSM

Automatyczny upload R2 działa; 2026-12-13 potwierdzono rzeczywisty zapis,
odczyt, SHA i ponowienie na małym wydaniu syntetycznym. Pełnej nowej Polski
nie publikowano w ramach tego testu.
Główna ścieżka: `release_local.py update --publish`; sam upload gotowego zestawu:
`release_local.py publish <bundle>`.
Konfiguracja i krótki przebieg w [INSTRUKCJA.md](INSTRUKCJA.md).
Upload wymaga opcjonalnych zależności `requirements-publish.txt`; zwykły build
pozostaje niezależny od R2. Wgrywane są tylko zweryfikowane paczki, archiwalny
katalog wydania i na końcu aktywny katalog; stare wydania nie są usuwane.

Własne paczki `.gpxroads` są alternatywą dla Overpass. Nie wymagają OsmAnd.
Na komputerze przetwarzamy wyciągi OSM PBF; telefon importuje gotowy, znacznie
mniejszy zestaw dróg i czyta tylko fragmenty przecinające obszar trasy.
Podkład mapowy i wyszukiwarka miejsc nadal mogą korzystać z internetu.

## Lokalne wydanie Polski jednym poleceniem

Uruchom z katalogu projektu. Budowa wymaga Pythona 3.9 lub nowszego na macOS
lub Linuksie oraz środowiska Android, w którym działają testy Gradle offline.
Jednorazowe przygotowanie środowiska Pythona na Macu:

```sh
python3.9 -m venv .venv-road-packs
.venv-road-packs/bin/python -m pip install -r tools/road_packs/requirements-boundaries.txt
.venv-road-packs/bin/python -m pip install -r tools/road_packs/requirements-publish.txt
```

Przed publikacją załaduj lokalne ustawienia bucketa i klucze z głównego `.env`:

```sh
set -a
source .env
set +a
```

`release_local.py` nie wczytuje tego pliku samodzielnie. Dostęp R2 może też
pochodzić z lokalnego profilu AWS. Szczegóły w [krótkiej instrukcji](INSTRUKCJA.md).

### Aktualizacja dróg z internetu

Zwykła aktualizacja pobiera bieżący indeks Geofabrik, dobiera najnowsze wspólne
datowane pliki dla Polski i siedmiu ekstraktów przygranicznych oraz sprawdza
rozmiary, MD5 i czas OSM z nagłówków. Następnie pobiera brakujące PBF-y,
buduje paczki i weryfikuje je czytnikiem Androida.

```sh
.venv-road-packs/bin/python tools/road_packs/release_local.py update --publish
```

`--publish` dodaje upload po walidacji; bez tej opcji zestaw powstaje wyłącznie lokalnie.
Publikator najpierw sprawdza konfigurację R2, aby błędne poświadczenia nie wyszły
dopiero po kosztownej budowie. Katalog aplikacji przełącza dopiero na końcu.

Aby wcześniej sprawdzić dostępną datę, pokrycie i rozmiar pełnego zestawu,
uruchom osobno `update --check-only`, bez `--publish`. Ta opcja pobiera indeks,
listy plików, sumy i nagłówki; nie można jej łączyć z publikacją.
Datowane adresy pozwalają wznowić pobieranie w ramach tej samej wersji danych.

Wynik pojawia się w `paczki-testowe/wydania-lokalne/pl-RRRR-MM-DD-r01/`, według
daty danych OSM. Końcówka `r01` oznacza pierwszą rewizję. Numer rewizji najnowszego
snapshotu wybierzesz przez `update --revision 2`, otrzymując `r02`.
Do przebudowy archiwalnego snapshotu użyj `build` z jego planem źródeł i nową rewizją. Jeśli wydanie już istnieje,
skrypt sprawdza jego źródła i paczki.
Pliki wejściowe oraz baza robocza trafiają do `.artifacts/production/updates/RRRR-MM-DD/`.
Każda nowa data wymaga pełnych PBF-ów i zajmuje osobne miejsce na dysku.
Granice krajów pochodzą z zasobów APK. Przy aktualizacji dróg skrypt podaje
ich datę oddzielnie i ponownie sprawdza pokrycie na aktualnej geometrii ekstraktów.

### Odtworzenie wydania z określonego snapshotu

Dla snapshotu z 30 listopada 2026 poniższe polecenie wykorzystuje
lokalne PBF-y i bazę SQLite z ostatniej budowy:

```sh
.venv-road-packs/bin/python tools/road_packs/release_local.py build pl-2026-11-30-r01 \
  --work .artifacts/production/pilot-border/eight-work
```

Skrypt dobiera ekstrakty, przygotowuje pokrycie brzegowe i buduje paczki.
Następnie uruchamia czytnik Androida, który sprawdza katalog, rozmiary,
SHA-256 plików i kafelków, zgodność manifestów, pokrycie i routing na JVM.
Zadanie `:app:checkProductionRoadRouting` sprawdza też trasy etapowe oraz
[alternatywy z roadbookami](../../docs/TESTING.md#alternatywy-po-wyznaczeniu-trasy).
Na trasach Kraków–Żywiec, Kraków–Kielce i pętli ze Skawiny musi znaleźć co
najmniej jeden dodatkowy wariant po ponownym odczycie danych. Błąd testu
blokuje publikację. Przy zmianach OSM sprawdź raport w
`app/build/reports/tests/checkProductionRoadRouting/index.html`.
Po przejściu testu gotowy folder pojawia się w Finderze pod
`paczki-testowe/wydania-lokalne/pl-2026-11-30-r01/`. Zawiera
`releases/pl-2026-11-30-r01/*.gpxroads` i `catalog/regions.json`.
Każde wydanie ma własny identyfikator. Po nieudanej próbie można ponowić
to samo polecenie. Gotowe wydanie można sprawdzić ponownie:

```sh
python3.9 tools/road_packs/release_local.py verify paczki-testowe/wydania-lokalne/pl-2026-11-30-r01
```

Domyślnie budowa czyta indeks `.artifacts/production/geofabrik-index-grid-v1.json`
i PBF-y w `.artifacts/production/work/sources/`. Opcja `--download-missing`
włącza pobieranie brakujących danych źródłowych. Przy zmianie daty przygotuj
zgodny indeks, plan źródeł i granice, po czym wskaż je opcjami `--index`,
`--source-plan`, `--grid` i `--borders`. Zmiana samego ID wydania zachowuje
datę danych. Bez `--work` skrypt dobiera katalog roboczy według daty snapshotu.

Wejściem publikatora R2 jest zweryfikowany folder wydania (`publish <bundle>`).
Skrypt sam wysyła i sprawdza paczki pod `releases/<id>/`, zapisuje kopię katalogu
wydania w `releases/<id>/regions.json`, a na końcu publikuje `catalog/regions.json`.
Zgodne istniejące pliki są pomijane po weryfikacji. Stare wydania pozostają na R2.

## Pojedyncza paczka testowa z lokalnych plików PBF

Ten przykład używa `build_pack.py` i Pythona 3.9 lub nowszego.
Sam skrypt nie pobiera danych z sieci. Pobierz odpowiednie
pliki `.osm.pbf` z [Geofabrik](https://download.geofabrik.de/europe/poland.html).
Korzystaj z linków na stronach regionów — ich ścieżki mogą się zmieniać.

```sh
python3 -m venv .venv-road-packs
.venv-road-packs/bin/python -m pip install -r tools/road_packs/requirements.txt
.venv-road-packs/bin/python tools/road_packs/build_pack.py \
  /path/malopolskie.osm.pbf /path/slaskie.osm.pbf \
  --bbox 49.64 19.09 50.05 20.15 \
  --name 'Beskidy — Kraków–Żywiec' \
  --output .artifacts/road-packs/beskidy-test.gpxroads \
  --source-url https://download.geofabrik.de/europe/poland/malopolskie/malopolskie-latest.osm.pbf \
  --source-url https://download.geofabrik.de/europe/poland/slaskie/slaskie-latest.osm.pbf
```

Kolejność bbox: południe, zachód, północ, wschód. Producent paczki odpowiada za
rzeczywiste pokrycie całego prostokąta przez wyciągi źródłowe. Nagłówek PBF ani
zewnętrzny bbox województwa nie dowodzą pokrycia nieregularnego regionu.
Używaj kompletnych referencji węzłów i zgodnych czasowo wyciągów (błędy brakujących
węzłów i sprzeczne duplikaty przerywają tworzenie).

PBF, indeks pozycji węzłów i baza staging SQLite są potrzebne wyłącznie na
komputerze. Indeks pozycji jest plikowy (`sparse_file_array`); baza buforuje
ograniczoną ilość danych, a końcowy zapis składa po jednym fragmencie. Potrzebne
jest wolne miejsce na pliki robocze. Nie przenosimy całego PBF na telefon.

Pojedynczy plik służy do testów lokalnych. W aplikacji wejdź w **Mapy → Offline**
i pobierz regiony z opublikowanego katalogu. Ręczny import plików `.gpxroads`
z telefonu został usunięty. Aktualizacje pobranych map wymagają zatwierdzenia.
Publikację kompletnego zestawu opisuje [instrukcja wydawania](INSTRUKCJA.md).

## Format v1

ZIP z `manifest.json` i `tiles/X_Y.bin`, DEFLATE. Manifest zawiera wersję,
nazwę, deklarowany prostokąt pełnego pokrycia, datę utworzenia, źródła PBF
(URL, znacznik czasu OSM, SHA-256), atrybucję i ODbL 1.0. Każdy fragment ma
rozmiar nieskompresowany, SHA-256 i liczniki węzłów/dróg.

Siatka 0,25°: `X=floor((lon+180)*4)`, `Y=floor((lat+90)*4)`, z ograniczeniem
do 0..1439 i 0..719. Wszystkie fragmenty prostokąta, także puste, są wpisane
w manifest. Obie granice bbox są uwzględniane. Każda droga trafia w całości
do fragmentów przecinających jej bbox; nie obcinamy geometrii na granicach.

Dane binarne big endian:

| Pole | Kodowanie |
| --- | --- |
| Nagłówek | 8 bajtów ASCII `GPXRD001` |
| Liczba węzłów, liczba dróg | po uint32 |
| Każdy węzeł | int64 dodatnie OSM ID, int32 latitude × 10⁷, int32 longitude × 10⁷ |
| Każda droga | int64 dodatnie OSM ID, uint8 kategoria, uint8 kierunek, uint8 dostęp |
| Nawierzchnia | uint16 liczba bajtów UTF-8 + tekst; 65535 oznacza brak tagu |
| Węzły drogi | uint32 liczba, następnie oryginalne OSM ID int64 |

Kategoria: secondary=0, secondary_link=1, tertiary=2, tertiary_link=3,
unclassified=4, residential=5, track=6, living_street=7. Kierunek: BOTH=0,
FORWARD=1, REVERSE=2. Dostęp motocykla: ALLOWED=0, RESTRICTED=1, po zastosowaniu
tej samej hierarchii tagów co w aplikacji. Zmiana znaczenia pól wymaga nowej
wersji formatu. Surowe dane OSM pozostają źródłem do regeneracji; paczka nie
zawiera wszystkich tagów ani relacji.

Czytnik zachowuje OSM ID i deduplikuje całe drogi/węzły. Równe współrzędne
różnych ID nie tworzą nowego połączenia. Sprzeczne dane w nakładających się
paczkach kończą odczyt błędem. Pokrycie sprawdzane jest dla sumy prostokątów,
z wykrywaniem luk. Wszystkie potrzebne fragmenty muszą przejść kontrolę danych.
Nie ma automatycznego fallbacku do sieci ani użycia cache Overpass.

Limity v1: 5000 fragmentów/paczkę, manifest do 4 MiB, fragment do 64 MiB,
250 tys. węzłów i 50 tys. dróg/fragment, wynik do 750 tys. węzłów i 100 tys.
dróg, import do 2 GiB. To zabezpieczenia przed nieograniczoną alokacją; nie są
gwarancją szczytowego zużycia RAM w istniejącym builderze i routerze.
SHA-256 wykrywa uszkodzenia, nie potwierdza wiarygodności autora paczki.

## Testy bez sieci

```sh
.venv-road-packs/bin/python -m unittest discover -s tools/road_packs -p 'test_*.py'
./gradlew :app:testDebugUnitTest :app:assembleDebug --offline
```

Mała paczka `app/src/test/resources/roadpacks/two-tiles.gpxroads` zawiera
wyłącznie syntetyczne dane i jest generowana przez `test_build_pack.fixture`.
Testy JVM sprawdzają jej odczyt, połączenia przez istniejący router, zgodność
polityki dróg, częściowe odczyty, uszkodzenia i konflikty paczek. Test CLI
w Pythonie przetwarza lokalny miniaturowy XML OSM — nie używa pobranych PBF.

## Dane i licencja

© OpenStreetMap contributors, [ODbL 1.0](https://www.openstreetmap.org/copyright).
Paczki są przetworzonymi bazami OSM udostępnianymi na tej licencji; informacje
są zawarte w manifeście, diagnostyce aplikacji i metadanych eksportowanego GPX.
[Geofabrik dopuszcza użycie swoich danych pochodnych OSM na warunkach ODbL](https://www.geofabrik.de/en/data/download.html).
Nie korzystamy z infrastruktury pobierania map OsmAnd.

Ograniczenia routingu pozostają bez zmian: brak obsługi relacji zakazów skrętu,
barier, dostępu warunkowego/kierunkowego. Filtracja kategorii odpowiada obecnemu
Overpass; zmiana źródła nie zmienia algorytmu A* ani snapowania pinezek.


## Lokalny profil pamięci (opcjonalny, HotSpot JVM)

```sh
./gradlew :app:profileRoadMemory --offline
# Inna lokalna paczka obsługująca domyślne pinezki:
./gradlew :app:profileRoadMemory -ProadProfilePack=/absolute/path/test.gpxroads --offline
```

To osobny task, wyłączony ze standardowych testów. Nie pobiera danych i nie
potrzebuje urządzenia. Używa lokalnej paczki i JVM z limitem 512 MiB. Zapisuje
`.artifacts/memory-profile/report.json` i histogramy klas po etapach: baza,
odczyt, graf z danymi źródłowymi, sam graf, graf z wynikiem po trasowaniu.
Histogramy HotSpot żądają GC w celu policzenia żywych obiektów; to zachowanie
wyłącznie narzędzia profilującego, nigdy aplikacji. Wyniki nie są pomiarem ART
ani Android PSS. Sampler w czasie routingu pokazuje zajętą stertę łącznie z
obiektami oczekującymi na GC. Nie jest to dokładny profil poszczególnych
kolekcji roboczych podczas A*. Oryginalny GPX, jeśli istnieje w artefaktach,
służy do porównania wszystkich punktów; raport zapisuje, czy go sprawdzono.


## Format v2 i ronda

Generator tworzy teraz manifest version=2 i nagłówek fragmentu `GPXRD002`.
Po uint8 dostępu motocykla, przed długością nawierzchni, dochodzi uint8
`isRoundabout`: 0 albo 1, na podstawie `junction=roundabout`. Reszta pól,
kolejność i identyfikatory pozostają zgodne z v1. Czytnik przyjmuje v1 i v2,
sprawdza zgodność nagłówka z manifestem oraz odrzuca nieznane wartości flagi.
Paczki v1 nadal działają dla GPX, lecz nie mają metadanych rond; roadbook pokazuje
ostrzeżenie o aktualizacji. Zalecana aktualizacja to regeneracja z PBF tym samym
build_pack.py i ponowny import w aplikacji. Nie należy zmieniać samej wersji
manifestu starego ZIP-a.

Indeks krawędzi rond powstaje w grafie wyłącznie na potrzeby roadbooka; nie
powiększono każdego obiektu krawędzi. Numerowanie zjazdów uwzględnia wychodzące
połączenia grafu, pomija same wloty jednokierunkowe i nie liczy drogi wjazdowej
na początku. Po pełnym objechaniu ronda droga wjazdowa może być ostatnim zjazdem.
Brakujące w danych lub wykluczone drogi mogą zmienić numerację względem znaków.
Nie dodano oznaczeń mini_roundabout na węzłach ani analizy relacji skrętów.

### Migracja istniejącej paczki testowej

Przy braku PBF narzędzie upgrade_roundabouts.py może dodać flagi do v1 na
podstawie kompletnego indeksu OSM way IDs z Overpass dla CAŁEGO bbox paczki.
Nie pobiera danych; wymaga lokalnego JSON-a i faktycznego URL zapytania.
Zapytanie: `[out:json];way["junction"="roundabout"](south,west,north,east);out ids;`.
Plik z remark/błędem jest odrzucany. Skrypt zachowuje geometrię, dostęp,
kierunki i kolejność. Źródło, timestamp OSM i SHA-256 JSON-a trafiają do sources
manifestu. Migracja nie jest pełną aktualizacją danych dróg.

Paczka paczki-testowe/beskidy-test.gpxroads została tak uzupełniona:
646 istniejących dróg otrzymało oznaczenie ronda. Geometria PBF pozostaje
z 2026-11-19T21:22:20Z, oznaczenia rond pochodzą z dresel z bazy
2026-11-29T21:21:19Z. Rozmiar 8 381 874 B (poprzednio 8 375 888 B).
Oryginał v1 pozostał w .artifacts/road-packs/beskidy-test.gpxroads.
Ta migracja dotyczyła lokalnej paczki testowej. Obecna aplikacja pobiera
wydania z katalogu przez **Mapy → Offline**.

## Docelowa siatka Polski — etap planowania

### Porównanie obszaru przed kolejnym pobraniem

Z katalogu repozytorium uruchom poniższe polecenie w środowisku z
`requirements-boundaries.txt`. Podaj lokalny indeks Geofabrik zgodny z SHA-256
zapisanym w planie siatki.

```sh
python tools/road_packs/compare_coverage.py /sciezka/do/index-v1.json
```

Raport działa offline na metadanych. Porównuje wielokąty ekstraktów i sumuje
rozmiary całych wejściowych PBF ze zweryfikowanego planu. Dla źródeł z
30 listopada 2026 pełny prostokąt wymagał 9,77 GB, a prostokątne paczki
wskazywane przez 16 województw przecinają źródła o wielkości 8,89 GB.
Wariant przygraniczny bierze kafelki 0,25° przecinające Polskę i dodaje jedną
lub dwie warstwy sąsiednich kafelków. Spośród dotychczasowych źródeł rozważa
wtedy ekstrakty PL, DE, CZ, SK i LT. Daje to odpowiednio 4,35 GB i 4,45 GB.
Szerokość pasa w kilometrach zależy od położenia granicy w kafelku i kierunku.

Warianty służą do wyboru obszaru następnego wydania. Obecny manifest deklaruje
kompletne prostokąty, a Android sprawdza ich pokrycie. Przed zmianą wydania
potrzebny jest opis faktycznego pokrycia i walidacja tras na styku paczek oraz
przy czterech granicach. Raport nie generuje planu wejściowego dla produkcji.

### Próba pokrycia przy czterech granicach

Z katalogu projektu, w środowisku z `requirements-boundaries.txt`, można odtworzyć
plan dwóch warstw kafelków oraz zestaw odniesienia z lokalnego, kompletnego
rodzica. Planista sprawdza sumę indeksu Geofabrik, sumy granic pięciu państw
i zgodność snapshotów. Dla każdej komórki z dozwolonym terenem sprawdza, czy
wielokąty wybranych ekstraktów pokrywają cały prostokąt lub tylko jego część.
Luka w obrębie dozwolonego terenu przerywa generowanie. Komórki mają globalne
indeksy `[x,y]` formatu paczek. Na skraju pasa kafelek poza dotychczasowymi
wyborami województw trafia do województw, których wybór mieści się w zasięgu
dwóch warstw.

```sh
pilot=.artifacts/production/pilot-border
python tools/road_packs/plan_border_coverage.py \
  .artifacts/production/geofabrik-index-grid-v1.json "$pilot/coverage.json" \
  --reference-grid "$pilot/reference-grid.json"
python tools/road_packs/build_grid_release.py .artifacts/production/work/parent.gpxroads \
  "$pilot/reference-grid.json" "$pilot/reference" --release pl-border-reference-001
./gradlew :app:checkProductionRoadRouting :app:checkCountryBoundaries :app:profileRoadPackRead \
  -ProadPackCheckRoot="$pilot/reference" --offline --max-workers=1
```

Dla danych z 30 listopada 2026 plan obejmuje 835 całych i 73 częściowo
pokryte kafelki. Próbna siatka v2 grupuje wyłącznie całe kafelki o identycznej
przynależności do województw w 136 prostokątnych paczek. Częściowe są zapisane
w `coverage.json`. Ten zestaw sprawdza wybór obszaru przez Androida na drogach ze
starego rodzica.

### Wydanie v3 z ośmiu ekstraktów

W katalogu projektu uruchom poniższe polecenia w środowisku Python z
`requirements-boundaries.txt`. Planista korzysta z lokalnej kopii indeksu
Geofabrik zgodnej z zapisanym planem oraz z granic dołączonych do aplikacji.

```sh
pilot=.artifacts/production/pilot-border
python tools/road_packs/plan_border_coverage.py \
  .artifacts/production/geofabrik-index-grid-v1.json "$pilot/eight-coverage.json" \
  --release-grid "$pilot/eight-grid.json"
python tools/road_packs/build_border_release.py "$pilot/eight-coverage.json" \
  .artifacts/production/work/sources "$pilot/eight-work" \
  --output "$pilot/eight-release" --release pl-border-eight-001
```

Skrypt domyślnie czyta lokalne pliki `<id>.osm.pbf`. Opcja
`--download-missing` włącza pobranie z adresów w planie i wznowienie niepełnych
plików. Do odtworzenia historycznego wydania potrzebne są pliki odpowiadające
zapisanym rozmiarom, sumom i dacie. Generator sprawdza te dane przed budową.
Ponowne uruchomienie może wykorzystać zatwierdzone źródła w SQLite.
Dla kolejnego snapshotu trzeba przygotować aktualny plan źródeł i zgodne
granice. Katalog roboczy przechowuje duże pliki tymczasowe. Do dystrybucji
służą `releases/<id>/*.gpxroads` i `catalog/regions.json` z katalogu wyjściowego.

Format v3 dodaje w katalogu i w manifeście każdej paczki pole `coverage`.
Na brzegu pasa zawiera ono listę prostokątów wewnątrz zasięgu źródeł.
Ich suma pokrywa cały dozwolony teren w kafelku. Przy doborze i odczycie
paczek Android sprawdza przerwy w pokryciu prostokąta zapytania. Wymaga
danych tam, gdzie przerwa przecina wnętrze dozwolonego terytorium.
Dla startu w Polsce z wyłączonym Schengen jest to Polska. Po włączeniu
Schengen sprawdzenie obejmuje także Niemcy, Czechy, Słowację i Litwę.
Przy trasie Sokółka–Kuźnica część marginesu po stronie białoruskiej może
wyjść poza źródła. Taka luka pozwala przejść do obliczenia trasy.
Brak paczki po krajowej stronie nadal przerywa odczyt.
Kodowanie dróg i rond pozostaje zgodne z binarnym formatem v2.
APK z czytnikiem v3 obsługuje też wcześniejsze paczki. Publikacja katalogu v3
wymaga wcześniejszego udostępnienia nowej wersji aplikacji.

Weryfikacja lokalna porównuje skrajne kafelki z pełnym rodzicem o tym samym
snapshocie, sprawdza sumy paczek, trasy i cztery granice Schengen.

```sh
python tools/road_packs/check_edge_roads.py .artifacts/production/work/parent.gpxroads \
  "$pilot/eight-release" "$pilot/eight-coverage.json"
./gradlew :app:checkProductionRoadRouting :app:checkCountryBoundaries :app:profileRoadPackRead \
  -ProadPackCheckRoot="$pilot/eight-release" \
  -ProadEdgeReferenceRoot=paczki-testowe/r2-production-upload --offline --max-workers=1
```

`plans/poland-grid-v1.json` oddziela 16 nazw województw od współdzielonych plików
siatki 1° × 1°. Stabilne ID pliku zawiera indeksy siatki ćwierćstopniowej i bok
4 kafelków, np. pl-x0796-y0560-s04. Drobniejszy przyszły podział powinien dostać
inne ID/nowe wydanie, nie podmieniać starej zawartości.

Plan powstaje z małego indeksu obszarów Geofabrik, bez pobierania PBF:

```sh
python3.9 tools/road_packs/plan_poland.py /path/index-v1.json \
  tools/road_packs/plans/poland-grid-v1.json \
  --report paczki-testowe/plan-paczek-polska.md
```

Wejściowe obszary są granicami ekstraktów Geofabrik, nie dokładnymi granicami
administracyjnymi. Województwo wskazuje pełny prostokąt z marginesem 12% / minimum
0,03°, zgodnym z RoadBounds.around. Dzięki temu zwykła trasa z punktami wewnątrz
obszaru regionu ma odpowiednie dane do obecnego prostokątnego pobierania.
Pętle mogą wyjść poza region, podobnie trasy do innych województw. To nie jest
obietnica wydajności dowolnie długiej trasy — limity RAM/nodes nadal obowiązują.

Bieżący wariant: 112 unikalnych paczek i pełny wymagany prostokąt źródłowy
48°–56°N, 12°–26°E. Obejmuje także obszary poza Polską, potrzebne przez obecny
model bbox i marginesy. Raport zawiera WYŁĄCZNIE ekstrapolacje rozmiaru z Beskidów,
nie dane pomiarowe gotowych województw. Plan nie jest catalog/regions.json.

### Budowanie prawdziwych plików

Najpierw trzeba przygotować kompletną paczkę macierzystą v2 z jednolitego,
referencyjnie kompletnego źródła obejmującego cały wymagany prostokąt. Sam plik
poland.osm.pbf ani zestaw polskich województw nie gwarantuje danych poza granicą.
Potrzebne dane sąsiadów z tego samego snapshotu lub kompletny większy wyciąg.
Nie wpisywać wymaganego bbox do manifestu, jeśli źródła go nie pokrywają.

Dopiero z takim rodzicem:

```sh
python3.9 tools/road_packs/build_grid_release.py \
  /path/complete-parent.gpxroads \
  tools/road_packs/plans/poland-grid-v1.json \
  paczki-testowe/r2-production-upload --release pl-2026-12-01
```

Macierzystą paczkę można przygotować istniejącym build_pack.py jednym przebiegiem
po kompletnych źródłach. Nowy podział następnie kopiuje strumieniowo oryginalne
fragmenty 0,25° do plików siatki — bez ponownego skanowania PBF 112 razy i bez
wczytywania całego grafu do RAM. Zachowuje payload kafelków, OSM IDs i źródła.
Weryfikuje sumy i kompletność fragmentów, oblicza realne rozmiary/SHA plików.
Katalog zapisuje na końcu. Istniejącego release ID nie nadpisuje.

Przed publikacją: testy tras przez granice paczek i zgodności źródeł, pomiar
realnych rozmiarów regionów (cel roboczy 10–50 MB na plik), dopiero wtedy upload
nowego releases/<id>/ i na końcu katalogu. Z tej sesji nie pobrano PBF, nie
wygenerowano plików Polski i nie zmieniono publicznego katalogu R2 test-001.

Aplikacja obsługuje wspólne packIds w regionach; usunięto etykiety UI zakładające
trzy testowe Beskidy. Niezgodne stare paczki testowe trzeba usunąć przed instalacją
innego snapshotu (aktualny guard nie dopuszcza mieszania źródeł/formatów).

## Uruchomione przygotowanie źródeł — 2026-12-01

Opis historyczny pierwotnej budowy. Aktualny proces z automatycznym uploadem
to `release_local.py update --publish`, opisany na początku dokumentu.

Zweryfikowany zestaw `plans/geofabrik-sources-2026-11-30.json` zawiera23datowane
wyciągi z download.geofabrik.de, razem9 766 693 490bajtów. Preflight sprawdził
rozmiary, MD5 i nagłówki PBF: wszystkie mają snapshot2026-11-30T21:26:17Z.
Polska i obszary sąsiadów zostały dobrane do prostokąta48/12/56/26; mniejsze
podregiony zastępują część pełnych krajów. Dane Kaliningradu również są pobierane
z niemieckiego Geofabrik, nie z rosyjskiego serwera. Nie pobieramy całej Europy.

Uruchomienie z katalogu projektu (wymaga pyosmium, Python>=3.9):

```sh
nice -n 10 /private/tmp/gpx-roadbook-venv/bin/python -u \
  tools/road_packs/build_production.py \
  tools/road_packs/plans/geofabrik-sources-2026-11-30.json \
  tools/road_packs/plans/poland-grid-v1.json \
  .artifacts/production/work paczki-testowe/r2-production-upload \
  --release pl-2026-12-01 \
  --progress paczki-testowe/generowanie-polski.json \
  --android-check --log paczki-testowe/generowanie-polski.log
```

Ścieżka venv jest lokalnym środowiskiem tej sesji; po jego usunięciu utwórz własne
z requirements.txt. Status i log są widoczne w Finderze, nie trafiają do Git.
Raw PBF, SQLite/WAL, indeksy i parent pozostają w ignorowanym .artifacts.

Proces pobiera źródła kolejno i wznawia .part. Po MD5 sprawdza ponownie wspólny
timestamp i zapisuje SHA źródeł. Przetwarza jedno źródło naraz z file-backed
node index, jednym wątkiem libosmium i małymi kolejkami. Indeks jest usuwany po
każdym źródle. SQLite używa WAL, zapisuje ukończone źródła; ponowienie deduplikuje
już zatwierdzone ways. Przy zmianie zestawu źródeł trzeba użyć nowego katalogu
roboczego — fingerprint odrzuci pomieszanie snapshotów. Kontroluje wolne miejsce
z rezerwą12GiB podczas pobierania oraz okresowo w przetwarzaniu.

Po zbudowaniu parenta generuje112paczek i katalog, raport rzeczywistych rozmiarów
paczki-testowe/rozmiary-paczek-polska.md. Z --android-check uruchamia osobno
:app:checkProductionRoadRouting (offline, bez emulatora, limit256MiB): sprawdza
rozmiary/SHA/manifesty/wszystkie sumy fragmentów oraz trasę Kraków–Żywiec przez
siatkę. Nowy snapshot może legalnie zmienić geometrię wobec listopadowej referencji,
więc test sprawdza spójność i sensowny wynik, nie identyczność ze starym GPX.
Status complete z androidVerification=passed oznacza zakończenie tego sprawdzenia.
Status failed wymaga odczytania logu. Ponowienie może użyć gotowego parenta/zweryfikowanego
wydania i ponowić weryfikację, bez nadpisywania zawartości istniejącego wydania.

To nie jest usługa systemowa ani harmonogram: proces wymaga działającego komputera
oraz uruchomionej sesji roboczej. Przerwane pobieranie/budowę można ponowić powyższą
komendą. Opisane tu historyczne polecenie nie publikuje plików.
Obecna ścieżka `release_local.py update --publish` obsługuje również upload.

## Dobór paczek do bieżącej trasy i ręczne CI

W aplikacji wybierz **Mapy → Offline → Dobierz dane do aktualnej trasy**.
Punkty muszą mieć współrzędne. Dobór uwzględnia via lub obszar wszystkich
prób pętli. Wyszukiwanie alternatyw korzysta z tego samego obszaru.

Wejście w tryb offline może spowodować sprawdzenie katalogu aktualizacji.
Dobór danych sprawdza pokrycie lokalne, a przy brakach proponuje pliki
do pobrania wraz z łącznym rozmiarem. Użytkownik zatwierdza pobranie.
Wyznaczanie trasy offline nie pobiera brakujących paczek.

Selektor sprawdza sumę prostokątów pokrycia. Gdy nie pokrywają całego
obszaru, uwzględnia również [dozwolone kraje](../../docs/BORDERS.md).
Sam styk granic nie wymaga następnej paczki. Współdzielone pliki są liczone
raz. Za kontrolę zgodności źródeł odpowiadają instalator i czytnik.

.github/workflows/road-pack-tools.yml to ręcznie uruchamiany workflow_dispatch
z testami Python/builderów i wersjonowanych planów. Brak cron, pobierania PBF,
sekretów i publikacji R2. Lokalnie zweryfikowano YAML i testy; workflow nie został
uruchomiony w GitHub. Pełny harmonogram/build/publikację należy dołączyć po
weryfikacji obecnego realnego wydania i doborze runnera z odpowiednim dyskiem.

### Dane granic państw — osobny etap

`build_boundaries.py source.osm.pbf output.boundaries.json --country PL` wyciąga
kompletną geometrię admin_level2 z lokalnego źródła. Wymaga osobnego
`requirements-boundaries.txt` (osmium + Shapely), nie pobiera OSM. Sprawdza
odwołania i topologię, nie domyka brakujących fragmentów ani nie naprawia geometrii.
Relacje zagnieżdżone jako outer/inner wymagają osobnej obsługi i obecnie są błędem.
Dateline wymaga uprzedniego podziału. Raport ma pochodzenie, SHA źródła/wyniku,
liczniki i informację o granicach morskich; dane mają atrybucję OSM/ODbL.
Nie jest to część publikowanego katalogu paczek i nie jest jeszcze osadzone w APK.
Przykład i aktualny wynik: `paczki-testowe/granice-polska/README.md`.

`plans/travel-areas-2026-12-01.json` to oddzielne metadane planu: UE i Schengen,
źródła i data sprawdzenia. Planowane opcje dotyczą Schengen i pozostałych granic;
nie są jeszcze aktywne. Szczegóły dalszej integracji w `docs/BORDERS.md`.

Aktualizacja: geometrie PL/DE/CZ/SK/LT są już dołączone jako osobne pliki w
`app/src/main/assets/borders/` i wykorzystywane przez jeden przełącznik Schengen.
Nie są częścią katalogu drogowego. `build_boundaries.py --provider ...` pozwala
poprawnie opisać źródło inne niż Geofabrik. Dla DE użyto odpowiedzi OSM dresel
z bazą o tym samym timestamp co drogi; zapisany JSON i zapytanie są konwertowane
przez `convert_boundary_overpass.py` (bez sieci), potem walidowane zwykłym builderem.
Nigdy nie uznawać niepełnej/timeoutowej odpowiedzi za granicę. Raport/hash/daty
zasobów kontroluje `:app:checkCountryBoundaries`. Dokładny kontrakt w docs/BORDERS.md.
