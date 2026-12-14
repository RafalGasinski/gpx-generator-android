# Przewodnik pracy nad GPX Generator Android

Instrukcje dotyczą całego repozytorium. Dokument opisuje stan i ustalenia na
2026-12-14. Aktualizuj go przy zmianie architektury lub trwałych decyzji. Szczegółową
historię, pomiary i dalsze plany zapisuj w `docs/MEMORY.md`.

## Cel aplikacji i priorytety

Aplikacja Android dla motocyklistów wyznacza trasy po drogach bocznych, z pominięciem
autostrad i dróg ekspresowych. Eksportuje GPX, umożliwia przekazanie go do nawigacji
lub edytorów oraz opcjonalnie tworzy prosty roadbook z podglądem kratek.

MVP działa. Priorytetem jest poprawność tras, stabilność na słabszych telefonach,
małe zużycie RAM i transferu oraz czytelne UI. Pracuj małymi, weryfikowalnymi etapami.
Nie łącz poprawki błędu z szeroką przebudową niezwiązanego kodu.

- Routing ma działać na telefonie, również offline, z kontrolą nad przebiegiem obliczeń.
  Routing serwerowy został odrzucony. GraphHopper był inspiracją do analizy,
  nie jest używanym silnikiem ani uzgodnioną migracją.
- Nie zmieniaj kosztów, heurystyki A* ani preferencji trasowania przy okazji zmian
  UI, odczytu danych czy optymalizacji kolekcji. Zmiany routingu wymagają zakresu
  wynikającego z zadania i testów zachowania.
- Nie dodawaj rosyjskich serwerów ani usług. VK Maps / maps.mail.ru zostało odrzucone.
- Nie przywracaj importu ani pobierania map OsmAnd OBF/OSF. Używamy własnych paczek
  OSM i Overpass. Otwieranie gotowego GPX w OsmAnd pozostaje osobną integracją.
- Komunikacja i teksty UI są po polsku; commit messages po angielsku.

## Mapa kodu i przepływ danych

Kod aplikacji: `app/src/main/java/pl/example/gpxgenerator/`.

| Obszar | Odpowiedzialność |
| --- | --- |
| `MainActivity.kt`, `ui/` | Jetpack Compose, zakładki, mapa osmdroid, formularz, wynik i roadbook |
| `GeneratorViewModel.kt` | Stan formularza i zadań, aktywny wariant trasy, anulowanie, źródło dróg i dialogi zasobów |
| `SavedRoutesViewModel.kt`, `gpx/SavedRouteStore.kt` | Zapis, podgląd, odczyt i usuwanie śladów oraz roadbooków |
| `network/` | Overpass, strumieniowy parser, podział pobierania na fragmenty, cache i diagnostyka |
| `offline/packs/` | Katalog R2, pobieranie, walidacja, instalacja, wybór i odczyt `.gpxroads` |
| `model/OsmRoadGraph.kt` | Budowa grafu, filtry dostępu, kierunków, klas dróg i nawierzchni |
| `generator/` | Orkiestracja, dopasowanie punktów, A*, via, pętle, etapy i alternatywy |
| `memory/` | Budżet alokacji i empiryczna polityka ostrzegania oraz wymuszania etapów |
| `borders/` | Lokalna geometria państw i ograniczanie segmentów do dozwolonego obszaru |
| `location/` | Lokalny indeks miejscowości, geokoder Androida, podpowiedzi i bieżąca lokalizacja |
| `gpx/`, `routing/` | Eksport GPX, FileProvider, integracje z aplikacjami i przeglądarką |
| `roadbook/` | Instrukcje, istotność skrzyżowań, ronda i wjazdy na drogi nieutwardzone |
| `tools/road_packs/` | Budowa i walidacja paczek na komputerze; `tools/places/` buduje indeks miejsc |

Przepływ: punkty i preferencje → polityka granic i obszar → dane z paczek lub
Overpass/cache → scalenie i filtrowanie → ocena zasobów → graf → dopasowanie
punktów i A* → opcjonalny roadbook → podgląd trasy A. Osobne wyszukiwanie
może dodać B i C. Każdy eksport zawiera jeden aktywny ślad GPX.

Nie przedstawiaj obecnego kodu jako pełnej architektury warstwowej: część UI
i orkiestracji nadal jest w `MainActivity.kt`. Przy rozbudowie wydzielaj spójne
odpowiedzialności do istniejących obszarów, bez refaktoryzacji całego projektu.

## Niezmienniki trasowania

- Ślad ma przebiegać po dozwolonych, połączonych segmentach grafu. Braku połączenia
  nie naprawiamy prostym łącznikiem ani cichym przeskokiem do innej drogi.
- Start, meta i maksymalnie pięć via są dopasowywane do segmentów. Zachowuj
  diagnostykę odległości dopasowania i jawny błąd, gdy trasy nie da się wyznaczyć.
- `motorway`, `motorway_link`, `trunk`, `trunk_link` są wykluczane w grafie,
  niezależnie od filtrów zapytania. Włączenie szutru nie znosi ograniczeń dostępu.
- Dostęp motocykla rozstrzygamy według `motorcycle > motor_vehicle > vehicle > access`.
  Zachowuj kierunki dróg, w tym `oneway=-1` i domyślny kierunek rond.
  Nie zakładaj kompletnej obsługi ograniczeń skrętu, barier czy `*:conditional`;
  ich stan sprawdź w kodzie i testach przed rozszerzeniem reguł.
- Automatyczne punkty pętli powinny być przelotowe, bez zbędnego zawracania.
  Ręcznie wybrane via mają inną semantykę: użytkownik chce odwiedzić ten punkt.
- „Znajdź alternatywy” uruchamia osobne zadanie po wyznaczeniu trasy.
  Zachowuj tylko parametry zapytania i projekcje punktów w `AlternativeRequest`.
  Nie przechowuj grafu w wyniku. Na odbudowanym grafie licz B/C kolejno,
  z dodatkowym kosztem wspólnych odcinków wyłącznie w wyszukiwaniu alternatyw.
  Nie zmieniaj wag trasy A. Dla pętli dobieraj inne punkty pomocnicze.
  Zachowaj A przy błędzie i anulowaniu. Warianty wymagają świeżego wyniku
  i poziomu NORMAL na każdym etapie, również przy ponownym odczycie.
  W trybie etapowym odbuduj graf raz na etap dla B i C. Podobieństwo
  i długość porównuj na całych śladach, także przy wspólnym etapie.
  Jeśli A ma roadbook, każdy zaakceptowany wariant musi mieć własny kompletny
  roadbook. Zapis, eksport i podgląd dotyczą aktywnego wariantu.
- Tryb etapowy tworzy osobny obszar i graf dla każdego etapu. Przekazuje dokładną
  projekcję końca na segment (`RoadAnchor`), a nie jedynie przybliżone współrzędne.
  Wynikiem jest jeden połączony GPX; błąd etapu nie daje pozornie kompletnej trasy.
  Przebieg może różnić się od wyniku na jednym wspólnym grafie.
  Ręczne via są obowiązkowe. Bez via podział jest automatyczny, z via
  dodatkowy podział jest opcjonalny. Pomocnicze łączenia są przelotowe
  i stałe między wariantami. Nie wliczaj ich do pięciu via ani nie dodawaj
  jako punktów GPX lub instrukcji Via. Przy dużej liczbie węzłów lub dróg
  automat może podzielić bieżący odcinek jeszcze przed budową grafu.
- Eksportuj właściwy ślad; nie dodawaj alternatywnej prostej start–meta, która
  bywała błędnie wyświetlana przez integracje.
- Roadbook jest opcjonalny. Metadane skrzyżowań i historia przejazdu krawędzi
  nie powinny obciążać zwykłego generowania GPX. Zachowuj obsługę rond,
  filtrowanie mało istotnych kratek i informacje o wjeździe na szuter.

## Dane, paczki i granice

- Dane drogowe offline, podkład mapy i wyszukiwanie to odrębne rzeczy. Paczki
  pozwalają wyznaczać trasę offline; podkład i geokoder nadal mogą wymagać internetu.
- Czytaj tylko potrzebne kafelki, parsuj strumieniowo i ograniczaj współistnienie
  surowych danych, scalonych kolekcji i gotowego grafu. Nie buduj całego drzewa JSON.
- Nie zawężaj samowolnie obszaru routingu do wąskiego korytarza: boczne drogi
  mogą wychodzić daleko poza prostą między punktami. Bbox ekstraktu nie dowodzi
  pokrycia jego całego wnętrza; zachowuj sprawdzanie rzeczywistego pokrycia.
- Oba źródła dróg podlegają tej samej polityce granic. Schengen jest domyślnie
  wyłączone: pozostajemy w kraju startu. Po włączeniu aktualny zakres obejmuje
  PL, DE, CZ, SK i LT, nie całe Schengen. Sprawdzaj całe segmenty, nie tylko końce.
- UI pobierania używa 16 województw, które współdzielą fizyczne pliki. Regiony
  mają marginesy; pojedynczy plik z sąsiedniego województwa nie oznacza pobrania
  całego tego regionu. Lista kompletnych regionów nie jest historią kliknięć.
- Katalog `catalog/regions.json` wskazuje niezmienne pliki
  `releases/<wydanie>/*.gpxroads`. Konwencja: `pl-YYYY-MM-DD-rNN`, data snapshotu
  OSM, a nie dzień publikacji. Nie nadpisuj opublikowanych plików pod tym samym ID.
- Sprawdzanie aktualizacji odbywa się przy wejściu w Mapy → Offline lub ręcznie,
  przez katalog, wydanie i SHA. Nie wymaga listowania bucketa R2.
- Zachowuj walidację rozmiarów, SHA, manifestów, źródeł i zgodności formatów.
  Aktualizacje instaluj przez `RoadPackStore.replaceAll`: pełne przygotowanie,
  potem wymiana aktywnego zestawu, z odzyskiwaniem po przerwaniu. Błąd pobierania
  nie może niszczyć dotychczasowego zestawu. Uwzględniaj miejsce na dysku.
- Generowanie offline nie pobiera brakujących paczek automatycznie. Dobór danych
  do trasy to jawna akcja użytkownika. Nie uruchamiaj wielogigabajtowych pobrań
  ani przebudowy Polski jako ubocznego kroku zwykłej poprawki.
- Publiczne Overpass ma zmienną dostępność. Rozdzielaj oczekiwanie na nagłówki,
  odczyt, parsowanie i cache; nie lecz timeoutów wyłącznie dodawaniem mirrorów
  lub wydłużaniem limitów. `overpass.ch` jest opcjonalne, bez klucza pomijane;
  kluczy nie zapisujemy w repo ani dokumentacji.
- Zachowuj atrybucję OpenStreetMap i metadane pochodzenia/licencji ODbL.

## Pamięć i wnioski z testów

- `android:largeHeap=true` jest świadomą decyzją po testach Nokii 7.1. Limit
  bierze się z `Runtime.maxMemory()`, nie z fizycznej pamięci telefonu.
- Progi `RouteResourcePolicy` bazują na liczbach scalonych węzłów i dróg przed
  budową grafu. Dla 512 MiB ostrzeżenie zaczyna się przy 1,5 mln węzłów lub
  160 tys. dróg. Powyżej referencji 1 924 347 węzłów lub 212 770 dróg wymagane
  są etapy. Progi skalują się z rzeczywistą stertą; źródłem prawdy jest kod.
- W przedziale ostrzegawczym można potwierdzić kosztowną trasę GPX, ale roadbook
  jest blokowany. Jeśli wyłączono go w którymkolwiek etapie, wynik nie może
  zawierać niekompletnego roadbooka. Reguły obowiązują dla paczek i Overpass.
- To kalibracja empiryczna, nie gwarancja uniknięcia OOM. Kontrola przed grafem
  nie chroni całego wcześniejszego odczytu. Nie wracaj do odrzuconego, zbyt
  rygorystycznego odcinania na podstawie chwilowo zajętej sterty przed naturalnym GC.
- Nie wyznaczaj progu wyłącznie z kilometrów ani sum liczników manifestów:
  gęstość sieci, duplikaty i skoki pojemności kolekcji zmieniają koszt pamięci.
- Porównuj wielokrotne pomiary tej samej trasy, paczek, ustawień i przydziału
  sterty. Zapisuj pamięć przed/po/maksimum, liczniki danych i czasy faz.
  Pomiary JVM na komputerze nie są pomiarami Androida. Różnice pojedynczych prób
  nie dowodzą optymalizacji; wcześniejszy eksperyment grafu wycofano po regresji.
- Nie wymuszaj `System.gc()` jako sposobu naprawy. Zwolnij referencje do dużych
  struktur po zakończeniu etapu i zachowuj anulowanie długich operacji.

## UI i integracje — pułapki

- Edycje usuwające gotowy wynik kieruj przez `GeneratorViewModel.requestRouteChange`,
  zanim zmienisz punkty lub ustawienia. Dialog w korzeniu ekranu pozwala zachować
  wynik i anulować całą edycję; bez wyniku nie pytamy. Sam wybór aktywnego trybu,
  podglądu pinezki lub zakładki nie powinien kasować trasy. `invalidateRoute`
  pozostaje wewnętrznym mechanizmem czyszczenia, nie zamiennikiem potwierdzenia UI.
- Stan generowania musi przetrwać obrót i zmianę zakładki; zadanie należy do
  ViewModel, nie do życia pojedynczego composable. Przetwarzanie i pliki poza UI thread.
- Wyszukiwania start/meta/via muszą mieć niezależne wyniki i anulowanie.
  Via identyfikuj stabilnym ID. Opóźniona odpowiedź nie może nadpisać nowego wyboru.
- Mapa powinna umożliwiać powrót do wybranego punktu, a po generowaniu objąć
  całą trasę. Sprawdzaj też klawiaturę przy przełączaniu zakładek; występował
  czarny obszar wielkości klawiatury na wszystkich zakładkach.
- Zakładka Zapisane korzysta z `SavedRoutesViewModel` i `gpx/SavedRouteStore`.
  Planer służy do wyznaczania, Trasa pokazuje bieżący wynik. Ręczny zapis
  w `noBackupFilesDir/saved_routes` obejmuje GPX, mały opis z miniaturą
  i opcjonalnie kompletny `roadbook-v1.json`. Starszy GPX bez roadbooka pozostaje
  dostępny. Lista odczytuje tylko opisy, rozwinięcie wczytuje ślad do mapy.
  Wczytanie do zakładki Trasa wymaga odczytu wszystkich zapisanych danych przed
  `requestRouteChange`. Podmiana następuje po potwierdzeniu, bez przebudowy grafu.
  Używaj wspólnego RoadbookPreview. Nie pokazuj fikcyjnej diagnostyki routingu.
- Otwarcie aplikacji nawigacyjnej z GPX i import w serwisie WWW to różne integracje.
  Samo otwarcie strony lub pobranie pliku nie dowodzi importu. W szczególności
  Mapy.com WWW jest na wspólnej liście ręcznego importu: zapis GPX i otwarcie strony.
  Automatyczny transfer przez Worker/R2 odłożono 2026-12-13 ze względu na koszt
  konfiguracji, autoryzacji i utrzymania względem małej funkcji. Prototyp pozostaje
  w repo, ale nie jest wywoływany z UI; brak formularza kodu i adresu Workera.
  Nie przywracaj tej ścieżki bez nowej decyzji użytkownika. gpx.studio zachowuje
  działający lokalny transfer, a integracja z aplikacją Mapy pozostaje osobna.
  Działanie aplikacji Mapy nie potwierdza importu w serwisie WWW.
  Nie wysyłaj GPX do zewnętrznego hostingu w tle bez uzgodnionego przepływu.

## Weryfikacja zmian

Android: Kotlin, Compose/Material 3, minSdk 26, compile/targetSdk 35.
Kompilacja kodu celuje w Java 17; daemon Gradle ma osobną konfigurację JVM
w `gradle/gradle-daemon-jvm.properties`. Nie zmieniaj jej przypadkowo.

Uruchamiaj z katalogu głównego, domyślnie z jednym workerem:

```sh
./gradlew :app:testDebugUnitTest --offline --max-workers=1
./gradlew :app:assembleDebug --offline --max-workers=1
```

Testy rdzenia są izolowane: małe grafy, syntetyczne pliki i odpowiedzi HTTP,
bez publicznych usług, emulatora i telefonu. Dla błędu rdzenia dodaj test
odtwarzający problem; nie utrwalaj błędu jako oczekiwanego wyniku ani nie dodawaj
wyłączonych testów obiecanych funkcji. Dla zmiany wyłącznie dokumentacji wystarczy
kontrola treści, ścieżek i `git diff --check`.

Po zmianie grafu, odczytu lub formatu paczek użyj także lokalnych testów
produkcyjnych, jeśli odpowiednie dane są dostępne; brak danych zgłoś jako ograniczenie:

```sh
./gradlew :app:checkProductionRoadRouting --offline --max-workers=1
.venv-road-packs/bin/python -m unittest discover -s tools/road_packs -p 'test_*.py'
```

Drugie polecenie dotyczy zmian narzędzi Pythona i wymaga ich zależności.
Opcjonalne profile (`profileRoadMemory`, `profileRoadPackRead`) nie należą do
zwykłego zestawu. Nie uruchamiaj ich ani emulatora rutynowo przy drobnych zmianach.
Raportuj osobno testy JVM, build i faktyczne sprawdzenie na urządzeniu.

## Wydawanie, artefakty i utrzymanie wiedzy

- `tools/road_packs/release_local.py update --check-only` sprawdza metadane
  najnowszego wspólnego snapshotu. `update` pobiera źródła, buduje i waliduje.
  `build` służy do odtworzenia konkretnego zestawu, `verify` do gotowego wydania.
- Publikacja R2: najpierw wszystkie pliki `releases/<id>/`, katalog na końcu.
  Dostępne są `release_local.py publish <bundle>` i `update --publish`;
  `publish --dry-run` waliduje bez kontaktu z R2. Poświadczenia są tylko lokalne/CI.
  Automatyczny upload potwierdzono 2026-12-13 na małym wydaniu syntetycznym R2;
  pełnego nowego wydania Polski nie publikowano w ramach tej próby. `release_local.py`
  nie wczytuje `.env` samodzielnie; robi to tylko osobny `smoke_r2.py`.
  Katalog musi być odświeżany; pliki wydań są niezmienne. Obecny workflow
  `.github/workflows/road-pack-tools.yml` jest ręczną walidacją narzędzi,
  nie harmonogramem budowy ani automatycznym uploadem.
- Duże PBF-y, paczki, uploady i APK są ignorowanymi artefaktami, nie kodem.
  Nie dodawaj ich do Git; wyjątek stanowią małe syntetyczne fixture'y testowe.
  Nie usuwaj istniejących pobrań ani wydań bez zadania wymagającego takiego porządku.
- Wynik APK: `app/build/outputs/apk/debug/app-debug.apk`. Przy przekazywaniu wersji
  do manualnych testów dotychczas używamy kopii `paczki-testowe/app-debug.apk`.
- Uszanuj zastane niezacommitowane zmiany. Nie commituj, nie publikuj ani nie
  wysyłaj plików na R2 bez polecenia użytkownika. Nie zapisuj sekretów z lokalnej konfiguracji.
- `AGENTS.md` zawiera aktualne zasady, `docs/MEMORY.md` historię i plany.
  Historyczne wpisy bywają zastąpione późniejszymi decyzjami: weryfikuj je w kodzie
  i nowszych notatkach. Oznaczaj, co wdrożono, co potwierdził użytkownik, a co jest
  tylko hipotezą lub planem. Nie kopiuj pełnego dziennika do tego pliku.

Dokumentacja szczegółowa:

- [Pamięć projektu](docs/MEMORY.md) i [testy oraz scenariusze manualne](docs/TESTING.md).
- [Alternatywne trasy i pętle](docs/ALTERNATIVES.md).
- [Granice i Schengen](docs/BORDERS.md), [notatki integracji](docs/INTEGRATION_NOTES.md).
- [Narzędzia paczek](tools/road_packs/README.md), [krótka instrukcja wydawania](tools/road_packs/INSTRUKCJA.md).
- [Publikacja na R2](paczki-testowe/R2-INSTRUKCJA.md) i [indeks miejscowości](tools/places/README.md).
- [Plan automatycznej publikacji i tymczasowego hostingu GPX](docs/R2-AUTOMATION.md).
- [Testowy Worker GPX i konfiguracja połączenia Android](tools/gpx_transfer/README.md).
