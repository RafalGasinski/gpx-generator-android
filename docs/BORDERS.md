# Granice państw i routing w Schengen

## Zachowanie w aplikacji

Jeden przełącznik „Zezwalaj na przekraczanie granic w Schengen”, domyślnie
wyłączony. Wyłączony: pozostajemy w kraju startu. Włączony: można jechać po
sumie obszarów **Polski, Niemiec, Czech, Słowacji i Litwy**, jeśli są drogi.
To obecny zakres funkcji, nie całe Schengen. Rosja, Białoruś i Ukraina pozostają
poza dozwolonym obszarem. Nie ma opcji zezwalającej na pozostałe granice.

Ustawienie przetrwa obrót ekranu. Po wyznaczeniu trasy zmiana wymaga
potwierdzenia i usuwa z podglądu wszystkie warianty. Anulowanie zachowuje
wyniki i ustawienie. Reset formularza wyłącza przekraczanie granic i szuter.
Adnotacja przy przełączniku wyjaśnia zakres. UE nie steruje tym ustawieniem.

Start/meta/via sprawdzane są przed odczytem danych drogowych. Kraj startu jest
ustalany z granic; przy niejednoznacznym starcie na granicy i wyłączonej opcji
trzeba przesunąć pinezkę do wnętrza kraju. Wyjazd/powrót pomiędzy dwoma węzłami
też jest niedozwolony, nawet gdy oba końce leżą w kraju.

`SchengenBorderPolicy` filtruje **całe segmenty podczas budowy grafu**:
- Klasyfikacja tylko raz na segment źródłowy, wynik w tymczasowym BitSet.
  Drugi przebieg budowy grafu używa tego samego wyniku do krawędzi kierunkowych.
- Zachowane zasady dostępu motocyklowego, nawierzchnia, jednokierunkowość i koszty.
- A*, dopasowanie pinezek, adaptacja via, komponenty i pętle używają już
  ograniczonego grafu. Fragmenty wirtualne powstają na dozwolonych segmentach.
- Gotowa geometria trasy jest dodatkowo sprawdzana przed utworzeniem wyniku.
  Przy [szukaniu alternatyw](ALTERNATIVES.md) aplikacja ponownie ustala politykę
  dla pierwotnego startu i ustawień A, filtruje odbudowany graf i sprawdza
  każdy proponowany ślad. Przy błędzie zachowuje A.
- Oba źródła dróg (HTTP/cache i paczki) podlegają tej samej polityce. Zmiana opcji
  nie zmienia formatu paczek. Dla trasy przygranicznej może być potrzebne
  pobranie dodatkowych danych w **Mapy → Offline**.

Dozwolony jest sam kontakt i jazda po geometrycznej granicy bez wyjazdu poza
obszar. To jawna polityka topologiczna, nie bufor w metrach. Nieznane/nieobsługiwane
obszary są wykluczone. Przy braku odczytu granic aplikacja zgłasza błąd, nie
przechodzi na routing bez ograniczeń.

## Dane lokalne i pochodzenie

`app/src/main/assets/borders/` zawiera oddzielne pliki dla pięciu państw.
Nie ma połączeń sieciowych do pobrania granic w aplikacji. Zwykła trasa ze startem
wewnątrz Polski i wyłączonym przełącznikiem ładuje tylko PL; włączenie ładuje
pięć geometrii. Dane i cache polityki żyją przez jedną generację, bez globalnego
przechowywania wszystkich państw.

Łącznie 10467197 B JSON (około 10 MiB przed kompresją APK). Snapshot wszystkich
plików: **2026-11-30T21:26:17Z**, zgodny z drogami pl-2026-12-01.
Atrybucja: © OpenStreetMap contributors, ODbL 1.0; pliki mają link licencyjny.
Metadane/hash: `manifest.json`, informacje źródłowe: `README.txt` w assets.

| Kraj | Relacja OSM | Wersja | Pozycje pierścieni | Bajty JSON |
| --- | ---: | ---: | ---: | ---: |
| PL | 49715 | 1333 | 68070 | 1596528 |
| DE | 51477 | 2184 | 159161 | 3736083 |
| CZ | 51684 | 1268 | 125672 | 2974355 |
| SK | 14296 | 675 | 43221 | 958515 |
| LT | 72596 | 556 | 50532 | 1201716 |

PL/CZ/SK/LT wyciągnięte z kompletnych lokalnych PBF Geofabrik. Regionalne źródła
Niemiec nie zawierają pełnej granicy kraju: relacja i geometria wszystkich dróg
pobrane jednorazowo z niemieckiego dresel. Historyczny odczyt Overpass nie udał
się; **odpowiedź aktualna miała dokładnie wymagany timestamp bazy**, sprawdzony
przed użyciem. Zapytanie: `tools/road_packs/plans/germany-boundary.overpass`.
Przy odtwarzaniu należy ponownie sprawdzić timestamp — dzisiejsza odpowiedź
tego zapytania nie musi mieć tej samej daty.

`convert_boundary_overpass.py` sprawdza remark/błędy, kompletność współrzędnych,
spójność powtórzonych węzłów i datę; tworzy lokalny PBF geometrii i raport hashy
odpowiedzi/zapytania. Nie odzyskuje nieobecnych wersji/tagów węzłów i dróg.
`build_boundaries.py` następnie sprawdza pełne odwołania relacji i topologię.
Nie pobierano kolejnego pełnego PBF Niemiec. Robocze pobrania pozostają w
ignorowanym `.artifacts/boundaries/`, dane/raporty wynikowe w `paczki-testowe/granice-polska/`.

Granice to OSM `boundary=administrative`, `admin_level=2`, nie bbox wyciągów.
Uwzględniają administracyjny obszar morski. Przykładowo PL ma 23 drogi maritime=yes.
Geometria niesimplifikowana; Shapely/GEOS potwierdził topologię, bez naprawiania
czy domykania braków. Brakujące elementy i zagnieżdżone outer/inner to błąd.
Pełna walidacja topologii pozostaje zadaniem producenta, nie czytnika Android.

## Format i koszt sprawdzania

Własny JSON schema1: wymagane schema/source/snapshot/countries; kraj ma code,
name i polygons. Polygon to lista pierścieni (pierwszy zewnętrzny, reszta otwory),
punkt to `[longitude, latitude]`, pierścienie zamknięte, orientacja dowolna.
Czytnik strumieniowy, limity na plik: 32 Mi znaków, 500k pozycji, 10k pierścieni,
32 kraje. Tablice współrzędnych DoubleArray, bez pełnego drzewa JSON.

Geometria sprawdza przedziały między wszystkimi przecięciami segmentu z granicą.
Obsługuje otwory/enklawy i wyspy. Indeks 1024 pasów szerokości geograficznej
ogranicza kandydatów; IntArray referencji ma ograniczony rozmiar, patologiczne
rozkłady wracają do jednego pasa. Nie zmienia oryginalnych odcinków.

Polityka ma dodatkowy cache max16384 komórek 0.05°. Jednolity stan wnętrza lub
zewnętrza jest zapamiętany **wyłącznie po wykluczeniu jakiegokolwiek segmentu
granicy w całej komórce**, również pierścienia enklawy mieszczącego się wewnątrz.
Sprawdzenie samych rogów nie byłoby wystarczające. Oba końce drogi muszą być
w tej samej komórce; przy granicy, różnych komórkach lub niepewności stosowana
jest dokładna geometria. Brak dowolnego bufora zezwalającego na krótki wyjazd.

Pomiar początkowej referencji na JVM: liniowo ~13.85s/4427 odcinków, po indeksie
~47ms. Po integracji graf z ograniczeniem ~802ms, odczyt granicy ~183ms,
sprawdzenie referencji ~21ms (różny stan JIT/cache). To nie pomiar Android RAM.
Telefon nadal wymaga testu pamięci, czasów i UI. Numeryczna tolerancja punktu
1e-10 stopnia nie rozwiązuje niedokładności OSM ani rozbieżności źródeł.

## Weryfikacja i odtworzenie

```sh
python -m pip install -r tools/road_packs/requirements-boundaries.txt
python tools/road_packs/build_boundaries.py SOURCE.osm.pbf OUTPUT.boundaries.json --country PL
python tools/road_packs/convert_boundary_overpass.py RESPONSE.json QUERY.overpass OUTPUT.osm.pbf
python -m unittest discover -s tools/road_packs -p 'test_*.py'
./gradlew :app:testDebugUnitTest :app:checkCountryBoundaries :app:assembleDebug --offline --max-workers=2
```

Opcjonalne real-data testy wymagają lokalnych paczek produkcyjnych. Zwykłe testy
nie wymagają sieci ani paczek. Syntetyczne przypadki pokrywają przełącznik,
wyjście-powrót, dziury, cache, brakujące węzły, kierunki, dopasowanie, via i pętle.
Trasa referencyjna pozostaje 4428 punktów /100.58715812394955 km.

Członkostwo Schengen nie jest listą czynnych przejść, potwierdzeniem uprawnień
przejazdu ani stanem tymczasowych kontroli. Wyjątki terytorialne i dalsze państwa
Europy wymagają osobnego rozszerzenia. W tym zakresie nie oferujemy routingu
przez zewnętrzne granice Schengen. Rejestr kontrolny członkostwa oddzielnie od
geometrii: `tools/road_packs/plans/travel-areas-2026-12-01.json`.
Źródła: [OSM admin_level=2](https://wiki.openstreetmap.org/wiki/Tag:admin_level%3D2),
[Schengen — Council of the EU](https://www.consilium.europa.eu/policies/schengen-area/).

## Skrót dla całkowicie krajowego grafu (2026-12-05)

Po wczytaniu dróg `graphSegmentFilter` oblicza obwiednię wszystkich rzeczywistych
węzłów, łącznie z geometrią pełnych dróg wykraczającą poza bbox zapytania.
Jeżeli w całej obwiedni nie ma żadnego możliwego segmentu granicy, również
pierścieni enklaw, i środek jest wewnątrz dozwolonego terytorium, graf nie musi
sprawdzać każdej krawędzi osobno. AABB jest wypukły, więc również fragmenty
między węzłami i projekcje snap pozostają w sprawdzonym obszarze.
Nie jest to wyłączenie polityki: przy styku z granicą/niepewności nadal używany
jest dokładny filtr. Pin i gotowy ślad pozostają sprawdzane. Diagnostyka pokazuje
zastosowany wariant. Domyślna trasa spełnia dowód; geometria identyczna z referencją.
