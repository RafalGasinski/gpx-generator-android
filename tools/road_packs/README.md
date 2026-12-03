# Paczki dróg OSM

Własne paczki `.gpxroads` są alternatywą dla Overpass. Nie wymagają OsmAnd.
Na komputerze przetwarzamy wyciągi OSM PBF; telefon importuje gotowy, znacznie
mniejszy zestaw dróg i czyta tylko fragmenty przecinające obszar trasy.
Podkład mapowy i wyszukiwarka miejsc nadal mogą korzystać z internetu.

## Przygotowanie

Python 3.9 lub nowszy. Narzędzie nie pobiera nic z sieci. Pobierz odpowiednie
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
węzłów i sprzeczne duplikaty przerywają tworzenie). Na ten etap nie dodano
automatycznego przetwarzania granic administracyjnych ani serwera dystrybucji.

PBF, indeks pozycji węzłów i baza staging SQLite są potrzebne wyłącznie na
komputerze. Indeks pozycji jest plikowy (`sparse_file_array`); baza buforuje
ograniczoną ilość danych, a końcowy zapis składa po jednym fragmencie. Potrzebne
jest wolne miejsce na pliki robocze. Nie przenosimy całego PBF na telefon.

W generatorze wybierz **Paczki OSM offline → Dodaj paczkę .gpxroads**.
Paczkę wybiera się z dostępnego katalogu, np. Pobrane. Powstaje prywatna kopia
aplikacji. Import sprawdza cały indeks, długości i SHA-256 fragmentów przed
podmianą istniejącego pliku. Po aktualizacji danych ponownie importuj paczkę.
Nowy import o tej samej nazwie pliku zastępuje poprzedni; starsze nakładające się
paczki pod innymi nazwami usuń w UI. Nie ma automatycznych aktualizacji.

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
W aplikacji ponownie zaimportować widoczny plik pod tą samą nazwą, aby zastąpić
prywatną kopię. Stare kopie pod innymi nazwami usunąć z listy paczek — nie mieszać
ich z v2 na tym samym obszarze.

## Docelowa siatka Polski — etap planowania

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
komendą. Nie wysyła nic na R2 automatycznie. Publiczny katalog pozostaje test-001
zanim prawdziwe pliki przejdą weryfikację i zostaną opublikowane.

## Dobór paczek do bieżącej trasy i ręczne CI

W aplikacji: Paczki OSM offline → „Dobierz dane do aktualnej trasy”. Ustawione
punkty muszą mieć współrzędne (wybór z wyszukiwarki/mapy); via i pełny obszar
planowanych wariantów pętli są uwzględniane. Przycisk sprawdza istniejące pokrycie
lokalne. Gdy już jest kompletne, nie pobiera nawet katalogu. W przeciwnym razie
pobiera listę i proponuje wyłącznie przecinające obszar trasy brakujące pliki,
z podaniem łącznego rozmiaru. Samo trasowanie nie uruchamia pobierania.

Selektor używa tej samej kontroli sumy prostokątów co czytnik. Zewnętrzny bbox
nie maskuje luk, sam styk granic nie wymaga następnej paczki, wspólne pliki nie
są liczone wielokrotnie. Pełne starsze paczki też mogą zapewniać pokrycie. Jest to
sprawdzenie geometryczne, nie walidacja aktualności/zgodności źródeł — za te
nadal odpowiada instalator i czytnik. Nie zastępuje przyszłej zmiany modelu
pokrycia, przycinania do kraju ani wyboru przekraczania granic.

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
