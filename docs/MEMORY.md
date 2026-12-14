# Pamięć projektu

Bieżącą obsługę aplikacji opisuje [README](../README.md), a architekturę
i zasady pracy [AGENTS.md](../AGENTS.md). [Opis alternatyw](ALTERNATIVES.md)
wyjaśnia dobór wariantów i interpretację pomiarów. Ten plik zachowuje historię.
Starsze ustalenia mogą być zastąpione późniejszymi wpisami i aktualnym kodem.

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


## Hosting R2 i przyszła migracja DNS

- Użytkownik ma aktywne R2 oraz domenę zarejestrowaną w OVH. Blog jest publikowany
  przez GitHub Actions; docelowego hostingu nie potwierdzono — prawdopodobne GitHub
  Pages sprawdzić w repo Settings → Pages. Nie zakładać hostingu bloga w OVH.
- Na razie NIE zmieniać DNS ani domeny. Do testów włączyć Public Development URL
  r2.dev w Settings bucketa, bez konfiguracji OVH. R2.dev ma ograniczenia ruchu
  i jest przeznaczone do testów, nie docelowej dystrybucji produkcyjnej.
- Sugerowany bucket gpx-generator-road-packs, klasa Standard; najpierw istniejący
  plik releases/test-000/beskidy-test.gpxroads. Trzy sąsiadujące paczki + katalog
  catalog/regions.json nadal wymagają przygotowania; nazwy beskidy-zachod/centrum/
  wschod były propozycją, nie zatwierdzonym/gotowym podziałem. Pobieranie katalogu
  w aplikacji również jeszcze niezaimplementowane. Nie publikować fikcyjnego katalogu.
- Gdy użytkownik wróci do własnej domeny: (1) kopia strefy OVH + potwierdzenie Pages,
  (2) dodać całą domenę do Cloudflare Free bez przełączania DNS, (3) odtworzyć wszystkie
  potrzebne rekordy, także www, poczta i weryfikacje; blog początkowo DNS only,
  (4) porównać obie strefy, automatyczny skan nie jest kompletny, (5) wyłączyć istniejący
  DNSSEC w OVH przed zmianą delegacji, (6) zmienić autorytatywne serwery DNS w OVH
  na przydzielone Cloudflare, domenę nadal odnawiać w OVH, (7) test bloga HTTPS,
  www/apex, poczty i kolejnej publikacji Actions, (8) dopiero potem podłączyć
  mapy.<domena> w R2 Custom Domains i sprawdzić pobranie/sumy, (9) skonfigurować
  ponownie DNSSEC z danymi Cloudflare. Workflow Actions powinien pozostać bez zmian
  przy tej samej domenie i GitHub Pages, ale potwierdzić przed migracją.
- Darmowy standardowy wariant wymaga obsługi DNS całej domeny przez Cloudflare.
  Pozostawienie DNS OVH z CNAME setup wymaga Business/Enterprise; delegowana
  oddzielna strefa subdomeny Cloudflare — Enterprise. Subskrypcja R2 nie zapewnia
  tych planów. Nie sugerować CNAME do r2.dev jako wspieranej konfiguracji.
- Dokumentacja: https://developers.cloudflare.com/r2/buckets/public-buckets/
  https://developers.cloudflare.com/dns/zone-setups/full-setup/setup/
  https://developers.cloudflare.com/dns/zone-setups/partial-setup/
  https://developers.cloudflare.com/dns/zone-setups/subdomain-setup/

- Użytkownik uruchomił publiczny bucket testowy R2: https://pub-34b7de26cef34ecd9f42c7ec51c2f8a3.r2.dev
  Plik /releases/test-000/beskidy-test.gpxroads pobrany i zweryfikowany: 8381874 B; SHA-256 236eb8e742c4ebe3f0cab2a5dbf565fa125776208d42b1edf0d3871e346b94f2.
  Zgodny z lokalną paczką: True. Konfiguracja DNS własnej domeny nadal odłożona.


## Katalog i pobieranie regionów R2 — test-001

- Zaimplementowano lokalnie test-001: trzy przylegające paczki rozdzielone
  z istniejącej kompletnej paczki v2, bez nowych zapytań/PBF. Zachód bbox
  49.64/19.09/50.05/19.45 (2648617 B), centrum do19.80 (2382552 B), wschód do20.15
  (3424428 B). Sources/directions/access/surface/roundabouts/OSM IDs zachowane.
  Widoczny folder paczki-testowe/r2-upload zawiera releases/test-001/*.gpxroads
  i catalog/regions.json. Instrukcja paczki-testowe/R2-INSTRUKCJA.md.
- Podział buduje offline tools/road_packs/build_test_release.py (SQLite staging,
  fragmenty źródła walidowane SHA; nie deklaruje pokrycia poza rodzicem). Katalog
  schemaVersion1: release, packs(id/name/path/sizeBytes/sha256/bounds/formatVersion),
  regions(id/name/packIds); region może wskazać wiele współdzielonych plików.
- Aplikacja: pobieranie katalogu na przycisk, lista regionów i cały zestaw,
  status Pobrano, postęp, anulowanie, wznowienie przez HTTP Range. Natywny HTTP,
  bez kluczy w aplikacji, publiczny BASE_URL z istniejącego r2.dev. Bufor64KiB,
  zapis .part w cache, SHA i manifest przed prywatnym importem/aktywacją. Hash mismatch
  usuwa wadliwy fragment, błędy sieci/anulowanie go zachowują. Serwer200 poRange
  powoduje restart, 206 wymaga zgodnego Content-Range. Katalog max1MiB, paczka2GiB.
  Cache może zostać usunięty przez system. Praca w ViewModel scope, przetrwa obrót,
  bez usługi pobierania po ubiciu procesu; retry wznawia zachowany plik.
- Nowa decyzja użytkownika: USUNĄĆ ręczny import z telefonu i zastąpić listą regionów.
  Usunięto OpenDocument i przycisk ręcznego dodawania z OfflineRoadSource. Zachowano
  wewnętrzne RoadPackStore.import używane przez downloader oraz stare zainstalowane
  pliki do użycia/usunięcia. Poprzedni plan pozostawienia importu ręcznego nieaktualny.
- Instalacja blokuje niezgodne sources w nakładających się paczkach (również styk
  na granicy), zamiast tworzyć mieszany niedziałający graf. Na tym etapie nie ma
  transakcyjnej aktualizacji całego wydania; przy nowym snapshot wymagane usunięcie
  starszych wskazanych paczek. Brak automatycznego doboru regionu do trasy.
- Nie opublikowano plików na R2 (brak dostępu do zapisu). Użytkownik ma wysłać trzy
  paczki, następnie catalog/regions.json, zachowując klucze bez prefiksu r2-upload.
  Po publikacji można sprawdzić pełny flow. Stary test-000 pozostaje dostępny.
- Test realnego Range na test-000: HTTP206, bytes0-15/8381874,16B; potwierdzono
  obsługę zakresów hostingu bez wysyłania nowych plików. Testy JVM klienta całkowicie
  offline przez lokalne interceptory, bez DNS/sieci. 251 testów JVM +9Python oraz
  assembleDebug przeszły. Lokalny test3paczek: brakcentrum odrzucany, komplet daje
  dokładnie te same4428punkty i100.58715812394955km. Pozostałe via/pętle/roadbook
  również przechodzą przy256MiB. Nie wykonano testu UI na telefonie ani pełnego
  pobrania nowychregionów zR2 — czeka na uploadużytkownika.

- Uzupełnienie guardu instalacji: przy nakładających się obszarach format v1/v2
  również musi być zgodny, nie tylko sources (flagi rond zmieniają równość ways).
  Test tego przypadku podniósł zestaw do251 testów JVM. Wschodni region nazwany
  „Skawina, południe Krakowa”, bo bbox nie obejmuje całego Krakowa. Końcowe pliki
  i katalog ponownie zweryfikowano rozmiarami/SHA/manifestami i sumami fragmentów.


## Weryfikacja użytkownika i poprawka eksportu WWW

- Użytkownik potwierdził działanie po skonfigurowaniu katalogu R2 oraz ręcznie
  przetestował integracje natywne DMD² i Locus — działają. Szczegółowych pomiarów
  ani zakresu sprawdzenia pobierania nie podał; nie dopisywać takich wyników.
- Zgłoszenie WWW gpx.studio: Chrome otwierał landing page, GPX nie był importowany.
  Przyczyna w kodzie: WebNavHelper zapisywał plik lokalnie i otwierał sam URL;
  brak przekazania pliku stronie. Dodatkowo saveGpxToPublicDownloads faktycznie
  używał getExternalFilesDir(DIRECTORY_DOWNLOADS), czyli katalogu aplikacji,
  a komunikat fałszywie podawał publiczne Pobrane/Trasy GPX.
- Poprawiono flow na jawny „zapis i ręczny import”: ACTION_CREATE_DOCUMENT
  application/gpx+xml, użytkownik wybiera miejsce (np. Pobrane), zapis przez
  ContentResolver na IO, następnie otwarcie gpx.studio/app (bez landing page).
  Strona wymaga Plik/File → Otwórz/Open i wskazania zapisanego dokumentu.
  Inne przyciski WWW korzystają z tego samego jawnego flow, bez obietnicy autoimportu.
  Nie twierdzić, że problemem były ustawienia Chrome.
- PendingWebExport i isExportingWeb w ViewModel przechowują snapshot trasy/serwisu
  przy obrocie; anulowanie okna zapisu nie otwiera przeglądarki. Błąd otwarcia
  przeglądarki po zapisie jasno mówi, że plik został zapisany. UI WebExportActions.
  Usunięto błędną metodę pseudo-publicznego zapisu i dwa nieużywane duplikaty
  GpxStudioHelper/MapyCzHelper. Natywne otwieranie GPX nadal przez NavAppDetector.
- Dokumentacja gpx.studio: https://gpx.studio/app i
  https://gpx.studio/help/menu/file (lokalny import),
  https://gpx.studio/help/integration (publiczne URL i CORS dla integracji embed).
  Obecnie brak automatycznego przesyłania GPX na R2/inny serwer. Publiczne linki
  wymagałyby osobnego flow; nie dodano go bez uzgodnienia.
- 251 testów JVM i assembleDebug offline przeszły; APK paczki-testowe/app-debug.apk.
  Agent nie testował UI Chrome/SAF na telefonie, potrzebny test zapisu/importu.


## Docelowy podział Polski — 2026-12-01

- Użytkownik chce przejść do docelowego podziału, rozważa drobniejszą granulację,
  ale na razie 16 województw wystarczy. Nie ma lokalnego .osm.pbf. Pyta też o
  rozmiary w porównaniu z OsmAnd. Nie pobrano dużych źródeł bez przygotowanego planu.
- Przygotowano planner tools/road_packs/plan_poland.py i wersjonowany plan
  tools/road_packs/plans/poland-grid-v1.json. Źródło extentów: oficjalny indeks
  https://download.geofabrik.de/index-v1.json (SHA w planie), 16 subregionów parent
  poland. To obszary ekstraktów, nie dokładne granice administracyjne.
- 16 pozycji UI wskazuje wspólne paczki1°×1°, w środku dotychczasowe0.25°kafelki.
  Każdy region to pełny prostokąt z marginesem RoadBounds12% / min0.03°. Cały katalog
  obejmuje buforowany krajowy bbox48/12/56/26,112 plików. Jest to konserwatywny wariant
  pod obecne pobieranie prostokąta, w tym teren sąsiadów. Nie obiecywać pełnego
  pokrycia z samego Poland PBF ani wydajności dowolnych długich tras.
- Widoczny raport paczki-testowe/plan-paczek-polska.md: ekstrapolacja, NIE pomiar
  produkcyjnych plików. Około17–20MB/cell z gęstości Beskidów, cel10–50MB; województwa
  około150–450MB, Małopolskie8plików/~154MB, Śląskie12/~228MB. Wszystkie unikalne
  komórki około2062MB. Nie sumować rozmiarów regionów (wspólne pliki). Sea/różna gęstość
  i graniczne duplikaty mogą istotnie zmienić wynik. Osmand ma mapy/adresy/POI/transport,
  nasze dane są węższe, ale przez bbox i bufory nie gwarantować mniejszego zestawu
  województwa. Nie zweryfikowano aktualnego porównywalnego rozmiaru OBF.
- Nowy tools/road_packs/build_grid_release.py wymaga rzeczywiście kompletnej
  macierzystej paczki v2 pokrywającej plan. Sprawdza granice, ID, referencje i sumy
  fragmentów; strumieniowo kopiuje niezmienione kafelki, bez rekonstrukcji grafu.
  Realny katalog powstaje dopiero z wygenerowanych plików/rozmiarów/SHA, katalog
  ostatni, istniejące release ID odrzucane. Parent można zbudować jednym przebiegiem
  dotychczasowego buildera z większego kompletnego PBF lub spójnych danych sąsiadów.
- UI RegionDownloads nie jest już przywiązane do trzech Beskidów, pokazuje regiony
  katalogu i rozmiar brakujących plików całego katalogu. MB ujednolicone do1e6 bajtów.
  Nie podmieniono publicznego R2, nie wygenerowano Polski/nowego katalogu produkcyjnego.
  Test-001 pozostaje aktywnym zestawem. Następna praca: pozyskanie kompletnego źródła,
  budowa/pomiar pilotażowych rzeczywistych komórek, potem wydanie; koszt i miejsce
  przygotowania danych osobno od taniego R2. Wersje o innych źródłach nadal wymagają
  usunięcia niezgodnych starych paczek przed instalacją, brak transakcyjnych aktualizacji.
- 13 testów Python (nowe4: plan/bufor/grid, payload-child==parent, współdzielone
  referencje/realne sumy, odmowa niepełnego źródła i nadpisania wydania), 251 JVM
  i assembleDebug offline przeszły. Brak testu pełnej Polski, brak nowych PBF.


## Budowa Polski faktycznie uruchomiona — 2026-12-01

- Użytkownik zaakceptował pozyskanie danych i generowanie jak dla Beskidów,
  zapytał o bloker. Sprawdzono wolne58GiB. Europa33.2GB niepotrzebna; wybrano23
  wyciągi krajów/podregionów z Geofabrik,9 766 693 490B. Zestaw jest w
  tools/road_packs/plans/geofabrik-sources-2026-11-30.json. Wszystkie HEAD/MD5
  i małe nagłówki PBF zweryfikowane, wspólny snapshot2026-11-30T21:26:17Z.
  Niemieckie serwery download.geofabrik.de, także dane geograficzne Kaliningradu;
  nie dodano rosyjskich serwerów. Źródła pokrywają ląd wymagany bbox48/12/56/26.
- Nowe preflight_sources.py sprawdza metadane/nagłówek bez pełnego pobierania.
  build_production.py pobiera/wznawia kolejno, sprawdza MD5 i timestamp/SHA,
  staged SQLite WAL i completed-sources, usuwa file-backed node index po źródle,
  buduje parent/grid/realny katalog/raport rozmiarów. Fingerprint katalogu roboczego
  blokuje inne źródła; istniejący poprawny parent/release można ponownie zweryfikować.
  CPU nice10, libosmium1thread/queues2, kontrole rezerwy12GiB. Bez GPU/emulatora.
- Pobieranie ruszyło, transfer wolny. Pierwszą sesję15539 (PID11847) przerwano
  łagodnie SIGINT, zachowując fragment Polski, żeby dodać log/status i guard w fazie
  węzłów. Próba nohup(11953) nie utrzymała procesu po zakończeniu polecenia w tym
  środowisku — nie obiecywać systemowej usługi ani trwałości po zamknięciu runtime.
- BIEŻĄCY worker działa w exec session38893, PID12046 (sprawdzony pgrep), pełna
  komenda w README. Widoczny postęp paczki-testowe/generowanie-polski.json,
  log paczki-testowe/generowanie-polski.log. Ostatni odczyt źródło1/23 Poland,
  208527360/2125053097B (2026-12-01T14:04:00Z); NIE traktować jako finalnego wyniku,
  odczytać bieżący status. Sesja może wymagać wznowienia komendą z README.
- Po plikach automatycznie :app:checkProductionRoadRouting --offline maxworkers1,
  oddzielny opt-in test ProductionRoadPackCheck wykluczony z normalnych unit tests:
  16regionów, rozmiary/SHA/manifests/tilechecksums, trasa Kraków–Żywiec z nowego
  snapshotu (bez bitowej zgodności ze starym listopadowym GPX, dane mogły się zmienić).
  Limit256MiB. Status complete+androidVerification passed to gotowy lokalny wynik.
- 16 testów Python (w tym pełny mały pipeline bez sieci, resume i niezmienny
  fingerprint, weryfikacja nagłówka i cached source),251 normalnych JVM przeszło.
  Test produkcyjny NIE uruchomiony jeszcze — dane dopiero się pobierają. Nie twierdzić,
  że112paczki są gotowe lub że znamy realne rozmiary. Publiczne R2 nie zmienione.
  Wynik docelowy paczki-testowe/r2-production-upload, raport realnych rozmiarów
  paczki-testowe/rozmiary-paczek-polska.md powstanie po generowaniu. Dalsza praca:
  monitorować worker/status/log, rozwiązywać realne błędy, zweryfikować wynik;
  nie kończyć twierdzeniem o ukończeniu zanim status/testy nie potwierdzą.

## Uzgodniony plan dalszej pracy — granice i dystrybucja paczek

- Użytkownik zdecydował: poczekać na obecne pobieranie; poniższe punkty są planem
  następnych etapów, nie poleceniem natychmiastowej implementacji ani zatrzymania
  obecnego procesu. Sprawdzić aktualny worker/status/log przed raportowaniem wyniku.
  2.125 GB to sam PBF Polski; 9.767 GB to wszystkie 23 źródła, nie rozmiar gotowych
  paczek ani transfer wymagany od użytkownika telefonu. Użytkownik zwrócił uwagę
  na nieproporcjonalnie duży zakres danych sąsiadów. Nie mylić procentu pierwszego
  pliku z postępem całego zestawu.
- Kolejność: (1) zakończyć obecny przebieg, zweryfikować katalog/pliki i test
  produkcyjny, zmierzyć rzeczywiste rozmiary; (2) opracować ciaśniejsze pokrycie
  Polski z uzasadnionym pasem przygranicznym oraz obsługę granic; (3) zoptymalizować
  dobór/pobieranie źródeł i paczek; (4) zautomatyzować sprawdzony proces w CI/cron.
  Pracować etapami, bez jednoczesnej przebudowy wszystkiego.
- Preferencja „Zezwalaj na przekraczanie granic”, niezależna od szutru. Propozycja
  zachowania zaakceptowana jako kierunek: wyłączona ogranicza trasę do kraju startu;
  meta/via poza nim wymaga jasnego komunikatu o włączeniu opcji. Włączona pozwala
  wykorzystać sąsiednie kraje dla ciekawszej trasy/pętli, bez wymuszania przekroczenia.
  Wymagane odpowiednie paczki; podsumowanie powinno pokazywać odwiedzane kraje.
  Wartość domyślną i szczegóły UI ustalić podczas wdrażania — nie uzgodniono ich.
- Potrzebne wiarygodne granice państw i sprawdzanie całych odcinków drogi, nie tylko
  końcowych węzłów/pinezek: segment może przekroczyć granicę i wrócić między punktami.
  Zaplanować reprezentację/metadane kraju, także przy wirtualnych punktach, via
  i pętlach, bez dodatkowego kosztu dla nieużywanych funkcji. Nie wywodzić kraju
  z nazwy paczki ani nie obiecywać legalnej dostępności przejścia granicznego na
  podstawie samego dopuszczenia przekroczenia; zachować politykę dostępu motocykla.
- Optymalizacja danych: odróżniać przycinanie gotowych paczek od ograniczania
  transferu surowych PBF. Obecny builder już filtruje kategorie/obiekty i bbox,
  zachowując całe geometrie potrzebnych dróg. Docelowo ciaśniejszy obszar zamiast
  szerokiego prostokąta 48/12/56/26, z zachowaniem przydatnych dróg za granicą.
  Powiązać to ze zmianą kontroli pokrycia/doboru danych: brak odległego narożnika
  bbox nie powinien blokować poprawnej trasy. Nie deklarować fikcyjnego pełnego
  pokrycia i nie traktować faktycznego braku dróg jako dowodu kompletności.
- Dobierać mniejsze spójne wyciągi źródłowe, ograniczać ponowne pobieranie,
  wykorzystywać lokalny cache i wznowienie. W aplikacji rozwijać dobór potrzebnych
  wspólnych paczek do obszaru trasy, kontrolę spójnego wydania i bezpieczne
  aktualizacje zestawu. Nadal offline routing i brak rosyjskich serwerów.
- Automatyzacja po sprawdzeniu procesu: skrypt uruchamiany ręcznie lub przez
  CI/cron, przypięty snapshot, weryfikacja źródeł, generowanie, walidacja SHA,
  pokrycia i tras przez granice paczek/państw, raport rozmiarów oraz zasobów.
  Publikować niezmienne releases/<id>/, katalog dopiero po udanym uploadzie
  i weryfikacji; przy błędzie zachować działające wydanie, przewidzieć rollback,
  retencję i sprzątanie cache. Sekrety publikacji wyłącznie po stronie procesu,
  nie w aplikacji ani repo. Dobrać runner/miejsce robocze do zmierzonych kosztów.
  Nie wybrano jeszcze platformy CI, harmonogramu ani nie autoryzowano tworzenia
  cyklicznej automatyzacji czy automatycznej publikacji do R2 w tej sesji.


## Niezależne prace w czasie pobierania — dobór paczek i ręczne CI

- Użytkownik polecił pracować nad etapami niezależnymi od pobierania. Bieżącego
  workera nie zatrzymywano ani nie zmieniano jego źródeł/zakresu.
- Dodano geometryczny RoadPackSelector: przecięcia bbox, wspólne ID bez duplikacji,
  odjęcie pokrycia już zainstalowanych pakietów (także starszego pełnego Beskidy),
  brakujące pliki i rozmiar, sprawdzenie sumy obszarów przez RoadPackReader.covers.
  Wykrywa luki zamiast ufać zewnętrznemu bbox. Styk bez dodatniej powierzchni nie
  wymaga sąsiedniej paczki. To dobór plików do dotychczasowego bbox, nie zmiana
  routingu ani nowe pokrycie/corridor clipping. Nie jest optymalnym set-cover dla
  dowolnych nakładających się alternatywnych paczek; docelowy katalog siatki go nie wymaga.
- UI „Dobierz dane do aktualnej trasy”: bierze start/meta/via lub LoopPlan.bounds,
  podaje braki/MB i przycisk pobrania tylko potrzebnych plików. Jeśli lokalne dane
  już pokrywają trasę, działa bez pobrania katalogu. Jeśli nie, lista pobierana
  jawnie po kliknięciu; brak pokrycia katalogu nie uruchamia niepełnego pobierania.
  Nierozstrzygnięte nazwy punktów wymagają wyboru pozycji z mapy/wyszukiwania.
- Generowanie offline sprawdza cached bounds przed odczytem/budową grafu. Przy
  brakach kieruje do doboru paczek i pokazuje sekcję sugestii, nie pobiera sieciowo.
  Prefiltr nie zastępuje późniejszej walidacji plików i zgodności źródeł.
- Przygotowano manual-only .github/workflows/road-pack-tools.yml (workflow_dispatch),
  Python3.12 i akcje checkout/setup-python v7 sprawdzone w oficjalnych repozytoriach.
  Contents read, bez sekretów/publikacji/cron/dużych pobrań; uruchamia izolowane
  testy skryptów i committed planu. Nie uruchomiono go w GitHub i nie skonfigurowano
  cyklicznej automatyzacji. YAML sprawdzony lokalnym parserem. Pełny CI/cron nadal
  po realnych pomiarach i wyborze runnera, nie deklarować gotowej publikacji.
- Dodano8 testów JVM selektora (granice, luki, wspólne refs, stare pełne dane,
  częściowe pokrycie poza katalogiem, via i loop-envelope, invalid bounds) i2Python
  walidacji committed grid/source config. 259 JVM +18Python, assembleDebug przeszły.
  APK zaktualizowane w paczki-testowe/app-debug.apk. UI wymaga testu telefonu.

## Granice — uzgodniony etap podstawy (2026-12-01)

- Po uwadze użytkownika nie rozszerzać samodzielnie zakresu etapów. Użytkownik
  zaakceptował teraz dane/format granic i izolowane testy, bez przełącznika
  i bez zmiany wyników routingu. Bieżące generowanie paczek pozostawiono w spokoju.
- Dodano niezależny moduł borders: pierścienie DoubleArray, otwory, multipolygony,
  klasyfikacja punktu i całego odcinka (przecięcia i przedziały, nie tylko końce).
  Kontakt z granicą osobno, nieznany kraj i niejednoznaczny kraj startu jawnie.
- CountryBoundaryReader: własny strumieniowy JSON schema1 z wymaganym source,
  snapshot i limitami znaków/państw/pierścieni/wierzchołków. Nie jest GeoJSON.
  Producent odpowiada za pełną topologię; czytnik sprawdza strukturę i podstawy.
- NIE ma jeszcze rzeczywistych granic OSM ani aktywnego ograniczenia routingu.
  Docelowo admin_level2, możliwie zgodny snapshot; bbox wyciągów nie jest granicą.
  Potrzebne kompletne relacje, walidacja, pomiary i indeks przed podłączeniem do
  grafu. Drogi graniczne/obszary sporne i domyślna wartość opcji do ustalenia.
- Szczegóły kontraktu i dalszych kroków: docs/BORDERS.md. Nie deklarować funkcji
  gotowej do użycia w UI. 16 nowych testów syntetycznych offline; suite i assemble
  przeszły z --offline --max-workers=2. Nie testowano jeszcze realnych granic.

## Paczki zakończone; rzeczywista granica Polski i Schengen (2026-12-01)

- Proces produkcyjny zakończył się pomyślnie: 23 źródła, 5999046 roboczych dróg,
  112 paczek /16 regionów, 1173667096 B; androidVerification=passed. Referencja
  nadal 4428 punktów /100.58715812394955 km. Pliki w paczki-testowe/r2-production-upload.
  Użytkownik odkłada upload; NIC nie publikować do R2 bez polecenia.
- Następny uzgodniony etap wykonany lokalnie: build_boundaries.py wyciąga pełną
  relację państwa admin_level2, trzy filtrowane przebiegi PBF bez pełnego indeksu
  węzłów. Braki dróg/węzłów, otwarte/rozgałęzione pierścienie i błędna topologia
  są błędem. Shapely2.0.7 w oddzielnym requirements-boundaries.txt; bez naprawiania
  i upraszczania granic. Ręczne CI uwzględnia zależności i nowe testy, bez publikacji.
- Polska: relacja49715 v1333, 1611 dróg, 68069 węzłów /68070 pozycji zamkniętego
  pierścienia, 1596528B. Dane+raport+README: paczki-testowe/granice-polska/.
  Topologia poprawna; zawiera obszar morski (23 ways maritime=yes). Snapshot
  2026-11-30T21:26:17Z i SHA źródła zgodne z manifestem paczek drogowych.
- Wykryto koszt liniowej klasyfikacji: cała referencja 4427 odcinków ~13.85s JVM.
  Dodano ograniczony pamięciowo indeks pasów szerokości geograficznej (1024 pasy,
  primitive IntArray, <=max(4096,8*edges) refs; patologiczne długie krawędzie wracają
  do jednego pasa). Oryginalna geometria bez zmian. Identyczny test po indeksie
  ~47.4ms; odczyt ~128ms. Nie są to pomiary Android RAM/czasów telefonu.
- Opcjonalny task :app:checkCountryBoundaries, JVM heap256m, bez sieci, sprawdza
  realne dane i całą trasę. Wyłączony ze zwykłej suite. Zwykła suite276 testów,
  real-data check i assembleDebug przeszły;25Python również. APK skopiowane ponownie.
- Korekta użytkownika: Schengen ważniejsze niż UE. Planować DWA niezależne
  przełączniki: przekraczanie granic WEWNĄTRZ SCHENGEN oraz POZOSTAŁYCH granic
  (zewnętrznych Schengen i między państwami spoza strefy). Domyślne wartości
  nieuzgodnione. UE ewentualnie informacyjne. Metadata członkostwa oddzielnie
  od OSM geometrii: plans/travel-areas-2026-12-01.json; sprawdzone źródła EU/Council,
  27UE/29Schengen. To plan/rejestr kontrolny, nie jest konsumowany przez Android.
  Nie mylić członkostwa z brakiem czasowych kontroli ani legalnością przejścia.
- Nadal brak aktywnej polityki granic/przełączników; brak geometrii sąsiadów
  i brak identyfikacji państwa poza PL. Przed integracją dalsze geometrie/statusy,
  jawne zasady styczności/obszarów spornych, snap-fragmenty/via/pętle oraz pomiary
  telefonu. Czytnik i indeks nie są jeszcze wywoływane w normalnym generowaniu GPX.

## Aktywna opcja Schengen — jeden przełącznik (2026-12-01)

- Użytkownik zawęził zakres: JEDEN przełącznik z adnotacją Schengen, bez opcji
  pozostałych granic. Zastępuje wcześniejszy plan dwóch kontrolek i wariant UE.
- Wdrożono „Zezwalaj na przekraczanie granic w Schengen”, domyślnie false.
  Wyłączone: kraj startu. Włączone: suma PL/DE/CZ/SK/LT, w zakresie dostępnych
  danych drogowych. Nie całe Schengen. RU/BY/UA nadal wykluczone. VM przetrwa
  obrót, zmiana opcji unieważnia wynik, reset formularza wyłącza opcję.
- App assets borders: pięć pełnych geometrii admin_level2, łącznie10467197B JSON
  przed kompresją APK. Snapshot wszystkich zgodny:2026-11-30T21:26:17Z.
  PL68k pozycji, CZ125k, SK43k, LT50k, DE159k. Każda przechodzi walidację pełnych
  odwołań/topologii, żadnego upraszczania/napraw. SHA/proweniencja/ODbL w manifest
  i README.txt. To małe geometrie państw wymagane przez aplikację, nie road packs.
- PL/CZ/SK/LT z lokalnych pełnych PBF. Niemieckie regionalne PBF były niekompletne
  dla kraju. Historyczne Overpass.de odrzucenie406, coffee504/timeout, dreselbrak
  attic. Udało się pobrać kompletną bieżącą geometrię dresel (metadata i out geom),
  a timestamp bazy okazał się DOKŁADNIE zgodny z Nov30. Nie udawać historycznego
  odczytu. convert_boundary_overpass.py tworzy geometrię PBF+raport proweniencji,
  build_boundaries.py --provider ovp.dresel.systems sprawdza i eksportuje DE.
  Zapytanie zapisywane w plans/germany-boundary.overpass; przy kolejnym pobraniu
  timestamp trzeba ponownie sprawdzić. Żadnych rosyjskich serwerów.
- CountryBoundaryAssets.policy ładuje z assets, BEZ HTTP. Dla startu wewnątrz PL
  i false czyta tylko PL; true wczytuje5. Dane/cache per generacja, nie globalne.
  Przy błędzie geometrii brak nieograniczonego fallbacku. Pin start/meta/via jest
  sprawdzany przed przygotowaniem dróg; start na wspólnej granicy z false wymaga
  doprecyzowania kraju. Dotknięcie/jazda po granicy bez wyjazdu dopuszczona.
- SchengenBorderPolicy filtruje całe segmenty w countDegrees OsmRoadGraph, wynik
  zapamiętany w tymczasowym BitSet i stosowany przy budowaniu obu kierunków.
  Raz na segment, bez ponownej klasyfikacji w drugim przebiegu, null nie alokuje
  BitSet dla dotychczasowych niskopoziomowych użytkowników API/testów. A*, snap,
  adaptacja via i pętla dostają już ograniczony graf. Fragmenty snap po dozwolonych
  krawędziach; wynik dodatkowo sprawdzany. Oba źródła dróg (HTTP/cache/paczki)
  podlegają tej samej polityce; format/cache drogowe niezmienione.
- Dla wydajności policy ma ograniczony cache16384 komórek0.05°. Jednolita komórka
  dopiero po wykluczeniu KAŻDEGO odcinka granicy w całym bbox, także enklaw
  schowanych wewnątrz. Nie test samych rogów. Mieszane/niepewne komórki i segmenty
  pomiędzy komórkami używają dokładnej geometrii. Test przeciw dokładnej metodzie
  i test maleńkiej enklawy przeszły. Granica nie jest upraszczana ani buforowana.
- Walidacja:286 zwykłych JVM +5 real-data (PLreferencja i przekroczenia PL-DE/CZ/SK/LT),
  27Python; assembleDebug przeszły. Referencja4428 punktów/100.58715812394955km.
  JVM/heap256m: graf z polityką~732ms, odczyt PL~133ms, sprawdzenie4427 odcinków
  ~20ms (JIT/cache zależne). Nie są to pomiary Android RAM/czasów telefonu.
  APK zaktualizowane w paczki-testowe/app-debug.apk; UI/RAM telefonu do testu użytkownika.
- Dane Schengen nie oznaczają braku czasowych kontroli ani czynnego/legalnego
  przejścia. Nie rozwijamy teraz przejść zewnętrznych. UE tylko informacyjnie.
  Plany travel-areas zaktualizowano na jeden plannedControl.
- Paczek drogowych NIE publikowano do R2; zgodnie z poleceniem pozostają lokalne.

## Porządek repo przed commitem (2026-12-03)

- Użytkownik potwierdził upload wydania drogowego do R2 (nie weryfikowano teraz
  zdalnie), następnie poprosił o wykluczenie zbędnych wygenerowanych plików z Git.
- .gitignore ignoruje *.gpxroads i częściowe pobrania, z wyjątkiem małych fixture
  app/src/test/resources/roadpacks/*.gpxroads, potrzebnych do izolowanych testów.
- Ignorowane całe paczki-testowe/r2-upload i r2-production-upload (także generowane
  katalogi JSON), oraz robocze *.json w paczki-testowe/granice-polska. Dokumenty
  i README pozostają do wersjonowania. .artifacts/PBF/APK były już ignorowane.
- git rm --cached wykonano WYŁĄCZNIE dla paczki-testowe/beskidy-test.gpxroads;
  plik pozostał na dysku. Usunięcie z repo jest staged do następnego commita.
  Nie kasowano danych lokalnych, nie przepisywano historii i nie robiono commita.
- Zasoby app/src/main/assets/borders pozostają w repo — wymagane przez aplikację.
  Sprawdzono reguły ignorowania, obecność plików i zachowanie obu fixture testowych.

## Regresja odczytu paczek produkcyjnych — poprawki (2026-12-03)

- Użytkownik: domyślna trasa poprawna, maxRAM163MB, total54s, przygotowanie/odczyt
  ~36s; w logu zagraniczne źródła. Potwierdził Schengen WYŁĄCZONE (domyślnie false).
  Automatyzację wydań odkładamy do wyjaśnienia wydajności, nie optymalizujemy A*.
- Lista zagranicznych URL była pełną metryką23 źródeł każdej paczki, nie listą
  odczytywanych krajów. describe teraz jawnie opisuje metrykę wydania i snapshot,
  nie drukuje23URL jako pozornych odczytów. Przy Schengen=false start wPL ładuje
  tylko geometrię PL; to wyjaśnienie niezależne od problemu czasu odczytu dróg.
- Potwierdzono duplikację na brzegach siatki: domyślna trasa wybiera4 paczki,
  wcześniej24 tile reads /57.914357MB decoded /28.100088MB compressed, ale tylko
  15 unikalnych fragmentów. Reader po udanym odczycie+SHA pomija identyczne tile
  (x/y/version/bytes/counts/SHA), nadal dekoduje różne hashe i wykrywa konflikty.
  Po zmianie15 reads /35.453912MB decoded /17.085331MB compressed,9 skipped.
- MainActivity wybiera pliki na podstawie bounds już znanych RoadPackInfo przez
  selectFilesForBounds; selected pliki nadal walidowane i sprawdzane pokrycie.
  Nie otwiera już manifestów wszystkich zainstalowanych paczek przy generowaniu.
- TileBinaryReader: okno64KiB i ByteBuffer big endian dla primitive reads,
  zamiast DataInputStream per primitive/perbyte naART. Bez alokacji całego tile
  do64MiB. Obliczenie whole-waybbox połączono z walidacjąrefs (identyczna selekcja).
  Zachowane SHA/limity/UTF8/missing-node/conflict/roundabout/access checks.
- Diagnostyka: manifestMs, tileReadMs (inflate+decode+SHA), mergeMs, inspectedFiles,
  skippedDuplicateTiles. Osobny borderPreparationTimeMs i czas „Granice” wUI;
  przygotowanie całkowite nadal obejmuje granice +odczyt. Brak zmiany routera,
  polityki Schengen, formatu paczek ani publikacji/generowania nowego R2wydania.
- Opcjonalny task profileRoadPackRead porównuje istniejące lokalne zestawy bez
  sieci, heap256m, wyłączony z normalnej suite. Baseline: production112input/4selected
  ~2237ms, legacy625ms. Po zmianach produkcja4input jako pierwszy pomiar~1224ms,
  manifest66/decode798/merge346ms; warmed112input821ms; legacy556ms. Nie są to
  pomiary telefonu i różnice JIT/cache nie pozwalają wywodzić czasu54s→konkretna
  wartość. Globalne tile produkcyjne nadal zawierają dane spoza bbox (35MB vs
  stare17.5MB), odrzucane wg dotychczasowego bboxway; nie maskować tej różnicy.
- Produkcyjne dane końcowe566449 nodes/49869 ways; legacy565761/49809. Ta sama
  referencja4428 punktów/100.58715812394955km w obu przypadkach. Testy5 granic,
  zwykła suite i assembleDebug przeszły. Dodano3 testy: dedupidenticaltiles,
  wybórplików/hints/coverage oraz długa geometria20000refs+UTF8 przez okna dekodera.
- APK skopiowane do paczki-testowe/app-debug.apk. Dalszy krok: pomiar telefonu tej
  samej domyślnej trasy bez Schengen, z nowym pełnym blokiem diagnostyki i RAM.
  Dopiero wtedy kolejne optymalizacje /powrót do automatyzacji wydań.

## Kolejny etap optymalizacji + dodatkowa prosta w GPX (2026-12-05)

- Telefon po poprzednim etapie: RAMmax167MB, total28s, dane13s, graf7s,
  snap5.5s, A*2s, decode/SHA8.5s, scalanie3.5s. Schengen domyślnie false.
  Użytkownik doprecyzował: test-001 na telefonie działał podobnie jak pierwsza
  paczka Beskidów, różnice nieistotne w jego obserwacji. Nie był to kontrolowany
  benchmark, ale nie przypisywać samego podziału na3pliki dużej regresji.
- Autoryzował dalszą optymalizację ku starym wynikom; A* bez zmian. Nie generowano
  paczek na nowo ani nie zmieniano R2. Zachowano poprzednie niecommitowane zmiany.
- TileNodeTable: tymczasowe współrzędne w LongArray/IntArray, bez HashMap węzłów,
  boxed Long kluczy, Entry i GeoPoint dla każdego odkodowanego węzła. GeoPoint
  tworzony dopiero przy pierwszym dodaniu do końcowego zestawu; konflikty nadal
  sprawdzane. Bbox drogi liczony z surowychE7 i przeliczony identycznym /1e7 do
  porównań z dotychczasowym bbox. Limity/SHA/UTF8/ID/błędy zachowane. Capacity z
  zapasem dla pustego slotu, zadeklarowany rozmiar i duplikaty pilnowane.
- PrimitiveNodeIds/nodeIdAt daje dostęp do IDbez opakowaniaLong w gorących pętlach
  grafu/scalania; zwykłe List<Long> zHTTP/testów nadal działają. Zachowano kontrakt
  List i pełne64bitIDs. Graf wykorzystuje znalezione sloty CompactLongMap ponownie,
  bez powtarzaniahashlookup. graph.point utrzymuje primitiveLong get podczas snap,
  z fallback doMap dla grafów testowych. Algorytm rzutowania/kolejność/remisy iA*
  bez zmian. Nie zmieniano keyOrder HashMap, aby zachować deterministyczne wyniki.
- graphSegmentFilter skanuje obwiednię WSZYSTKICH rzeczywistych węzłów po odczycie,
  nie bbox zapytania. Dopiero gdy uniformBox dowodzi braku JAKIEGOKOLWIEK segmentu
  granicy w całej obwiedni i wnętrza dozwolonego terenu, zwraca null: brak callback
  per krawędź/BitSet. Przy granicach/enklawach/niepewności pozostaje dokładny filter.
  Wyjście i powrót pomiędzy końcami nadal blokowane. Default realdata=true.
  W UI diagnostyki „Granice grafu: cały obszar dozwolony” lub kontrola odcinków.
- Użytkownik zgłosił dodatkową prostą start-meta w GPX. Przyczyna: obok trk był
  rte z samych punktów Start/Via/Meta. Usunięto cały rte/rtept; zostaje jeden
  trk/trkseg ze wszystkimi punktami i osobne wpt ze znacznikami. Wszystkie kanały
  eksportu używają tego samego GpxExporter. Stare wyeksportowane pliki wymagają
  ponownego eksportu. Nie twierdzić, że przetestowano ręcznie import w DMD2/Locus.
- 296 zwykłych JVM +1profile +5realboundaries +checkLocalRoadRouting i assembleOK.
  Pełne listy4428 GPXpunktów produkcji/legacy/wybranychplików identyczne, nie tylko
  długość100.58715812394955km. LocalRoadRoutingCheck potwierdził też XML GPX vs
  historyczna referencja, via/pętle/roadbook. TestyGraphProof obejmują enklawę
  wewnątrz obwiedni i pełną geometrię wychodzącą poza bboxrequest.
- Ostatni pomiar JVM: read selected4~1168ms (manifest49/decode732/merge374),
  warmed all112~722ms; legacy498ms. Poprzedni pierwszy pomiar1224ms, więc nie
  deklarować dużej dodatkowej poprawy samego odczytu naJVM ani konkretnych czasów
  Androida. Graph defaultwithproof~695ms, snap profilu509ms (warmed290ms).
  Efekt alloc/GC naART i RAM wymagają nowego telefonu. JVM heap256m, lokalny
  rozbudowany check zmierzył~226.5MiB zXML/roadbook itp., nie porównywać z167MB
  telefonu jako pamięci samego routingu. Brak wymuszonego GC.
- APK skopiowane do paczki-testowe/app-debug.apk. Dalszy krok: pomiar tych samych
  etapów na telefonie +ponowny eksport GPX i sprawdzenie integracji. Nie obiecywać
  powrotu do11s bez pomiarów. Automatyzacja aktualizacji nadal odłożona.

## Telefon po kompaktowych węzłach i dowodzie obszaru grafu (2026-12-05)

- Użytkownik podał: maxRAM147MB, total18s, przygotowanie9s, granice0.6s,
  graf4s, snap3.5s, A*1.5s; odczyt8.4s, decode/SHA6s, merge2.3s.
  Rozbicie spójne: granice+odczyt=9s, graf+snap+A*=9s. Pozostałe~0.1s
  odczytu to różnica zaokrągleń/pozostałe czynności, nie przypisywać konkretnej
  fazie bez jej pomiaru. Kontekst: kontynuacja testu domyślnej trasy bez Schengen;
  w tej wiadomości nie potwierdził ponownie ustawień ani ponownego eksportu GPX.
- Poprzedni pomiar telefonu:167MB/28s/dane13s/graf7s/snap5.5s/A*2s.
  Obserwowane spadki: total~36%, maxRAM~12%, przygotowanie~31%, graf~43%,
  snap~36%. To kolejne ręczne próby, nie kontrolowany benchmark; A*nie zmieniano,
  jego różnicy2→1.5s nie przypisywać zmianie algorytmu.
- Efekt optymalizacji potwierdzony telefonem, bliżej historycznych~11s. Nadal
  największy koszt to8.4s odczytu, w tym6s decode/SHA i2.3s merge. Nie obiecywać
  zejścia do11s bez dalszych pomiarów. RAM147MB nie jestPSS ani gwarantowanym
  absolutnym szczytem. Brak nowego potwierdzenia importu poprawionego GPX.

## Dalsze odchudzenie dekodowania/scalania (2026-12-05)

- Użytkownik polecił kontynuować obszar6s decode/SHA +2.3s merge przy ostatnim
  pomiarze18s total/147MB. Nie zmieniano A*, polityki trasy ani danych wR2.
- readTile zachowuje zweryfikowane odwołania jako IntArray slotów TileNodeTable,
  nie LongArray ID. Scalanie używa idAt(slot), bez ponownego tile.slotOf(id).
  Pełne OsmWay/PackedNodeIds(LongArray) powstaje dopiero dla drogi, której nie ma
  jeszcze w wyniku. Duplikat porównywany po WSZYSTKICH polach (ID/kategoria/
  nawierzchnia/kierunek/access/rondo/liczba i kolejność nodeIDs), bez kopii drogi.
- TileNodeTable.firstMerge używa BitSet per tile: każdy slot w tym fragmencie jest
  scalany/porównywany z globalną mapą tylko raz. Koordynaty istniejącego ID są
  niezmienne; duplikat ID w tile jest nadal błędem. Każdy NOWY tile ma świeży
  BitSet, więc konflikty współrzędnych między fragmentami nadal wykrywane.
- Default15tile:588942 sprawdzenia węzłów,57652 powtórne refs pominięte,852 drogi
  już w wyniku. Final566449nodes/49869ways bez zmian; te same wszystkie4428punkty
  GPX i100.58715812394955km. Limity pokrycia/rozmiarów i pełne SHA zachowane.
- SurfaceTagDecoder per read: bounded256 slotów, współdzielone ASCIIStrings
  dla powtarzanych tagów, bez nowych CharsetDecoder/CharBuffer per road.
  Wspólny bufor1024B; kolizje sprawdzają CAŁĄ zawartość, nie sam hash.
  Unicode idzie przez resetowany strict UTF8decoder REPORT, brak zastępowania
  wadliwych bajtów. Brak globalnego cache i współdzielenia między wątkami.
- Uproszczono prywatne formatowanie SHAdohex (bez Formatter) i sprawdzenie64
  znaków0-9a-f (bez nowegoRegex per wywołanie), identyczny dopuszczalny zbiór.
- Dodano testy konfliktów kategoria/direction/access/rondo/surface/nodeorder,
  brakującego node również na odrzuconej wg bbox drodze; test20krefs potwierdza
  pomijaniepowtórek.3 testyUTF8pool: kolizjeAa/BB, exactUnicode/prefixbufora,
  złyUTF8 i limit. Całość301 zwykłych JVM +profile +5granice +localrouting +buildOK.
- JVM final pierwszy read4packs~1074ms (manifest48/decode632/merge383), poprzedni
  pierwszy1168ms (49/732/374). RóżniceJIT/cache iGC, więc niewielka obserwowana
  poprawa, BEZ obietnicy analogicznej poprawy telefonu iRAM. Wcześniejszy etap
  slots-only dał1059ms, nie przypisywać poolowi pewnego przyspieszenia scalania.
  Warmed112input779ms, legacy368ms. Nadal35.45MB decoded vs17.51MB legacy.
- Localcheck: wszystkie4428 GPXpkt/dystans identyczne,5rond/63notatkiroadbook,
  gravel83notatki/3surface notices, pętle/via bez zmian. JVM rozszerzony check
  sampler237.44MiB/256 zXML/roadbook; nie jest toRAM telefonu, nie wnioskować
  spadku rzeczywistego maksimum. Potrzebny nowy pomiar naART.
- APK skopiowane do paczki-testowe/app-debug.apk. Brak commita i publikacjiR2.
  Kolejny krok: userpowtarza defaultbezSchengen i podaje nowe czasy/RAM.

## Pomiar na telefonie po optymalizacji odczytu paczek (2026-12-06)

- Czas łączny spadł z 18 do 15 s. Odczyt fragmentów wraz z dekompresją, dekodowaniem i SHA-256 zajął 3,5 s (poprzednio 6 s). Użytkownik potwierdził przecinek dziesiętny. Scalanie zajęło 2,0 s (poprzednio 2,3 s). Te dwa etapy razem skróciły się o około 2,8 s.
- Budowa grafu zajęła 3,6 s, dopasowanie punktów 3,4 s, a wyszukiwanie A* 1,6 s. W poprzedniej próbie było to odpowiednio 4,0 s, 3,5 s i 1,5 s.
- Zaobserwowane maksimum sterty wzrosło ze 147 do 157 MiB. To porównanie dwóch ręcznych prób. Do ustalenia, czy wzrost się powtarza, potrzeba powtórzeń na tej samej trasie i z tymi samymi ustawieniami.

## Plan kolejnego wydania paczek drogowych

1. Przygotować plan pokrycia Polski i pasa po stronie DE, CZ, SK i LT. Wariant do próby obejmuje dwie warstwy kafelków 0,25° wokół kafelków przecinających Polskę. Raport `tools/road_packs/compare_coverage.py` dla snapshotu z 30 listopada wskazuje 8 źródeł i 4,45 GB przy pobraniu od zera. Jedna warstwa to 4,35 GB, a dotychczasowy prostokąt to 9,77 GB. Przed budową sprawdzić pokrycie na krawędziach i sposób jego zapisu w katalogu i manifestach. Obecny czytnik uznaje zadeklarowany prostokąt za kompletny.
2. Zbudować lokalne wydanie próbne na tym samym snapshocie, korzystając z PBF-ów w `.artifacts/production/work/sources/`. Użyć osobnego katalogu roboczego i wyjściowego oraz własnego identyfikatora wydania. Skierować walidację Androida na próbny katalog (obecnie zadanie Gradle wskazuje katalog produkcyjny).
3. Zweryfikować sumy i pokrycie, porównać domyślną trasę Kraków–Żywiec z obecną wersją, sprawdzić styki paczek, przejazd przy każdej z czterech granic z opcją Schengen w obu ustawieniach i zgłoszenie braku danych na skraju pasa. Zmierzyć rzeczywistą wielkość gotowych plików oraz czas i szczyt pamięci na telefonie.
4. Po udanej próbie zautomatyzować ręcznie uruchamiane wydanie. Publikować zweryfikowane paczki w nowym `releases/<id>/`, sprawdzić ich dostępność na R2, następnie podmienić `catalog/regions.json`. Zachować poprzednie wydanie do wycofania aktualizacji. Regionalne aktualizacje źródeł z `.osc.gz` do wspólnego snapshotu i cykliczne uruchamianie to dalszy etap.

## Plan pokrycia i lokalny zestaw odniesienia (2026-12-08)

- Powstał plan dwóch warstw z ośmiu źródeł (4 451 786 509 B). Wielokąty ekstraktów pokrywają dozwolone terytorium w pasie. Z 908 kafelków w 835 pokrywają cały prostokąt, w 73 tylko część. 58 z tych 73 przecina terytorium Polski. Każdy kafelek ma przypisanie do co najmniej jednego z 16 województw. Wynik to `.artifacts/production/pilot-border/coverage.json`.
- Z gotowego rodzica poprzedniego wydania (23 źródła) powstał lokalny zestaw odniesienia 136 paczek z 835 pełnych kafelków, łącznie 696 094 782 B. Instrukcja odtworzenia w `tools/road_packs/README.md`. Zestaw służy wyłącznie do walidacji i pomija częściowe kafelki.
- Przeszły 33 testy Python, 304 zwykłe testy JVM oraz 8 testów JVM na rzeczywistych danych. Zweryfikowano sumy i manifesty całego zestawu, błąd braku pokrycia na skraju i rzeczywiste odcinki PL–DE/CZ/SK/LT w obu ustawieniach Schengen. Domyślna trasa z wyboru małopolskiego i śląskiego użyła 4 paczek. Profil na tym samym katalogu potwierdził zgodność wszystkich 4428 punktów z Beskidami.
- Następny etap dotyczy 73 częściowych kafelków. Trzeba zachować dostępne polskie drogi na brzegu i rozpoznawać brak danych także wtedy, gdy prostokąt zapytania wychodzi poza dostępne źródła. Po rozwiązaniu tego przypadku potrzebny jest osobny build z ośmiu lokalnych PBF-ów i porównanie tras ze zbiorem odniesienia. Bieżące testy wykonano na JVM, lokalnie.

## Lokalna budowa z ośmiu PBF-ów i pokrycie przy granicy (2026-12-08)

- Wydanie próbne `pl-border-eight-001` powstało od źródeł z 30 listopada. Osiem lokalnych PBF-ów zajmuje 4 451 786 509 B. Poprzedni zestaw 23 plików zajmował 9 766 693 490 B. Generator wyodrębnił 3 711 051 różnych dróg w roboczej bazie, po czym zapisał 209 paczek współdzielonych przez 16 województw. Gotowe paczki zajmują 734 261 883 B (poprzednio 1 173 667 096 B). Katalog ma 227 780 B. Polecenia odtworzenia i walidacji są w `tools/road_packs/README.md`.
- Format v3 zapisuje rzeczywiste pokrycie także dla 73 częściowych kafelków. Niezależne porównanie ich 112 001 rekordów dróg z pełnym rodzicem wykazało zero różnic dotyczących identyfikatorów, geometrii i atrybutów trasowania na deklarowanym obszarze. Są to wystąpienia w kafelkach, a jedna droga może występować w kilku.
- Białoruś, Rosja i Ukraina są poza dozwolonym terenem w obu ustawieniach Schengen. Czytnik i dobór paczek sprawdzają, czy odsłonięty fragment prostokąta zapytania ma część wspólną z wnętrzem dozwolonego kraju. Obejmuje to również wąskie występy, wyspy i otwory w wielokątach. Dla punktów wybranych na potrzeby testu Sokółka–Kuźnica (53.402, 23.500 i 53.511, 23.648) cała polska część ma pokrycie. Około 0,65% prostokąta pozostaje poza zasięgiem danych po stronie białoruskiej. Odczyt działa w obu ustawieniach Schengen. Usunięcie paczki obejmującej polski start nadal wywołuje błąd.
- Trasa krajowa Sokółka–Kuźnica zachowała wszystkie 418 punktów GPX wydania odniesienia. Zgodne są też Hajnówka–Białowieża (458), Frombork–Braniewo (208), odcinek drogi OSM 286420387 w rejonie Krościenka (26) i domyślna Kraków–Żywiec (4428 punktów, 100,587 km). Dla osobnej pary Ustrzyki Dolne–Krościenko oba wydania zgłaszają brak połączenia po drogach bocznych przy wyłączonym szutrze. Weryfikacja rzeczywistych przejazdów PL–DE/CZ/SK/LT przeszła na JVM.
- Katalog testowy znajduje się w `.artifacts/production/pilot-border/eight-release/catalog/regions.json`. R2 nadal udostępnia poprzednie wydanie. Do testu nowych plików na urządzeniu potrzeba udostępnić osobny katalog testowy lub dostarczyć dane do aplikacji testowej. Publiczny katalog v3 wymaga uprzedniej aktualizacji aplikacji.

## Plan wyznaczania długich tras na słabszych telefonach (2026-12-10)

- Użytkownik na razie testuje aktualną optymalizację. Poniższe to uzgodniony kierunek dalszej implementacji, bez wdrażania teraz trybu etapowego.
- Na starszym telefonie Kraków–Kielce (144 km) zużyło około 180 MB RAM. Kraków–Radom po usunięciu stałego limitu węzłów zakończyło się OOM. Testy użytkownika dotyczą paczek pl-2026-12-01. Te pomiary nie są jeszcze kalibracją modelu pamięci.
- Przed odczytem całego grafu oszacować szczyt pamięci na podstawie limitu sterty aplikacji, obszaru i dostępnych metadanych dróg. Uwzględnić pamięć bazową, etapy odczytu, budowania grafu i routingu oraz margines. Długość trasy sama nie wystarcza. Liczniki fragmentów mogą zawierać duplikaty i drogi poza zapytaniem, dlatego nie stosować ich surowej sumy jako bezwzględnego progu. Skalibrować ocenę pomiarami i uniknąć poprzedniej zbyt rygorystycznej odmowy na podstawie chwilowo zajętej sterty.
- Przy przewidywanym przekroczeniu budżetu wyświetlić ostrzeżenie o ryzyku braku pamięci. Dla trasy bez via wymagać bliższej mety lub dodania punktów via, które umożliwią mniejsze etapy. Ocena jest prognozą, więc komunikat powinien mówić o przewidywanym przekroczeniu pamięci.
- Dla tras z via przewidzieć dwa tryby: całość na wspólnym grafie oraz etapami (start → via 1 → kolejne via → meta). Przy przewidywanym przeciążeniu wspólnego grafu wymusić tryb etapowy z widoczną informacją dla użytkownika.
- Każdy etap ma własny obszar danych, odczyt, graf i routing. Zachować ślad ukończonego etapu i zwolnić referencje do jego danych roboczych przed rozpoczęciem następnego. Obecne via korzystają z jednego wspólnego grafu i nie realizują tego podziału.
- Sprawdzać budżet każdego etapu. Samo dodanie via nie gwarantuje zmniejszenia największego obszaru. Jeśli pojedynczy etap nadal jest zbyt duży, wskazać go i wymagać kolejnego via lub zmiany punktów.
- Na styku etapów uzgodnić wspólny punkt dopasowania na drodze, z uwzględnieniem kierunku i dostępu. Zachować ciągłość śladu. Dobór via przez użytkownika może zmienić przebieg względem obliczenia całości.
- Wynik może pozostać jednym GPX połączonym z obliczonych etapów. Dwa pliki nie są wymagane do oszczędzania RAM. Decyzję o dodatkowym eksporcie etapów podjąć przy projektowaniu UI.
- Walidacja ma objąć zgodność kosztów i ograniczeń dróg, ciągłość i legalność styku etapów, via na drogach jednokierunkowych, anulowanie, brak częściowego wyniku przedstawionego jako kompletna trasa oraz pomiary szczytu pamięci na kolejnych etapach. Przypadki użytkownika do powtórzenia to Kraków–Kielce i Kraków–Radom.

## Pomiary telefonu po wcześniejszym filtrowaniu dróg (2026-12-10)

- Użytkownik potwierdził maksimum około 140 MB dla Kraków–Żywiec i 170 MB dla Kraków–Kielce. Kraków–Radom nadal kończy się crashem na etapie budowania grafu. Wcześniejszy zgłoszony przypadek Radomia zakończył się OOM. Brak nowego logu crasha, więc bezpośrednia przyczyna ostatniej próby pozostaje niepotwierdzona. Ostatnie wskazane wydanie paczek w testach to pl-2026-12-01.
- Kolejny obszar analizy pamięci to budowanie grafu i współistnienie danych źródłowych z kolekcjami roboczymi. Plan trybu etapowego pozostaje do późniejszej implementacji.

## Odchudzenie budowania grafu przed pomiarami etapów (2026-12-10)

- Czytnik paczek używa ReleasableNodeMap, która po przekazaniu własnych danych do CompactLongMap zwalnia również tablicę źródłowej HashMap. Kompaktowanie owned usuwa wpisy źródłowe w trakcie przenoszenia. Publiczny build zachowuje dane wejściowe.
- Liczenie stopni grafu zapisuje kolejność pierwszych wystąpień w IntArray. GraphNodeOrder odtwarza kolejność iteracji dawnej HashMap przez zliczanie kubełków. Dla potencjalnych kubełków drzewiastych stosuje oryginalną HashMap, aby zachować kolejność także przy kolizjach. Kolejność wpływa na dopasowanie i musi zostać zachowana.
- Przeszło 326 testów jednostkowych, test produkcyjny na 209 paczkach oraz build APK. Trasa domyślna nadal ma 4428 punktów i 100,58715812394955 km; porównanie śladów filtrowanego i pełnego odczytu przeszło. Wynik oszczędności RAM na telefonie pozostaje do pomiaru na tych samych paczkach i ustawieniach. Porównać Kraków–Żywiec (wcześniej 140 MB), Kraków–Kielce (170 MB), Kraków–Radom (crash przy budowaniu grafu). Plan partycji pozostaje kolejnym etapem po pomiarach.

## Regresja RAM i wycofanie odchudzenia budowy grafu (2026-12-10)

- Pomiar użytkownika po ostatniej zmianie: Kraków–Żywiec 163 MB (wcześniej 140 MB), Kraków–Kielce 189 MB (wcześniej 170 MB), Kraków–Radom nadal crash. Oczekiwana oszczędność nie potwierdziła się.
- Analiza danych produkcyjnej trasy: dla filtrowanych 473 921 węzłów początkowa pojemność mapy kolejności wynosi 524 288; jeden kubełek zawiera 8 identyfikatorów. GraphNodeOrder używał przy tym progu kosztownej ścieżki HashMap razem z dodatkowymi tablicami. To rzeczywisty narzut tej implementacji; dokładnej przyczyny całej różnicy maksimum na Androidzie nie zmierzono.
- Wycofano ostatni pakiet zmian budowy grafu: GraphNodeOrder, ReleasableNodeMap i stopniowe usuwanie wpisów przy kompaktowaniu. Powrócono do reprezentacji z pomiaru 140/170 MB. Wcześniejsze filtrowanie dróg według preferencji i pomiary etapów pozostają wdrożone. Ponowne wyniki RAM wymagają pomiaru na telefonie. Nie uznawać poprzedniego wpisu o odchudzeniu budowania grafu za stan bieżący.
- Plan dalszy: wykorzystać pomiary do oszacowania budżetu; tryb etapowy według zapisanego planu. Dalsza przebudowa reprezentacji grafu wymaga porównania rzeczywistego maksimum przed wdrożeniem.

## Pomiar po wycofaniu zmian budowy grafu (2026-12-10)

- Użytkownik podał Kraków–Żywiec 150 MB i Kraków–Kielce 185 MB. Poprzednia wersja eksperymentalna miała odpowiednio 163/189 MB, a wcześniejszy pomiar odniesienia 140/170 MB. Wycofanie nie przywróciło pełnego wcześniejszego wyniku w pomiarach. Brak danych o liczbie powtórzeń, pamięci przed generowaniem oraz maksimach poszczególnych etapów dla tej próby; różnicy nie można w całości przypisać konkretnej implementacji. Brak nowego wyniku Radomia.
- Do kalibracji dynamicznego budżetu potrzebne są liczniki węzłów i dróg oraz maksima etapów z tych samych prób. Sama długość GPX i łączne maksimum nie wystarczają do modelu prognozy. Dane z telefonu służą do kalibracji, a nie do deklarowania gwarancji ochrony przed OOM.

## Powtórzone pomiary Kraków–Kielce (2026-12-10)

- Użytkownik wykonał trzy próby; po wcześniejszych 185 MB podał dodatkowo 187 i 174 MB. Zaobserwowany zakres to 174–187 MB. Czytnik raportuje w zaokrągleniu 519 000 węzłów i 54 000 dróg. Dane te opisują cały proces aplikacji i nie określają kosztu samego grafu.
- Rozrzut 13 MB ogranicza interpretację niewielkich różnic między implementacjami. Do przyszłego modelu budżetu przyjąć górny obserwowany zakres z marginesem i sprawdzać limit sterty urządzenia. Jeden obszar nie wystarcza do liniowej prognozy według liczby węzłów; potrzebne są kolejne porównywalne próbki i uwzględnienie krawędzi oraz skoków pojemności kolekcji.

## Ręczny tryb wyznaczania etapami (2026-12-10)

- Wdrożono pierwszy krok planu. Dla otwartej trasy z 1–5 via dostępny jest wybór Całość / Etapami. Domyślna jest Całość; ustawienie zachowuje ViewModel przy obrocie ekranu. Tryb etapowy jest wybierany ręcznie. Automatyczna ocena budżetu i wymuszanie podziału są kolejnym etapem po pomiarach.
- Każdy etap ma osobny obszar danych, dobór lokalnych paczek i graf. Stos funkcji wytwarzającej graf kończy się przed następnym etapem. Zachowywany jest ślad, mały opis projekcji końca na drodze, gotowe instrukcje roadbooka i diagnostyka. Zwolnienie referencji umożliwia naturalny GC; bez System.gc i largeHeap. Działa przez istniejącą ścieżkę odczytu paczek lub Overpass.
- RoadAnchor przekazuje dokładną projekcję końca, identyfikatory skierowanego segmentu i współrzędne jego końców. Następny etap rozpoczyna się w tym samym punkcie na tym samym segmencie. Brak segmentu, zmieniona geometria lub brak połączenia kończą obliczenie z błędem etapu. Nie dodaje się prostego łącznika. Wyszukiwanie połączonej sieci może dostosować metę etapu, zachowując zakotwiczony start.
- Wynik stanowi jeden GPX z jednym śladem i punktami via. Roadbook powstaje osobno dla każdego grafu i jest łączony z przesunięciem kilometrażu, indeksów i numerów instrukcji; na styku jest instrukcja Via. Zmiana przebiegu i wyliczonego dystansu względem wspólnego grafu jest możliwa. Suma statystyk odczytu obejmuje powtórne wczytania na styku etapów i ma odpowiedni opis w UI.
- Szczegóły wyniku zawierają czas, maksimum sterty, maksima faz i liczniki danych dla każdego etapu oraz ogólny pomiar całego zadania. Brak częściowego wyniku prezentowanego jako gotowa trasa przy błędzie; anulowanie i błąd braku pokrycia zachowują swój typ.
- Przeszło 331 testów jednostkowych, build oraz 3 testy produkcyjne JVM offline (limit sterty zadania 256 MiB). Sprawdzono dokładny styk projekcji, zmienioną kolejność grafów, drogi jednokierunkowe, brak wspólnego segmentu, zmienioną geometrię, pięć via, anulowanie, błąd pokrycia, pojedynczy GPX i scalenie roadbooka. Test zachowania ViewModel obejmuje tryb etapowy.
- Rzeczywiste paczki pl-2026-12-02: Kraków–Żywiec z via wybranym z połowy śladu dał 4428 punktów i 100,73244552073879 km; grafy etapów miały 207 570 i 72 880 węzłów. Całość nadal ma 4428 punktów i 100,58715812394955 km. Różnice dystansu są dopuszczalne w trybie etapowym.
- Dodatkowy rzeczywisty przypadek testowy: start 49.9961,20.0358, via Kielce 50.8661,20.6286, meta Radom 51.4027,21.1471, bez szutru. Wynik 232,83982616236395 km, 2 etapy po 515 475 i 235 080 węzłów, dokładny styk śladu potwierdzony. To współrzędne dobrane do testu; użytkownik nie podał dokładnych punktów swoich prób. Potrzebny pomiar urządzenia, w tym RAM i stabilność UI; lokalny test JVM nie jest pomiarem pamięci Androida.

## Autouzupełnianie punktów via (2026-12-10)

- Via używają wspólnego AddressSearchField, tak jak start i meta. Sugestie po 500 ms i od 3 znaków korzystają z lokalnego indeksu miejscowości i dotychczasowego geokodera Androida, z tym samym ograniczeniem pokrycia. Pełne wyszukiwanie odbywa się po Szukaj. Współrzędne via są nadal rozpoznawane i ustawiane bez wyszukiwania nazwy po naciśnięciu przycisku.
- Każde via ma własny AddressSearch w ViewModel, powiązany ze stabilnym ID. Wybór wyniku ustawia pinezkę i żąda wyśrodkowania mapy. Edycja, ustawienie z mapy, usunięcie via i reset anulują odpowiednie zapytania; rozpoczęcie generowania czyści wyszukiwania via. Zmiana kolejności zachowuje przypisanie podpowiedzi.
- Przeszło 333 testów jednostkowych, w tym niezależność wyszukiwań via po zmianie kolejności i odrzucenie spóźnionego wyniku usuniętego punktu. Zachowanie UI pozostaje do sprawdzenia na urządzeniu.

## Próba largeHeap przed kalibracją budżetu (2026-12-10)

- Na wyraźną prośbę użytkownika włączono android:largeHeap=true w manifeście aplikacji. To zmienia wcześniejszy stan bez largeHeap. Celem jest sprawdzenie dostępnego przydziału na Nokii 7.1 przed ustaleniem progów wymuszania trybu etapowego.
- Limit w istniejącym pomiarze nadal pochodzi z Runtime.maxMemory(). Diagnostyka wyniku pokazuje dodatkowo ActivityManager.memoryClass i largeMemoryClass, aby zestawić standardowy, rozszerzony i rzeczywisty limit. Przydział Nokii po aktualizacji wymaga odczytu na urządzeniu. Nie zakładać konkretnej wartości ani że rozszerzony limit gwarantuje powodzenie dłuższej trasy.
- Dotychczasowe pomiary Kielc 169–200 MB i crash Radomia były wykonane przy zgłaszanej stercie 256 MiB. Pomiary nowego APK należy oznaczać jako largeHeap. Przed automatycznym przełączaniem na etapy użytkownik porównuje zwykły tryb Całość i zużycie pamięci przy nowym przydziale.

## Pomiary telefonu z largeHeap (2026-12-10)

- Użytkownik potwierdził przydział sterty 512 MiB po włączeniu largeHeap. Kraków–Radom wygenerowano w trybie Całość, bez via; zgłoszone maksimum 415 MB. Brak podanych liczników węzłów/dróg dla tej próby; wydanie paczek i ustawienie szutru nie zostały ponownie potwierdzone.
- Kolejny pomiar Kraków–Warszawa: długość 334 km, zgłoszone maksimum doszło do 512 MB, aplikacja nie uległa awarii. Kontekst dotyczy próby długiej trasy z largeHeap; użytkownik nie podał dodatkowych szczegółów tej próby. To przypadek graniczny, nie dowód bezpiecznej obsługi wszystkich tras tej długości. Wartość na ekranie jest zaokrąglana, a maksimum pochodzi z próbkowania sterty.
- Przy kalibracji wymuszania etapów uwzględnić zapas przed granicą sterty. Udana próba przy odczycie bliskim limitu nie gwarantuje następnej alokacji ani stabilności kolejnych generowań. Nie wyprowadzać progu kilometrów z jednej trasy; potrzebne są liczniki danych, maksima faz i powtórzenia.

## Czarny obszar po klawiaturze i zmianie zakładek (2026-12-10)

- Użytkownik zgłosił czarny prostokąt ograniczający obszar roboczy na każdej zakładce po kilku przejściach. Rozmiar pasował do klawiatury; dokładnej kolejności nie zna. Przyczyna pierwotnego objawu nie została odtworzona.
- Zmiana zakładki, także programatyczna, usuwa teraz fokus i chowa klawiaturę. Manifest jawnie ustawia windowSoftInputMode=adjustResize. AppTheme stosuje ustawienia pasków systemowych przez LaunchedEffect(dark), przy zmianie motywu.
- Build przeszedł. Test na emulatorze API 37 potwierdził czterokrotne otwarcie klawiatury w Start i zamknięcie po przejściu kolejno Mapy, Wynik, Opcje, Mapy. Zrzut końcowy zweryfikowano, bez czarnego obszaru wielkości klawiatury. To test zachowania poprawki; usunięcie pierwotnego błędu na Nokii wymaga potwierdzenia użytkownika.

## Referencja graniczna Kraków–Warszawa dla budżetu (2026-12-10)

- Użytkownik podał dla trasy 334 km z largeHeap: 1 924 347 węzłów, 212 770 dróg; sterta przed 25 MB, po 498 MB, maksimum 512 MB; maksimum budowy grafu 503 MB, routingu 512 MB. Trasa ukończona bez crasha. Wartości podane przez użytkownika w MB, ekran raportuje MiB.
- To przypadek graniczny dla limitu sterty 512 MiB. Budżet wyznaczania całości musi obejmować routing po zbudowaniu grafu i pamięć bazową. Dla tej próby szczyt routingu jest o około 9 MiB wyższy od maksimum budowy grafu.
- Proponowany wcześniej testowy budżet 85% sterty daje 435,2 MiB. Czysto proporcjonalne przeskalowanie przy bazie 25 MiB daje około 1,62 mln węzłów lub 179 tys. dróg przy proporcjach tej referencji. Jest to rachunek orientacyjny, bez potwierdzonego modelu, a nie gotowy próg produkcyjny.
- Ostrożny punkt startowy do testów dla sterty 512 MiB to ostrzeżenie/podział przy około 1,5 mln scalonych węzłów lub 160 tys. zachowanych dróg. Takie progi wymagają weryfikacji względem Radomia i ponownych pomiarów. Nie są jeszcze zaimplementowane ani zatwierdzone jako docelowe.
- Ważny efekt kolekcji: CompactLongMap przy obciążeniu do 75% zwiększa pojemność z 2 097 152 do 4 194 304 po przekroczeniu 1 572 864 węzłów. Koszt pamięci rośnie skokowo. Nie wyprowadzać jednej stałej liczby bajtów na węzeł i nie przenosić progów z diagnostyki odczytu na surowe sumy manifestów (zawierają duplikaty oraz dane poza zapytaniem i przed filtrowaniem).

## Progi zasobów przed budowaniem grafu (2026-12-10)

- Wdrożono na prośbę użytkownika dwa poziomy ograniczenia. Dla rzeczywistej sterty 512 MiB ostrzeżenie zaczyna się przy co najmniej 1 500 000 scalonych węzłów LUB 160 000 dróg. Twarde odcięcie obowiązuje POWYŻEJ 1 924 347 węzłów LUB 212 770 dróg. Dokładna referencja Warszawy pozostaje w przedziale warunkowym. Progi są skalowane liniowo przez Runtime.maxMemory()/512 MiB, także dla urządzeń z większym przydziałem. Wartości są początkową kalibracją empiryczną.
- Sprawdzenie następuje po odczycie/scaleniu danych i przed budową grafu. Dotyczy lokalnych paczek oraz Overpass. Nie jest zabezpieczeniem przed OOM podczas samego odczytu ani gwarancją, że każda dopuszczona trasa zmieści się w pamięci. Nie używa sum liczników manifestów zamiast rzeczywistych danych.
- Przedział ostrzegawczy wymaga potwierdzenia Wyznacz GPX mimo ryzyka albo wyboru Podziel na etapy. Roadbook jest blokowany w generatorze, łącznie z kosztownymi metadanymi grafu i historią A*. Ostrzeżenie pozostaje w wyniku. Wybranie samego GPX wyłącza checkbox roadbooka. Oczekiwanie na decyzję jest odejmowane od czasu obliczeń.
- W twardym przedziale graf nie powstaje i brak możliwości potwierdzenia kontynuacji. Dialog kieruje do ustawienia etapów. Gdy nie ma via, tworzy pusty pierwszy punkt do ustawienia. Istniejące via są zachowywane. Dla za dużej pętli wymagane jest zmniejszenie obszaru albo przejście na otwartą trasę z via.
- Ograniczenia działają również na każdy graf w trybie etapowym. Za duży etap jest oznaczony numerem i wymaga dodatkowego podziału. Jeśli dowolny etap ma wyłączony roadbook, cały wynik jest GPX z wyłączonym roadbookiem, aby nie eksportować częściowych instrukcji. Późniejsze etapy nie generują wtedy roadbooka.
- Potwierdzenie jest przechowywane w ViewModel i czeka poza głównym wątkiem. Generowanie działa w runInterruptible; zamknięcie/zmiana formularza anuluje oczekiwanie. Wybranie podziału nie wyświetla kolejnego zbędnego potwierdzenia ostrzeżenia.
- Przeszło 343 testów jednostkowych oraz 3 testy paczek produkcyjnych JVM. Testy obejmują granice progów, równość z referencją, brak obejścia odcięcia, niezależne limity dróg i węzłów, skalowanie 256/512/1024 MiB, wymuszenie etapu i brak częściowego roadbooka. Interakcje dialogów i progi na Nokii wymagają testu urządzenia.

## Test roadbooka Kraków–Radom–Warszawa (2026-12-10)

- Użytkownik potwierdził udane wyznaczenie etapowe Kraków–Radom–Warszawa z roadbookiem, z via w Radomiu. Nie podał maksimów RAM ani liczników dla etapów. Informacja nadeszła podczas wdrażania nowych progów i przed przekazaniem zaktualizowanego APK, więc potwierdza działanie trybu etapowego i roadbooka, nie waliduje jeszcze nowej polityki progów. W przyszłej kalibracji uwzględnić ten działający przypadek i uzyskać diagnostykę poszczególnych etapów, jeśli nowe progi go ograniczą.

## Kanoniczne wydanie i aktualizacja map z katalogu R2 (2026-12-10)

- Na prośbę użytkownika nieopublikowane pl-2026-12-02 uporządkowano jako pl-2026-11-30-r01. Data oznacza snapshot OSM z 30 listopada, r01 pierwszą rewizję w nowej konwencji. Pakiety mają identyczne bajty i SHA-256; zmieniły się identyfikator wydania i ścieżki katalogu. Folder produkcyjny to paczki-testowe/r2-production-upload/releases/pl-2026-11-30-r01, katalog paczki-testowe/r2-production-upload/catalog/regions.json. Roboczy folder pl-2026-12-02 usunięto po walidacji. Opublikowane starsze pl-2026-12-01 jest zachowane lokalnie. Brak uploadu do R2 w tej pracy.
- Zweryfikowano 209 paczek, 16 regionów, 734 261 883 B, jednakowe źródła wszystkich paczek oraz trasy produkcyjne JVM. Pełna instrukcja publikacji jest na początku paczki-testowe/R2-INSTRUKCJA.md. Wysyłać nowe releases/<id>/ w całości, następnie catalog/regions.json. Dla katalogu Cache-Control=no-cache, a dla niezmiennych paczek można stosować immutable.
- release_local.py update generuje teraz pl-YYYY-MM-DD-rNN z daty wspólnego snapshotu. Domyślna rewizja 1, jawne --revision 2 wybiera r02 dla najnowszego dostępnego snapshotu. Archiwalny snapshot należy przebudować przez build z jego planem źródeł i nową rewizją. Weryfikacja historycznych identyfikatorów pozostaje obsługiwana.
- Aplikacja sprawdza katalog przy wejściu w Mapy → Offline i ma przycisk Sprawdź aktualizacje map. Przy niezmienionym katalogu i sprawdzonym już zestawie nie powtarza automatycznie całego SHA; ręczne sprawdzenie wymusza kontrolę. Katalog jest pobierany z żądaniem no-cache. Trasa offline nie uruchamia tej aktualizacji.
- Wykrywanie aktualizacji korzysta z release oraz zgodności plików z SHA katalogu, a nie sortowania nazw dat. Potrafi rozpoznać brak markerów wydania w starych instalacjach i historyczne nazwy. Baner Dostępna aktualizacja map pozwala zaktualizować odpowiedniki pobranego obszaru w aktualnym pokryciu katalogu, także przy zmianie siatki i ID. Nowy region przy okazji wymiany wydania pokazuje łączny rozmiar i wymaga potwierdzenia pobrania.
- RoadPackStore.replaceAll sprawdza cały zestaw w katalogu roboczym i dopiero potem podmienia aktywny katalog. Ponownie wykorzystuje poprawne lokalne pliki i kompletne pobrania. Hardlink ogranicza kopiowanie, a dostępny fallback kopiuje strumieniowo. Stare mapy są zachowane przy błędzie lub anulowaniu przed publikacją. Odzyskiwanie z .previous obsługuje przerwanie między przemianowaniami. Części cache można wykorzystać przy ponowieniu. Aktualizacja wymaga miejsca na nowe dane; system może usunąć cache.
- Przeszło 354 testów jednostkowych Kotlin, w tym aktualizacja v2→v3 przez symulowany katalog HTTP ze zmianą ID, odrzucenie uszkodzenia i mieszanych źródeł, anulowanie, odzyskiwanie i ponowne użycie istniejących plików. Przeszło też 10 testów Pythona dotyczących wydawania i źródeł. Build APK gotowy. Ekran aktualizacji i rzeczywiste pobranie z R2 wymagają sprawdzenia na telefonie po publikacji nowego katalogu.

## Lista regionów po pobraniu nowych paczek (2026-12-11)

- Użytkownik zgłosił dodatkowe województwa po pobraniu Łódzkiego, Małopolskiego, Mazowieckiego, Opolskiego, Podkarpackiego, Śląskiego i Świętokrzyskiego. W katalogu r01 suma tych wyborów wynosi 110 plików i daje pełne pokrycie dokładnie tych siedmiu regionów. Dotychczasowe nagłówki fizycznie dominujących województw dawały aż 13 grup, m.in. Podlaskie, mimo braku całego tego regionu. Lubuskiego nie odtworzono w świeżym zestawie siedmiu wyborów; możliwe wcześniejsze pliki na telefonie, niepotwierdzone.
- InstalledPackList grupuje teraz pliki wyłącznie pod kompletnymi regionami katalogu. Dominujące województwo pozostaje preferowane, jeśli jest wśród kompletnych wyborów danego pliku. Pliki bez takiego przypisania trafiają do Pozostałych map. Każdy plik występuje raz. To grupowanie według dostępnych kompletnych zestawów, nie historia kliknięć użytkownika. Przy braku katalogu i jego cache pozostaje dotychczasowe grupowanie. Skład wyborów katalogu jest od teraz zapamiętywany, aby poprawka działała też offline.
- updatePacks zachowuje istniejące ID o identycznym pokryciu bez dobierania innych plików przez przecięcie prostokątów. Migracja geometryczna pozostaje dla usuniętych ID lub zmienionego pokrycia. Nie usuwa arbitralnie wcześniej pobranych map.
- Nie zmieniono katalogu R2 ani prostokątnych wyborów prowincji: nadal obejmują marginesy i duże obszary sąsiednie, więc zmiana listy nie zmniejsza wielkości pobierania. Osobną optymalizację przypisań regionów trzeba ocenić z wymaganiem pokrycia pełnych prostokątów routingu; nie zawężać samego zapytania routingu bez uzgodnienia.
- Dodano sześć testów regresji (cztery grupowania, dwa aktualizacji). Przeszedł pełny zestaw testów jednostkowych i assembleDebug. Lokalna kontrola katalogu oraz indeksu miejsc potwierdziła siedem nagłówków zamiast trzynastu dla 110 plików. Wymaga sprawdzenia ekranu na telefonie. APK skopiowano do paczki-testowe/app-debug.apk. Nie trzeba ponownie publikować paczek ani katalogu.

## Usuwanie wszystkich map (2026-12-11)

- Dodano przycisk Usuń wszystkie mapy w Mapy → Offline, obok listy pobranych map. Wymaga potwierdzenia, jest zablokowany podczas pobierania lub generowania i usuwa zainstalowane pliki .gpxroads (także uszkodzone) oraz marker wydania. Odświeża listę, identyfikatory i stan aktualizacji. Nie kasuje pobrań roboczych z cache ani innych danych aplikacji.
- Przeszło 361 testów jednostkowych i assembleDebug, w tym test usuwania wielu paczek, uszkodzonej paczki i markera wydania z zachowaniem oryginalnego pliku poza magazynem. Nowe APK: paczki-testowe/app-debug.apk.

## Analiza automatyzacji R2 i transferów GPX (2026-12-11)

- Na prośbę użytkownika sprawdzono dwa scenariusze; szczegółowy plan i źródła w docs/R2-AUTOMATION.md. Nie wdrożono klienta S3/Workera, nie używano poświadczeń i nie wykonano uploadu.
- release_local.py już buduje i waliduje, ale nie publikuje. Propozycja: publish <bundle> oraz update --publish przez boto3, klucze operatora poza Git/APK, brak nadpisywania immutable wydań, ponawianie po weryfikacji, aktywny katalog publikowany na końcu z ochroną przed równoległym zapisem. Nie zmieniać routingu ani formatu aplikacji.
- Oficjalna dokumentacja Mapy.com potwierdza https://mapy.com/fnc/v1/gpx?url=<encoded_url>, zewnętrzny GPX i obowiązek zalogowania; funkcja URL jest bezpłatna i nie wymaga klucza Mapy. Obecny kod poprawnie buduje adres, lecz źródłem jest localhost. Pierwsza proponowana próba: syntetyczny GPX z prywatnego R2 przez krótkotrwały presigned GET wygenerowany lokalnie. Rzeczywista akceptacja tego podpisanego URL przez Mapy pozostaje nieprzetestowana.
- Docelowo osobny prywatny bucket transferów i Worker z bindingiem R2, losowy URL odczytu, limit czasu np. 10 min (propozycja), no-store, oddzielny token usunięcia i sprzątanie cronem. workers.dev pozwala zacząć bez zmian DNS bloga. Autoryzacja uploadu i limity wymagają projektu; nie umieszczać wspólnego stałego sekretu w APK.
- Nie usuwać po pierwszym GET: brak udokumentowanego callbacku końca importu, możliwe powtórzenia i logowanie. Wygaśnięcie URL to nie usunięcie obiektu. Worker ma blokować dostęp po czasie, cron usuwać obiekt, lifecycle np. 1 dzień jako awaryjne sprzątanie, nie precyzyjny minutowy timer. Samo usunięcie z R2 przy cache CDN nie musi usuwać dostępnej kopii. Oddzielny prywatny bucket zapobiega obchodzeniu TTL przez publiczne r2.dev.
- Proponowana kolejność: publikator gotowych paczek → integracja z update → test R2–Mapy → Worker/APK → CI. To plan, bez zatwierdzonego jeszcze wdrożenia lub publikacji.

## Implementacja publikatora R2 i testowej ścieżki GPX (2026-12-11)

- Po poleceniu użytkownika rozpoczęcia prac w kodzie dodano tools/road_packs/publish_r2.py oraz komendy release_local.py publish <bundle> [--dry-run], update --publish i build --publish. Konfiguracja publikacji jest sprawdzana przed kosztownym budowaniem; check-only nie łączy się z publish. Zwykła lokalna budowa nadal nie wymaga boto3. Instrukcja i .env.example są w tools/road_packs/.
- Publikator wysyła sekwencyjnie tylko pliki z katalogu, sprawdza lokalne SHA i pełne odczyty zdalnych plików przez S3/publiczny URL, zapisuje archiwalny katalog w releases/<id>/regions.json, aktywny catalog/regions.json na końcu. Paczki są tworzone warunkowo If-None-Match: *, aktywny katalog chroniony ETag/If-Match. Nie nadpisuje innych danych pod istniejącym ID, nie cofa nowszego kanonicznego wydania i nie usuwa starych wydań. Nie robi automatycznego rollbacku po niejednoznacznym błędzie. Poprzedni katalog zapisuje lokalnie w .publication-backups w zestawie. To dodatkowe odczyty/transfer, celowo pełna kontrola zamiast porównania ETag z SHA.
- Wymagane R2_ENDPOINT_URL, R2_BUCKET, R2_PUBLIC_BASE_URL i lokalny AWS_PROFILE lub AWS_ACCESS_KEY_ID/AWS_SECRET_ACCESS_KEY. Opcjonalne requirements-publish.txt wymaga boto3 >=1.40; wykryta systemowa wersja 1.11.8 jest zbyt stara, należy użyć przygotowanego środowiska z nową zależnością. Nie czytano rzeczywistych sekretów. Brak uploadu i nowych PBF-ów.
- tools/gpx_transfer/ zawiera Worker JS, wrangler.toml z prywatnym bucketem gpx-generator-transfers, bindingiem R2 i limiterem oraz cronem co 5 min. Upload POST /v1/transfers wymaga podpisanego kodu testera, ma limit 5 MiB i przybliżony limit 10/min/tester/lokalizacja Cloudflare. GET/HEAD losowego /files/<uuid>.gpx działa 10 min i jest wielokrotny, no-store; po czasie Worker blokuje odczyt niezależnie od crona. DELETE wymaga kodu właściciela, cron usuwa fizyczne dane. Zalecana dodatkowa lifecycle 1 dzień tylko dla tego bucketa. Podstawowa kontrola otoczki GPX, UTF-8 i zakaz DTD; bez pełnego parsera XML. Nie udostępniać publicznego r2.dev bucketa transferów.
- issue_upload_token.py wydaje per-tester HMAC kody ważne 1–168 h, domyślnie 24 h. TOKEN_SIGNING_KEY jest tylko u operatora i w sekrecie Workera; nie jest kluczem S3 i nie trafia do telefonu. Kod testera pozwala na upload i usunięcie własnych plików, nie administrację. To mechanizm testowy, nie docelowy onboarding użytkowników publicznej aplikacji.
- Android: RemoteGpxTransfer używa OkHttp z anulowaniem, limitami i walidacją hosta odpowiedzi. MapyCloudExport zastępuje testowy localhost Mapy przez upload do usługi, po jawnym potwierdzeniu użytkownika. Debug-only formularz przyjmuje HTTPS URL i kod testera, zapisuje w prywatnym noBackupFilesDir. Brak sekretów zaszytych w APK. Można usunąć ostatni przesłany GPX wcześniej; automatyczne wygasanie nie zależy od telefonu. Zachowano transfer localhost gpx.studio i ręczny import. Status dostarczenia nie udaje potwierdzenia importu Mapy. Routing bez zmian.
- Przeszło 54 testów narzędzi Pythona, 7 Workera oraz lokalny dry-run na rzeczywistych 209 paczkach (734 261 883 B) z 3 testami produkcyjnymi JVM. Końcowy wynik zestawu jednostkowego/build zapisano po jego zakończeniu. Worker nie został wdrożony, brak rzeczywistego importu Mapy.com, uploadu R2 i testu telefonu. Kolejny krok: konfiguracja operatora i prywatnego bucketa/Workera zgodnie z tools/gpx_transfer/README.md, potem test całego przepływu. Nie zmieniano DNS bloga i nie commitowano zmian.

- Końcowe potwierdzenie: 368 testów jednostkowych Android/JVM bez błędów, assembleDebug udany; APK skopiowano do paczki-testowe/app-debug.apk.

## Pierwszy rzeczywisty upload R2 — mały smoke test (2026-12-13)

- Użytkownik skonfigurował główny .env, upoważnił do sprawdzenia połączenia i wysłania małego zestawu zamiast całej produkcji; wyraźnie polecił pozostawić testowe pliki w panelu. Nie usuwać ich automatycznie.
- Przygotowano ignorowane .venv-road-packs z boto3/botocore 1.42.97. Sekrety odczytano wyłącznie w procesie, bez wypisywania wartości. Dodano smoke_r2.py z bezpiecznym odczytem literalnego .env, izolacją wszystkich zapisów pod tests/ i opcją --prefix do ponowienia tej samej próby. Wyodrębniono configured_connection z publikatora.
- Połączenie HeadBucket, zapis warunkowy paczek, odczyty S3, pełne SHA i publiczny odczyt zakończyły się powodzeniem. Początkowy publiczny GET z domyślnym Python urllib zwracał HTTP 403; po dodaniu User-Agent: GPX-Generator-RoadPackPublisher/1.0 te same pliki są odczytywane poprawnie. Dodano regresję nagłówka.
- Na R2 pozostawiono tests/r2-smoke-20261213T133352Z-1a801861/ z czterema obiektami: releases/pl-2026-01-01-r01/smoke-west.gpxroads, smoke-east.gpxroads i regions.json oraz catalog/regions.json. Paczki są kopiami syntetycznego fixture v2, po 1009 B, a data wydania oznacza testowy snapshot fixture, nie świeże dane drogowe Polski. Nie nadają się do realnych tras.
- Publiczny katalog testu: https://pub-34b7de26cef34ecd9f42c7ec51c2f8a3.r2.dev/tests/r2-smoke-20261213T133352Z-1a801861/catalog/regions.json . Lokalny raport .artifacts/r2-smoke/r2-smoke-20261213T133352Z-1a801861/result.json. Publikację powtórzono w tym samym prefiksie, z ponownym użyciem poprawnych plików. Produkcyjny catalog/regions.json porównano przed/po i pozostał identyczny. Nie publikowano nowej Polski ani nie uruchamiano pobierania PBF/Gradle.
- Przeszło 12 izolowanych testów publikatora i 3 smoke testu (izolacja kluczy, ponowienie i literalne .env). Instrukcja małego testu dodana do tools/road_packs/INSTRUKCJA.md. Rzeczywisty upload potwierdza działanie poświadczeń i transportu; nie zastępuje walidacji przyszłych paczek produkcyjnych.

## Instrukcja wydawania po potwierdzonym uploadzie (2026-12-13)

- Na prośbę użytkownika ujednolicono tools/road_packs/INSTRUKCJA.md, README narzędzi i paczki-testowe/R2-INSTRUKCJA.md. Główna ścieżka to update --publish, gotowy zestaw przez publish <bundle>; ręczny upload pozostał wariantem awaryjnym. Krótka instrukcja zawiera utworzenie venv, oba requirements, lokalne .env oraz obowiązkowe załadowanie środowiska przed zwykłym publikowaniem.
- Rozróżniono udany rzeczywisty smoke test od nieprzeprowadzonej jeszcze pełnej aktualizacji Polski i niewdrożonego Workera Mapy.com. Wyjaśniono dwa katalogi regions.json, ponawianie, weryfikację, zachowanie starych wydań i stan CI. Zaktualizowano też stan analizy R2 i AGENTS.md. Wyłącznie dokumentacja; bez uploadu, pobierania danych czy budowy aplikacji w tej turze. Sprawdzono lokalne odnośniki, opcje CLI przez --help i git diff --check.

## Odłożenie automatycznej integracji Mapy.com WWW (2026-12-13)

- Użytkownik ocenił mechanizm jako zbyt rozbudowany dla małej funkcji i polecił zapisać wnioski, odłożyć temat oraz przenieść przycisk Mapy.com do innych stron z ręcznym importem. To aktualna decyzja, zastępuje wcześniejszy plan wdrażania Workera.
- WebExportActions nie wywołuje już MapyCloudExport i nie ma osobnego przycisku Mapy ani konfiguracji kodu/adresu/usuwania GPX. MAPY_WEB dodano do wspólnego WEB_TOOLS. Kliknięcie zapisuje GPX przez istniejący systemowy wybór pliku i otwiera Mapy.com w przeglądarce z informacją o ręcznym imporcie. Działający automatyczny transfer gpx.studio i natywna integracja z aplikacją Mapy bez zmian.
- Prototyp Android/Workera i jego testy zachowano jako nieaktywną ścieżkę do ewentualnego późniejszego powrotu. Worker nie został wdrożony, rzeczywistego importu HTTPS Mapy nie potwierdzono. Nie inicjowano uploadu ani operacji Cloudflare w tej turze. Automatyczna publikacja paczek R2 jest osobnym rozwiązaniem i pozostaje aktywna.
- Wnioski zapisano na początku docs/R2-AUTOMATION.md: adres Workera może być publiczną konfiguracją APK, ręczne wpisywanie nie jest wymaganiem użytkowym; kod testera musi wydać operator, co dodaje dystrybucję/odnawianie; klucze S3/sekret HMAC poza APK; Play Integrity jest tylko omówionym kandydatem dla Google Play, bez zatwierdzonego projektu i z koniecznością uwzględnienia APK poza sklepem. Nadal rozdzielać udane pobranie od importu, TTL od fizycznego usunięcia i koszty serwisu od lokalnego generowania.
- Oznaczono wstrzymanie w AGENTS.md, instrukcji prototypu oraz scenariuszach testowych. Zmiana UI bez nowych testów odtwarzających strukturę listy; sprawdzenie przez assembleDebug i lokalne odnośniki/formatowanie. Weryfikacja ekranu na telefonie pozostaje po stronie użytkownika.

- assembleDebug zakończony sukcesem; aktualne APK skopiowano do paczki-testowe/app-debug.apk.

## Ostrzeżenie przed utratą gotowego wyniku (2026-12-13)

- Użytkownik zauważył, że kliknięcie Pętla usuwa wygenerowaną trasę start–meta, i poprosił o potwierdzenie w obu kierunkach. Następnie rozszerzył wymaganie na edycję trasy i inne sytuacje kasujące wynik.
- Dodano wspólny requestRouteChange / RouteChangeDialog w korzeniu GeneratorScreen. Gotowy wynik, punkty i ustawienia pozostają do decyzji; Zachowaj trasę, Back i zamknięcie dialogu nie wykonują edycji. Kontynuuj czyści wynik i wykonuje dokładnie oczekującą zmianę. Bez wyniku edycje przebiegają od razu; po potwierdzeniu pierwszej zmiany dalsze pisanie nie pyta ponownie. Nie zmieniano kosztów ani algorytmów routingu.
- Ostrzeżenie obejmuje przełączanie trybu pętli, start/meta/via (tekst, wynik wyszukiwania, współrzędne, GPS, kliknięcie/przeciągnięcie pinezki), via i ich kolejność, Całość/Etapami, preferencje, długość/kierunek pętli, presety, reset, ponowne generowanie oraz źródło/instalację/usuwanie map. Usuwanie wszystkich map ma wzmiankę o utracie wyniku w istniejącym potwierdzeniu. Kliknięcie aktualnego trybu nie kasuje wyniku; wybór pinezki do podglądu i przejście zakładek nie wymagają potwierdzenia.
- AddressSearchField odracza cały cykl edycji/wyszukiwania, żeby anulowana edycja nie uruchamiała podpowiedzi dla odrzuconego tekstu. Po przeciągnięciu osmdroid wraca do pozycji z modelu do czasu akceptacji. Oczekująca akcja żyje w ViewModel; stare potwierdzenie nie może skasować nowszego wyniku.
- Przeszło 376 testów JVM, w tym 8 nowych scenariuszy bramki potwierdzeń, i assembleDebug. APK skopiowano do paczki-testowe/app-debug.apk. Początkowa porażka testu nowszego wyniku wynikała z równych danych fixture i polityki structuralEquality Compose; scenariusz poprawiono, aby nowszy wynik miał faktycznie inne dane. Interakcje dialogów, klawiatury i osmdroid nie były sprawdzane na telefonie. Dodano scenariusze manualne w docs/TESTING.md i zasadę dalszych edycji w AGENTS.md.

## Audyt pamięci podczas generowania tras (2026-12-13)

- [Plan optymalizacji RAM](PLAN-RAM.md) zawiera pomiary dla wersji `2bc9db0` i paczek `pl-2026-11-30-r01`. Prototypy uruchamiano wyłącznie poza kodem aplikacji na HotSpot 25, bez wymuszania GC. Wyniki robocze lokalnie w ignorowanym katalogu `.artifacts/ram-audit-20261213/`.
- Kraków–Żywiec i Kraków–Kielce zachowały identyczne współrzędne śladu i dystans w badanych wariantach. Osobna próba historii krawędzi w tablicy stanu A* zachowała kompletne roadbooki. Spadek sumy alokacji nie przełożył się na jednolity spadek maksimum.
- Propozycja pierwszego eksperymentu na telefonie to gęste indeksy w CompactLongMap z zachowaniem kolejności iteracji. Wariant historii roadbooka sprawdzić osobno. Bez zmian progów, routingu ani paczek. CSR pozostaje opcją do rozważenia po pomiarach na Androidzie.

## Zapisane trasy GPX (2026-12-13)

- W zakładce Wynik dodano „Zapisz trasę” z proponowaną nazwą do edycji. Ręczny zapis tworzy odrębny katalog UUID w noBackupFilesDir/saved_routes, bez uprawnień do pamięci współdzielonej. GPX i opis JSON są publikowane razem przez zmianę nazwy katalogu. Zapis GPX korzysta ze wspólnego eksportera, który wypisuje punkty strumieniowo i zapisuje czas UTC.
- Zakładka Zapisane pokazuje od najnowszych nazwę, dystans, lokalną datę i godzinę zapisu, rozmiar GPX oraz szkic śladu do 128 punktów. Dopiero rozwinięcie wpisu odczytuje pełny GPX i pokazuje interaktywną mapę osmdroid w trybie podglądu. Jednocześnie rozwinięta jest najwyżej jedna trasa. Można zapisać kopię GPX w wybranym folderze lub usunąć wpis po potwierdzeniu. Roadbook i stan formularza nie są archiwizowane.
- Testy JVM 382/382 i assembleDebug przeszły. Na tymczasowym emulatorze API 37 w trybie samolotowym wygenerowano Kraków–Żywiec z paczki Beskidów, zapisano, rozwinięto i zwinięto podgląd (100,6 km, 221 kB, 4428 pkt). Po zatrzymaniu i ponownym uruchomieniu aplikacji odczytano ten sam wpis i ślad. Kopia w Downloads ma identyczny SHA-256 jak prywatny GPX. Bez sieci widoczne były ślad i pinezki na siatce. Nie sprawdzano pobierania kafelków ani fizycznego telefonu.

## Planer, Trasa i przywracanie roadbooka (2026-12-13)

- Dotychczasowa zakładka Trasa nosi nazwę Planer, a Wynik nazywa się Trasa. Zaktualizowano odnośniki, ostrzeżenie i instrukcje testów. Pusta zakładka Trasa prowadzi do zapisanych tras lub planera.
- Zmiana względem poprzedniego wpisu o zapisanych trasach obejmuje zapis kompletnego roadbooka w prywatnym pliku `roadbook-v1.json` razem z GPX i opisem. Opis zawiera też preferencje, parametry pętli i tryb etapowy. Starsze wpisy pozostają dostępne jako GPX. Eksport GPX nie zawiera roadbooka.
- W zakładce Zapisane po rozwinięciu wpisu można wczytać ślad do zakładki Trasa. Aplikacja używa punktów z podglądu i odczytuje roadbook na żądanie. Po udanym odczycie `requestRouteChange` chroni bieżący wynik przed zastąpieniem. Anulowanie zachowuje także ustawienia planera. Po wczytaniu pola miejsc pokazują współrzędne punktów z GPX. Podgląd korzysta z tego samego `RoadbookPreview` co świeżo wygenerowana trasa. Odtworzenie nie uruchamia routingu.
- Testy JVM 390/390 i assembleDebug przeszły. Na JVM sprawdzono zapis i odczyt Kraków–Żywiec z paczek pl-2026-11-30-r01. Zgadzały się wszystkie 4428 punktów i 63 instrukcje, ponowny eksport GPX był identyczny bajtowo. Na tymczasowym emulatorze API 37 offline z wpisami przygotowanymi na JVM sprawdzono przejście Trasa → Zapisane → Trasa, otwarcie roadbooka, anulowanie i potwierdzenie podmiany na GPX bez roadbooka oraz powrót do planera. Bez testu na fizycznym telefonie.

## Alternatywy na żądanie (2026-12-14)

- Przyjęto przycisk „Znajdź alternatywy” po generowaniu. Pierwotna trasa A pozostaje w pamięci jako gotowy wynik. `AlternativeRequest` zapamiętuje start, bbox, wybrane pliki lub źródło online, projekcje punktów oraz plan pętli z indeksem użytego trójkąta. Drugie zadanie odbudowuje graf raz na B i C. Overpass może wymagać nowego pobrania przy braku danych w cache. Nie przechowujemy grafu w ViewModel.
- Warianty otwarte zachowują start, metę i ręczne via z dokładnością do segmentu i ułamka jego długości. Kolejne wyszukiwania A* podnoszą wyłącznie koszt już wykorzystanych odcinków. Limit trzech prób z mnożnikami 1,45 / 1,85 / 2,4. Indeks obejmuje odcinki śladów, liczy wspólne kilometry w obu kierunkach względem krótszej trasy. Warianty mogą mieć do 70% wspólnej długości z każdą wcześniejszą propozycją i do 130% długości A. Porównanie opiera się na zgodności współrzędnych końców segmentów. Zmiana podziału dróg w źródle między odczytami może obniżyć zmierzone podobieństwo.
- Pętle korzystają z korekty przelotowych punktów i kontroli powtórzeń. Dodatkowe próby obracają punkty udanego trójkąta o ±15° w granicach pierwotnego obszaru, później sprawdzają pozostałe pary punktów. Wymagamy odchylenia do 20% od celu. W pierwszej próbie tolerancja 30% dopuściła pętlę 70,5 km przy celu 100 km. Po zmianie alternatywy mają 91,4 i 86,3 km. Progi i mnożniki są wstępne.
- Wyłącznie dla świeżo obliczonej trasy przy NORMAL, poza trybem etapowym. Kontrola zasobów powtarzana przed budową grafu. Każda zaakceptowana propozycja ma własny roadbook, jeśli miała go A. Po wyborze wariantu planer, zapis, GPX, integracje i podgląd roadbooka korzystają z aktywnego wyniku. Zapisany GPX nie zawiera zestawu wariantów. Anulowanie lub błąd nie kasują A.
- Lokalna weryfikacja JVM na odbudowanym grafie z paczek przy wyłączonych szutrach i Schengen, z roadbookiem, dała poniższe wyniki. To test przebiegu, bez pomiarów wydajności telefonu.

| Trasa | A | B | C | Wspólne A/B, A/C, B/C |
| --- | --- | --- | --- | --- |
| Kraków–Żywiec | 100,6 km | 100,4 km | 120,5 km | 16,9%, 1,5%, 0,9% |
| Kraków–Kielce | 142,0 km | 149,7 km | 153,5 km | 9,6%, 5,4%, 5,4% |
| Skawina (49.9752, 19.8287), S, 100 km | 101,1 km | 91,4 km | 86,3 km | 36,1%, 37,4%, 21,0% |

- Przeszło 398 testów JVM, 4 testy produkcyjne na wydaniu `pl-2026-11-30-r01` i assembleDebug. APK skopiowano do `paczki-testowe/app-debug.apk`. Na tymczasowym emulatorze API 37 w trybie samolotowym z paczką Beskidów potwierdzono porównanie A/B/C, wybór B i zapis GPX z roadbookiem. Po restarcie odczytano B (100,4 km, 118 instrukcji). Wykryto i poprawiono błędne zgłaszanie przerwania odczytu paczki jako awarii po kliknięciu Anuluj. Powtórka potwierdziła poprawny komunikat i zachowanie A (100,6 km, 63 instrukcje). Brak testu na fizycznym telefonie i z publicznym Overpass.

## Alternatywy etapowe i podział automatyczny (2026-12-14)

- Wdrożono wyszukiwanie B i C również w trybie Etapami. Bez via Planer dobiera miejsca podziału, z ręcznymi via dodatkowy podział jest opcją. Po wybraniu etapów w dialogu zasobów Planer włącza automat i zachowuje dotychczasowe via. Zapisany ślad pamięta ustawienie automatu.
- Limit pięciu via dotyczy punktów użytkownika. Wstępny cel automatu to 90 km w linii prostej przy 512 MiB i około 64 km przy 256 MiB. Przy co najmniej 20 km i braku via powstają minimum dwa etapy. Po odczycie poziom WARNING lub REQUIRE_STAGES powoduje próbę dodatkowego podziału bieżącego odcinka przed budową grafu. Granice tej heurystyki to 20 km i maksymalnie 24 etapy. Progi RouteResourcePolicy pozostają bez zmian. Czas całkowity obejmuje również odrzucone próby odczytu, liczniki danych dotyczą ukończonych etapów.
- Przelotowe łączenie jest środkiem skierowanego segmentu dostępnego w grafie. Pomijamy je w numeracji via, punktach GPX i kratkach roadbooka. Ślad zachowuje geometrię. Dobór map uwzględnia obszary etapów i ewentualny rzeczywisty brak pokrycia, bez automatycznego pobrania.
- Dla B i C przyjęto te same łączenia co w A i jeden ponowny odczyt na etap. Etapy mogą mieć wspólne przebiegi. Porównanie całych śladów nadal wymaga maksymalnie 70% pokrycia i długości do 130% A. Błąd, anulowanie, brak pełnego roadbooka lub ostrzeżenie przy odtwarzaniu etapu nie zastępują A częściowymi wariantami. Szczegóły w [opisie alternatyw](ALTERNATIVES.md).
- Testy ujawniły zawracanie na sąsiednim węźle pomimo prawidłowego kierunku na samym łączeniu. Przy automatycznym podziale wykluczono przejazd tym samym segmentem wstecz przed i po łączeniu. Ręczne via zachowują możliwość zawrócenia.
- Dla wariantu przez Radom wąski obszar wzdłuż południka nie pozwalał znaleźć połączenia. Poszerzenie krótszej osi obszaru przy automatycznym łączeniu rozwiązało problem. Przy 512 MiB na drodze do Warszawy trzy bliskie kandydatury były nieosiągalne. Automat sprawdza do czterech lokalizacji na tym samym grafie, preferując kolejne miejsca odległe o co najmniej 750 m od poprzednich.

Wyniki testu na JVM z limitem 512 MiB, lokalne paczki `pl-2026-11-30-r01`, bez szutru, w granicach Polski, z roadbookami. Liczby w nawiasach oznaczają liczbę instrukcji. Odczyt i routing działają na komputerze. To nie jest pomiar sterty Androida.

| Przebieg | Etapy | A | B | C |
| --- | ---: | ---: | ---: | ---: |
| Kraków–Kielce–Radom, ręczne Kielce | 2 | 232,8 km (171) | 250,6 km (200) | 248,2 km (209) |
| Kraków–Warszawa, automatycznie | 3 | 347,5 km (256) | 392,8 km (318) | 356,5 km (321) |
| Kraków–Radom–Warszawa, ręczny Radom i automatyczny podział | 4 | 352,7 km (283) | 405,5 km (351) | 372,3 km (338) |

Weryfikacja offline obejmowała 408 pomyślnych testów jednostkowych JVM, 5 testów produkcyjnych przy limicie 256 MiB oraz dodatkową powtórkę scenariuszy etapowych z limitem 512 MiB. Przy 256 MiB obie trasy do Warszawy wymagały po pięć etapów i również miały trzy warianty. Zbudowano APK i porównano kopię w `paczki-testowe/app-debug.apk`. Pozostają testy na telefonie, w tym czas, RAM, UI i publiczne Overpass.

## Eksport do Beeline (2026-12-14)

- Wdrożono skrót do pakietu `co.beeline` w zakładce Trasa. Przekazuje GPX aktywnego wariantu przez FileProvider. Wspólne przygotowanie pliku do otwarcia w aplikacji lub udostępnienia odbywa się poza wątkiem UI.
- Preferowany tryb to Turn-by-turn. Użytkownik wybiera go w Beeline. W dokumentacji importu nie znaleziono parametru wymuszającego tryb. UI przypomina o limicie pliku 4 MB i ostrzega od 1500 km. [Szczegóły integracji](INTEGRATION_NOTES.md#beeline-i-wskazówki-skrętu).
- Przeszło 409 testów JVM i assembleDebug. Sprawdzono deklarację pakietu w gotowym APK. Użytkownik potwierdził poprawny import GPX do Beeline. Nie weryfikowano osobno zgodności przebiegu po dopasowaniu do dróg w trybie Turn-by-turn.
