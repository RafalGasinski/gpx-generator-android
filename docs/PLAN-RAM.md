# Pamięć podczas wyznaczania trasy

Audyt z 13 grudnia 2026 r. dla wersji `2bc9db0`. Zmiany badano w osobnych
klasach JVM poza aplikacją. Kod produkcyjny i progi bezpieczeństwa pozostają bez zmian.

## Rekomendacja

Zacząłbym od **gęstego indeksu węzłów**. To mała zmiana w
[CompactLongMap](../app/src/main/java/pl/example/gpxgenerator/model/CompactLongMap.kt),
która zmniejsza rozmiar tablic grafu dla obu źródeł dróg. Osobno warto odchudzić
historię przejazdu, jeśli włączono roadbook. Pełną przebudowę grafu odłożyłbym
do czasu testów tych dwóch zmian na Androidzie.

W próbach bez roadbooka trzy lokalne zmiany łącznie obniżyły medianę szczytu
sterty na trasie do Kielc o 17 MiB, ale podniosły ją na trasie do Żywca o 6,3 MiB.
Nie ma podstaw do wdrażania ich razem ani do podnoszenia limitów.
Na długich trasach nadal warto korzystać z trybu etapowego.

## Co i jak zmierzono

Lokalne paczki `pl-2026-11-30-r01`, Polska, bez szutru, bez Schengen, bez via,
jeden graf. Punkty pochodzą z [testu produkcyjnego](../app/src/test/java/pl/example/gpxgenerator/generator/ProductionRoadPackCheck.kt).
Start obu tras to 49.9961, 20.0358. Współrzędne Kielc są testowe i mogą się różnić
od tych z wcześniejszych pomiarów użytkownika.

| Właściwość | Żywiec | Kielce |
| --- | ---: | ---: |
| Meta | 49.6892, 19.2058 | 50.8661, 20.6286 |
| Węzły po scaleniu i filtrowaniu | 473 921 | 515 475 |
| Drogi | 42 758 | 52 710 |
| Skierowane krawędzie | 941 318 | 1 015 732 |
| Węzły z dwoma wyjściami | 416 797 | 438 120 |
| Wpisy w stanie A* | 274 377 | 353 264 |
| Maksymalna liczba elementów kolejki A* | 340 | 598 |
| Punkty śladu | 4 428 | 3 747 |
| Dystans w km | 100,587158 | 141,953338 |

Każdy wariant uruchomiono po trzy razy w osobnych procesach HotSpot 25
z `-Xmx512m -XX:ActiveProcessorCount=2`. Użyto klas debug i tymczasowych
wariantów Kotlin na ścieżce klas, z licznikami kolejki i rozmiaru stanu A*.
Bez wymuszania GC. Przebieg obejmował wybór i odczyt paczek, kontrolę granic,
`buildOwned`, `ViaRoutePlanner.findPath` z adaptacją punktów i opcjonalnie
`RoadbookGenerator.generate`. Pomiar zaczynał się po wczytaniu granic i kończył
przed weryfikacją wyniku. Nie obejmował UI, rysowania mapy ani zapisu GPX.

- **Alokacje** to przyrost `ThreadMXBean.currentThreadAllocatedBytes` w wątku
  obliczeń. Obiekt zwolniony w trakcie fazy nadal liczy się do tej sumy.
- **Szczyt** to największa zaobserwowana zajętość sterty procesu według
  [HeapMonitor](../app/src/main/java/pl/example/gpxgenerator/generator/HeapMonitor.kt)
  co 100 ms i na granicach faz. Uwzględnia obiekty czekające na GC i może ominąć
  krótki skok. Szczytów różnych faz nie sumujemy.
- Wyniki w tabeli to mediany w MiB. Każda para oznacza **Żywiec / Kielce**.
  Są to pomiary JVM na komputerze. Zachowanie ART, pamięć natywna i PSS telefonu
  wymagają osobnego pomiaru.

| Wariant bez roadbooka | Alokacje budowy grafu | Alokacje dopasowania i A* | Szczyt budowy grafu | Szczyt całego przebiegu |
| --- | ---: | ---: | ---: | ---: |
| Baza | 132,8 / 141,9 | 100,1 / 121,0 | 199,0 / 204,0 | 213,2 / 232,5 |
| A. Gęsty indeks | 124,0 / 133,7 | 98,7 / 104,7 | 188,4 / 192,5 | 208,5 / 243,0 |
| B. Dwie krawędzie bez tablicy listy | 123,3 / 131,9 | 102,5 / 103,6 | 195,0 / 206,0 | 233,0 / 228,0 |
| A + B | 114,5 / 123,7 | 98,7 / 118,6 | 180,5 / 195,3 | 224,5 / 237,5 |
| C. Dopasowanie po indeksach | 132,8 / 141,9 | 70,0 / 73,4 | 201,0 / 205,0 | 239,5 / 214,5 |
| A + B + C | 114,5 / 123,7 | 71,0 / 69,1 | 184,5 / 193,5 | 219,5 / 215,5 |

Dla Żywca zakres szczytów wynosił 210,8–213,5 MiB w bazie i 217,5–221,1 MiB
dla A + B + C. Dla Kielc odpowiednio 229,5–232,5 i 196,0–221,0 MiB.
Rozrzut i różnice kierunku zmian są powodem, by oceniać każdy etap osobno.
W każdym wariancie zachowano dystans i SHA-256 pełnej sekwencji współrzędnych
(kolejno szerokość i długość jako dwa `Double` w porządku big-endian).
Skróty zaczynają się od `92fe429353e7` i `51f32e7dc96b`.

## Małe zmiany do oceny

### A. Zmniejszyć tablice przechowywane przez cały routing

Dla liczby węzłów N i pojemności tablicy mieszającej C obecny
`CompactLongMap` ma `LongArray(C)`, tablicę referencji do punktów o rozmiarze C
i `IntArray(N)` wyznaczającą kolejność iteracji. [OsmRoadGraph](../app/src/main/java/pl/example/gpxgenerator/model/OsmRoadGraph.kt)
używa też C dla liczników stopni i referencji do list sąsiedztwa. Na obu
trasach C = 1 048 576. Ponad połowa miejsc jest pusta.

W prototypie tylko `IntArray(C)` ma zapas na kolizje. Zero oznacza wolne miejsce,
pozostałe wartości to indeks węzła powiększony o jeden. Klucze `LongArray(N)`
i referencje do tych samych punktów trafiają do kolejnych pozycji w kolejności
iteracji źródła. `slotOf` zwraca indeks z zakresu 0 do N−1 albo −1 dla braku.
Pozostałe tablice grafu są przez to krótsze. Zachowujemy wszystkie wartości
`Long`, pierwszy punkt używany do liczenia odległości, osobną kolejność
sąsiedztwa i kolejność krawędzi. Kosztem jest dodatkowy odczyt indeksu przy
wyszukiwaniu klucza.

Przy referencji 4 B sam indeks i tablice węzłów oszczędzają 8 × (C − N) bajtów.
Po dodaniu tablicy list sąsiedztwa różnica w gotowym grafie wynosi 12 × (C − N).
Liczniki stopni zajmują dodatkowo o 4 × (C − N) bajtów mniej podczas budowy.
To obliczenie pomija nagłówki i wyrównanie. **Nie przewiduje szczytu sterty.**

| Dane | C | Mniej w gotowym grafie | Mniej alokacji tablic przy budowie |
| --- | ---: | ---: | ---: |
| Żywiec | 1 048 576 | 6,58 MiB | 8,77 MiB |
| Kielce | 1 048 576 | 6,10 MiB | 8,13 MiB |
| Warszawa, historyczne N = 1 924 347 | 4 194 304 | 25,98 MiB | 34,64 MiB |

Warszawa to model oparty na liczniku użytkownika. Nie uruchamiano tej trasy
w eksperymencie. Wcześniejszy pomiar telefonu pokazał 503 MiB podczas budowy
grafu i 512 MiB podczas routingu. Zmniejszenie samego grafu może nie wystarczyć.

### B. Specjalizować najczęstszy rozmiar listy sąsiedztwa

Dla dwóch wyjść prototyp zastępuje `ArrayList` z osobną tablicą obiektem
z dwiema referencjami do oryginalnych krawędzi. Pozostałe stopnie bez zmian.
Zachowuje interfejs `List` i tożsamość obiektów ważną dla rond, szutru oraz
krawędzi częściowych. Potrzebny jest test dokładnego wypełnienia listy
i jej kolejności. Zysk w alokacjach budowy to około 9,5–10 MiB.
Wyniki szczytu są mieszane, więc ten etap ma niższy priorytet.

### C. Ominąć tworzenie obiektów podczas dopasowania pinezek

[RoadRoutePlanner.snap](../app/src/main/java/pl/example/gpxgenerator/generator/RoadRoutePlanner.kt)
przechodzi przez wszystkie wpisy `CompactAdjacency` przy każdym dopasowaniu.
Iterator tworzy `Entry`, a generyczny klucz może wymagać opakowania `Long`.
Prototyp czyta identyfikator i listę po indeksie w istniejącej tablicy
`order`, a następnie przechodzi po liście po indeksach. Zwykłe mapy wymagają
zachowania dotychczasowej ścieżki. Należy zachować remis rozstrzygany przez
pierwszą napotkaną krawędź, filtr komponentu i kontrolę anulowania.

Spadek alokacji całej fazy dopasowania i A* wyniósł około 30 i 48 MiB.
Przy dużej liczbie via lub pętlach warto sprawdzić też czas i GC. Nie traktować
tego jako potwierdzonego sposobu obniżenia maksimum na każdej trasie.

### D. Przechowywać historię roadbooka w istniejącym stanie A*

[AStarRouter](../app/src/main/java/pl/example/gpxgenerator/generator/AStarRouter.kt)
przy `captureTraversals` zakłada `HashMap<Long, OsmGraphEdge>` z ostatnią
wybraną krawędzią dla każdego poprawionego węzła. W chwili dotarcia do celu
było w niej 274 376 i 353 263 wpisów. [RoutingState](../app/src/main/java/pl/example/gpxgenerator/generator/RoutingState.kt)
ma już indeks tych węzłów i pojemność 524 288 na obu trasach.

Prototyp D wykorzystuje ten sam indeks dla opcjonalnej tablicy referencji
do oryginalnych krawędzi. Przy referencji 4 B ostatnia tablica zajmuje 2 MiB.
Odpadają wpisy mapy i obiekty kluczy. Dla zwykłego GPX tablica nie powstaje.
Przy powiększaniu tablic trzeba przenieść referencje razem z kosztami i rodzicami
oraz uwzględnić rozmiar tablicy w budżecie. W implementacji docelowej najlepiej
przekazać krawędź do `improve`, żeby uniknąć ponownego wyszukiwania pozycji.
Samo odtworzenie krawędzi z pary węzłów byłoby błędne przy drogach równoległych.

| Wariant z roadbookiem | Alokacje dopasowania i A* | Szczyt całego przebiegu z roadbookiem |
| --- | ---: | ---: |
| Baza | 119,1 / 134,3 | 241,3 / 232,5 |
| D | 104,8 / 119,0 | 231,3 / 242,4 |

Porównano także SHA-256 serializacji wyniku `Roadbook` przez Gson. Zgodność
we wszystkich próbach, odpowiednio 63 i 102 instrukcje. D badano osobno.
Wzrost maksimum na Kielcach przemawia za utrzymaniem obecnej blokady
roadbooka w zakresie ostrzeżenia.

## Pozostałe źródła kosztu

- **Paczki.** [RoadPackReader](../app/src/main/java/pl/example/gpxgenerator/offline/packs/RoadPackReader.kt)
  używa już `TileNodeTable` z tablicami liczb i współrzędnymi E7, `BitSet`
  oraz `PackedNodeIds` z `LongArray`. Widoczny typ `List<Long>` nie oznacza tu
  kolekcji obiektów. Po scaleniu nadal istnieje `HashMap<Long, GeoPoint>`.
  Podczas kompaktowania współistnieje z indeksem, ale punkty są współdzielone.
  `buildOwned` czyści mapę, a `prepareGraph` ogranicza czas życia dróg źródłowych.
  Usuwanie każdego wpisu w trakcie przenoszenia było już częścią wycofanej próby.
- **HTTP i cache.** [OverpassParser](../app/src/main/java/pl/example/gpxgenerator/network/OverpassParser.kt)
  i [OverpassCacheCodec](../app/src/main/java/pl/example/gpxgenerator/network/OverpassCacheCodec.kt)
  wciąż tworzą `ArrayList<Long>`. Można wydzielić wspólny `PackedNodeIds`,
  budować identyfikatory w rosnącym `LongArray` i użyć `nodeIdAt` także przy
  walidacji i zapisie cache. Drugi krok to zastąpienie `referencedNodeIds`
  w parserze zbiorem opartym na `LongArray` z oddzielnym znacznikiem zajętości.
  Zachować walidację kompletności, kolejność i reguły scalania świeżych danych
  z cache. To osobne zadanie wyłącznie dla online. Brak pomiaru HTTP w tym audycie.
- **Budowanie grafu.** Tymczasowe `keyOrder: HashMap<Long, Unit>` w
  `countDegrees` odwzorowuje kolejność odwiedzania dróg. Można ograniczyć
  powtórne wstawianie kluczy do pierwszego zwiększenia licznika danego węzła.
  Liczba przechowywanych kluczy pozostanie taka sama. Nie zastępować mapy
  zwykłą kolejnością dodania. Przy remisie zmieniłoby to wybrany segment.
  W próbie z 10 grudnia `GraphNodeOrder` przy kolizjach uruchamiał zapasową
  mapę razem z dodatkowymi tablicami. Szczegóły w [historii](MEMORY.md).
- **A*.** Koszty, identyfikatory, rodzice, długości i flagi są już w tablicach
  prymitywnych. Mają łącznie 33 B na pozycję, czyli 16,5 MiB przy pojemności
  524 288. Przy wzroście z 262 144 przez chwilę potrzeba 24,75 MiB na oba
  zestawy. Nie warto z góry rezerwować miejsca dla wszystkich węzłów grafu.
  Kolejka zawierała jednocześnie najwyżej kilkaset `NodeScore`. Własny kopiec
  z `LongArray` i `DoubleArray` mógłby ograniczyć tworzenie obiektów, lecz ma
  mały potencjał redukcji żywej pamięci w tych próbach i ryzyko zmiany remisów.
- **Pętle i ponowne dopasowanie.** `RoadComponents` już korzysta z tablic.
  Dodatkowe struktury dla silnie spójnych składowych powstają przy pętlach
  lub po nieudanym dopasowaniu. Warto osobno zmierzyć wielokrotne skanowanie
  grafu w tych scenariuszach. `findNearestNodeCandidates` z listą par dla
  wszystkich węzłów nie jest wywoływane w bieżącym przepływie generowania.

## Kolejność wdrażania i weryfikacja

1. **Utrwalić pomiar odniesienia na telefonie.** Użyć tej samej wersji paczek,
   punktów, opcji i limitu sterty. Osobno porównać pierwsze uruchomienie i serię
   co najmniej pięciu powtórzeń, naprzemiennie baza i pojedynczy wariant.
   Zebrać medianę oraz zakres szczytów, pamięć przed i po, maksima faz, czasy,
   liczby węzłów i dróg. Do diagnostyki dodać pojemności tablic i maksimum
   kolejki. Przy pomiarach routingu oddzielić dopasowanie od A*.
2. **Sprawdzić A w izolacji.** Rozszerzyć `CompactLongMapTest` o odwzorowania
   indeksów, kolizje, wszystkie wartości Long i rozmiary tuż poniżej oraz powyżej
   progu 75%. Porównać ślad punkt po punkcie, dystans, projekcje i kolejność
   sąsiedztwa. Sprawdzić oba źródła, oba kierunki, drogi równoległe i remisy.
3. **Sprawdzić D osobno.** Wymusić kilka zmian pojemności i poprawę kosztu
   w tym samym węźle. Sprawdzić krawędzie częściowe, ronda, szuter, ręczne via
   oraz brak historii dla GPX. Porównać komplet instrukcji z bazą.
4. **C, potem ewentualnie B.** Osobne pomiary. Uwzględnić pętlę ze Skawiny
   na południe, trasę z pięcioma via, przypadek ponownego dopasowania,
   anulowanie, brak połączenia i ciągłość styku etapów przez `RoadAnchor`.
   Dla Radomia i Warszawy respektować obowiązujące ostrzeżenia oraz wymagane
   etapy. Nie odblokowywać drogich prób przez zmianę progów.
5. **Decyzja po każdej zmianie.** Warunkiem jest zgodność trasy i instrukcji,
   brak nowych OOM oraz powtarzalna poprawa na urządzeniu bez istotnego
   pogorszenia czasu i maksimum pozostałych tras. Jeśli zysk mieści się
   w rozrzucie, pozostać przy prostszej wersji. Uruchomić testy JVM, build
   i testy produkcyjnych paczek opisane w [AGENTS.md](../AGENTS.md).

## Kiedy rozważyć większą zmianę

Jeżeli po testach nadal ogranicza nas rozmiar **gotowego grafu**, największy
potencjał ma skompresowana reprezentacja sąsiedztwa CSR. W historycznym
histogramie JVM dla Beskidów same obiekty `OsmGraphEdge` zajmowały około
43 MiB przy 941 164 krawędziach. To starszy zestaw, z innym filtrowaniem.
Przy około milionie krawędzi każde 8 B mniej na krawędź daje około 7,6 MiB
różnicy przed doliczeniem nowych indeksów.

1. Wprowadzić wewnętrzny odczyt kolejnych wyjść węzła i porównać oba
   odczyty na dotychczasowym grafie. Zachować osobną kolejność dopasowania.
2. Z liczników stopni policzyć początki zakresów `IntArray(N + 1)`.
   W drugim przebiegu dróg zapisać od razu docelowe indeksy `IntArray(E)`,
   długości i mnożniki w dwóch `DoubleArray(E)` oraz indeksy klas dróg.
   E oznacza liczbę skierowanych krawędzi. Nie tworzyć dwóch pełnych grafów
   w jednym procesie na telefonie. Nie obniżać precyzji do `Float`.
3. Przenosić kolejno dopasowanie, A*, analizę spójności i roadbook.
   Tożsamość skierowanej krawędzi zastąpić jej indeksem. Dla odcinków
   częściowych zachować odwołanie do oryginału, dla metadanych opcjonalne
   flagi w `BitSet`. Indeks jest ważny tylko w obrębie grafu jednego etapu.
4. Porównać wyniki starego i nowego wariantu w osobnych przebiegach na
   tych samych wejściach. Zostawić format paczek, granice obszaru, koszt,
   heurystykę i politykę zasobów bez zmian.

Jeśli maksimum wystąpi **podczas odczytu**, CSR nie rozwiąże tego problemu.
Wtedy osobno zbadać scalanie węzłów w prymitywnym indeksie i przejście
do gotowej mapy bez drugiej kopii kluczy. Trzeba zachować wykrywanie
sprzecznych współrzędnych, kolejność źródła i dokładność danych z HTTP.
Żaden z tych większych wariantów nie jest obecnie wdrożony.
