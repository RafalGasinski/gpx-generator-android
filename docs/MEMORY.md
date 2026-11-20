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
