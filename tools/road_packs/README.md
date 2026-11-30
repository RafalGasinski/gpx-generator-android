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
