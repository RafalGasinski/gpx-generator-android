# Pamięć projektu

## Stałe wymagania użytkownika

- Nie dodawać i nie używać rosyjskich serwerów ani usług. VK Maps / maps.mail.ru zostało wyraźnie odrzucone i usunięte. Przy wyborze kolejnych dostawców sprawdzać operatora i kraj; nie przywracać tego endpointu.
- Router pozostawić bez zmian do odrębnego polecenia użytkownika.
- Nie rozwijać ani nie przywracać pobierania/importu map OsmAnd OBF/OSF.
  Użytkownik wyraźnie zrezygnował z tego źródła; pozostają własne paczki OSM
  i Overpass. Integracja otwierania gotowego GPX w OsmAnd jest osobną funkcją
  i pozostaje dostępna.

## 2026-11-14 — obserwacje i ustalenia

- Użytkownik uważa MVP za osiągnięte. Celem przed rozbudową jest dopracowane minimum, z naciskiem na poprawność tras oraz małe zużycie transferu i RAM.
- Testy rdzenia mają być izolowane, bez sieci, emulatora i telefonu; małe grafy i lokalne przykłady odpowiedzi Overpass. Testy regresji dodawać razem z poprawkami.
- Testy manualne ujawniają fragmenty śladu poza drogami; ogólna jakość tras jest akceptowalna.
- Według obserwacji użytkownika pobieranie często dochodzi do próby 4/4; wcześniejsze próby kończą się timeoutami lub HTTP 502. Nie ma jeszcze zapisanych logów potwierdzających przyczyny ani wielkość odpowiedzi.
- W aktualnym kodzie próba 4/4 to `https://z.overpass-api.de/api/interpreter`, a 1/4 to `https://overpass-api.de/api/interpreter`. Pozostałe adresy to `overpass.kumi.systems` i `overpass.private.coffee`.
- Kumi jest dawną nazwą instancji Private.coffee; nie traktować tych adresów jako dwóch niezależnych dostawców. Źródła: https://overpass.kumi.systems/ oraz https://wiki.openstreetmap.org/wiki/Overpass_API#Public_Overpass_API_instances
- Do sprawdzenia przy poprawkach sieci: preferowanie endpointu skutecznego w lokalnych pomiarach, duplikacja dostawców, bbox i liczba elementów, rzeczywiste bajty, czasy i błędy każdej próby, timeout serwera 25 s / odczytu klienta 45 s, budżet całego zadania. Sama zmiana kolejności nie rozwiązuje nadmiernego obszaru ani przeciążenia serwera.
- Użytkownik zatwierdził realizację planu etapami, nie wszystko naraz. Pierwszy etap: dodano 9 lokalnych testów JVM budowy grafu i A* oraz `docs/TESTING.md`; `./gradlew :app:testDebugUnitTest` zakończyło się sukcesem (9 testów, 0 błędów). Nie zmieniono logiki produkcyjnej ani endpointów. Następny etap: test regresji i poprawka podłączania punktów do sieci drogowej, aby nie dopisywać niezweryfikowanych odcinków do GPX.
- Drugi etap wykonany: `RoadRoutePlanner` dopasowuje pinezki do najbliższych odcinków grafu, z limitem 200 m. Zastąpiono pięć kandydatów węzłowych i do 25 prób A* jednym wyszukiwaniem z maksymalnie dwoma wirtualnymi węzłami, bez kopiowania grafu. Brak połączenia oznacza błąd, bez cichego wyboru dalszej drogi. GPX oraz `RouteCandidate.start/end` używają dopasowanych punktów; UI pokazuje odległości od wybranych pinezek. Dystans sumowany jest z faktycznie wybranych krawędzi. Dodano 13 testów dopasowania; pierwsze 8 odtworzyło błędy przed poprawką. Końcowa weryfikacja: 22 testy przeszły oraz `:app:assembleDebug` zakończone sukcesem, wszystko z `--offline`. Bez testów manualnych na telefonie. Endpointy i reguły dostępu/nawierzchni pozostawiono do kolejnych etapów.
- Trzeci etap wykonany: builder grafu wyklucza znane nawierzchnie nieutwardzone przy wyłączonym szutrze dla wszystkich klas dróg; włączenie szutru dodaje mnożnik kosztu 1,5 względem tej samej klasy z nawierzchnią utwardzoną/nieznaną. Brakujące/nierozpoznane nawierzchnie pozostają dopuszczone, również na `track`; utwardzony `track` nie wymaga szutru. Autostrady, ekspresówki i ich łącznice są zawsze wykluczane w grafie, niezależnie od ustawień i zapytania sieciowego. Zaktualizowano opis opcji w UI i `docs/TESTING.md`. Dodano 9 testów, 5 odtworzyło błąd przed poprawką. Weryfikacja: 31 testów przeszło i APK debug zbudowane offline. Bez testów manualnych. Kolejny planowany etap: kierunkowość (`oneway=-1`, ronda), następnie dostęp i diagnostyka Overpass; ograniczenia skrętu osobno.
- Czwarty etap wykonany: `WayDirection` zastępuje boolean kierunkowości. Parser obsługuje `oneway=-1`, domyślny kierunek `junction=roundabout` i pierwszeństwo jawnego `oneway`, niezależnie od kolejności tagów; `junction=circular` nie narzuca kierunku. Kierunki zmienne i nieznane jawne wartości są pomijane. Wydzielono strumieniowy `OverpassParser` i `OverpassCacheCodec` używające Gson 2.11.0 dla testów JVM bez Androida. Cache v2 przechowuje kierunek; stare wpisy są odrzucane i usuwane przy odczycie, potem pobierane ponownie na żądanie. Dodano 13 testów; 5 z pierwszych 8 odtworzyło błędy przed poprawką. Końcowo 44 testy i APK debug zbudowane z `--offline`; początkowe przygotowanie nowej zależności wymagało jednorazowego pobrania brakujących adnotacji Gson. Bez testów manualnych na telefonie. Endpointy bez zmian. Następny etap: reguły dostępu, potem diagnostyka Overpass; ograniczenia skrętu i warunki czasowe osobno.
- Piąty etap wykonany: parser rozstrzyga dostęp dla motocykli wg `motorcycle > motor_vehicle > vehicle > access`, zapisując jedno pole `MotorcycleAccess` na drogę. Builder wyklucza drogi o efektywnym dostępie RESTRICTED, więc nie są też kandydatami do dopasowania pinezek. Brak tagów i jawne `yes/permissive/designated/official/discouraged` dopuszczają przejazd; pozostałe wartości wykluczają drogę z rekreacyjnej trasy. Dotyczy to również `destination/customers/delivery/agricultural/forestry/private/permit`: obsługa końcowego dojazdu i szczególnych uprawnień pozostaje osobną pracą. Zezwolenie szczegółowe może nadpisać ogólny zakaz, ale nie znosi filtrów nawierzchni/klasy drogi ani kierunku. Cache v3 wymaga poprawnego `motorcycleAccess`; v2 i starsze wpisy są odrzucane przy odczycie i ponownie pobierane na żądanie. Dodano 16 testów; 10 z pierwszych 12 odtworzyło błędy. Końcowo wszystkie 60 testów oraz APK debug przeszły offline. Bez testów manualnych na telefonie. Endpointy i zapytania bez zmian. Następny etap: diagnostyka Overpass i uporządkowanie endpointów. Bariery na węzłach, warunki czasowe/kierunkowe oraz zakazy skrętu pozostają do osobnych etapów.

## 2026-11-15 — etap szósty

- Dodano Android-free `OverpassNetwork`, `RoadBounds` i diagnostykę każdej próby. Preferowana kolejność: z.overpass-api.de, overpass.private.coffee, overpass-api.de; usunięto alias Kumi. Dwa adresy .de mają wspólny identyfikator dostawcy; po 429 pomijamy kolejny adres tego dostawcy w danym zadaniu. Po 400 nie ponawiamy identycznego zapytania. Timeout pojedynczego HTTP 60 s, budżet kolejnych prób 120 s, bez zwiększania serwerowego timeoutu 25 s. Usunięto wymuszone Connection: close i blokujący sleep; wyłączono ukryte retries i przekierowania HTTP.
- Liczymy odczytaną treść HTTP wszystkich prób, osobno przed/po dekompresji gzip. To nie pełny transfer operatora (bez nagłówków, TLS/TCP, wewnętrznego odrzucania danych HTTP, mapy/geokodera); błędy mają tylko ograniczoną próbkę treści. Diagnostyka zawiera bbox/powierzchnię, czas, status, klasyfikację błędu i liczbę poprawnie sparsowanych węzłów/dróg. Widoczna w rozwijanych szczegółach UI i błędzie końcowym; tekst kopiowalny. Lokalny Logcat: tag Overpass. Cache-hit pokazuje 0 prób i 0 bajtów.
- Parser odrzuca remark, brak elements, brakujące węzły dróg i dodatkowe dokumenty JSON; dane częściowe nie trafiają do cache. Czytnik cache v3 także odrzuca brakujące węzły, bez zmiany formatu. Poprawne puste elements nie powoduje kolejnych prób.
- Dodano 22 testy (17 HTTP z odpowiedziami w pamięci bez gniazd + 5 walidacji). Trzy testy walidacji odtworzyły błędy przed poprawką. Wszystkie 82 testy i APK debug zbudowane offline. Bez testów na publicznych endpointach i telefonie. Następny krok: pomiary na telefonie przez Szczegóły pobierania, następnie kontrola wielkości obszaru i optymalizacja cache. RAM nadal wymaga poprawy pomiarów; nie zmieniono zakresu zapytania ani algorytmu trasowania w tym etapie.

## 2026-11-18 — pomiar manualny użytkownika

- Użytkownik potwierdził poprawę problematycznych fragmentów tras, działanie aplikacji i pobranie trasy bez konieczności ponawiania przez użytkownika.
- Trasa długości około 100 km: UI treść HTTP 12 MB, RAM 78 MB, czas 166 s (kategoria sieć 160 s, A* Router 6 s), obszar 3120 km². Podana próba overpass-api.de: 48 s, odebrane 12 361 507 B, rozpakowane 66 253 499 B, 565 744 węzły, 49 809 dróg. To pomiar użytkownika, bez pełnej historii prób ani profilu urządzenia.
- Weryfikacja kodu: kategoria 6 s obejmuje budowę grafu, dopasowanie obu punktów i A*, a 160 s obejmuje sprawdzanie cache, wszystkie próby HTTP z parsowaniem oraz zapis cache. Z różnicy 160/48 s nie można wywnioskować, że pozostały czas zajęło pobieranie z serwera. Wskaźnik RAM nadal zastępuje przyrost sterty powyżej 50 MB szacunkiem rozmiaru grafu, więc 78 MB nie jest wiarygodnym pomiarem szczytu.
- Omówiono dalszą optymalizację; bez zmian logiki w tej turze. Zalecany mały następny etap: rozdzielić pomiary cache/network/build/snap/A* i poprawić etykiety RAM; potem optymalizować reprezentację grafu i geometrię na podstawie tych pomiarów.
- Użytkownik wyraźnie zaakceptował 6 s routingu i polecił zostawić router w spokoju. Aktualny zakres to wyłącznie diagnoza około 112 s poza podaną próbą HTTP: odczyt/sprawdzanie i zapis cache. Nie optymalizować routera bez dalszego polecenia.
- Etap siódmy wykonany: wydzielono instrumentowaną logikę plików `OverpassDiskCache` i dodano `CacheDiagnostics` do diagnostyki Overpass. Osobno mierzymy sprawdzanie cache (w tym sprzątanie i odtworzenie grafów), wszystkie HTTP z parsowaniem oraz zapis cache (sprzątanie i serializacja/zapis). Liczniki: znalezione pliki po sprzątaniu, próby odczytu, suma ich pełnych rozmiarów (nie fizyczne bajty odczytu), niepoprawne pliki/błędy; zapis raportuje rozmiar i status WRITTEN/SKIPPED/FAILED. UI ma trzy osobne czasy i kopiowalne szczegóły; logi pod tagiem Overpass. Statystyki lookup zachowane także przy błędzie HTTP. Nieudany zapis nie blokuje trasy. Nie zmieniono routera, grafu, kodeka/formatu cache, kolejności odczytów ani synchronicznego sposobu zapisu. Dodano 10 testów na plikach tymczasowych; wszystkie 92 testy i APK debug zbudowane offline. Brak pomiaru na telefonie; kolejnym krokiem jest powtórzenie pomiaru użytkownika i ustalenie winnego etapu przed optymalizacją. Dotychczasowy limit cache 50 MiB nadal może usunąć duży plik przy kolejnym odczycie; nie naprawiano tego w etapie pomiarowym.
- Dalsze testy użytkownika: ta sama trasa z cache przygotowanie 5,07 s (odczyt 4,92 s), router 16 s. Nowa trasa wizualnie dłuższa zakończyła się crashem na etapie zapisu. W górach wystąpiło „przesuń pinezki na połączone drogi”, szuter był wyłączony; współrzędnych i logu crasha użytkownik nie zachował. Obrót pion/poziom resetował formularz i przerywał zadanie. Jedna próba timeout, następna: trasa 92,5 km / 4845 punktów, HTTP 6,64 MB, RAM 41,3 MB, total 102 s, przygotowanie 99 s, router 2,8 s, cache odczyt 2,35 s, HTTP/parsowanie 41,15 s, cache zapis 56 s. Potwierdzony bottleneck zapisu; bez logu nie ustalono bezpośredniej przyczyny crasha. Użytkownik sugerował osobne czyszczenie cache i rozważał dodatkowe serwery.
- Etap ósmy wykonany: zapis JSON v3 przez BufferedWriter 64 Ki znaków do pliku tymczasowego, następnie atomowe zastąpienie (fallback gdy brak wsparcia). Nie tworzymy całego JSON w RAM. Test przerwanego zapisu potwierdza zachowanie starego poprawnego pliku. Osobny przycisk Wyczyść cache dróg w IO zachowuje punkty/trasę; reset punktów od teraz nie czyści cache. Stan formularza i scope operacji przeniesiono do GeneratorViewModel/viewModelScope, aby przetrwały obrót Activity; długie operacje używają application Context. Błędy trasy zawierają współrzędne i ustawienie szutru. Cztery nowe testy; wszystkie 96 testów i APK debug zbudowane offline. Test ViewModelStore nie jest testem obrotu na telefonie. Mały desktopowy benchmark identycznego JsonWriter dla 100 tys. syntetycznych węzłów: mediana bez bufora 141 ms, z buforem 62 ms, identyczne pliki; nie ekstrapolować wyniku na 56 s telefonu. Router, filtry i serwery niezmienione. Następny krok: pomiar zapisu tej samej trasy po zmianie oraz ręczny test obrotu i oddzielnego czyszczenia cache. Crash i górskie połączenie pozostają nieodtworzone; nie deklarować ich naprawy.
- Użytkownik potwierdził na telefonie, że poprawka obrotu ekranu działa. Problem resetu przy obrocie uznajemy za zweryfikowany; nadal oczekujemy pomiaru zapisu cache po buforowaniu i weryfikacji zgłoszonego crasha.
- Następny pomiar po buforowaniu cache: domyślna trasa 97,4 km, szuter włączony; HTTP 11,79 MB, RAM 84,7 MB, total 73 s, przygotowanie 56 s, router 16 s, HTTP/parsowanie 56 s, cache zapis 5 s. Zapis wyraźnie krótszy niż wcześniejsze 56 s, ale to inna próba i ustawienie szutru. Podane czasy etapów nie sumują się dokładnie; przy dalszym profilowaniu poprosić o pełny tekst diagnostyki. Nie uznawać 56 s HTTP/parsowania za sam czas CPU JSON.
- Etap dziewiąty wykonany: bufory gzip 64 KiB i czytnika 64 Ki znaków, nadal streaming; parser usuwa nieużywane węzły w pierwotnej mapie zamiast kopiowania do drugiej dużej mapy. Zawartość danych i reguły pozostają te same. Diagnostyka prób rozbija czas na do nagłówków, sumę czasu surowych odczytów i pozostałe przetwarzanie; obejmuje oczekiwanie na serwer i dane, nie izoluje czystego CPU. Czasy odczytów zbierane w ns także przy wyjątku, bez podwójnego zliczania na warstwie JSON. Cztery nowe testy; wszystkie 100 testów i APK debug zbudowane offline. Router, format cache i endpointy bez zmian. Kolejny krok: pomiar na telefonie trzech nowych czasów w szczegółach pobierania, aby rozstrzygnąć czy pozostały koszt to oczekiwanie na dane czy lokalne przetwarzanie. Nie obiecywać usunięcia całych 56 s przez parser.
- Etap dziesiąty po kolejnym timeout .de: dodano instancję Europy Dresel i globalną VK Maps, zmieniono kolejność na Dresel -> Private.coffee -> VK Maps -> overpass-api.de. Dresel używany tylko gdy cały bbox mieści się w konserwatywnym prostokącie Europy Środkowej 45–55N / 5–25E; poza nim i na przekroczeniu granicy przechodzimy od razu do globalnych serwerów. Usunięto alias z.overpass-api.de, aby wszystkie adresy reprezentowały niezależnych dostawców. Limity 60 s/próbę i 120 s/zadanie pozostają; budżet może nie wystarczyć na wszystkie adresy. Dwa nowe testy (fallback i pokrycie) + aktualizacja kolejności; wszystkie 102 testy i APK debug przeszły offline. Osobny realny test Dresel: status OK (4 wolne sloty) i mały POST o node(1) zwrócił JSON. Próba statusu VK Maps z tego środowiska miała timeout 15 s — nie twierdzić, że został potwierdzony dużym zapytaniem. Źródła i ograniczenia w docs/TESTING.md. Router, query i cache niezmienione.
- Kolejny pomiar użytkownika: do nagłówków HTTP około 45 s, suma odczytów 144 ms, przetwarzanie poza odczytem 6,6 s. Dominuje etap przed nagłówkami (około 87% sumy tej próby); nie interpretować go jako samego CPU serwera, bo obejmuje też DNS/połączenie/TLS/wysłanie i ewentualny proxy/kolejkę. 144 ms to czas wywołań odczytu, nie pełny upływ czasu transferu, który przeplata się z przetwarzaniem. Użytkownik zabronił rosyjskich serwerów: usunięto VK Maps. Aktualna kolejność: Dresel (obszar ograniczony jak wyżej), Private.coffee, overpass-api.de. Test kolejności wyklucza VK/mail.ru; fallback z błędu Dresel i timeoutu Private.coffee prowadzi do .de.
- Etap jedenasty: na prośbę użytkownika ograniczono rozmiar pojedynczego pobierania. `RoadRegionPlanner` dzieli duży bbox na maks. 64 prostokąty do ok. 1000 km², po dłuższym boku, bez zmniejszenia całkowitego pokrycia. `RoadDataDownloader` pobiera sekwencyjnie, zapisuje każdy poprawny fragment, scala nodes/ways po ID i nie zwraca niekompletnego grafu. Ponowienie tej samej trasy pobiera tylko brakujące części; poprawne puste fragmenty też cache'owane. Świeże dane sieciowe mają pierwszeństwo nad starszym cache. Działający endpoint preferowany dla kolejnych części, dostawca po 429 wyłączony do końca zadania. Wszystkie części dzielą budżet HTTP 120 s, Call najwyżej 60 s/pozostały czas.
- Cache etapu 11: metadane bbox/v3 czytane przed grafem, wybierany najmniejszy obejmujący plik; niepasujące grafy nie są odtwarzane. Stary pełny cache nadal sprawdzany jako skrót. Nowe fragmenty w overpass_parts_v1 (128 MiB), legacy 50 MiB; oba katalogi czyści osobny przycisk. Ograniczenie rozmiaru egzekwowane także po zapisie, nowy normalny wpis chroniony, zbyt duży wpis pomijany. Nazwy SHA-256 z pełnych współrzędnych eliminują kolizje zaokrągleń. Format v3 i buforowany/atomowy zapis zachowane. UI pokazuje fragmenty cache/sieć, scalanie, duplikaty i unikalne nodes/ways; każda próba ma własny bbox.
- Weryfikacja etapu 11: dawny zbędny odczyt całego cache odtworzony testem przed zmianą; dodano 23 testy (4 planera, 13 pobierania, 6 cache). Wszystkie 125 testów i APK debug przeszły offline. Router nietknięty, bez rosyjskich endpointów, bez publicznego pobierania dużych danych. Kolejny krok: pierwszy download tej samej trasy po wyczyszczeniu cache i powtórka bez czyszczenia, ewentualnie ponowienie po timeout bez utraty zapisanych części. Nie obiecywać eliminacji 502/timeout ani przyspieszenia pierwszego pobrania: mniejsze zapytania zwiększają ich liczbę/duplikację na granicach. To podział zależny od bbox, nie globalne stałe kafle; małe przesunięcie punktów może zmienić części i ograniczyć reuse między różnymi trasami. Szczegóły w docs/TESTING.md.


### Opcjonalny overpass.ch do testów

W ignorowanym przez Git pliku `local.properties` dodaj
`overpass.ch.apiKey=TWOJ_KLUCZ` i ponownie zbuduj wariant debug.
Alternatywnie ustaw zmienną środowiskową `OVERPASS_CH_API_KEY` podczas budowania
(ma pierwszeństwo). Klucz można uzyskać na https://overpass.ch/pricing.
Nie wklejaj go do kodu ani logów. Konfiguracja jest tylko dla debug; release
pozostaje bez klucza. Klucz jest możliwy do wydobycia z APK debug, więc nie
udostępniaj takiego APK publicznie.

Z kluczem `https://api.overpass.ch/v1/interpreter` jest pierwszym endpointem,
a dotychczasowi dostawcy pozostają awaryjni. Bez klucza lista się nie zmienia.
Uwierzytelnienie: nagłówek `X-API-Key`, bez sekretu w URL i diagnostyce.
Test izolowany sprawdza nagłówek, fallback po 502 i brak klucza u kolejnego
operatora. Nie wykonano próby z rzeczywistym kluczem ani benchmarku usługi.
Plan Free jest do testów niekomercyjnych; ma niższy priorytet niż płatne zapytania,
więc nie gwarantuje eliminacji timeoutów. Szczegóły: https://overpass.ch/docs.


- Decyzja użytkownika: porzucić import map OsmAnd (blokada Android/data,
  niedozwolona zmiana storage, pusty eksport) i przejść na własne paczki OSM.
  Wdrożono .gpxroads v1: komputerowy builder PBF (pyosmium + SQLite), indeksowane
  binarne fragmenty ZIP, oryginalne OSM IDs, licencja ODbL/atrybucja i źródła.
  UI teraz Overpass / Paczki OSM offline, prywatny katalog road_packs.
  Usunięto cały stary czytnik/import OBF i OSF, jego testy i fixture.
  Danych prywatnych starych importów nie kasujemy automatycznie.
  Brak fallbacku sieciowego; podkład/geokodowanie nadal mogą używać internetu.
  Router/builder grafu/snap bez zmian. Rosyjskie serwery nadal wykluczone.
- Przygotowano .artifacts/road-packs/beskidy-test.gpxroads (8 375 888 B),
  bbox 49.64,19.09,50.05,20.15; Geofabrik Małopolskie+Śląskie,
  oba źródła timestamp 2026-11-19T21:22:20Z. W JVM próba domyślnej trasy
  bez szutru: 100.587 km / 4428 punktów; odczyt 0.84 s, build+router 0.892 s.
  To nie benchmark Androida. Czeka na test użytkownika na telefonie.
  Instrukcja formatu/generacji w tools/road_packs/README.md,
  wyniki i ograniczenia w docs/TESTING.md, metryka w artefaktach verification.json.
  Brak automatycznego pobierania/aktualizacji paczek na tym etapie.

- Użytkownik potwierdził działanie paczki Beskidy na telefonie: 11 s łącznie,
  dawne wskazanie RAM 78 MB. Czasy akceptowalne. Wdrożono poprawę diagnostyki:
  HeapUsage (sterta Java/Kotlin przed/po, podpisana różnica, obserwowane maksimum
  próbkowane co 100 ms + granice etapów, limit sterty; MiB). Usunięto zastępowanie
  wyniku >50 MiB szacunkiem grafu. Nie jest to PSS ani dokładny szczyt procesu.
  Czasy osobno dane/graf/dopasowanie/A* przez nanoTime. W RoadRoutePlanner
  dodano tylko pomiary, bez zmiany logiki. 143 testy JVM i APK offline przeszły.
  Czekamy na nowe pomiary telefonu; nie traktować dawnego 78 MB jako pomiaru.

- Nowy pomiar telefonu: +217,5 MiB, po i maksimum 231,1 MiB przy limicie 256 MiB;
  dane 5,89 s, graf 1,158 s, snap 2,354 s, A* 1,878 s. Około 24,9 MiB zapasu.
  Wdrożono mały etap: LongArray jako widok List<Long> dla ID w paczkach,
  brak pomocniczej listy punktów/bbox na drogę oraz osobny zakres przygotowania
  grafu, żeby nie trzymać źródłowych ways podczas A*. Bez wymuszonego GC.
  Graf/builder/snap/A* i pliki paczek bez zmian. Sprawdzono dokładną zgodność
  wszystkich 4428 punktów rzeczywistego GPX (100,587 km). Efekt RAM i czas
  wymagają nowego testu telefonu; nie obiecywać konkretnego spadku.

- Kolejny test telefonu: maksimum 233,3 MiB, czasy podobne; nie potwierdzono
  poprawy czytnika. Użytkownik podał też ok. 12 MB dla HTTP, ale doprecyzował,
  że ze starej wersji i nie pamięta pola. To nie dowód niższego maksimum HTTP;
  nie porównywać starego delta/szacunku z nowym maksimum zajętej sterty.
- Zebrano lokalny profil żywych obiektów przez osobny :app:profileRoadMemory
  (HotSpot 512 MiB, jawny GC tylko w narzędziu, klasa wyłączona z normalnych
  testów). Brak podłączonego ADB telefonu. Sam graf ponad bazę JVM ~150,82 MiB,
  listy źródłowe ~8,96 MiB; największy koszt krawędzie i obiekty map/list.
  Po trasowaniu i GC graf+wynik ~159 MiB. To nie pomiar ART. Raport w
  paczki-testowe/profil-pamieci.md i .artifacts/memory-profile/report.json.
  Pełny GPX 4428 punktów zgodny, 144 normalne testy i APK offline przeszły.
  Nie wdrożono zmiany grafu/routera. Następny sensowny etap: jedna kompaktowa
  kolekcja grafu z zachowaniem kolejności iteracji i dokładnego śladu,
  pomiar porównawczy przed/po; nie optymalizować kolejny raz ZIP na wyczucie.

- Po commicie użytkownika 112a7b2 wdrożono jeden etap: CompactLongMap dla
  gotowego graph.nodes (LongArray + tablica punktów + porządek iteracji).
  Zachowuje dokładnie kolejność źródła; nie przechowuje starej mapy.
  Graph.build konwertuje dopiero po obliczeniu krawędzi; adjacency/koszty/
  geometria/snap/A* bez zmian. Działa dla paczek i HTTP/cache.
  152 normalne testy i APK offline przeszły. Realny GPX 4428 punktów zgodny,
  dystans identyczny. JVM live graph 158,83→138,43 MiB (-20,40), ale
  graf+źródło podczas konwersji 167,64→181,80 MiB (+14,16). Routing sampled
  peak 235,21→232,27 MiB. Nie utożsamiać oszczędności live graph z peak;
  czekamy na telefon. Szczegóły w docs/TESTING.md i widocznym raporcie
  paczki-testowe/porownanie-pamieci-mapa-wezlow.md. Paczka bez zmian.

- Dodano do 5 punktów via: stabilne ID w ViewModel, mapa z numerami 1–5,
  równe przyciski Start/Meta, wyszukiwanie/koordynaty, kolejność i usuwanie.
  Wyniki wyszukiwania chronione rewizją przed nadpisaniem zmienionego punktu.
  ViaRoutePlanner składa kolejne odcinki istniejącego routera na jednym grafie,
  bez prostych łączników. Bbox zawiera wszystkie punkty dla HTTP i paczek;
  via eksportowane w GPX i przekazywane do OsmAnd. Limit 5 = do 6 odcinków.
  Stan przetrwa obrót przez ViewModel, bez gwarancji odtworzenia po zabiciu procesu.
  168 testów offline; ręczne sprawdzenie UI/telefonu pozostaje użytkownikowi.

- Pierwszy tryb Pętla: 10–200 km i osiem kierunków, dwa automatyczne via,
  maksymalnie trzy warianty na jednym grafie i jednym zbiorczym bbox.
  LoopRoutePlanner używa ViaRoutePlanner bez zmiany algorytmu A*. Dobiera
  pobliskie węzły z wychodzącymi krawędziami. Odrzuca powtórzenia >45%
  i błąd długości >60%; wynik >20% od celu pokazuje ostrzeżenie.
  Numerowane automatyczne via na mapie są tylko do odczytu. Start można
  przesuwać; ręczne via i meta zachowane przy przełączaniu trybów.
  Parametry trzyma ViewModel. 176 testów offline, bez testów telefonu/HTTP.
  Nie gwarantować dokładnego dystansu ani idealnego braku powtórzeń.

## Automatyczna dystrybucja paczek — analiza zapisana 2026-11-29

- Użytkownik chce wybór regionu w UI i automatyczne pobieranie zamiast
  ręcznego importu. Na tym etapie zamówił analizę, bez implementacji.
  Poniższe punkty są rekomendacją, nie zatwierdzonym wdrożeniem.
- Proponowany początek: katalog 16 województw w sekcji „Dane drogowe offline”,
  rozmiar pobrania, data danych, postęp, usuwanie i aktualizacje. Zachować
  import z pliku jako opcję dodatkową. Późniejszy etap: dobieranie brakujących
  paczek do obszaru konkretnej trasy. Podkład mapy i wyszukiwarka pozostają
  osobnymi usługami; paczki nie zapewniają pełnej mapy/geokodowania offline.
- Oddzielić regiony UI od plików: województwo lub region turystyczny wskazuje
  wspólne paczki z regularnej siatki około 1° × 1°. Wspólny plik pobieramy raz,
  nawet jeśli należy do kilku regionów. Wewnątrz zachować fragmenty 0,25°.
  Cel rozmiaru pojedynczego pliku 10–50 MB, większe dopuszczalne po pomiarze.
- Zmierzona paczka paczki-testowe/beskidy-test.gpxroads: 8 375 888 B,
  bbox 49.64,19.09,50.05,20.15, około 3462 km², 15 fragmentów,
  suma nieskompresowanych fragmentów 17 453 652 B. Ekstrapolacja powierzchniowa
  na Polskę daje około 760 MB. Roboczy przedział 0,5–1,5 GB; do planowania
  przyjąć 2 GB na wydanie. To NIE pomiar wygenerowanej Polski. Zweryfikować
  gęstość dróg, szutry, powielenia graniczne i dodatkowe obszary przygraniczne.
  Źródłowy PBF Polski miał podczas analizy około 2 GB, zawiera inne dane
  niż nasze paczki. Duży zestaw na dysku nie oznacza załadowania całości do RAM.
- Obecny czytnik wymaga pełnego pokrycia prostokąta. Nieregularny wyciąg
  województwa/kraju nie gwarantuje pokrycia jego bbox. Nie deklarować fałszywego
  pełnego pokrycia; przy granicy pozyskać także potrzebne dane sąsiadów albo
  przeprojektować model pokrycia. Preferowana rekomendacja: pełne prostokąty
  z danymi przygranicznymi, zachowane OSM ID i spójny czasowo zestaw źródeł.
- Przygotowanie poza telefonem: pobranie źródeł → wspólne przetworzenie
  i podział → walidacja kompletności/sum i tras przez granice → wysłanie
  paczek → publikacja katalogu na końcu. Na początek wydanie miesięczne
  uruchamiane ręcznie, później harmonogram na maszynie budującej lub CI.
  Obecny build_pack.py tworzy jedną paczkę na wywołanie; warto rozszerzyć
  go o wiele wyjść ze wspólnego przebiegu zamiast wielokrotnego skanowania PBF.
  Koszt generowania jest osobny od kosztu hostingu gotowych plików.
- Katalog statyczny JSON: regiony, stabilne ID paczek, wydanie danych,
  pokrycie, rozmiary, URL i sumy kontrolne. Bez konieczności kont/backendu
  aplikacyjnego. Pobieranie w tle, wznowienie, strumieniowo na dysk,
  weryfikacja przed aktywacją. Aktualizować wymagany zestaw spójnie:
  obecny czytnik odrzuca konflikty nakładających się paczek z różnych dat.
  Zachować działające stare wydanie do zakończenia pobrania nowego.
- Rekomendowany hosting: Cloudflare R2 Standard + własna domena.
  Cennik sprawdzony w poprzedniej analizie (2026-11-24), nie gwarancja
  przyszłych stawek: 10 GB-month, 1 mln operacji A i 10 mln B miesięcznie
  bez opłat; transfer wychodzący bez opłat; ponad limit storage $0,015/GB-month.
  Dwa wydania po 2 GB mieszczą się w limicie storage. Uwzględniać operacje
  i koszt domeny. r2.dev służy do zastosowań nieprodukcyjnych.
- Alternatywy: GitHub Releases na publiczną betę (dokumentacja: plik <2 GiB,
  do 1000 plików/wydanie, brak limitu łącznego rozmiaru wydania i transferu).
  Backblaze B2: pierwsze 10 GB bez opłat, transfer bezpośredni do 3× średniego
  storage bez opłat, potem $0,01/GB; połączenie z Cloudflare CDN może usuwać
  opłaty transferowe B2, ale zwiększa konfigurację. Dla tego projektu R2 prostsze.
  Przykład skali: 10 tys. pobrań po 100 MB ≈ 1 TB transferu.
- Dystrybucja paczek OSM możliwa na ODbL: zachować licencję bazy pochodnej,
  atrybucję i informacje źródłowe. Nie mylić licencji danych z licencją aplikacji.
- Proponowany następny krok po autoryzacji: trzy sąsiadujące regiony,
  rzeczywiste rozmiary, katalog i pobieranie z R2, test aktualizacji i tras
  przez granice; dopiero potem cała Polska. Nadal bez rosyjskich usług.

Źródła analizy (cenniki i warunki ponownie sprawdzić przed uruchomieniem):
- https://developers.cloudflare.com/r2/pricing/
- https://developers.cloudflare.com/r2/buckets/public-buckets/
- https://docs.github.com/en/repositories/releasing-projects-on-github/about-releases
- https://www.backblaze.com/cloud-storage/pricing
- https://www.backblaze.com/docs/cloud-storage-deliver-public-backblaze-b2-content-through-cloudflare-cdn
- https://download.geofabrik.de/europe/poland/index.html
- https://www.geofabrik.de/en/data/download.html
- https://www.openstreetmap.org/copyright

- 2026-11-29: dodano wybór wyglądu Systemowy / Jasny / Ciemny pod nagłówkiem.
  Domyślnie systemowy, ustawienie zachowane w SharedPreferences appearance/theme_mode.
  AppTheme wybiera paletę Material3; przełączenie przez rekompozycję nie restartuje
  Activity ani zadania routingu. Paski systemowe dopasowane przez enableEdgeToEdge,
  zawartość uwzględnia safeDrawingPadding. Mapa: lokalny filtr TilesOverlay.INVERT_COLORS
  tylko na podkładzie, jaśniejszy ślad i obramowanie wybranej pinezki w ciemnym trybie.
  Bez zmiany dostawcy kafelków. 176 testów offline i APK przeszły; wygląd, paski
  systemowe, restart i przełączanie podczas generowania wymagają testu telefonu.

- Zgłoszenie po trybie ciemnym: via Skawina/Wadowice zwracały brak połączenia,
  pętle ze Skawiny na S 10/20/25/100 km (paczka, bez szutru) również.
  Telefon dla trasy testowej: przed 32 MB → po 191 MB, maksimum 244 MB;
  przygotowanie danych 6,5 s, graf 1,5 s, dopasowanie 2 s. Wcześniejszy limit
  sterty 256 MB; mały zapas, nie twierdzić, że optymalizacja pamięci potwierdzona.
- Poprawka dopasowania: standardowa trasa najpierw jak dotychczas (200 m).
  Po błędzie próba globalnego dopasowania wszystkich punktów do wspólnej silnie
  spójnej sieci, do 1 km, maksymalnie trzy pobliskie komponenty. RoadComponents
  scala drogi dwukierunkowe, następnie iteracyjnie analizuje skierowane cykle
  (Kosaraju na grafie skondensowanym). Same słabe komponenty nie wystarczyły.
  Ograniczenia snapowania dotyczą obu końców krawędzi i są zachowane w routerze.
  A* i filtry kategorii/dostępu pozostają bez zmian, bez prostych łączników.
  Metoda konserwatywna: nie gwarantuje naprawy każdej trasy jednokierunkowej.
  Udane zwykłe trasy nie tworzą indeksu komponentów. Analiza wymaga dodatkowych
  tablic roboczych; nie deklarować poprawy RAM ani czasów na telefonie.
- Pętle dobierają start i punkty do jednej silnie spójnej sieci, sprawdzają
  pięć wariantów (również przesunięcie kąta), bez kolejnych pobrań/grafów.
  Komunikaty podają powody odrzucenia. Krótkie pętle mogą nadal mieć znaczny
  udział powrotów, obecny próg 45% zachowany. Po sukcesie pinezki formularza
  przechodzą na rzeczywiste dopasowane pozycje; przesunięcie >200 m ma komunikat.
- Testy: dodano regresje izolowanych dróg, ograniczeń przesunięcia, kierunków,
  skierowanych cykli, jednokierunkowych ślepych odnóg i osobnych OSM ID.
  Osobny opt-in :app:checkLocalRoadRouting, lokalna paczka, JVM 512 MiB,
  bez HTTP/emulatora/histogramów GC. Nie jest częścią normalnych testów.
  Przybliżone centra testu: Skawina 49.974,19.828, Wadowice 49.883,19.493;
  nie są to dokładne współrzędne pinezek/geokodera użytkownika.

- Końcowa weryfikacja: 181 normalnych testów + 1 osobny test lokalny przeszły,
  APK debug zbudowane offline. Kontrola rzeczywistych bbox odczytu (nie całej
  paczki): Skawina–Wadowice 35,6433 km, snap 16/648 m; Kraków → Via Skawina
  → Via Wadowice → Żywiec 145,7185 km. Pętle S cele 10/20/25/100 km:
  10,6635 / 17,7999 / 20,1921 / 109,5061 km; przybliżone powtórzenia
  40,3 / 10,3 / 14,5 / 4,0%. Nowy pomiar na telefonie jeszcze wymagany.

- 2026-11-30: pierwszy etap ochrony pamięci. RouteMemoryBudget obejmuje
  synchroniczne generowanie na wątku IO (ThreadLocal z finally/remove).
  Budżet wg Runtime.maxMemory, rezerwa limit/8 ograniczona do 16–32 MiB;
  dla 256 MiB zostawia 32 MiB. Kontrole uwzględniają bieżącą zajętą stertę
  i przewidywane duże alokacje. Bez wymuszania GC i bez largeHeap.
  Kontrole: paczka/HTTP/cache/łączenie fragmentów, graf, kompaktowanie węzłów,
  analiza komponentów, snap, A*, łączenie odcinków i wynik na mapie.
  RoutingMemoryException dziedziczy IOException, ale jest jawnie propagowany
  przez cache, HTTP i plannery: nie powoduje kolejnych mirrorów/adaptacji/pętli.
  UI pokazuje komunikat o zapobiegawczym przerwaniu i pozostawieniu zapasu.
  Zwykłe nieudane trasy nadal mają odrębne komunikaty.
- A*: trzy kolekcje początkowe po 1024 zamiast graph.nodes.size/2, rosną według
  potrzeb; sprawdzenie przed wzrostem tablic i kolejki, checkpoint co 256
  iteracji. Koszty, heurystyka, porządek krawędzi/kolejki i wynik bez zmian.
  193 testy jednostkowe offline (12 nowych budżetu/propagacji) + osobny test
  lokalnej paczki przeszły. Trasa domyślna: 4428 punktów zgodnych z GPX,
  dystans identyczny bitowo 100.58715812394955 km; test tej trasy z aktywnym
  budżetem na HotSpot JVM 512 MiB. Miasta/via i pętle nadal przechodzą.
  Test na Androidzie i wpływ na szczyt/czas nadal niepotwierdzone.
- Ochrona jest kooperacyjna i konserwatywna: może odmówić operacji z powodu
  obiektów oczekujących na GC; nie gwarantuje braku wszystkich OOM.
  Rezerwa dotyczy sterty zarządzanej, nie pamięci natywnej, GPU ani zabicia
  procesu przez system. Import/eksport poza generowaniem i renderowanie UI
  nie są w tym samym zakresie budżetu; wynik ma tylko preflight przed oddaniem
  do UI. Nie przedstawiać jako pełnej optymalizacji grafu ani gwarancji
  działania każdej trasy 100 km na stercie 256 MiB.

- 2026-11-30: automatyczne via pętli mają być przelotowe; ręczne via mogą
  wymagać odwiedzenia ślepej odnogi. Dodano indeksy połączeń odcinków
  w ItineraryResult oraz LoopThroughStops: wykrywa dokładne cofanie geometrii
  przy automatycznym punkcie, przechodzi do początku całej takiej odnogi
  i proponuje przesunięcie via na istniejący punkt rozjazdu. Pętla ponownie
  liczy odcinki istniejącym routerem, bez prostych łączników i bez ręcznego
  przeliczania dystansu. Najwyżej jedna korekta na wariant; nadal wymagające
  zawracania, zdegenerowane lub zlewające się punkty powodują odrzucenie
  wariantu. Prawdziwe zakręty 180° bez cofania tą samą geometrią pozostają.
  Ręczne trasy/via nie używają tej korekty. Maksymalnie 30 wyszukiwań A*
  dla pięciu wariantów (wcześniej 15), bez dodatkowego pobierania/budowy grafu;
  budżet pamięci i propagacja odmowy nadal obowiązują.
- 198 testów offline + osobny test paczki przeszły, APK zbudowane.
  4428 punktów trasy domyślnej i jej dystans nadal identyczne. Miasta i ręczne
  via bez zmiany wyniku. Pętle Skawina S bez szutru, dokładny bbox żądania:
  cele 10/20/25/100 km → 13.2234/14.9332/14.9332/100.9462 km; powtórzenia
  około 0/2/2/0.1%. Przy wszystkich automatycznych via sprawdzono brak
  odcinka do zawrócenia. Krótkie pętle gorzej trafiają w dystans po usunięciu
  sztucznych dojazdów; komunikat odchylenia >20% zachowany. To nie gwarancja
  braku powtórzeń/zawracania w każdym innym miejscu trasy.
- Wyjaśnienie użytkownikowi: Wadowice w testach pochodziły z wcześniejszego
  zgłoszenia „Jak wpisuje nazwy miast np Skawina Wadowice...”. Test pętli
  startował tylko w Skawinie; Wadowice były osobnym testem trasy/ręcznych via.

- 2026-11-30, etap 2 pamięci na prośbę użytkownika: poprzednia blokada
  32 MiB odmawiała działającej trasy Kraków–Żywiec. Produkcyjne MemoryBudget.system
  nie blokuje na podstawie aktualnie zajętej sterty/rezerwy (obejmuje śmieci
  czekające na GC); pozostaje kontrola jednoznacznie za dużych planowanych
  alokacji względem całego limitu. Ścisłe budżety tylko przez jawne wstrzyknięcie
  w testach. To NIE pełna ochrona przed OOM. Bez largeHeap i System.gc w aplikacji.
- Graf: CompactLongMap powstaje przed krawędziami. Wewnętrzny buildOwned,
  używany dla prywatnego wyniku odczytu/pobrania, czyści źródłowy HashMap
  węzłów po migawce; publiczny build zachowuje wejście. Punkty współdzielone.
  CompactAdjacency współdzieli indeks węzłów zamiast drugiego HashMap z Longami
  i wpisami. Dwa przebiegi dróg: liczenie stopni i listy dokładnej pojemności,
  następnie krawędzie. Tymczasowy indeks kolejności i liczniki opuszczają
  stos przed kolejnymi dużymi alokacjami. Zachowano kolejność iteracji starego
  HashMap (ma znaczenie dla snapowania), kolejność krawędzi, koszty i geometrię.
- A*: RoutingState — rosnące tablice prymitywne kosztów, rodziców, długości
  poprzedniej krawędzi i flag odwiedzenia zamiast trzech map/zbioru z boxowaniem.
  PriorityQueue i jej porównania bez zmian. Rekonstrukcja bez dodatkowej listy
  boxed Long. Stan obsługuje wszystkie Long, także wirtualne ujemne ID.
- 203 normalne testy + test lokalnych tras + profiler przeszły offline.
  checkLocalRoadRouting ma teraz domyślny limit JVM 256 MiB (opcjonalne
  -ProadCheckHeap=512m). Domyślne 4428 punktów GPX oraz dystans
  100.58715812394955 km identyczne; miasta, ręczne via i pętle bez zmian.
  Wszystkie te trasy przeszły przy limicie JVM 256 MiB, bez wymuszania GC.
- Porównanie dwóch profilerów HotSpot 512 MiB (histogramy wymuszają GC tylko
  w narzędziu): graf ze źródłem 181.92 → 125.25 MiB, sam graf 138.47 → 112.25,
  graf+wynik po GC 138.89 → 112.66. Próbkowane maksimum tylko FAZY ROUTINGU
  272.81 → 181.28 MiB. To nie globalny szczyt procesu i nie wynik Android ART.
  Pojedyncze czasy JVM: odczyt 849 → 876 ms, graf 264 → 520 ms (dwa przebiegi),
  router 750 → 709 ms; nie przedstawiać jako benchmark/przyspieszenie.
  565761 węzłów i 941164 krawędzie niezmienione. Raport przed:
  .artifacts/memory-profile-before-stage2/report.json, po:
  .artifacts/memory-profile/report.json.
- Osobny pomiar CAŁEGO przebiegu domyślnej trasy na JVM 256 MiB bez jawnego GC:
  sampler 100 ms osiągnął 239.51 MiB (odczyt + graf + A* + weryfikacja XML GPX).
  Nie porównywać tej wartości z maksimum samego routingu po histogramach GC
  ani z 244 MB telefonu. Zajęta sterta obejmuje także nieposprzątane obiekty.
  Mniejszy żywy graf/zestaw roboczy nie gwarantuje proporcjonalnego spadku
  maksimum samplera. Test realnego telefonu po aktualizacji pozostaje wymagany.

- Telefon po etapie 2 pamięci: pomiar 1 przed 6 MB → po 157 MB, maksimum
  193 MB, czas łączny 20 s; pomiar 2 przed 6 MB → po 156 MB, maksimum
  183 MB, czas łączny 14 s. Przy wcześniej podanym limicie 256 MB zapas
  do maksimum 63/73 MB. Wcześniej 32 → 191 MB, maksimum 244 MB; spadek
  obserwowanego maksimum 51/61 MB, lecz baza procesu różna (6 zamiast 32 MB),
  więc nie przypisywać całej różnicy optymalizacji ani traktować jako
  kontrolowanego benchmarku. Nie podano faz czasowych, cache/szutru ani
  jednoznacznego potwierdzenia identycznych pinezek w tych dwóch pomiarach.
  Nie wnioskować o wycieku, rozgrzaniu cache lub przyspieszeniu z 20 → 14 s.

- Kolejny krok: integracja eksportu GPX z DMD²; Locus Map był już na liście.
  Dodano fallback ACTION_SEND po braku obsługi ACTION_VIEW oraz ClipData
  z prawem odczytu. Testy JVM i build offline przeszły; import do obu aplikacji
  czeka na test telefonu. Własny generator roadbooka odłożony. Pomysł użytkownika:
  kilka okienek instrukcji w jednym wierszu jako kompaktowy podgląd/wydruk.

- Roadbook MVP, etap 1: opcjonalny captureTraversals (domyślnie false) w generatorze,
  A*, planowaniu via i pętli. Zwykłe UI GPX nadal go nie włącza. Nie alokować historii
  krawędzi ani analizować skrzyżowań przy samym GPX. Włączony tryb zapisuje dokładnie
  wybraną skierowaną krawędź, oryginalną krawędź dla częściowego odcinka pinezki,
  geometrię i kolejność wystąpień. Wynik nie trzyma grafu. Leniwe locatedTraversals
  dostarcza indeksy GPX i kilometraż; kolejność sumowania kilometrażu może dać
  minimalnie inne zaokrąglenia niż zachowana dotychczas suma dystansu A*.
  Brak zmian kosztów, heurystyki, kolejności krawędzi, paczek i reguł snapowania.
  Generowanie instrukcji/rysunków/UI oraz przełącznik przed generowaniem to kolejne
  etapy. Kontekst skrzyżowań trzeba zebrać, zanim graf zostanie zwolniony.

- Roadbook MVP etap 2: roadbook/RoadbookGenerator analizuje opcjonalne przejazdy
  na istniejącym grafie. START/FINISH, skrzyżowania (w tym prosto), LEFT/RIGHT,
  rzeczywiste U_TURN i oznaczenia via; kilometraż całkowity i od poprzedniej notatki.
  Schemat to wektorowe kąty odnóg względem kierunku wjazdu, z rolą wejścia/wyjścia.
  Skan grafu zbiera odnogi również jednokierunkowe przychodzące, ale indeks tylko
  dla węzłów odwiedzanych przez trasę. Zerowe odcinki między powtórzonymi via
  pomijane przy analizie, bez zmian GPX. Zwykłe zakręty stopnia 2 nie tworzą notatek.
  generateRoadbook=false domyślnie; gdy true, zbiera krawędzie i generuje notatki
  przed zwolnieniem grafu. Wynik nie zachowuje przejazdów, chyba że osobno wybrano
  captureTraversals=true. Osobny roadbookTimeMs; brak zmian UI na tym etapie.
  Ograniczenia: tylko odnogi grafu routingu, brak rozpoznawania rond i grupowania
  złożonych skrzyżowań. Ostrzeżenia zawarte w modelu Roadbook do przyszłego UI.
  217 testów JVM i lokalny check przeszły; Beskidy 100.587 km: 429 notatek / 248 ms
  na JVM komputera, nie benchmark telefonu. GPX 4428 punktów i dystans bez zmian.
  Wspólny pipeline kontrolny osiągnął 240.11 MiB / 256 MiB; obejmuje paczkę, graf,
  oba warianty routingu, roadbook i XML. Nie traktować jako narzutu samego roadbooka.
  Kolejny etap: wybór trybu przed generowaniem i siatka okienek z powiększeniem.

- Roadbook MVP etap 3: w preferencjach checkbox „Generuj również roadbook”,
  domyślnie wyłączony, blokowany podczas generowania. Zmiana unieważnia poprzedni
  wynik; wybór przechowywany w GeneratorViewModel (przetrwa obrót). Request robi
  snapshot przed operacjami asynchronicznymi. Checkbox włącza generateRoadbook,
  bez captureTraversals, więc wynik UI nie przechowuje historii krawędzi.
  RoadbookPreview pokazuje liczbę instrukcji i osobny czas generowania; przycisk
  otwiera pełnoekranową LazyVerticalGrid z adaptacyjnymi kolumnami. Każde okienko:
  numer, kilometraż, schemat Canvas, opis manewru/via i dystans od poprzedniego.
  Dotknięcie powiększa; przyciski poprzednia/następna, powrót do siatki.
  Stan otwarcia/wybranej instrukcji rememberSaveable; powiększenie przewijane dla
  poziomego ekranu. Kolory MaterialTheme, bez bitmap, sieci i grafu w przeglądarce.
  U góry widoczne ograniczenia MVP (odnogi grafu, brak obsługi rond/złożonych
  skrzyżowań). PDF i prowadzenie GPS nadal poza zakresem.

- Roadbook: obsługa junction=roundabout przez cały pipeline. OsmWay.isRoundabout,
  cache v4 (v3 odrzucony), paczki v2 z dodatkowym bajtem flagi i GPXRD002;
  v1 nadal czytany bez metadanych, jawne ostrzeżenie w roadbooku. Graph przechowuje
  identity-set wyłącznie krawędzi rond, budowany w produkcji tylko przy generateRoadbook,
  bez powiększania OsmGraphEdge. Ciąg fragmentów ronda, także podzielonych na ways
  i przez via, daje jedną instrukcję przy wjeździe i symbol pierścienia z numerem.
  Liczone tylko zjazdy wychodzące obecne w grafie, nie wloty jednokierunkowe;
  wjazd liczy się dopiero po powrocie do niego pełnym okrążeniem. Start/meta na
  rondzie mają opis bez zgadywania numeru. Via wewnątrz dołączane do instrukcji.
  Nadal ograniczenie: wykluczone/brakujące drogi mogą zmieniać numerację wobec
  znaków; mini_roundabout na węzłach nieobsługiwane, brak grupowania złożonych węzłów.
  Beskidy v2 8 381 874 B: 646 ways oznaczonych na podstawie kompletnego zapytania
  roundabout bbox do dresel. Oznaczenia z bazy 2026-11-29T21:21:19Z, geometria nadal
  PBF 2026-11-19T21:22:20Z; SHA i URL indeksu dodane do źródeł. Migrator offline
  tools/road_packs/upgrade_roundabouts.py; oryginał v1 w .artifacts zachowany.
  API.de zwróciło 406, coffee timeout, dresel brak danych attic — użyto bieżącego
  indeksu, nie twierdzić, że oznaczenia są historyczne. Pobieranie wyłącznie podczas
  przygotowania paczki na komputerze; aplikacja nie pobiera indeksu osobno.
  224 testy JVM, 7 Python i lokalna regresja przeszły. Na trasie referencyjnej 5 rond,
  418 instrukcji w 266 ms JVM; GPX 4428 punktów i 100.58715812394955 km identyczne.
  Wspólna próbka pipeline JVM 250.47 MiB / 256 MiB; obejmuje dwa routingi i XML,
  nie jest miarą narzutu rond ani wynikiem Androida. Potrzebny ponowny import paczki
  i test UI na telefonie. Kompilacja APK offline z max-workers=2 przeszła.

- Roadbook: filtr istotności JunctionSignificance ogranicza nadmiarowe okienka.
  Nie stosować prostego odcinania wszystkich instrukcji co X metrów. Zachować
  ronda, U-turn, via, skręty >=35°, rozwidlenia z porównywalną kategorią i sensownym
  kierunkiem kontynuacji (alternatywa do60°, nie dalej od prosto niż wybrana+30°),
  przecięcia/dołączenia większej drogi (secondary/tertiary). Potwierdzenia jazdy
  prosto przez większe skrzyżowania odstęp min250m od ostatniej zachowanej instrukcji
  (pierwsza taka instrukcja może być bliżej startu). Zwykłe T na wprost, boczne
  ulice i ścieżki/track pomijane. Hierarchia highway to heurystyka, nie pierwszeństwo.
  Filtr działa tylko w roadbooku, bez nowej paczki/metadanych/sieci. Odległości
  częściowe i numery są obliczane po odrzuceniu notatek. Nie scalać geometrii
  różnych skrzyżowań w jeden fikcyjny schemat.
  Testy: 231 JVM i lokalna regresja przeszły; GPX 4428 punktów/dystans bez zmian.
  Beskidy 100.587km: 418 -> 63 instrukcje, 5 rond zachowane, 310ms na JVM komputera
  (pojedynczy pomiar, nie wynik telefonu). Dwa realne skręty 30m od siebie zachowane.
  Dalsza kalibracja wg oceny trasy na telefonie; brak nazw dróg, relacji pierwszeństwa
  i stabilnych identyfikatorów ciągłości drogi ogranicza ocenę znaczenia skrzyżowań.

- Roadbook: SurfaceNotice dla wejścia w jawnie nieutwardzony odcinek, startu na
  takim odcinku i zjazdu na niego z ronda; widoczne w kratce i powiększeniu.
  Klasyfikacja używa dokładnie unpavedSurfaces polityki routingu, nie highway=track
  ani brakującego surface. Przejście nie-nieutwardzone/nieznane -> jawnie
  nieutwardzone wymusza instrukcję także poza skrzyżowaniem i omija filtr istotności.
  Kolejne krawędzie/ways/via na nieutwardzonym odcinku nie powtarzają wejścia.
  Na rondzie komunikat dołączony do istniejącej instrukcji (np. „Zjazd na drogę
  nieutwardzoną”), a nie jako dodatkowa kratka na wyjeździe. Zmiany surface
  wewnątrz ronda dają ogólną adnotację w instrukcji ronda.
  Graph ma opcjonalny identity-set unpavedEdges tylko przy includeRoadbookMetadata
  i allowGravel=true; nie powiększono OsmGraphEdge, brak nowej wersji paczek/cache.
  Surowy surface był już zachowany. Zwykły GPX nie buduje indeksu. Koszt indeksu
  jest zależny od liczby nieutwardzonych krawędzi, występuje tylko podczas generowania
  roadbooka, wynik go nie trzyma. 239 testów JVM i assembleDebug przeszły.

Lokalny test Beskidy z włączonym szutrem również przeszedł przy limicie JVM
256 MiB: 83 instrukcje, 3 komunikaty nawierzchni, indeks 155816 krawędzi
nieutwardzonych. To test JVM, nie pomiar pamięci telefonu.
