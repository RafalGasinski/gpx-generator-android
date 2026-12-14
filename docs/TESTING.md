# Testy aplikacji i rdzenia

## Bieżąca weryfikacja

Polecenia wykonaj z głównego katalogu repozytorium po przygotowaniu zależności.

```sh
./gradlew :app:testDebugUnitTest --offline --max-workers=1
./gradlew :app:assembleDebug --offline --max-workers=1
```

Dodatkowy test na lokalnym wydaniu Polski wymaga katalogu
`paczki-testowe/r2-production-upload/` z podkatalogami `catalog/` i `releases/`.
Inny zestaw można wskazać przez `-ProadPackCheckRoot=/ścieżka/do/wydania`.

```sh
./gradlew :app:checkProductionRoadRouting --offline --max-workers=1
```

Raporty XML są w `app/build/test-results/<nazwa zadania>/`.
Bieżące scenariusze na telefonie obejmują [alternatywy](#alternatywy-po-wyznaczeniu-trasy),
[zapisane trasy](#zakładka-zapisane), [przywracanie roadbooka](#wczytanie-trasy-i-roadbooka),
[tryb etapowy](#wyznaczanie-etapami-przez-via), [aktualizacje map](#aktualizacja-wydania-paczek-r2)
i [integracje WWW](#eksport-do-edytorów-www).

Dokument zawiera także zapis wcześniejszych etapów prac. Podane przy nich
liczby testów, wersje paczek i czasy dotyczą ówczesnego kodu. Wyniki ostatnich
prób znajdziesz w [historii projektu](MEMORY.md#alternatywy-na-żądanie-2026-12-14).

## Potwierdzenie edycji gotowej trasy — 2026-12-13

- Po wygenerowaniu trasy przełącz Start → Meta / Pętla w obu kierunkach:
  wynik i formularz pozostają do potwierdzenia. Zachowaj trasę / Back / zamknięcie
  dialogu anuluje zmianę; Kontynuuj usuwa podgląd i stosuje wybraną zmianę.
- Tak samo sprawdź edycję start/meta/via, współrzędnych, kliknięcie i przeciągnięcie
  pinezki, dodanie/usunięcie/kolejność via, Całość/Etapami, szuter, Schengen,
  roadbook, długość/kierunek pętli, preset, reset i ponowne generowanie.
  Po anulowaniu przeciągnięcia pinezka musi wrócić do poprzedniego miejsca.
- Potwierdzenie jest wymagane też przy zmianie źródła i instalacji/usunięciu map,
  jeśli ta operacja usuwa wynik. Usuń wszystkie mapy ma informację o wyniku
  w swoim istniejącym potwierdzeniu, bez drugiego dialogu.
- Bez wyniku edycja przebiega bez pytań. Po pierwszym potwierdzeniu dalsze
  wpisywanie nie otwiera kolejnych ostrzeżeń. Wybranie już aktywnego trybu,
  podgląd pinezki, zmiana zakładki i rozwijanie szczegółów zachowują wynik.
- Testy GeneratorViewModelTest obejmują oba kierunki trybu, anulowanie bez mutacji,
  jednokrotne wykonanie zmiany, dalszą edycję bez wyniku, brak ostrzeżenia przy
  samym podglądzie, blokadę podczas obliczeń, odrzucenie starego potwierdzenia
  po zmianie wyniku oraz odtworzenie ekranu z zachowanym ViewModel.
  Interakcje Compose i pinezek wymagają weryfikacji na urządzeniu.

## R2 publikacja i tymczasowy GPX — 2026-12-11

Aktualizacja 2026-12-13: automatyczny transfer Mapy.com odłożono. Prototyp i jego
testy pozostają, ale nie są podłączone do aktywnego UI. Aktualny scenariusz Mapy.com:
Trasa → Ręczny import pliku → Mapy.com → zapis GPX → otwarcie przeglądarki
i ręczny import. Osobny przycisk transferu, kod testera i adres Workera nie są widoczne.
Publikator paczek R2 pozostaje aktywny i przetestowany rzeczywistym małym uploadem.

- `python3 -m unittest discover -s tools/road_packs -p test_publish_r2.py`:
  11 izolowanych testów, bez R2 i kluczy. Sprawdzają kolejność publikacji,
  wznowienie, kontrolę lokalnych/zdalnych bajtów, konflikty katalogu i dry-run.
- `node --test tools/gpx_transfer/test/worker.test.mjs`: 7 testów pamięciowego
  R2 i API, w tym zgodność tokenu wydanego przez skrypt Python z Workerem,
  wygaśnięcie bez crona, właściciel DELETE, powtórne GET/HEAD i limity uploadu.
- `RemoteGpxTransferTest` w zwykłym zestawie JVM: interceptor zamiast sieci,
  walidacja HTTPS i docelowego hosta, błędy HTTP, rozmiary, usuwanie i anulowanie.
- `release_local.py publish --dry-run paczki-testowe/r2-production-upload`
  sprawdza istniejące paczki oraz routing przez Gradle, ale nie uruchamia klienta S3
  ani nie ładuje poświadczeń. Kontrola 209 plików przeszła.
- Wymagana weryfikacja po wdrożeniu: rzeczywisty upload do testowego R2,
  publikacja katalogu na końcu, import Mapy.com w zalogowanej przeglądarce,
  odczyt po logowaniu, niedostępność linku po 10 min i fizyczne sprzątanie cronem.
  Tych działań nie wykonano lokalnymi testami. Konfiguracja w
  [instrukcji Workera](../tools/gpx_transfer/README.md).

## Zakres zwykłych testów JVM

Zadanie `testDebugUnitTest` używa małych grafów OSM, lokalnych plików,
syntetycznych odpowiedzi i testowego serwera na adresie zwrotnym. Nie wymaga
publicznych usług, telefonu, emulatora ani produkcyjnych danych OSM.
Przygotowanie zależności Gradle może wymagać internetu.

Początkowy zestaw obejmuje budowę grafu i A*: połączenia między drogami,
kierunkowość, zachowanie geometrii, rozłączne fragmenty, brakujące węzły,
wykluczenie drogi pieszej, wybór według kosztu i przypadki brzegowe.
Drugi etap dodaje testy dopasowania pinezek do odcinków dróg: brak prostych
łączników poza drogą, limit 200 m, częściowe przejazdy w obu kierunkach,
meta na końcu jednokierunkowej ulicy, przejazd zgodnym z kierunkiem objazdem,
zachowanie zakrętów, odrzucenie rozłącznych dróg oraz brak modyfikacji grafu.
Pierwsze osiem nowych testów uruchomiono przed poprawką na wydzielonej starej
logice; wszystkie osiem odtworzyło błędy. Dotychczasowe dziewięć testów przeszło.

GPX oraz punkty start/meta przekazywane do aplikacji nawigacyjnych korzystają
z dopasowanych punktów na drogach. Po wyznaczeniu pinezki pokazują dopasowanie,
a diagnostyka podaje odległość od pierwotnego wyboru. Standardowy limit to
200 m (`RoadRoutePlanner.MAX_SNAP_DISTANCE_KM`). W razie problemu z połączeniem
tryb adaptacyjny może poszukać przejezdnej sieci w promieniu do 1 km.
Nie dodajemy dojazdu po prostej od pierwotnej pinezki.

Testy nie obejmują jeszcze rzeczywistych integracji ani pełnych reguł
dostępności OSM. Parser został objęty testami kierunkowości
w czwartym etapie i ograniczeń dostępu w piątym etapie. Nadal nieobsługiwane są
ograniczenia skrętu, bariery na węzłach oraz warunki czasowe i kierunkowe dostępu.

Trzeci etap dodaje dziewięć testów reguł nawierzchni i wykluczania klas dróg,
w tym macierze klas i nawierzchni oraz wybór asfaltowego objazdu zamiast szutru.
Przed poprawką pięć nowych testów zakończyło się błędem; wcześniejsze 22 przeszły.

- `allowGravel=false` wyklucza znane wartości: `unpaved`, `gravel`, `fine_gravel`,
  `compacted`, `dirt`, `earth`, `ground`, `grass`, `sand`, `mud`, `pebblestone`,
  `woodchips`, niezależnie od klasy drogi.
- `allowGravel=true` dopuszcza te nawierzchnie na dopuszczalnych klasach dróg;
  koszt wynosi 1,5 razy koszt tej samej klasy z nawierzchnią utwardzoną lub nieznaną.
- Brakujące i nierozpoznane nawierzchnie pozostają dopuszczone. Dotyczy to też
  `track`; nie gwarantuje to asfaltu. Utwardzony `track` nie wymaga włączenia szutru.
- `motorway`, `motorway_link`, `trunk`, `trunk_link` są zawsze wykluczone przez
  builder grafu, niezależnie od filtrów sieciowych i `avoidHighways`.
- Wykluczenia dróg pieszych i rowerowych pozostają aktywne także po włączeniu szutru.

Lista nawierzchni jest jawną polityką tego etapu, nie pełnym słownikiem OSM.
Nie zmieniono parsera, formatu cache, endpointów ani kierunkowości.

Czwarty etap dodaje 13 testów parsera, grafu, dopasowania pinezek i zapisu cache.
Pierwsze osiem testów uruchomiono na dotychczasowych regułach po wydzieleniu
parsera i kodera cache; pięć odtworzyło błędy, a wcześniejsze 31 przeszło.
Po poprawce cały zestaw obejmuje 44 przechodzące testy JVM.

- Kierunek jest zapisywany jako `BOTH`, `FORWARD` lub `REVERSE` względem
  oryginalnej kolejności węzłów OSM. Nie odwracamy geometrii źródłowej.
- `oneway=-1` tworzy wyłącznie krawędzie przeciwne do kolejności węzłów.
- `junction=roundabout` bez `oneway` oznacza kierunek zgodny z kolejnością
  węzłów. Jawne `oneway` ma pierwszeństwo; kolejność tagów JSON nie ma znaczenia.
- Obsługiwane są też aliasy `yes/1/true` i `no/0/false`. Samo
  `junction=circular` nie narzuca kierunkowości.
- `oneway=reversible`, `alternating` i nierozpoznane jawne wartości są pomijane;
  nie interpretujemy ich jako pozwolenia na przejazd w obu kierunkach.
- W tym etapie wprowadzono wersję 2 cache i pole `direction` (obecna wersja to 3).
  Wpisy starego formatu, nieznanej
  wersji lub bez poprawnego kierunku są odrzucane. Manager usuwa odrzucone pliki;
  dane zostaną ponownie pobrane na żądanie. Stary format utracił informację
  potrzebną do odtworzenia rond i `oneway=-1`, więc nie można go bezpiecznie migrować.
- Parser i koder cache używają strumieniowych klas Gson, aby te same ścieżki kodu
  można było testować na JVM bez Androida. Nie tworzymy drzewa całej odpowiedzi JSON.

Reguły źródłowe: [oneway](https://wiki.openstreetmap.org/wiki/Key:oneway),
[roundabout](https://wiki.openstreetmap.org/wiki/Tag:junction%3Droundabout).
Poza zakresem czwartego etapu były kierunkowe wyjątki dla rodzajów pojazdów,
warunki czasowe, zakazy dostępu i zakazy skrętu. Nie zmieniono zapytań ani
kolejności endpointów.

Piąty etap dodaje 16 testów dostępu na drogach: pełną hierarchię, wyjątki dla
motocykli, wybór objazdu, wykluczenie drogi z dopasowania pinezek i zapis cache.
Z pierwszych 12 testów 10 odtworzyło błędy przed poprawką; wcześniejsze 44 przeszły.

- Pierwszeństwo: `motorcycle` > `motor_vehicle` > `vehicle` > `access`.
  Obowiązuje najbardziej szczegółowy obecny tag, niezależnie od kolejności JSON.
- Brak tagów oraz `yes`, `permissive`, `designated`, `official` (starsza wartość)
  i `discouraged` dopuszczają przejazd. `discouraged` nie jest zakazem;
  osobnej kary preferencji nie dodano w tym etapie.
- Pozostałe jawne wartości wykluczają drogę z rekreacyjnej trasy, w tym `no`,
  `private`, `permit`, `destination`, `customers`, `delivery`, `agricultural`,
  `forestry` oraz wartości nierozpoznane. Nie zakładamy szczególnych uprawnień.
  Końcowy dojazd przez `destination` nie jest jeszcze obsługiwany; taka droga
  również nie zostanie kandydatem dopasowania pinezki.
- `motorcar` i `bicycle` nie nadpisują dostępu motocykla. Zezwolenie dla motocykla
  nie znosi wykluczenia klasy drogi, nawierzchni ani kierunkowości.
- Model przechowuje jedno wyliczone pole `MotorcycleAccess` na drogę zamiast
  czterech surowych tagów; nie przechowujemy całej mapy tagów OSM.
- Format cache v3 wymaga pola `motorcycleAccess`. Starsze wpisy zostaną odrzucone
  i usunięte przy odczycie, ponieważ nie zapisywały danych potrzebnych do
  odtworzenia dostępu. Brak lub nieznana wartość pola w v3 nie oznacza zezwolenia.

Źródła znaczenia i hierarchii tagów: [access](https://wiki.openstreetmap.org/wiki/Key:access),
[motorcycle](https://wiki.openstreetmap.org/wiki/Key:motorcycle).
Ta polityka obejmuje jawne, bezwarunkowe tagi na drogach. Pozostają do osobnej
pracy: bariery i dostęp na węzłach, `*:conditional`, `*:forward/backward`,
lokalne reguły domyślne i zakazy skrętu. Overpass już pobiera tagi dróg przez
`out body`; zapytania i kolejność endpointów pozostają bez zmian.

Każdą kolejną poprawkę zaczynamy od testu odtwarzającego konkretny błąd.
Po poprawce cały zestaw powinien przechodzić; nie utrwalamy znanych błędów jako
oczekiwanego zachowania i nie dodajemy wyłączonych testów przyszłych funkcji.

## Diagnostyka Overpass — etap szósty

`OverpassNetwork` obsługuje HTTP niezależnie od Androida i cache. Testy używają
interceptorów OkHttp zwracających odpowiedzi z pamięci: bez gniazd sieciowych,
MockWebServer, internetu ani oczekiwania na prawdziwe timeouty. Zegar jest
wstrzykiwany w teście budżetu czasu. Dodano 17 testów transportu i 5 walidacji;
trzy testy walidacji odtworzyły błędy przed poprawką. Razem: 82 testy przechodzące
oraz APK debug zbudowane przez `:app:testDebugUnitTest :app:assembleDebug --offline`.

Kolejność endpointów:

1. `https://z.overpass-api.de/api/interpreter` — preferowany na podstawie obserwacji użytkownika.
2. `https://overpass.private.coffee/api/interpreter`.
3. `https://overpass-api.de/api/interpreter` — alternatywny adres tego samego dostawcy co pierwszy.

Usunięto dawny alias Kumi; nie był niezależnym dostawcą od Private.coffee.
Po HTTP 429 inne adresy tego samego dostawcy są pomijane w bieżącym zadaniu.
HTTP 400 kończy próby identycznego zapytania. Pozostałe błędy mogą uruchomić
kolejny endpoint. Nie ma już `Connection: close`, automatycznych ponowień
wewnątrz OkHttp, automatycznych przekierowań ani blokującego `Thread.sleep`.
Pojedyncze wywołanie ma limit 60 s (połączenie 15 s, odczyt 45 s); kolejne
wywołania dzielą budżet 120 s i otrzymują najwyżej pozostały czas. Czas liczony
jest zegarem monotonicznym. Budżet nie jest limitem CPU całego generowania trasy
ani pełną obsługą anulowania korutyny. Timeout zapytania Overpass pozostaje 25 s.

Diagnostyka zawiera bbox i przybliżoną powierzchnię, host, czas próby, status
HTTP, rodzaj błędu, krótki opis i liczbę węzłów/dróg po poprawnym parsowaniu.
Sumuje odczytane bajty treści HTTP wszystkich prób, także nieudanych. Gzip jest
rozpakowywany strumieniowo; rozmiar skompresowanej treści i odczytanego JSON
mierzone są osobno, bez przechowywania pełnej odpowiedzi w pamięci.

To pomiar **treści odczytanej przez aplikację**, nie rachunek transferu operatora:
nie obejmuje nagłówków, TLS/TCP, danych pobranych wewnętrznie i odrzuconych
przez stos HTTP ani kafli mapy/geokodowania. Dla błędu odczytywana jest jedynie
ograniczona próbka treści (bufor czytnika może pobrać więcej niż 512 znaków
zapisanych w próbce); nie pobieramy całej dużej strony błędu dla samej statystyki.
Ostateczny opis błędu ograniczony jest do 240 znaków.

Odpowiedź z `remark`, bez `elements`, z brakującymi węzłami dróg lub z dodatkowym
dokumentem po JSON jest odrzucana przed cache. Istniejący cache również odrzuca
drogi z brakującymi węzłami. Poprawne `elements:[]` pozostaje odróżnialne od błędu
serwera i nie uruchamia kolejnych endpointów. Format cache pozostaje v3;
diagnostyka jest przechowywana tylko dla bieżącego zadania, nie w plikach grafu.

Na telefonie po wygenerowaniu trasy rozwiń **Szczegóły pobierania**. Przy błędzie
historia prób znajduje się w komunikacie. Tekst można zaznaczyć i skopiować.
Te same informacje są lokalnie w Logcat pod tagiem `Overpass`. Trafienie cache
pokazuje zero prób HTTP i zero bajtów Overpass; do pomiaru pobierania użyj
obszaru poza cache lub przycisku **Wyczyść cache dróg**.

Nie wykonano testów z publicznymi serwerami ani pomiarów na telefonie. Kolejność
jest początkową preferencją, nie potwierdzonym benchmarkiem. Obszar i zakres
zapytania nie zostały zmniejszone; przyszłe decyzje o wielkości pobierania powinny
korzystać z zebranej diagnostyki. Wskaźnik RAM wymaga nadal osobnej poprawki.

Źródła: [operator Private.coffee](https://overpass.kumi.systems/),
[limity i błędy Overpass](https://dev.overpass-api.de/overpass-doc/en/preface/commons.html).

## Pomiary cache — etap siódmy

Zakres tego etapu to ustalenie źródła różnicy między 48 s próby HTTP a około
160 s przygotowania danych w teście użytkownika. Router, jego reprezentacja
grafu, format cache v3, kodek JSON, kolejność odczytu plików i synchroniczny zapis
pozostają bez zmian. Nie dodano buforowania, indeksu, kompresji ani zapisu w tle.

Logikę plików wydzielono do `OverpassDiskCache`, aby testować pomiary na małych
plikach tymczasowych bez Android Context, sieci i telefonu. Dziesięć nowych
testów sprawdza odczyt trafiony i nietrafiony, kilka niepasujących grafów,
sumowanie rozmiarów, czas mierzony wstrzykniętym zegarem, błędny i przestarzały
plik, pominięty/nieudany zapis oraz kompletność opisu diagnostycznego.

W podsumowaniu jest teraz **Przygotowanie danych**, zamiast mylącej etykiety
Sieć/Cache, a pod nim trzy osobne czasy: cache odczyt, HTTP + parsowanie, cache
zapis. W **Szczegółach pobierania** można skopiować:

- Łączny czas przygotowania i narzut poza trzema etapami.
- Sprawdzenie cache łącznie, sprzątanie oraz odczyt i odtworzenie grafów.
- Liczbę znalezionych plików po sprzątaniu, liczbę prób odczytu oraz sumę
  rozmiarów plików przekazanych do dekodera. Ta suma nie jest liczbą bajtów
  fizycznie odczytanych: niezgodny format może zostać rozpoznany przed końcem pliku.
- Trafienie cache, liczbę niepoprawnych plików i błędów odczytu.
- Czas wszystkich prób HTTP wraz z rozpakowaniem, parsowaniem i walidacją.
- Zapis cache łącznie, sprzątanie, serializację + zapis z zamknięciem pliku,
  rozmiar pliku na dysku i wynik WRITTEN/SKIPPED/FAILED.

Czasy korzystają z zegara monotonicznego. GC, planowanie wątków i oczekiwanie
na dysk są wliczone w etap, w którym wystąpiły; nie są osobno profilowane.
Przy błędzie pobierania diagnostyka zachowuje statystyki wcześniejszego lookup.
Nieudany zapis cache jest raportowany, ale nie odrzuca pobranych danych trasy.
Postęp wyraźnie informuje o rozpoczęciu zapisu po zakończeniu HTTP.

Do pomiaru na telefonie warto porównać próbę z pobraniem z sieci i ponowne
wyznaczenie z istniejącego cache. Bez czyszczenia cache widoczny będzie koszt
sprawdzania istniejących plików. Osobny przycisk **Wyczyść cache dróg** usuwa również ten koszt
z następnego pomiaru. Od etapu ósmego reset punktów nie czyści cache. Dotychczasowy limit 50 MiB i usuwanie plików przed odczytem
pozostają aktywne; samo wcześniejsze pobranie nie gwarantuje trafienia cache.

Weryfikacja: 92 testy JVM przeszły oraz APK debug zbudowane offline. Nie wykonano
pomiaru na telefonie; źródło dodatkowych 112 s pozostaje do potwierdzenia.

## Usprawnienie zapisu i testowania — etap ósmy

Pomiar użytkownika potwierdził duży udział zapisu: trasa 92,5 km, przygotowanie
około 99 s, w tym cache odczyt 2,35 s, HTTP/parsowanie 41,15 s, cache zapis 56 s.

- JSON jest nadal zapisywany strumieniowo w formacie v3, teraz przez bufor
  64 Ki znaków. Nie budujemy dodatkowej kopii całego dokumentu w RAM.
- Nowa zawartość powstaje w pliku tymczasowym w tym samym katalogu; dopiero po
  zamknięciu strumienia zastępuje plik docelowy przez atomowe przeniesienie
  (fallback do zwykłego zastąpienia, jeżeli system plików nie wspiera ATOMIC_MOVE).
  Przy błędzie serializacji poprzedni plik pozostaje dostępny, a plik tymczasowy
  jest usuwany w finally. Test odtworzył uszkodzenie poprzedniego pliku przed
  poprawką i potwierdza jego zachowanie po zmianie. Zakończenie procesu przez
  system może pozostawić plik .tmp; nie jest on kandydatem odczytu grafu,
  a osobne czyszczenie cache usuwa także takie pozostałości.
- Osobny przycisk **Wyczyść cache dróg** usuwa cache w Dispatchers.IO i zachowuje
  współrzędne, ustawienia oraz wyznaczoną trasę. Jest nieaktywny podczas
  generowania lub trwającego czyszczenia. Wynik operacji jest raportowany.
  **Resetuj punkty i trasę** nie usuwa już cache.
- Formularz, wynik, postęp oraz scope zadań są utrzymywane przez Activity
  `GeneratorViewModel` i `viewModelScope`. Rekreacja Activity po obrocie nie
  tworzy nowego formularza i nie anuluje scope. Długie operacje używają Context
  aplikacji. Nie jest to odtwarzanie procesu po jego zabiciu przez system.
- Komunikat błędu trasy zawiera teraz współrzędne oraz ustawienie szutru,
  aby przy kolejnej nieudanej próbie dało się odtworzyć problem.

Dodano cztery testy: przerwany zapis zachowujący poprzedni cache, osobne
czyszczenie, zachowanie stanu/scope przez ponowne użycie ViewModelStore oraz
anulowanie scope po zamknięciu właściciela. Wszystkie **96 testów przeszło**
i APK debug zbudowane offline. Testy ViewModelStore nie zastępują testu
faktycznego obrotu Activity na urządzeniu.

Mały ręczny benchmark JVM na komputerze: ten sam Gson JsonWriter, 100 tys.
syntetycznych węzłów, plik 4 896 071 B; po rozgrzewce trzy próby, zmienna kolejność.
Bez bufora: 194/141/130 ms, bufor 64 Ki znaków: 69/62/55 ms, mediany 141/62 ms.
Oba pliki były identyczne bajtowo. To porównanie mechanizmu serializacji,
nie pomiar całej aplikacji na Androidzie i nie prognoza konkretnego przyspieszenia
na telefonie. Nie dodano zależnego od czasu testu jednostkowego.

Do sprawdzenia ręcznie: osobno wyczyścić cache, ponowić trasę 92,5 km i porównać
czas **serializacja i zapis**; obrócić ekran podczas pobierania i po wyznaczeniu;
sprawdzić, że czyszczenie zachowuje punkty, a reset nie usuwa zapisanych dróg.
Nie potwierdzono przyczyny zgłoszonego crasha (brak stack trace). Router,
filtry przejazdu i endpointy pozostają bez zmian. Brak połączenia w górach przy
wyłączonym szutrze pozostaje do odtworzenia na konkretnych współrzędnych.

Podstawa cyklu życia zadań: [ViewModel](https://developer.android.com/topic/libraries/architecture/viewmodel),
[korutyny a cykl życia](https://developer.android.com/topic/libraries/architecture/coroutines).

## Strumieniowe parsowanie i rozbicie HTTP — etap dziewiąty

Nowy pomiar użytkownika po buforowaniu cache: domyślna trasa 97,4 km ze szutrem,
HTTP 11,79 MB, RAM 84,7 MB, total 73 s, przygotowanie 56 s, router 16 s,
HTTP/parsowanie 56 s, cache zapis 5 s. To inna próba niż poprzednie 92,5 km
bez szutru; nie jest kontrolowanym benchmarkiem. Podane zaokrąglone czasy etapów
nie sumują się dokładnie, więc dalsza analiza powinna korzystać z pełnego tekstu
diagnostyki. Widoczne dotąd HTTP/parsowanie obejmuje również oczekiwanie na serwer
i strumień danych, a nie wyłącznie pracę nad JSON.

- Bufor gzip zwiększono z domyślnego do 64 KiB, a czytnik znakowy otrzymał bufor
  64 Ki znaków. Całość nadal jest przetwarzana strumieniowo; brak kopii całego JSON.
- Końcowe usuwanie nieużywanych węzłów działa w istniejącej mapie. Usunięto drugą
  pełną mapę, do której dotąd kopiowano referencje. Zestaw węzłów, drogi i ich
  geometria pozostają te same, również przy węzłach poprzedzających drogi w JSON.
- Każda próba HTTP pokazuje teraz czas **do nagłówków HTTP**, sumę czasu wewnątrz
  operacji **odczytu treści** oraz resztę **przetwarzania poza odczytem**.
  Odczyt mierzony jest na surowej treści, przed dekompresją. Czas odczytu obejmuje
  także wywołanie zakończone wyjątkiem. Pomiar nie jest dodawany ponownie na warstwie
  rozpakowanego JSON, więc nie liczymy tego samego oczekiwania dwa razy.

Interpretacja: czas do nagłówków zawiera przygotowanie żądania, połączenie,
wysłanie i oczekiwanie na odpowiedź, nie sam czas serwera. Czas odczytu to czas
operacji na strumieniu (łącznie z oczekiwaniem), nie pomiar prędkości łącza.
Pozostałe przetwarzanie to różnica czasu całej próby oraz dwóch poprzednich
składników; obejmuje rozpakowanie, dekodowanie, parser, walidację, GC,
planowanie wątku i zamknięcie zasobów. Nie jest izolowanym czasem CPU parsera.
Odczyty sumowane są w nanosekundach i dopiero wynik jest przeliczany na ms;
przy prezentacji może wystąpić różnica zaokrąglenia do 1 ms.

Cztery nowe testy sprawdzają rozbicie czasów na zegarze symulowanym bez czekania,
pomiar przerwanego odczytu oraz zachowanie zbioru węzłów dla różnej kolejności
elementów i krótkich porcji czytnika. Wszystkie **100 testów przeszło** i APK debug
zbudowane offline. Router, reguły przejazdu, format cache i endpointy niezmienione.
Nie przeprowadzono pomiaru tej zmiany na telefonie i nie zakładamy, że całe
dotychczasowe 56 s można usunąć optymalizacją lokalnego parsera.

## Dodatkowe niezależne serwery — etap dziesiąty

Uwaga: poniższa lista jest historyczna. Na wyraźne polecenie użytkownika
usunięto następnie VK Maps; aktualna lista to Dresel -> Private.coffee -> .de.
Rosyjskich dostawców nie wolno przywracać ani dodawać.

Po kolejnym zgłoszeniu timeoutu .de sprawdzono aktualny wykaz instancji i strony
operatorów. Nowa domyślna kolejność:

1. `https://ovp.dresel.systems/api/interpreter` — europejska instancja, używana
   tylko dla całego bbox zawartego w prostokącie 45–55°N, 5–25°E.
2. `https://overpass.private.coffee/api/interpreter` — globalna.
3. `https://maps.mail.ru/osm/tools/overpass/api/interpreter` — globalna VK Maps.
4. `https://overpass-api.de/api/interpreter` — globalna, ostatnia alternatywa.

Prostokąt pierwszego endpointu jest celowo konserwatywnym podzbiorem Europy,
a nie granicą całego ekstraktu operatora. Obejmuje Polskę, ale bbox wystający
poza ten prostokąt pomija endpoint regionalny w całości i korzysta z globalnych.
Nie traktujemy odpowiedzi z serwera o nieodpowiednim pokryciu jako sukcesu.
Usunięto oddzielny adres `z.overpass-api.de`, aby nie próbować tego samego
dostawcy przez kolejną nazwę. Każdy adres ma teraz innego dostawcę.

Nie zwiększono limitów 60 s na próbę i 120 s na całe zadanie HTTP. Wyczerpanie
budżetu może zakończyć zadanie przed odwiedzeniem wszystkich czterech adresów.
Nie dodano równoległych zapytań, zmian zapytania ani zmian routera.

Sprawdzenie dostępności z tego środowiska: Dresel `/api/status` zwrócił 4 wolne
sloty, a mały POST `[out:json][timeout:5];node(1);out;` zwrócił poprawny JSON.
Nie pobierano grafu użytkownika. Status VK Maps zakończył się timeoutem 15 s;
nie przedstawiamy tego endpointu jako potwierdzonego testem z dużym grafem.

Dodano dwa testy odpowiedzi w pamięci: przejście z awarii instancji europejskiej
i timeoutu Private.coffee do VK Maps oraz pomijanie regionalnego endpointu dla
bbox spoza obszaru i przecinającego jego granicę. Zaktualizowano test kolejności.
Wszystkie **102 testy przeszły** i APK debug zbudowane offline. Testy jednostkowe
nadal nie korzystają z internetu; wyżej opisane sprawdzenie operatora było
oddzielną ręczną próbą.

Źródła: [operator Dresel](https://ovp.dresel.systems/),
[operator Private.coffee](https://overpass.private.coffee/),
[wykaz instancji i pokrycie VK Maps](https://wiki.openstreetmap.org/wiki/Overpass_API#Public_Overpass_API_instances).

Po pomiarze 45 s do nagłówków / 144 ms odczytu / 6,6 s przetwarzania usunięto
VK Maps zgodnie z wymaganiem użytkownika. Testy kolejności i fallbacku zostały
zaktualizowane; liczba testów pozostaje 102. Nie zmieniono query, routera ani
limitów. Etap do nagłówków dominuje w tej próbie, ale nie rozróżnia DNS, TCP/TLS,
wysłania, oczekiwania w proxy i pracy/kolejki serwera. Suma odczytów 144 ms nie
oznacza, że cały transfer trwał 144 ms: pobieranie i przetwarzanie przeplatają się.

## Pobieranie fragmentów i wznowienie — etap jedenasty

Duży bbox jest dzielony deterministycznie na prostokąty do około 1000 km²,
przez kolejne podziały dłuższego fizycznie boku na pół. Dla przykładu 50–50,5°N /
20–21°E powstają cztery części. Mały obszar pozostaje pojedynczym zapytaniem.
Suma prostokątów pokrywa cały poprzedni bbox, bez luk i nakładania wnętrz;
nie zwężamy korytarza ani nie przycinamy geometrii dróg. Query zachowuje `out body`,
rekursję do wszystkich węzłów dróg i `out skel qt`. Maksymalnie 64 części;
większy obszar kończy się czytelnym błędem przed zapytaniami.

`RoadDataDownloader` pobiera części **sekwencyjnie**, łączy je po ID OSM i przekazuje
jeden kompletny wynik dotychczasowemu routerowi. Każdy poprawny fragment jest
zapisywany przed przejściem do następnego. Jeśli późniejszy fragment zawiedzie,
nie przekazujemy częściowego grafu do routingu. Przy ponowieniu tego samego
żądania gotowe części odczytujemy z cache, a pobieramy brakujące. Poprawne puste
fragmenty też są zapamiętywane. Błąd zapisu cache pozostaje niekrytyczny dla
aktualnego wyniku i jest raportowany; taki fragment będzie trzeba pobrać ponownie.

Preferencja serwera jest przenoszona z ostatniej udanej części na kolejne,
z zachowaniem sprawdzania regionalnego pokrycia. HTTP 429 wyklucza dostawcę
z reszty bieżącego zadania. Wszystkie części i ponowienia dzielą 120 s czasu
HTTP/parsowania; pojedynczy Call nadal ma najwyżej 60 s lub pozostały budżet.
Nie zresetowano limitu dla każdego fragmentu ani nie dodano równoległych zapytań.
Czas cache i scalania jest raportowany osobno i nie stanowi tego budżetu.

Duplikaty węzłów i dróg z granic usuwane są po ID. Nowe dane sieciowe nadpisują
nakładające się starsze dane cache; późniejszy fragment cache nie nadpisuje
świeżych danych sieciowych. Przy kolejnych odpowiedziach sieciowych wygrywa
ostatnio odczytana reprezentacja ID. Nie gwarantuje to jednej migawki OSM z tej
samej sekundy: publiczne repliki i cache mogą mieć różną świeżość. Pełne listy
węzłów każdej przyjętej drogi są zachowane, więc nie tworzymy skrótów przez
pominięte punkty na granicach.

Zmiany cache:

- Najpierw sprawdzamy metadane całego dotychczasowego obszaru; stary pasujący
  cache nadal może obsłużyć trasę bez żadnego pobierania i bez ponownego zapisu.
- Odczyt v3 nagłówka kończy się przed tablicami nodes/ways. Tylko pliki obejmujące
  żądany obszar są dekodowane; spośród pasujących wybieramy najmniejszy bbox.
  Wszystkie pliki zapisane naszym dotychczasowym kodekiem v3 są zgodne. To nie
  jest ogólny import JSON z dowolną kolejnością pól: writer umieszcza nagłówek
  przed danymi grafu. Uszkodzone/niezgodne wpisy są pomijane lub usuwane.
- Osobny katalog `overpass_parts_v1` ma budżet 128 MiB, a dawny cache 50 MiB.
  Czyścimy najstarsze wpisy również po zapisie, chroniąc nowy wpis mieszczący się
  w budżecie. Zbyt duży pojedynczy plik jest pomijany z diagnostyką. Oba katalogi
  usuwa przycisk **Wyczyść cache dróg**. Format grafu pozostaje v3, zapis pozostaje
  buforowany i atomowy, bez budowania całego JSON w pamięci.
- Nazwa pliku używa SHA-256 pełnych współrzędnych bbox. Zniknęło nadpisywanie
  różnych obszarów przez zaokrąglenie do dwóch miejsc dziesiętnych.
- Odczyt nagłówków ma oddzielny licznik i czas. Liczba znalezionych plików jest
  sumą kolejnych wyszukiwań, nie liczbą unikalnych plików. Rozmiar w statystyce
  odczytu dotyczy wyłącznie plików przekazanych do dekodera grafu. Zapis raportuje
  sumę rozmiarów plików zapisanych w danym zadaniu, nie rozmiar pojedynczego pliku.

UI i szczegóły pokazują planowane/gotowe części, cache/sieć, czas scalania,
liczbę duplikatów oraz liczby unikalnych węzłów i dróg po połączeniu. Każda próba
HTTP ma własny bbox. Przy niepowodzeniu zachowujemy historię i liczbę ukończonych
części. Sumy bajtów uwzględniają wszystkie próby HTTP, również nieudane.

Testy: zmodyfikowany test odtworzył dawny odczyt całych niepasujących grafów.
Dodano 23 testy: 4 planera, 13 pobierania/scalania/wznawiania i 6 dyskowego cache.
Obejmują m.in. zachowanie drogi przez wspólne węzły graniczne, deduplikację,
mieszany cache/sieć, błąd po częściowym pobraniu i wznowienie, cache pustych
wyników, pierwszeństwo świeżego zakazu dostępu nad starszym cache, preferencję
serwera, 429, wspólny budżet czasu i anulowanie. Wszystkie **125 testów przeszły**
i APK debug zbudowane offline. Testy używają pamięci i małych plików tymczasowych,
bez publicznych zapytań i bez telefonu. Router i rosyjskie endpointy nie były
zmieniane/dodawane; zakaz rosyjskich dostawców pozostaje aktywny.

Ograniczenia tego etapu: limit 1000 km² jest punktem wyjścia do pomiaru,
nie wynikiem benchmarku na telefonie. Mniejsze zapytania mogą zmniejszyć koszt
wykonania i odrzucenia przez serwer, ale zwiększają liczbę zapytań i mogą powielić
geometrię na granicach; pierwszy pełny download nie ma gwarancji przyspieszenia.
Stały obszar zachowuje jakość pokrycia, a nie zmniejsza całkowitego zestawu dróg.
To podział względem żądanego bbox, nie stała globalna siatka: zmiana punktów może
zmienić granice części; częściowe pokrycie pojedynczej części kilkoma plikami
cache nie jest jeszcze składane bez ponownego zapytania. Zyski z cache są
najpewniejsze dla ponowienia tej samej trasy. Cache ma TTL 14 dni i ograniczoną
pojemność, więc ponowne pobranie usuniętych/przeterminowanych części jest możliwe.

Test na telefonie: użyj **Wyczyść cache dróg**, odtwórz trasę około 100 km,
skopiuj szczegóły pierwszego pobrania oraz ponownego wyznaczenia bez czyszczenia.
Jeśli pierwsza próba zakończy się timeoutem, ponów ją bez czyszczenia — licznik
części z cache powinien uwzględnić wcześniej zapisany postęp.

Podstawa doboru mniejszych zapytań: [zasoby i limity Overpass](https://dev.overpass-api.de/overpass-doc/en/preface/commons.html).
Geometria: [bbox a przycinanie wyników](https://dev.overpass-api.de/overpass-doc/en/full_data/bbox.html).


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


### Przejście na własne paczki OSM zamiast importu map OsmAnd

Użytkownik rezygnuje ze ścieżki OsmAnd: Android blokuje dostęp do danych,
zmiana katalogu nie działa, a eksport map w jego wersji jest pusty. UI źródła
zostało zastąpione wyborem Overpass / Paczki OSM offline. Na wyraźne polecenie
użytkownika usunięto czytniki i importery OBF/OSF oraz ich testy i fixture.
Nie ma obsługi pobierania ani importowania map OsmAnd. Test importu paczek
sprawdza odrzucanie obu rozszerzeń. Nie rozwijać ponownie tej ścieżki.
Nawigacyjne przekazywanie GPX do OsmAnd i innych aplikacji nadal działa jak wcześniej.
Nie kasowano danych starych importów; obecne paczki są w osobnym road_packs.

Nowy format .gpxroads, budowanie z PBF i instrukcja regeneracji:
[tools/road_packs/README.md](../tools/road_packs/README.md).
Przetwarzanie PBF odbywa się na komputerze. Na Androidzie są tylko prywatna
kopia paczki i indeksowany odczyt potrzebnych fragmentów. OSM node IDs są
zachowane; nie scala się różnych węzłów przez podobne/równe współrzędne.
Router, snapowanie i builder grafu nie zostały zmienione. Zakazy skrętu,
bariery i conditional access pozostają ograniczeniami dotychczasowego routera.
Źródło nie korzysta z HTTP ani cache Overpass, nie ma automatycznego fallbacku.
Podkład mapy/geokodowanie pozostają osobnymi funkcjami sieciowymi.

Producent musi dostarczyć dane dla całego deklarowanego prostokąta. Czytnik
sprawdza pokrycie query sumą tych prostokątów z wykrywaniem luk; nie jest w stanie
udowodnić kompletności wyciągu PBF na podstawie samego manifestu. Weryfikacja
SHA-256 wykrywa uszkodzenie danych, nie podpisuje ani nie uwierzytelnia paczki.
Import waliduje indeks i sumy wszystkich fragmentów strumieniowo, a dopiero potem
atomowo podmienia plik. Walidacja topologii danego fragmentu następuje przy
odczycie. Błąd nie zwraca grafu częściowego. Niezgodne wersje tych samych ID
w kilku paczkach powodują jawny błąd zamiast cichego wyboru danych.

Dodano 14 izolowanych testów JVM paczek i 5 testów Python, w tym prawdziwy mini
XML OSM przetwarzany przez pyosmium bez sieci. Mały syntetyczny plik fixture
utworzony przez builder Python jest odczytywany przez Kotlin i istniejący
router; test obejmuje granice fragmentów, ID, dostęp, kierunkowość i szuter.
Inne testy obejmują odczyt tylko potrzebnego fragmentu, uszkodzenia, brak indeksu,
wersję, licencję, luki w pokryciu, konflikty współrzędnych, import i anulowanie.

Gotowy artefakt .artifacts/road-packs/beskidy-test.gpxroads: 8 375 888 B,
15 fragmentów, 57 145 unikalnych dróg w całej paczce. Pokrycie:
(49.64,19.09,50.05,20.15). Dane z Geofabrik (wyciągi Małopolska + Śląsk),
oba PBF ze znacznikiem 2026-11-19T21:22:20Z, przetworzone 2026-11-20.
Dokładne URL i SHA-256 plików PBF zawiera manifest, kopia metryki i wynik próby
znajdują się w .artifacts/road-packs/verification.json. Dane wynikowe ODbL 1.0,
© OpenStreetMap contributors. Atrybucja w UI, manifeście, diagnostyce i GPX.
Nie używamy serwerów map OsmAnd; rosyjscy dostawcy nadal wykluczeni.

Jednorazowa próba rzeczywistego artefaktu przez czytnik i obecny router na JVM:
start (49.9961,20.0358), meta (49.6892,19.2058), szuter wyłączony.
Odczyt 15 fragmentów, wynik 565 761 węzłów / 49 809 dróg; 8 372 661 B
skompresowanych fragmentów / 17 453 652 B binarnych danych; przygotowanie 0,84 s,
build + router 0,892 s. Trasa 100,587158 km, 4428 punktów; wynikowy GPX zapisano
w .artifacts/road-packs/beskidy-test-route.gpx i sprawdzono poprawność XML.
To pomiar na komputerze, nie obietnica osiągów na Androidzie. Test jednorazowy
usunieto z domyślnego zestawu, aby nie uzależniać go od pobranych danych.

Obecny test telefonu zaczyna się w **Mapy → Offline**. Dobierz i pobierz
brakujące dane do trasy. W trybie samolotowym wyznacz domyślną trasę bez
szutru, sprawdź GPX, czas przygotowania, routing i RAM. Dla punktów poza
pokryciem oczekuj informacji o brakujących danych. Ręczny import pliku
`.gpxroads` był dostępny wyłącznie w starszej wersji.

Końcowa walidacja paczek: 166 testów JVM i 5 testów Python przeszło;
0 pominiętych. APK debug zbudowany offline, git diff --check bez błędów.

Porządkowanie po rezygnacji z OsmAnd: usunięto 3 pliki produkcyjne OBF/OSF
oraz 4 pliki testowe/fixture (26 testów porzuconej funkcji). Pozostałe 140
testów JVM przeszło, 0 pominiętych; APK debug zbudowano offline. Test paczek
sprawdza odrzucanie rozszerzeń obf i osf. Integracja otwierania GPX w OsmAnd
pozostała bez zmian.


### Diagnostyka sterty i etapów wyznaczania trasy

Po potwierdzeniu użytkownika (paczka działa, około 11 s i dawne wskazanie 78 MB)
usunięto heurystykę RAM: nie podmieniamy przyrostu sterty >50 MiB szacunkiem
grafu, nie obcinamy ujemnej różnicy po GC do 0.1 MiB. RouteCandidate zawiera
HeapUsage: zajęta sterta przed/po, podpisana różnica, najwyższa zaobserwowana
wartość i limit Runtime.maxMemory(). Jednostki w UI to MiB, nie MB.

HeapMonitor pobiera próbkę co 100 ms na jednym wątku daemon, dodatkowo po
przygotowaniu danych, zbudowaniu grafu i na końcu. Używa Runtime.totalMemory()
minus freeMemory(). To zajęta sterta Java/Kotlin całej aplikacji, nie wszystkie
alokacje zadania, nie natywna pamięć procesu i nie Android PSS. Próbkowanie
może pominąć krótki szczyt. Nie wywołujemy GC. Zakończenie, błąd i anulowanie
zamyka sampler przez use/finally; wynik po finish jest niezmienny.

Czasy liczymy monotonicznym nanoTime: osobno przygotowanie danych, sama budowa
grafu, dopasowanie pinezek razem z przygotowaniem wirtualnych połączeń oraz
AStarRouter.findPath (w tym jego odtworzenie śladu). W RoadRoutePlanner dodano
wyłącznie odczyty zegara i pola wyniku; logika algorytmów, graf i wybierana
ścieżka nie są zmienione. Końcowe usuwanie sąsiednich równych punktów i narzut
koordynacji wchodzą w czas łączny, więc suma zaokrąglonych etapów nie musi być
idealnie równa total. routerTimeMs zachowuje dawny agregat graf+planner;
UI pokazuje już rozbite etapy, a nie nazywa całego agregatu samym A*.

Trzy testy HeapRecorder nie używają zegara, sieci ani sleep: zachowanie
zaobserwowanego maksimum po GC, ujemna różnica, próbka końcowa przy zadaniu
krótszym od interwału oraz brak dopisywania alokacji po finish. Łącznie 143
testy JVM przeszły, 0 pominiętych; APK debug zbudowano offline.

Test na telefonie: powtórz tę samą trasę bez szutru i przekaż przed/po/maksimum/
limit sterty oraz czasy danych/grafu/dopasowania/A*. Dawnego 78 MB nie porównuj
bezpośrednio z nowym maksimum sterty. Ta zmiana poprawia pomiar, nie deklaruje
obniżenia zużycia RAM ani skrócenia czasu trasowania.


### Pierwsza optymalizacja pamięci odczytu paczek

Pomiar telefonu po poprawieniu diagnostyki: różnica +217,5 MiB, po zadaniu
231,1 MiB, zaobserwowane maksimum 231,1 MiB, limit 256 MiB. Dane 5,89 s,
budowa grafu 1,158 s, dopasowanie 2,354 s, A* 1,878 s. Zapasu do limitu
pozostaje około 24,9 MiB; maksimum próbkowane może pominąć krótki skok.

Zmiany wyłącznie w odczycie i koordynacji danych:
- Referencje węzłów dróg z paczki przechowuje LongArray z niezmiennym widokiem
  List<Long> (PackedNodeIds). Bez stałego osobnego obiektu Long na referencję.
  Indeksowanie może nadal chwilowo boxować wartości; graf pozostaje obiektowy.
- Sprawdzenie bbox drogi wykonuje jeden przebieg po jej węzłach, bez pomocniczej
  listy GeoPoint i obiektu RoadBounds na każdą drogę. Scalanie zachowuje walidację
  wszystkich współrzędnych, także dla zduplikowanych dróg.
- Przygotowanie danych i grafu jest osobną funkcją. Do fazy routingu zwracamy
  graf i lekką metrykę, bez przechowywania źródłowych list dróg w tym samym
  zakresie przez całe A*. Wspólne węzły są nadal używane przez graf. Nie wymuszamy
  GC i nie deklarujemy natychmiastowego oddania nieosiągalnych obiektów.

Format .gpxroads i same pliki paczek nie zmieniły się. Bez zmian implementacji
A*, snapowania, buildera grafu, obszaru i filtrowania dróg. Izolowany test
regresyjny pokrywa OSM ID powyżej dokładnej precyzji Double, równość/hashCode/
subList widoku List i użycie go przez obecny router. Dotychczasowe testy walidacji,
deduplikacji i konfliktów nadal obowiązują.

Jednorazowy test rzeczywistej paczki Beskidy na JVM: 565 761 węzłów, 49 809 dróg;
trasa 100,587158 km. Każdy z 4428 punktów śladu GPX jest dokładnie równy punktowi
sprzed zmian (porównanie z zapisanym artefaktem GPX). To nie pomiar oszczędności
RAM na Androidzie. Tymczasowy test danych pobranych usunięto z normalnego zestawu.
Wymagany pomiar telefonu: przed/po/maksimum/limit i czasy tej samej trasy.
Nie trzeba ponownie importować paczki.

Walidacja: 144 testy JVM przeszły, 0 pominiętych; APK debug zbudowany offline.


### Profilowanie pamięci przed kolejną zmianą reprezentacji grafu

Ostatnia optymalizacja czytnika nie wykazała poprawy w teście telefonu:
zaobserwowane maksimum 233,3 MiB i podobne czasy. Użytkownik wspomniał też
około 12 MB w trybie HTTP, po czym doprecyzował, że było to na starej wersji
aplikacji. Nie pamięta dokładnego pola ani cache/HTTP. Nie traktujemy tego
jako porównania maksimum obecnej wersji: stary wskaźnik był przyrostem sterty
lub szacunkiem, obecne maksimum jest zajętością całej sterty Java/Kotlin.

Sprawdzono ADB: po uruchomieniu poza sandboxem lista urządzeń jest pusta.
Nie zebrano dumpu z telefonu ani profilu jego ART. Wdrożono osobny opt-in task
:app:profileRoadMemory i RoadMemoryProfile; standardowy testDebugUnitTest
wyklucza tę klasę, więc nadal nie wymaga rzeczywistych paczek ani sieci.
Nie zmieniono algorytmu, grafu ani produkcyjnego kodu aplikacji w tym etapie.

Na HotSpot JVM 512 MiB, rzeczywista paczka Beskidy i domyślne pinezki bez
szutru: baza 7,80 MiB żywych obiektów; źródło 69,51; graf+źródło 167,57;
sam graf 158,61; graf+wynik po trasowaniu i GC 159,02. Koszt samego grafu
ponad bazę około 150,82 MiB. Zwolnienie list źródłowych około 8,96 MiB.
Histogramy pokazują 941 164 krawędzie (43,08 MiB), wpisy HashMap 31,87 MiB,
Long 23,83 MiB, GeoPoint 17,27 MiB, tablice referencji 14,66 MiB,
ArrayList 10,85 MiB i tablice kubełków map 8,12 MiB. To rozmiary samych
obiektów wszystkich klas procesu w danym stanie; nie rozmiary rekurencyjne
ani prognoza identycznych rozmiarów na ART. Te kategorie nie są całą stertą.

W samym routingu obserwowany szczyt zajętej sterty 245,61 MiB. Nie utożsamiamy
całej różnicy ze strukturami A*, bo obejmuje również nieposprzątane obiekty.
Histogramy są mierzone po GC wyłącznie w profilerze. Nie dodano GC do aplikacji.
Potwierdzono dokładną zgodność 4428 punktów z dotychczasowym GPX, 100,587158 km.
Raport czytelny dla użytkownika: paczki-testowe/profil-pamieci.md;
pełne dane .artifacts/memory-profile/report.json i histogramy.

Wniosek: następny istotny etap to oszczędniejsza reprezentacja struktur grafu,
zwłaszcza map/list, a nie kolejne poprawki ZIP. Przed zmianą należy zachować
kolejność iteracji tam, gdzie wpływa na tie-breaking snapowania lub pierwszą
szerokość węzła używaną do obliczania odległości. Każdy wariant porównać z
referencją na pełnym GPX, pamięci i czasie. Nie wdrożono jeszcze takiej zmiany.
Weryfikacja narzędzia profilującego przeszła; 144 normalne testy JVM bez
pominięć i APK debug także przeszły offline. Do porównania źródeł na telefonie
potrzebna ta sama obecna wersja i te same pola przed/po/maksimum/limit,
z oznaczeniem HTTP vs cache oraz resetem procesu między przebiegami.


### Optymalizacja mapy węzłów grafu po commicie 112a7b2

Użytkownik zacommitował bazę i upoważnił do dalszej optymalizacji.
Pierwszy etap obejmuje tylko gotową mapę nodes w OsmRoadGraph.build.
Po obliczeniu krawędzi mapę źródłową zastępuje CompactLongMap: LongArray kluczy,
tablica referencji GeoPoint i IntArray indeksów w dokładnej kolejności iteracji
źródła. Open addressing z occupancy <=75%, mieszanie wszystkich 64 bitów klucza,
wartości nie-null. Obsługuje zero i pełny zakres Long bez sentinela w kluczach.
Nie zachowuje wpisów HashMap/obiektów Long ani odwołania do źródłowej mapy.
Punkty nadal są współdzielone. Nie zmieniono adjacency, krawędzi, kosztów,
obszaru, filtrów, snapowania ani A*. Pierwsza szerokość dla kosztów i kolejność
skanowania odcinków pozostają takie same. Dotyczy obu źródeł: HTTP/cache i paczek.

8 nowych testów: pusta/jednoelementowa mapa, wszystkie skrajne Long, ID >2^53,
kolejność/widoki/equality/hashCode, kopia po mutacji źródła, losowe trafienia
oraz braki, kolizje Long.hashCode z drzewiastymi kubełkami, mostki get/contains
z kluczami innego typu/null i użycie przez graf. 152 normalne testy przeszły,
0 pominiętych; APK debug zbudowano offline. Profil jest osobnym taskiem.

Dwa przebiegi referencyjne realnej paczki na JVM HotSpot 512 MiB: graf bez
źródła 158,83 → 138,43 MiB żywych obiektów; oszczędność 20,40 MiB. Po trasie
i GC 159,24 → 138,84 MiB. Jednocześnie konwersja wymaga starej i nowej mapy:
graf+źródło 167,64 → 181,80 MiB, wzrost tymczasowego stanu 14,16 MiB.
Nie należy pomijać tego kosztu przy ocenie maksimum na telefonie.
Sampler w fazie routingu 235,21 → 232,27 MiB; znacznie mniejszy spadek niż
żywego grafu. Wynik samplera obejmuje nieposprzątane obiekty i nie jest
statystycznym benchmarkiem ani pomiarem ART. Czasy pojedynczych przebiegów
JVM: odczyt 882,9 → 870,0 ms; graf 255,6 → 295,1 ms; router 634,0 → 698,0 ms.
Nie deklarujemy przyspieszenia ani konkretnego spadku szczytu na Androidzie.

Bez zmian 565 761 węzłów i 941 164 krawędzie. Dystans równy bitowo na obu
przebiegach: 100,58715812394955 km, dokładne porównanie 4428 punktów GPX przeszło.
Przejrzysty raport: paczki-testowe/porownanie-pamieci-mapa-wezlow.md;
pełne raporty przed .artifacts/memory-profile-before-node-map/report.json
oraz po .artifacts/memory-profile/report.json. Profiler dodaje timesMs z zegara
monotonicznego poza zrzutami histogramów. Test telefonu nadal wymagany:
ponowne uruchomienie procesu, te same pinezki/paczka/szuter, RAM i czasy.


### Punkty via (maksymalnie 5)

168 testów jednostkowych przechodzi offline. Nowe przypadki sprawdzają
kolejność pięciu via, powtarzające się punkty, dopasowanie do wnętrza odcinka,
drogi jednokierunkowe, rozłączny graf, zgodność trasy bez via, limit punktów,
bbox obejmujący wszystkie punkty, współrzędne, kolejność punktów w GPX oraz
stan edytora (obrót, zmiana kolejności, usuwanie i nieaktualne wyniki wyszukiwania).

W trybie **Całość** dane i graf są przygotowywane raz dla obszaru obejmującego start, wszystkie via
i metę. Kolejne odcinki korzystają z dotychczasowego routera i wspólnego grafu.
Punkty wspólne są deduplikowane, a nieciągłość powoduje błąd zamiast prostej
łączącej drogi. GPX zawiera via jako `wpt` oraz jeden ślad bez `rte` i `rtept`.
Pobrane paczki muszą łącznie pokrywać wymagany obszar. Więcej via może
zwiększyć obszar danych i czas routingu; dopasowanie wspólnego punktu jest
obecnie wykonywane osobno dla obu odcinków.

Do sprawdzenia na telefonie: pięć numerowanych pinezek, przeciąganie,
wyszukiwanie, zmiana kolejności, usuwanie, obrót ekranu i otwieranie GPX
w aplikacji docelowej. Nie uruchamiano emulatora ani testu UI na urządzeniu.


### Pętle według kierunku i dystansu

W Planerze wybierz **Pętlę**, start, 10–200 km i jeden z ośmiu kierunków.
Dla pierwotnego wyniku A plan obejmuje pięć par punktów pomocniczych oraz
wspólny obszar i graf. Każda próba prowadzi przez dwa punkty z powrotem do
startu. Może wymagać jednej korekty, aby uniknąć zawracania przy punktach
pomocniczych. [Wyszukanie alternatyw](ALTERNATIVES.md) uruchamia osobne
zadanie i ma własne kryteria akceptacji.

Ocena łączy względny błąd dystansu i przybliżony udział powtarzanych odcinków
(w obu kierunkach). Powtórzenia ponad 45% i błąd dystansu ponad 60% odrzucamy.
Kończymy wcześniej przy błędzie do 15% i powtórzeniach do 10%. Wynik ponad
20% od celu ma wyraźny komunikat. Nie gwarantujemy znalezienia pętli ani
wykluczenia każdego powtórzenia; segmenty częściowo nakładające się po
dopasowaniu do drogi mogą nie zostać rozpoznane jako ten sam segment.

176 testów offline, w tym osiem nowych: kierunki i wspólny bbox, walidacja,
zamknięcie trasy i pomijanie wyłączonych dróg, pętla jednokierunkowa,
odrzucanie drzewa z powrotem tymi samymi drogami, pusty graf, udział
powtarzanych odcinków i przerwanie. Test stanu obejmuje parametry pętli
po odtworzeniu ekranu z zachowanym ViewModel.

Na telefonie sprawdzić długości 20/50/100 km, różne kierunki, szuter,
obrót i eksport GPX. Paczka musi obejmować cały bbox wszystkich prób.
Nie wykonywano testów urządzenia ani połączeń z Overpass. Jakość na realnej
sieci dróg wymaga oceny użytkownika. Czasy dopasowania i A* sumują udane
próby; pełny czas routera obejmuje również pozostałą pracę i nieudane próby.


### Tryb ciemny — 2026-11-29

Kompilacja debug i 176 istniejących testów jednostkowych offline przeszły.
Brak testu UI na urządzeniu. Do sprawdzenia: Systemowy/Jasny/Ciemny, zachowanie
wyboru po restarcie i obrocie, zmiana motywu systemu w trybie Systemowy,
kontrast pól/kart/wyników, mapa i numerowane pinezki oraz paski systemowe
przy gestach i trzech przyciskach. Przełączenie podczas routingu powinno
zachować aktywne zadanie i punkty. Filtr mapy lokalny, bez nowego źródła kafelków.


### Dopasowanie miast i pętle ze Skawiny — poprawka

181 normalnych testów offline. Pięć nowych regresji: wspólne dopasowanie via
z odłączonego odcinka, limit 1 km i kierunki, silnie spójny cykl jednokierunkowy
z odnogami, filtrowanie obu końców krawędzi oraz osobne ID o tych samych
współrzędnych. Pierwotna trasa najpierw używa dotychczasowego dopasowania
200 m; dopiero po błędzie uruchamia analizę silnej spójności i do trzech
komponentów wspólnych dla wszystkich punktów w promieniu 1 km. Przesunięcie
ponad 200 m ma komunikat. Pinezki pokazują wynikowe dopasowane współrzędne.
Nie zmieniono A*, kategorii dróg ani zasad dostępu.

Osobna komenda (nie w normalnej puli testów):

```sh
./gradlew :app:checkLocalRoadRouting --offline --max-workers=2
```

Korzysta tylko z paczki paczki-testowe/beskidy-test.gpxroads, bez internetu,
emulatora i histogramów/żądań GC; JVM 512 MiB. Przybliżone centra, nie dokładne
pinezki użytkownika: Skawina 49.974,19.828 i Wadowice 49.883,19.493, bez szutru.
Trasa z rzeczywistym bbox żądania: 35,6433 km; przesunięcia około 16 i 648 m.
Kraków → Via Skawina → Via Wadowice → Żywiec: 145,7185 km.

Pętle na południe (osobny bbox żądania dla każdej długości, jeden graf na wszystkie próby danej pętli):

| Cel | Wynik | Przybliżone powtórzenia |
| --- | --- | --- |
| 10 km | 10,6635 km | 40,3% |
| 20 km | 17,7999 km | 10,3% |
| 25 km | 20,1921 km | 14,5% |
| 100 km | 109,5061 km | 4,0% |

Pętle sprawdzają teraz pięć wariantów, również przesunięcia kąta, a punkty
wybierają w tej samej silnie spójnej sieci co start. Błędy podają liczniki
przyczyn odrzucenia. Brak gwarancji dobrych krótkich pętli: 10 km przechodzi
obecny próg 45%, lecz jakość powrotów pozostaje ograniczona. Test na telefonie
z dokładnymi pinezkami oraz ocena śladu nadal potrzebne.

Pomiar telefonu użytkownika przed tą poprawką: 32 → 191 MB, maksimum 244 MB
(przy wcześniej podanym limicie 256 MB), dane 6,5 s, graf 1,5 s, dopasowanie 2 s.
Nie potwierdza spadku szczytu pamięci. Analiza komponentów ma dodatkowe tablice
robocze; uruchamia się dla nieudanych tras i dla pętli. Pomiar RAM/czasów tej
poprawki na ART pozostaje do wykonania. Dopasowanie obejmuje analizę komponentów
i wybór punktów; A* obejmuje udane próby, pełny czas routera także nieudane.


### Budżet pamięci — 2026-11-30

193 testy offline, 12 nowych: rezerwa dla różnych limitów, przewidywana
alokacja i granica budżetu, przepełnienie obliczeń, sprzątanie/nesting
zakresów, wzrost hash table/kolejki, odmowa A*, propagacja przez via/pętle
oraz brak ponowienia HTTP i brak ukrycia odmowy jako uszkodzonego cache.
Testy używają sztucznego odczytu sterty; nie wywołują prawdziwego OOM.

Budżet korzysta z Runtime.maxMemory, rezerwa limit/8 ograniczona do 16–32 MiB.
Przy limicie 256 MiB odmawia po przekroczeniu 224 MiB zajętej sterty, a przed
większą alokacją może odmówić wcześniej. Uwzględnia konserwatywne rozmiary
tablic i kontroluje postęp odczytu/budowy/routingu. Nie polega na samplerze
100 ms. RoutingMemoryException jest propagowany bez prób innych serwerów
i alternatywnych tras; zasoby zamykają dotychczasowe use/finally.

A*: start kolekcji po 1024 elementy pojemności, kontrole przed wzrostem;
heurystyka/koszty niezmienione. Opt-in checkLocalRoadRouting potwierdził
identyczne 4428 punktów referencyjnego GPX i dystans 100.58715812394955 km
z aktywnym budżetem na JVM 512 MiB oraz zachowanie tras przez miasta i pętli.
To nie pomiar Android ART ani dowód spadku maksimum 244 MiB z telefonu.

Do sprawdzenia na telefonie: ta sama trasa/paczka/szuter po świeżym starcie
i przy kolejnych generowaniach; przed/po/maksimum/limit oraz czasy.
Możliwa kontrolowana odmowa dużego obszaru zamiast wyniku. Sprawdzić, czy
po odmowie można wyznaczyć krótszą trasę i dalej korzystać z mapy.
Ochrona nie daje gwarancji wobec każdej alokacji, pamięci natywnej/GPU
ani presji całego systemu. Obejmuje generowanie; import/eksport i sam rendering
pozostają poza zakresem. Obiekty czekające na naturalny GC mogą powodować
konserwatywne odmowy. Brak System.gc i zwiększania limitu largeHeap.


### Przelot przez automatyczne punkty pętli — 2026-11-30

198 testów offline, w tym pięć nowych: przesunięcie punktów ze ślepych
odnóg do rozjazdów z ponownym routingiem, zachowanie ręcznie wybranych
celów na odnogach, usunięcie wieloodcinkowego cofania przy via, zachowanie
prawdziwych serpentyn i odrzucenie pętli zapadającej się do startu.

LoopThroughStops używa indeksów faktycznych połączeń odcinków (nie pierwszego
wystąpienia współrzędnych w śladzie). Zmienia wyłącznie punkty automatyczne.
Dystans i geometria po zmianie są ponownie liczone po grafie. Korekta jest
ograniczona do jednego dodatkowego przebiegu na wariant (do 30 A* łącznie),
bez kolejnego odczytu danych lub tworzenia grafu. Wariant wymagający kolejnego
zawracania przy via jest odrzucany. Kontrole pamięci pozostają aktywne.

Opt-in checkLocalRoadRouting sprawdza przelot każdego automatycznego punktu
na lokalnej paczce, przybliżony start Skawina 49.974,19.828, S, bez szutru:

| Cel | Wynik | Przybliżone powtórzenia |
| --- | --- | --- |
| 10 km | 13,2234 km | 0% |
| 20 km | 14,9332 km | 2,0% |
| 25 km | 14,9332 km | 2,0% |
| 100 km | 100,9462 km | 0,1% |

Ograniczenie: krótkie pętle po usunięciu dojazdów mogą odbiegać mocniej od
celu; ostrzeżenie >20% zachowane. Nie gwarantujemy braku zawracania w każdej
innej części trasy, jedynie nie przyjmujemy automatycznego punktu z wykrytym
cofaniem przy połączeniu odcinków. Ręczne via Skawina/Wadowice i pełny
referencyjny GPX (4428 punktów, identyczny dystans) nadal przechodzą.
Brak testu UI na telefonie; ocena śladu i czasu na ART pozostaje do wykonania.


### Pamięć, etap 2: usunięcie zbyt ostrej odmowy i mniejsze dane robocze

Ta sekcja zastępuje produkcyjną politykę zapasu 32 MiB opisaną wcześniej.
Aktualny Runtime.usedHeap zawiera obiekty oczekujące na GC, dlatego nie jest
podstawą odmowy działających tras. W produkcji nie rezerwujemy sztywnego
zapasu; odrzucamy jedynie deklarowane alokacje większe od całego limitu.
Nie stanowi to gwarancji braku OOM. Jawnie wstrzyknięte budżety w testach
zachowują ścisłe kontrole. Nie dodano System.gc ani largeHeap do aplikacji.

203 normalne testy offline (w tym stany Long/kolizje/wzrost tablic, poprawa
rodziców i kosztów, własność wejścia, widoki mapy sąsiedztwa oraz zgodność
kolejności z dawnym HashMap). Dodatkowo test lokalnej paczki przeszedł
z limitem JVM 256 MiB: domyślna trasa, dwa miasta, dwa ręczne via i pętle
10/20/25/100 km. Referencyjny GPX: identyczne 4428 punktów i dystans
100.58715812394955 km. Można zmienić limit testu -ProadCheckHeap=512m.

Zmiany: wcześniejsze zamrożenie i zwolnienie prywatnej źródłowej mapy węzłów,
współdzielony indeks sąsiedztwa, dokładne pojemności list krawędzi, dwa
przebiegi buildera z osobnymi zakresami danych tymczasowych oraz jedna
prymitywna tablica stanu A* zamiast trzech kolekcji z boxowaniem. Kolejka
priorytetowa, koszty, kierunki, snapowanie i kolejność krawędzi bez zmiany.
Publiczny build nie modyfikuje wejścia; internal buildOwned konsumuje
wyłącznie prywatny HashMap z warstwy odczytu danych.

Pomiar opt-in profileRoadMemory: osobne procesy HotSpot 512 MiB, histogramy
żądały GC tylko w profilerze. Nie jest to pomiar Androida:

| Etap | Przed (MiB) | Po (MiB) |
| --- | ---: | ---: |
| Graf i nadal utrzymywane źródło, żywe obiekty po GC | 181,92 | 125,25 |
| Sam graf, żywe obiekty po GC | 138,47 | 112,25 |
| Graf i wynik, żywe obiekty po GC | 138,89 | 112,66 |
| Maksimum samplera tylko podczas routingu | 272,81 | 181,28 |

Przed: .artifacts/memory-profile-before-stage2/report.json; po:
.artifacts/memory-profile/report.json. Niezmienione 565761 węzłów,
941164 krawędzie. Pojedynczy odczyt 849 → 876 ms, graf 264 → 520 ms
(dwa przebiegi oszczędzają pamięć kosztem dodatkowej pracy), router 750 → 709 ms.
Nie jest to statystyczny benchmark ani obietnica czasu na telefonie.

Osobno checkLocalRoadRouting mierzy cały przebieg domyślny bez jawnego GC:
odczyt + graf + routing + sprawdzenie XML referencyjnego GPX. Przy JVM 256 MiB
maksimum samplera 100 ms wyniosło 239,51 MiB. Obejmuje śmieci przed GC,
nie jest porównywalne z powyższym pomiarem samego routingu po histogramach
ani z 244 MB telefonu. Niższy żywy zestaw danych nie oznacza proporcjonalnego
spadku zajętej sterty w każdym przebiegu. Telefon nadal wymaga porównania
przed/po/maksimum/limit i czasów na tej samej trasie oraz przy powtórzeniach.


Pomiary użytkownika na telefonie po etapie 2:

| Próba | Przed | Po | Maksimum | Czas łączny |
| --- | ---: | ---: | ---: | ---: |
| 1 | 6 MB | 157 MB | 193 MB | 20 s |
| 2 | 6 MB | 156 MB | 183 MB | 14 s |

Wcześniejszy limit 256 MB daje zapas 63–73 MB. W porównaniu ze zgłoszonym
wcześniej maksimum 244 MB obserwowany spadek wynosi 51–61 MB. Baza procesu
wcześniej wynosiła 32 MB, teraz 6 MB; to nie kontrolowany benchmark i nie
dowodzi, że cała różnica wynika z optymalizacji. Brak rozbicia faz czasowych
i potwierdzenia trybu cache/szutru oraz identyczności pinezek.


## Przekazywanie GPX do DMD² i Locus

Dodano wykrywanie DMD² (`com.thorkracing.dmd2launcher`) i widoczność pakietu
w manifeście. Locus Map (`menion.android.locus`) był już obsługiwany.
Otwieranie GPX używa ACTION_VIEW, a przy ActivityNotFoundException próbuje
ACTION_SEND z EXTRA_STREAM. Obie metody przekazują content URI przez ClipData
i tymczasowe uprawnienie odczytu. Przekazywany jest istniejący eksport GPX;
routing i generowanie roadbooka pozostają bez zmian.

Weryfikacja: testDebugUnitTest i assembleDebug offline z max-workers=2 zakończone
powodzeniem. APK: paczki-testowe/app-debug.apk. Integracja wymaga jeszcze testu
na telefonie z zainstalowanymi DMD² i Locus: wygenerować trasę z via, nacisnąć
przycisk danej aplikacji, zatwierdzić import i porównać przebieg oraz punkty.
Sprawdzić także pętlę. Brak testu odbioru pliku przez zewnętrzne aplikacje
w JVM; przejście testów jednostkowych nie potwierdza importu po ich stronie.

Źródła: https://docs.dmdnavigation.com/dmdnext/open-with/ oraz
https://docs.locusmap.app/doku.php/manual:user_guide:tracks:import


## Roadbook MVP — etap 1: opcjonalna historia krawędzi

captureTraversals=false pozostaje domyślny, także w RouteCandidateGenerator.
W tym trybie traversals=null, bez mapy poprzedzających krawędzi i listy przejazdów.
Włączenie flagi nie zmienia decyzji routera. Mapa robocza istnieje tylko podczas
A*, wynik zachowuje jedynie wybrane krawędzie i punkty (bez referencji do grafu).
Częściowe odcinki mają sourceEdge wskazujące oryginalną skierowaną krawędź.
Identyfikacja dotyczy aktualnego grafu, bez trwałego OSM way ID i bez zmiany paczek.
locatedTraversals() leniwie podaje indeksy punktów i narastający kilometraż.
Dystans wyniku pozostaje liczony dotychczasową metodą; kilometraż instrukcji jest
sumowany do przodu i może mieć różnice zaokrągleń zmiennoprzecinkowych.

RouteTraversalTest sprawdza: częściowy przejazd w obie strony, powtarzane via,
identyczne współrzędne/dystans w obu trybach, konkretne równoległe krawędzie
przy równych kosztach, pętlę jednokierunkową, zerowy odcinek oraz indeksy GPX.
Testy są offline. checkLocalRoadRouting porównał oba tryby na trasie domyślnej:
4428 identycznych punktów, 4427 przejazdów, dystans dokładnie
100.58715812394955 km i zgodność z referencyjnym GPX. Wszystkie istniejące
przypadki miast/via i cztery południowe pętle również przeszły.

Wspólny proces kontrolny JVM z limitem 256 MiB (odczyt paczki, graf, dwa routingi,
XML referencji) miał próbkowane maksimum 220.19 MiB. To nie pomiar narzutu
samego trybu roadbook i nie wynik Androida. Porównanie RAM obu trybów na telefonie
pozostaje do wykonania po dodaniu wyboru trybu w UI. Sam generator instrukcji,
analiza odnóg i UI roadbooka nie są jeszcze zaimplementowane.


## Roadbook MVP — etap 2: instrukcje i wektorowy opis skrzyżowania

Dodano roadbook/Roadbook.kt i RoadbookGenerator.kt, bez Androida i sieci.
Model instrukcji zawiera numer, indeks GPX, pozycję, kilometraż od startu i od
poprzedniej instrukcji, manewr, kąt skrętu, wektorowe odnogi i numery via.
Kąty odnóg są względem kierunku przyjazdu: wjazd 180°, jazda prosto 0°.
Wjazd i wyjazd mogą dotyczyć jednej odnogi przy zawracaniu. Zawrócenie wymaga
odwrócenia oryginalnej krawędzi, a nie tylko dużego kąta zakrętu. Generowanie
nie zmienia grafu ani geometrii GPX. Zapisuje start/metę i skrzyżowania, także
jazdę prosto; zakręty drogi bez odgałęzień pomija. Via na zwykłym odcinku daje
notatkę VIA, a na skrzyżowaniu adnotację do istniejącej instrukcji.

Jednokrotny skan adjacency zbiera odnogi wychodzące i przychodzące, także drogi
jednokierunkowe, tylko dla węzłów odwiedzanych przez trasę. Nie tworzy pełnego
odwróconego grafu. Wynik Roadbook nie zachowuje grafu ani historii krawędzi.
RouteCandidateGenerator.generateRoadbook domyślnie false; true automatycznie
włącza historię na czas generowania, a wynik zachowuje ją tylko na osobne
captureTraversals=true. Czas notatek jest osobno w roadbookTimeMs; zwykły GPX
nie uruchamia analizy. Przełącznik i podgląd okienek będą następnym etapem.

Ograniczenia jawnie zapisane w Roadbook.warnings: brak odnóg odrzuconych przez
politykę routingu, brak interpretacji rond i scalania złożonych skrzyżowań.
Schematy bazują na najbliższych segmentach, bez nazw ulic/oznakowania i bez
wygładzania geometrii odnóg. Wynik MVP wymaga wizualnej oceny po dodaniu UI.

Weryfikacja: 217 testów JVM, assembleDebug i checkLocalRoadRouting offline,
max-workers=2, zakończone powodzeniem. Nowe testy: skrzyżowanie czteroramienne,
orientacja lewo/prawo względem wjazdu, odnoga jednokierunkowa przychodząca,
zakręt bez skrzyżowania, via na odcinku, zawracanie na częściowym odcinku,
powtórzone via i powrót przez to samo skrzyżowanie, brak historii, trasa zerowa.
Test lokalny: Beskidy, 100.58715812394955 km, 4428 punktów identycznych z GPX
referencyjnym; 429 instrukcji w 248 ms na JVM komputera. Sprawdzono monotoniczny
kilometraż i indeksy instrukcji. Wspólne maksimum pipeline 240.11 MiB przy
limicie 256 MiB obejmuje dwa routingi, notatki i XML, nie jest pomiarem narzutu
roadbooka ani wynikiem Androida. Cztery pętle i przypadki miast/via nadal przechodzą.
APK zaktualizowane w paczki-testowe/app-debug.apk; UI na tym etapie bez zmian.


## Roadbook MVP — etap 3: przełącznik i podgląd okienek

W preferencjach przed generowaniem zaznacz „Generuj również roadbook”.
Po wyznaczeniu w zakładce **Trasa** pojawia się karta z liczbą instrukcji
i dystansem. Czas analizy jest w rozwijanej diagnostyce. „Otwórz roadbook” otwiera pełnoekranową siatkę
czytaną od lewej do prawej. Adaptacyjna liczba kolumn, LazyVerticalGrid i Canvas
bez bitmap ograniczają koszt przeglądania. Dotknięcie kratki powiększa ją.
Sprawdź, czy obie strzałki są po bokach na wysokości środka schematu.
Dotknięcie powiększonego schematu lub prawej strzałki przechodzi o jedną
instrukcję dalej. Cofanie działa tylko lewą strzałką. Na pierwszej instrukcji
lewa strzałka jest nieaktywna, na ostatniej dotknięcie schematu i prawej
strzałki pozostawia widoczną metę. Szczegóły są przewijane,
żeby zachować dostęp do kontrolek przy poziomym ekranie i dużej czcionce.
Kolory pochodzą z MaterialTheme. Ostrzeżenia modelu Roadbook są widoczne nad
siatką. Nie dodano PDF ani automatycznego przełączania według GPS.

Przełącznik jest domyślnie false, blokowany w czasie zadania. Zmiana czyści
poprzedni wynik, aby wymagać ponownego generowania. Snapshot wyboru przed
asynchronicznym rozstrzyganiem punktów. Domyślny eksport GPX pozostaje bez analizy.
ViewModel trzyma wybór, rememberSaveable trzyma stan podglądu/powiększenia.
Rozszerzono istniejący test zachowania formularza przez odtworzenie właściciela
Activity o domyślne wyłączenie i zachowanie wyboru roadbooka.

Do testu na telefonie (agent nie uruchamiał emulatora ani interfejsu Android):
1. Bez zaznaczenia wygenerować trasę: brak karty roadbooka, eksport GPX działa.
2. Zaznaczyć opcję i wygenerować tę samą trasę/pętlę: otworzyć siatkę, porównać
   schematy z mapą, sprawdzić kilometraż, oznaczenia via i powroty przez skrzyżowania.
3. Powiększyć pierwszą i ostatnią instrukcję, sprawdzić nawigację między okienkami,
   zamknięcie szczegółów i siatki, przewijanie setek instrukcji.
4. Obrócić podczas generowania oraz w siatce/powiększeniu, sprawdzić ciemny motyw,
   ekran poziomy i większą czcionkę.
5. Porównać maksimum RAM i czasy tej samej trasy z opcją i bez niej. Wyniki JVM
   poprzedniego etapu nie zastępują pomiaru Androida.

Weryfikacja etapu 3: 217 testów JVM bez błędów, assembleDebug offline z
max-workers=2 zakończone powodzeniem. APK: paczki-testowe/app-debug.apk.


## Roadbook — ronda

Obsługa OSM junction=roundabout zachowana w parserze, cache v4 i paczkach v2
(GPXRD002 + uint8 0/1 po dostępie). Czytnik weryfikuje wersję i flagę, przyjmuje
również v1, lecz brak metadanych sygnalizuje ostrzeżeniem roadbooka. Stary cache
v3 nie jest używany. Nie zmieniono kosztów, kierunków, heurystyki ani kolejności
krawędzi; dodatkowy identity-set krawędzi rond tylko w trybie roadbooka.

Cały ciąg krawędzi ronda, niezależnie od podziału na ways/via, jest jedną instrukcją
ROUNDABOUT przy wjeździe. Zjazdy liczone po kolejno mijanych węzłach z dopuszczonym
wyjazdem (nie sam wlot jednokierunkowy). Wjazd pomijany na początku, uwzględniany
po pełnym objechaniu. Via wewnątrz dołączane do tej instrukcji. Wjazd na początku
lub koniec trasy na rondzie daje opis bez numeracji. UI rysuje pierścień,
wlot/wyjazd i numer zjazdu. Ograniczenie: graf nie zawiera wszystkich fizycznych
odnóg, więc numeracja może różnić się od oznakowania; komunikat jest w podglądzie.
Mini_roundabout na węzłach i złożone skrzyżowania nadal poza zakresem.

Weryfikacja: 224 testy JVM, 7 Python, assembleDebug i checkLocalRoadRouting
przeszły. RoundaboutTest obejmuje drugi/pierwszy zjazd, jednokierunkowy wlot,
podzielone ways, via na pierścieniu, start/metę w środku i pełne objechanie
z powrotem do wjazdu. Testy parsera/cache zachowują flagę; fixture v1/v2
potwierdza zgodność geometrii i metadanych. Migracja porównuje bajty oryginału
po usunięciu wyłącznie nowej flagi i kontroluje atomowość po błędzie odpowiedzi.
Test lokalny na Beskidach v2: 5 rond, 418 instrukcji / 266 ms JVM, niezmienione
4428 punktów GPX i dokładnie 100.58715812394955 km. Pętle i via nadal przechodzą.

Na telefonie pobierz dane do trasy przez **Mapy → Offline**. Wygeneruj
roadbook i porównaj rysunki rond oraz numery zjazdów z mapą. Pięć instrukcji
rond dotyczyło ówczesnej paczki Beskidów z geometrią z 19 listopada i danymi
rond z 29 listopada. Liczba instrukcji może się zmienić w kolejnych wydaniach.

## Roadbook — filtr istotnych skrzyżowań

JunctionSignificance klasyfikuje kandydatów do odrzucenia, jako potwierdzenie lub
rzeczywistą decyzję. Zachowuje skręty >=35°, rozwidlenia z konkurencyjną drogą
podobnej/wyższej kategorii i kierunkiem kontynuacji do60° (odchylenie od prosto
nie większe niż wybrane+30°), przecięcia/dołączenia większej drogi. Węzły stopnia2
jak poprzednio nie tworzą instrukcji bez via/zawrócenia. Pomija jazdę prosto obok
zwykłego T, bocznych ulic i dróg track. Potwierdzenia większych skrzyżowań na
wprost (co najmniej4odnogi, route secondary/tertiary lub wyższy, inna podobna
kategoria) pojawiają się nie częściej niż co250m od ostatniej instrukcji, poza
pierwszym potwierdzeniem po starcie. Ronda, via i zawracanie omijają filtr.
Bliskość sama nie usuwa skrętów/rozwidleń. Filtr nie zmienia GPX, routingu ani
paczek, nie tworzy sztucznych połączonych schematów. Numery i dystanse częściowe
wynikają z zachowanej listy, nie z pierwotnej liczby kandydatów.

231 testów JVM, assembleDebug i checkLocalRoadRouting offline przeszły.
Nowe testy: małe odnogi co30m, zwykłe T tej samej kategorii, dwa realne skręty
30m od siebie, łagodne symetryczne rozwidlenie, gęste większe skrzyżowania na
wprost i dalsze potwierdzenie, bliskie przecięcia większej drogi, zachowanie via,
ciągła numeracja i poprawne odległości częściowe. Istniejący test powtórnego
przejazdu przez skrzyżowanie po U-turn zaktualizowany: zbędne potwierdzenie
prosto40m po U-turn jest pomijane, sam U-turn/via zachowane.

Beskidy: 418 -> 63 instrukcje przy 5 zachowanych rondach. Dystans dokładnie
100.58715812394955 km i 4428 punktów GPX identycznych z referencją. Czas
roadbooka310ms na JVM komputera (pojedynczy przebieg, nie benchmark). Maksimum
wspólnego pipeline248.45MiB/256MiB, zawiera dwa routingi i XML, nie sam roadbook.
Na telefonie ocenić, czy zachowane są wszystkie istotne wybory i czy kategorie
OSM nie ukryły potrzebnego potwierdzenia. To heurystyka geometrii/kategorii,
bez znajomości pierwszeństwa, nazw i identyfikatora ciągłości drogi.
APK w paczki-testowe/app-debug.apk. Format paczek bez zmian w tym etapie.


## Roadbook — wjazd na drogę nieutwardzoną

RoadbookInstruction.surfaceNotice pokazuje wyróżniony komunikat w kratce i w
powiększeniu: „Wjazd na drogę nieutwardzoną”, „Start na drodze nieutwardzonej”,
„Zjazd na drogę nieutwardzoną” (rondo), ewentualnie „Odcinek nieutwardzony na
rondzie”. Identyczne kryteria unpavedSurfaces jak w routingu: unpaved, gravel,
fine_gravel, compacted, dirt, earth, ground, grass, sand, mud, pebblestone,
woodchips. highway=track i brak surface same nie uzasadniają komunikatu.
Wejście z nieznanego surface na jawny gravel również jest sygnalizowane;
komunikat nie twierdzi, że poprzednia droga miała asfalt.

Opcjonalny identity-set krawędzi nieutwardzonych budowany tylko dla roadbooka
z allowGravel=true. Przejście między kolejnymi nieutwardzonymi ways nie tworzy
powtórzonej instrukcji. Rzeczywiste wejście omija filtr istotności, w tym na
węźle stopnia2 bez bocznych dróg. Komunikat łączy się z via lub manewrem,
zjazd z ronda z jego instrukcją. Start w połowie krawędzi korzysta z sourceEdge.
Paczki i cache zawierały surface już wcześniej; nie potrzeba ich regeneracji.

UnpavedNoticeTest: wejście bez skrzyżowania, ciągłość gravel->dirt i via,
wszystkie rozpoznawane powierzchnie, brak fałszywego oznaczenia track/unknown,
wejście po nieznanym odcinku, połączenie via/komunikatu, brak indeksu w zwykłym
GPX i po wyłączeniu szutru, start na częściowej krawędzi, zjazd z ronda.
239 testów JVM i assembleDebug offline przeszły. Lokalna regresja bez szutru:
63 instrukcje, 5 rond, 4428 identycznych punktów i dystans referencyjny bez zmian.
Do sprawdzenia na telefonie: włączyć „Dopuszczaj drogi szutrowe” i „Generuj również
roadbook”, porównać lokalizacje komunikatów z oznaczeniami nawierzchni w OSM.
Nie wykonano wizualnej kontroli UI na Androidzie.

Lokalny test Beskidy z włączonym szutrem również przeszedł przy limicie JVM
256 MiB: 83 instrukcje, 3 komunikaty nawierzchni, indeks 155816 krawędzi
nieutwardzonych. To test JVM, nie pomiar pamięci telefonu.


## Archiwalny test katalogu regionów R2 i pobierania test-001

Przygotowane trzy przylegające paczki testowe i catalog/regions.json w widocznym
paczki-testowe/r2-upload. Szczegóły wysyłania: paczki-testowe/R2-INSTRUKCJA.md.
Paczek/katalogu nie opublikowano z tej sesji: brak dostępu do zapisu w R2.
Kolejność publikacji: wszystkie releases/test-001/*.gpxroads, potem katalog.
Źródła i topologia jak w macierzystej paczce Beskidów; to podział, nie poszerzenie
pokrycia. Build script odmawia deklarowania bounds poza paczką rodzicem.

W ówczesnej wersji wybierano Paczki OSM offline → Wybierz region do pobrania → Pobierz albo
Pobierz cały zestaw. Zgodnie z ostatnią decyzją użytkownika usunięto ręczny
file picker, zachowano stare prywatne pliki i ich usuwanie. Sama metoda
RoadPackStore.import nadal służy do walidowanego instalowania pobranych danych.
Katalog nie jest pobierany przy trasowaniu; samo trasowanie pozostaje offline.
Brak CORS/kluczy dla natywnego klienta HTTP. Adres publicznego r2.dev jest stałą
RoadPackDownloadClient.BASE_URL; DNS domeny bloga pozostaje bez zmian.

251 testów JVM +9Python, assembleDebug i checkLocalRoadRouting offline przeszły.
Testy katalogu: wersje, identyfikatory, ścieżki, zakresy, rozmiary, hash, referencje
wspólnych paczek. Testy klienta przez OkHttp interceptors zwracające lokalne bajty
przed transportem sieciowym: streaming/instalacja, wznowienie206, restart200,
błędne zakresy i502, hash mismatch zachowuje stary plik, anulowanie/retry,
niezgodność manifestu, konflikt sources na obszarze, katalog max1MiB, rozpoznanie
zainstalowanych danych po SHA. Brak faktycznych wywołań sieci w unit testach.
Python: zachowanie pełnej geometrii/access/direction/roundabout w sumie paczek,
niezmienne OSM IDs, odmowa pokrycia poza rodzicem. Test lokalny trzech paczek:
brak środkowej odrzucany, komplet po sortowaniu jak w aplikacji daje4428punktów
GPX i dystans100.58715812394955km dokładnie zgodny z referencją. Także istniejące
via/pętle/roadbook/tryb szutrowy przeszły. Oddzielny ręczny curl do istniejącego
R2 test-000 potwierdził Range:206, Content-Range bytes0-15/8381874 i16bajtów.

Do testu telefonu po wysłaniu czterech plików: zainstalować APK, pobrać listę,
region pojedynczy/cały zestaw, anulować i ponowić, obrócić ekran podczas transferu,
usunąć region i sprawdzić status, wyznaczyć trasę offline na trzech paczkach.
Stara pełna paczka Beskidów może maskować brak regionu — do testu granic usunąć
ją z listy aplikacji. Błędy katalogu/HTTP/SHA nie mogą zastępować dobrych danych.
Brak wizualnego testu Androida i live pobrania test-001 przed publikacją.

Ograniczenia wydania test-001 obejmowały zadanie ViewModel bez usługi w tle. Pliki .part
może usunąć system. W tym wydaniu nie było jeszcze transakcyjnej aktualizacji.
Guard odrzuca nakładające się niezgodne źródła z komunikatem o usunięciu starszych
paczek. Instalacja pojedynczej paczki atomowa jak dotychczas. Brak automatycznego
wyboru regionów do trasy dotyczył test-001. Obecny proces opisuje sekcja
[aktualizacji wydania paczek R2](#aktualizacja-wydania-paczek-r2).

Dodatkowy test blokuje mieszanie nakładających się formatów v1/v2 nawet przy
identycznych sources; anulowanie aktywnego HTTP rozpoznaje także IOException po
Call.cancel jako anulowanie zadania. Końcowe251 testów JVM i build przeszły.
Nazwę wschodniej paczki doprecyzowano do południa Krakowa; końcowe pliki/katalog
zweryfikowane ponownie pod względem SHA, manifestów i sum wszystkich fragmentów.


## Eksport do edytorów WWW

Przycisk „Otwórz ślad w gpx.studio” otwiera edytor z parametrem `files`.
Przeglądarka pobiera GPX z jednorazowego adresu na telefonie. Test w Chrome na
komputerze potwierdził pobranie syntetycznego śladu i wyświetlenie jego nazwy
w opublikowanym edytorze. Testy JVM sprawdzają kompletność pliku, ograniczenie
dostępu do strony edytora, anulowanie i wygaśnięcie adresu.

Przed testem wybierz wariant B, jeśli został znaleziony. Zanotuj dystans
i charakterystyczny fragment odróżniający go od A. Powtórz z wczytanym zapisem.

1. Wybierz **Otwórz ślad w gpx.studio**. Po powrocie do aplikacji sprawdź
   komunikat o transferze. Po dwóch minutach bez pobrania powinien pojawić
   się opis ostatniego żądania lub informacja o jego braku.
2. Przetestuj **Ręczny import pliku → gpx.studio**. Wybierz folder, a następnie
   w edytorze otwórz zapisany GPX przez **Plik → Otwórz**.
3. Wybierz **Ręczny import pliku → Mapy.com**. Po zapisie oczekuj przeglądarki,
   także gdy na telefonie jest aplikacja Mapy.cz. Po zalogowaniu zaimportuj
   zapisany plik. Aktywna wersja nie ma przycisku testowego ani formularza Workera.
4. W obu edytorach sprawdź faktyczny przebieg, via i brak prostej start–meta.
   Samo otwarcie strony lub pobranie GPX nie potwierdza importu.
5. Przy ręcznym imporcie anuluj wybór miejsca zapisu. Sprawdź, czy aplikacja
   pozostała w zakładce **Trasa** i nie otworzyła strony. Powtórz z obrotem
   podczas wyboru folderu i sprawdź komunikat po błędzie zapisu.

Opis przepływów i ograniczeń zawierają [notatki integracji](INTEGRATION_NOTES.md).

## Plan produkcyjnej siatki — 16 województw

Plan tools/road_packs/plans/poland-grid-v1.json i raport
paczki-testowe/plan-paczek-polska.md to konfiguracja i szacunki, nie gotowe pliki
ani katalog do publikacji. Planner używa extentów16 ekstraktów Geofabrik z
indeksu źródłowego zapisanego SHA. Przypisuje wspólne komórki1° do buforowanych
prostokątów województw, zgodnie z marginesem routingu12%/min0.03°. Cały buforowany
prostokąt kraju wymaga112plików, bbox48/12/56/26; część obszaru leży poza Polską.

build_grid_release.py działa tylko z kompletnym rodzicem v2 obejmującym cały plan.
Kopiuje strumieniowo niezmienione tile payloads, weryfikuje sumy, liczy prawdziwe
rozmiary/SHA, zapisuje katalog na końcu i nie nadpisuje istniejącego release ID.
Nie wygenerowano ani opublikowano plików Polski (brak źródeł PBF). Publiczny
katalog testowy pozostaje bez zmian. Rzeczywiste rozmiary i testy granic przyszłego
wydania pozostają do sprawdzenia po przygotowaniu kompletnego źródła.

Nowe4 testy Python: zachowanie bajtów fragmentów rodzica w dzieciach, realne
rozmiary/SHA i współdzielone referencje, odmowa nadpisania, niepełny source bbox
lub błędny plan nie publikują katalogu, poprawna siatka i bufor16regionów zgodny
z RoadBounds. Łącznie13 Python i251 JVM oraz assembleDebug offline przeszły.
UI opisuje ogólne regiony zamiast testowych Beskidów, rozmiary MB w1e6bajtów.
Nie zmieniono routingu ani formatów paczek/katalogu; nie testowano UI na telefonie.


## Orkiestracja właściwej budowy Polski

Preflight faktycznie sprawdził23źródła Geofabrik z30listopada:9.77GB, rozmiary,
MD5 i wspólny PBF snapshot2026-11-30T21:26:17Z. Trwające pobieranie i generowanie
opisuje README. Status/log w paczki-testowe, surowe dane w .artifacts. Nie ma
jeszcze wyniku produkcyjnego i nie zmieniono publicznego katalogu R2.

16 testów Python przeszło: nowy mały PBF z nagłówkiem, pipeline bez sieci od
odczytu źródła przez SQLite/parent do katalogu, reużycie parent/wydania, odmowa
innego snapshotu w tym samym katalogu, pobrany cached source nie używa sieci,
parsowanie pierwszego pełnego blobu nagłówka PBF. Dotychczasowe251 JVM przeszło.

ProductionRoadPackCheck jest nowym testem OPT-IN (:app:checkProductionRoadRouting),
wykluczonym z normalnych testów. Uruchomi się po realnej budowie: weryfikacja
rozmiaru/SHA/manifestów i wszystkich tilechecksums112plików,16regionów i wyznaczenie
trasy przekraczającej komórki. To nowy snapshot, nie porównujemy bitowo ze starym
GPX. MaxHeap256MiB, bez sieci/emulatora. Nie uruchomiono go jeszcze: brak plików.


## Geometryczny dobór paczek do trasy

RoadPackSelector wyznacza brakujące pliki i sumę bajtów dla query bbox. Uwzględnia
sumę zainstalowanych obszarów i współdzielone pliki. Używa RoadPackReader.covers,
więc nie ukrywa luk między paczkami za zewnętrznym prostokątem. Kontrola jest
geometryczna; instalator/czytnik nadal weryfikują źródła i rzeczywiste pliki.

UI „Dobierz dane do aktualnej trasy” wymaga rozstrzygniętych punktów, używa
RoadBounds.around dla start/meta/via i LoopPlan.bounds dla wszystkich wariantów
pętli. Komplet lokalny nie wymaga sieci. Braki pozwalają pobrać katalog jawnie i
potrzebne pliki; jeśli suma katalogu i danych lokalnych nie pokrywa całości,
nie proponuje niepełnego downloadu jako rozwiązania. Samo trasowanie offline
nie pobiera katalogu/paczek, tylko przy brakach kieruje do tej sekcji.

259 JVM (8 nowych) +18Python (2 nowe), assembleDebug offline przeszły. Przypadki:
trasa przez dwie paczki, istniejąca paczka, współdzielone refs, styk granicy,
luka w środku, legacy cover, pokrycie części obszaru spoza katalogu, via i pętla,
nieprawidłowy bbox. Python waliduje rzeczywisty zapisany plan siatki i snapshot
źródeł bez sieci. Manual-only workflow road-pack-tools.yml przygotowany i YAML
sprawdzony lokalnie; nie wykonano run w GitHub, brak cron i publikacji.

Telefon: usunąć jedną z3paczek testowych (bez starej pełnej kopii maskującej brak),
ustawić trasę Kraków–Żywiec, nacisnąć dobór danych — brak ma dotyczyć tylko usuniętej
paczki. Pobrać, sprawdzić komplet offline bez sieci; przestawić via poza obszar,
zmienić tryb na pętlę i sprawdzić przeliczenie sugestii. Przy braku pokrycia
katalogu nie pobierać innych plików bez wyraźnego wyboru regionu przez użytkownika.
Nie zmieniono algorytmu wyznaczania trasy. Nie wykonano testu UI na Androidzie.

### Podstawa granic państw

`borders/CountryBoundaryTest` i `CountryBoundaryReaderTest`: 16 izolowanych testów,
bez sieci. Wnętrze/granica/zewnętrze, wyjazd-powrót w wklęsłym wielokącie,
wąska enklawa, wyspy, styczność i jazda po granicy, orientacja pierścieni,
niejednoznaczny kraj, walidacja formatu/pochodzenia oraz limity czytnika.
Dane są syntetyczne; nie potwierdzają zgodności rzeczywistych granic z drogami.
Mechanizm nie jest jeszcze podłączony do routera. Kontrakt: `docs/BORDERS.md`.

### Rzeczywista granica Polski — opcjonalnie

```sh
python -m pip install -r tools/road_packs/requirements-boundaries.txt
python -m unittest discover -s tools/road_packs -p 'test_*.py'
./gradlew :app:testDebugUnitTest :app:checkCountryBoundaries :app:assembleDebug --offline --max-workers=2
```

Wymaga lokalnie wygenerowanych danych w `paczki-testowe/granice-polska/` oraz
paczek `paczki-testowe/r2-production-upload/`. Normalne testy nie wymagają tych
plików. 276 zwykłych JVM +1 real-data check, 25Python przeszły. Nowy test porównuje
klasyfikację gęstej indeksowanej geometrii z rzadką geometrią o tym samym kształcie:
otwory, brzegi, styczność i deterministyczne losowe odcinki. Python sprawdza także
niekompletne odwołania, odwrócone drogi, topologię i rozdzielenie UE/Schengen.

Pomiar referencji na komputerze: odczyt JSON ~128ms, klasyfikacja 4427 odcinków
~47.4ms po indeksie (przed nim ~13.85s). Snapshot OSM 2026-11-30, granica Polski
68k pozycji. Pomiary JVM/256MiB heap, **nie Android**; test zawiera też graf i trasę.
Nie uruchamia ograniczenia routingu; referencja pozostaje 4428 punktów/100.587km.

### Aktywna opcja Schengen

`SchengenBorderPolicyTest`: 10 dodatkowych izolowanych testów. Domyślne pozostanie
w kraju startu, leniwy odczyt PL, włączenie sumy obszarów, brak skoków przez obcy
teren, odrzucenie zagranicznego via, filtrowanie obu kierunków, brakujące węzły,
jednokierunkowość, fragmenty snap, via i pętla. Cache komórek porównany z dokładną
geometrią na2000 deterministycznych odcinkach; maleńka enklawa wewnątrz komórki
nie może być przeoczona.

Końcowy wynik: **286 zwykłych JVM +5 real-data +27Python**, assembleDebug OK.
Real-data check weryfikuje sumy SHA zasobów, snapshot, referencję4428pkt/100.587km
oraz rzeczywiste krawędzie przecinające PL-DE, PL-CZ, PL-SK i PL-LT. Przy false
krawędź znika z grafu, przy true da się przejechać; RU/BY/UA nadal odrzucone.
Dane granic w app assets, paczki drogowe tylko do testów opcjonalnych.

Na telefonie sprawdzić oba stany przełącznika przy tej samej trasie przygranicznej,
via/pętlę w jej pobliżu oraz pamięć i czasy. Zmiana flagi unieważnia stary wynik;
brak granicznych dróg w pobranym obszarze nadal może uniemożliwić połączenie.
Nie testowano jeszcze wizualnie UI nowej opcji ani rzeczywistego RAM na Androidzie.

### Regresja odczytu produkcyjnych paczek

```sh
./gradlew :app:testDebugUnitTest :app:profileRoadPackRead :app:checkCountryBoundaries :app:assembleDebug --offline --max-workers=2
```

`profileRoadPackRead` wymaga lokalnych plików produkcyjnych i starego Beskidy;
nie pobiera danych, nie działa w zwykłej suite, heap256m. Sprawdza referencję
4428punktów/100.58715812394955km dla każdego odczytu. Przed poprawką produkcja:
24fragmenty,57.91MB decoded,~2237ms JVM. Po poprawce15fragmentów,35.45MB,
9duplikatów pominiętych; pierwszy odczyt wybranych4paczek~1224ms. StanJIT/cache
wpływa na wynik — bez obietnicy analogicznej poprawy na telefonie.

Nowe izolowane testy potwierdzają odczyt identycznych tile tylko raz, ponowną
walidację wybranych paczek i dekodowanie20krefs oraz UTF8 przez okno64KiB.
Dotychczasowe testy złych sum/wersji, konfliktów węzłów, brakujących węzłów,
V1/V2 i dużych64bitIDs nadal obowiązują. Brak pełnego bufora64MiB per tile.
Na telefonie podać: czasGranice, manifesty, odczyt/dekodowanie/SHA, scalanie,
liczbę paczek i fragmentów/skipped oraz RAM. StanSchengen=false dla porównania.

### Kompaktowe węzły, pominięcie zbędnych kontroli grafu i eksport jednego śladu

```sh
./gradlew :app:testDebugUnitTest :app:profileRoadPackRead :app:checkCountryBoundaries :app:assembleDebug --offline --max-workers=2
./gradlew :app:testDebugUnitTest :app:checkLocalRoadRouting --offline --max-workers=2
```

Wynik:296 zwykłych JVM, profil,5realboundary checks, local routing check i buildOK.
TileNodeTableTest obejmuje dokładne E7, IDpowyżej2^53, klucze z takim samym
Long.hashCode, duplikaty, pustą tabelę i brak przepełnienia. Istniejące testy
uszkodzeń/SHA/konfliktów/geometry nadal przechodzą. Profil porównuje TERAZ pełne
listy punktów, nie tylko licznik i dystans, między produkcją i starym Beskidy.

Testy dowodu obszaru grafu: nullfilter tylko dla rzeczywistej obwiedni w całości
wewnątrz; enklawa ukryta w środku i geometria pełnej drogi wykraczająca poza
requestbounds wymuszają dokładne sprawdzanie. Porównana kolejnośćkrawędzi iich
wartości z wymuszonym dotychczasowym filtrem. Real4granice nadal blokowane przy
wyłączeniu, dozwolone przy włączeniu. Na domyślnej trasie dowód obszaru się udał.

GPX: test5via sprawdza7 nazwanych wpt i tylko1trk/1trkseg, brak rte/rtept. Osobny
przypadek łamanej geometrii sprawdza wszystkie współrzędne w kolejności bez
bezpośredniej dodatkowej trasy start-meta. LocalRoadRoutingCheck potwierdził
4428punktów w rzeczywistym GPX i dystans bit-for-bit z referencją, via/pętle iroadbook.
Na telefonie trzeba GPX wyeksportować ponownie; starsze pliki nie są zmieniane.

Nie wyciągać dużego przyspieszenia telefonu z nowego odczytu JVM1168ms wobec
poprzednich1224ms: różnica mała, stanJIT/cache różny. Główny oczekiwany efekt to
mniej alokacji, primitiveLong lookups i brak kontroli peredge w krajowym obszarze.
Rzeczywisty RAM i czasy wymagają pomiaru naART. A*pozostaje bez zmian.

Pomiar telefonu po tym etapie (użytkownik,2026-12-05): maxRAM147MB, total18s,
przygotowanie9s=granice0.6s+odczyt8.4s; graf4s, snap3.5s, A*1.5s.
Odczyt/decode/SHA6s, scalanie2.3s. Wcześniej167MB/28s, dane13s/graf7s/snap5.5s.
Obserwowana poprawa total~36% i maxRAM~12%; ręczne próby bez kontrolowanych
warunków. A*pozostaje niezmienione. Sprawdzenie ponownego eksportu i importu GPX
nie zostało jeszcze potwierdzone przez użytkownika.

### Ponowne wykorzystanie slotów i nazw nawierzchni

Końcowe sprawdzenie etapu:301 zwykłych JVM, profileRoadPackRead,
5checkCountryBoundaries, checkLocalRoadRouting oraz assembleDebug przeszły.
Nie wymaga aktualizacji paczekR2.

Scalanie używa IntArray slotów zdekodowanych refs; istniejące drogi porównuje bez
kopii LongArray. BitSet sprawdza każdy node tylko raz per tile, ale w każdym
kolejnym tile współrzędne porównywane są na nowo. Test konfliktów sprawdza wszystkie
pola użyte przy reuse: typdrogi, oneway, access, rondo, surface i kolejnośćID.
Niewystępujący node odrzuca nawet drogę poza querybbox. Test20krefs przechodzi
z raportem pominiętych powtórzeń. Dotychczasowy konflikt współrzędnych nadal wykryty.

SurfaceTagDecoderTest: kolizjeASCIIhash nie mogą podmieniać nawierzchni; Unicode
zachowany dokładnie, nieużywany ogon bufora pomijany, wadliweUTF8 zgłasza błąd
również po trafieniu wcache dla poprzedniego tagu. Cache256 ograniczony, perread.

Referencja bez zmian punkt po punkcie, 4428pkt i100.58715812394955km. JVM pierwszy
read~1074ms wobec poprzednich1168ms — mała różnica, nie gwarancja efektuART.
Defaultliczniki:588942nodechecks/57652skippedrefs/852reusedways. Na telefonie
porównać z18s/147MB, decode6s, merge2.3s; nie wywodzić RAM z rozszerzonego
JVMcheck237MiB obejmującegoXML/roadbook i nieposprzątane obiekty.

## Wyznaczanie etapami przez via

1. Na trasie otwartej dodaj co najmniej jeden punkt via i wybierz Etapami.
2. Wygeneruj trasę. Sprawdź wspólny punkt śladu na każdym via, numerację pinezek i cały ślad na mapie.
3. W zakładce Trasa rozwiń diagnostykę i sprawdź czas, liczbę węzłów i dróg oraz maksimum RAM i faz każdego etapu. Liczniki zbiorcze sumują odczyty etapów.
4. Zapisz GPX i sprawdź jeden ślad bez prostych łączników. Z roadbookiem sprawdź rosnący kilometraż, numerację Via i jedną instrukcję startu i mety.
5. Powtórz z pięcioma via i z obrotem ekranu podczas obliczeń. Brak paczki lub połączenia w późniejszym etapie powinien wskazać etap i pozostawić aplikację bez wyniku częściowego.
6. Porównaj Całość i Etapami na tym samym telefonie, paczkach i ustawieniach. Na starszym urządzeniu sprawdź Kraków–Radom z via w Kielcach. Pojedynczy etap nadal może przekroczyć pamięć urządzenia.

Testy automatyczne działają offline. Test produkcyjny sprawdza etapy Kraków–Żywiec i Kraków–Kielce–Radom na lokalnych paczkach. Test JVM nie zastępuje pomiarów Androida.

## Przydział sterty largeHeap

Po aktualizacji APK i ponownym uruchomieniu aplikacji wygeneruj trasę w trybie Całość. W diagnostyce odczytaj standardowy i rozszerzony przydział Androida oraz rzeczywisty limit sterty z pomiaru. Powtórz Kraków–Kielce i Kraków–Radom przy tych samych punktach, paczkach i ustawieniach. Zanotuj maksimum sterty, limit i czas. Testy JVM nie potwierdzają przydziału Androida na telefonie.

## Klawiatura i przełączanie zakładek

Na ekranie Planer dotknij pola Start, Meta lub Via, aby otworzyć klawiaturę. Przejdź do zakładek Mapy, Trasa, Zapisane i Opcje. Klawiatura powinna zniknąć, a obszar treści wrócić do pełnej wysokości. Powtórz kilka razy oraz po zmianie motywu i obrocie ekranu. Sprawdź również automatyczne przejście do zakładki Trasa po wygenerowaniu trasy.

Zgłoszony na Nokii czarny prostokąt pojawiał się na wszystkich zakładkach i miał rozmiar zbliżony do klawiatury. Sekwencja odtworzenia nie została ustalona. Poprawka jawnie ustawia adjustResize, usuwa fokus i chowa IME po zmianie zakładki oraz stosuje ustawienia pasków systemowych przy zmianie motywu.

## Ostrzeżenie zasobów i obowiązkowe etapy

- Dla sterty 512 MiB sprawdź ostrzeżenie od 1 500 000 węzłów lub 160 000 dróg. Dopuszczone po potwierdzeniu są wartości do 1 924 347 węzłów i 212 770 dróg włącznie. Powyżej dowolnej granicy obowiązują etapy. Diagnostyka w zakładce Trasa pokazuje progi obliczone dla rzeczywistej sterty urządzenia.
- Z zaznaczonym roadbookiem wybierz Wyznacz GPX mimo ryzyka. Wynik powinien zawierać ślad i ostrzeżenie, a roadbook być wyłączony. Czas wyniku pomija oczekiwanie na decyzję.
- Wybierz Podziel na etapy. Aplikacja powinna wrócić do planowania z włączonym trybem Etapami. Bez via automatyczny podział pozwala od razu wyznaczyć trasę. Dotychczasowe via mają pozostać na miejscu.
- Przy twardym odcięciu sprawdź brak przycisku kontynuacji generowania w całości. Zmniejsz etap, jeśli komunikat wskazuje jego numer. Sprawdź również za dużą pętlę.
- Anuluj ostrzeżenie przyciskiem Wstecz i powtórz generowanie. Obróć telefon z otwartym dialogiem. Interfejs powinien wrócić do możliwości planowania lub zachować oczekiwanie na decyzję odpowiednio do działania.
- Powtórz online i offline. Odczyt danych odbywa się przed kontrolą grafu; również przy dopuszczeniu trasy nadal możliwy jest OOM.

## Aktualizacja wydania paczek R2

1. Na nowym APK ze starymi mapami otwórz Mapy → Offline. Po publikacji nowego katalogu powinien pojawić się baner Dostępna aktualizacja map i aktualne wydanie. Powrót na ekran sprawdza katalog ponownie; ręczny przycisk wymusza też sprawdzenie lokalnych plików.
2. Wybierz Zaktualizuj pobrane mapy i sprawdź zachowanie wcześniej pobranego obszaru przy zmianie siatki. Zestaw aktywny ma zmienić się po pobraniu i weryfikacji wszystkich wybranych plików.
3. Anuluj pobieranie i ponów. Stare mapy mają działać po anulowaniu, a dostępne części cache służyć do wznowienia. Obrót ekranu podczas pobierania zachowuje zadanie ViewModel.
4. Wybierz kolejny region przy dostępnej aktualizacji. Potwierdzenie ma uwzględniać rozmiar aktualizacji istniejących obszarów i nowych map.
5. Odśwież katalog bez zmiany jego zawartości oraz po błędzie sieci. Przyciski powinny wrócić do aktywnego stanu po sprawdzeniu lub błędzie. Tryb offline pozostaje używalny bez internetu.
6. Po sukcesie sprawdź Mapy aktualne, marker wydania i generowanie domyślnej trasy.

Testy automatyczne działają bez sieci. Weryfikują przekazanie nowego katalogu przez interceptor HTTP, migrację wersji paczek, integralność, anulowanie i odzyskiwanie katalogu po symulowanym przerwaniu publikacji.

### Grupowanie pobranych regionów (2026-12-11)

- Pobierz Łódzkie, Małopolskie, Mazowieckie, Opolskie, Podkarpackie, Śląskie i Świętokrzyskie na czystym zestawie map. Po rozwinięciu pobranych map oczekiwane jest siedem nagłówków; wspólny plik występuje tylko raz. Dla r01 jest to 110 plików.
- Uruchom aplikację ponownie bez internetu: po zapisaniu metadanych katalogu grupowanie powinno pozostać takie samo.
- Pobierz tylko brakujące dane trasy bez pełnego regionu: takie fragmenty mogą trafić do Pozostałych map. Wcześniejsze pliki nie są automatycznie usuwane.
- Testy JVM InstalledPackAreasTest oraz RoadPackUpdatesTest obejmują niepełne sąsiednie regiony, brak duplikacji, preferencję dominującego regionu w kompletnym zestawie i brak rozszerzania aktualizacji niezmienionych ID przez nakładające się pliki.

## Zakładka Zapisane

- Na pustej liście użyj „Zaplanuj trasę”. Wygeneruj trasę, w zakładce „Trasa” wybierz „Zapisz trasę”, zmień nazwę, anuluj i sprawdź, że wynik pozostał. Ponownie otwórz zapis i zatwierdź.
- Porównaj nazwę, dystans, lokalną datę zapisu i rozmiar pliku GPX. Zapisz drugą trasę o tej samej nazwie. Oba wpisy powinny pozostać niezależne, nowszy na górze.
- Rozwiń i zwiń wpis, otwórz kolejny, sprawdź podgląd całego śladu, punktów via i pętli. Przesuwanie mapy nie może zmieniać pinezek planera. Sprawdź obrót, zmianę zakładki i tryb ciemny.
- Po restarcie offline sprawdź miniatury i pełny ślad. Podkład mapy może wymagać internetu. Zapisz kopię GPX w wybranym folderze, sprawdź ślad i brak dodatkowej prostej start–meta. Anuluj usunięcie, potem potwierdź. Kopia i drugi wpis powinny pozostać dostępne.
- Testy JVM `SavedRouteStoreTest` używają wyłącznie tymczasowych katalogów i danych syntetycznych.

## Wczytanie trasy i roadbooka

- Zapisz trasę z roadbookiem, następnie inną bez niego. Po restarcie i bez dostępu do sieci wybierz w pustej zakładce Trasa „Wczytaj z zapisanych”. Rozwiń wpis z oznaczeniem Roadbook, wybierz „Wczytaj trasę z roadbookiem”. Oczekuj przejścia do zakładki Trasa bez uruchamiania wyznaczania.
- Porównaj ślad, nazwę, dystans, liczbę i treść instrukcji, symbole rond, via i szutru. Sprawdź otwieranie kratki, nawigację po instrukcjach i eksport GPX. Nie powinno być diagnostyki z nieistniejącego pomiaru.
- Wybierz inny wpis i anuluj podmianę. Bieżące punkty i roadbook muszą pozostać. Powtórz, potwierdź i sprawdź, że poprzedni roadbook zniknął. Oba zapisy pozostają na liście.
- W Planerze sprawdź odtworzenie punktów, trybu etapowego, kierunku i celu pętli dla nowych zapisów. Starsze wpisy zawierają tylko ślad i punkty GPX. Samo rozwijanie listy nie zmienia planera.
- Testy JVM `SavedRouteRestoreTest` obejmują starszy format, brak i uszkodzenie roadbooka, podmianę, anulowanie, pętle oraz zgodność instrukcji i ponownie wyeksportowanego śladu.

## Alternatywy po wyznaczeniu trasy

[Zasady przyjmowania wariantów](ALTERNATIVES.md) obowiązują dla paczek i Overpass.
`RouteAlternativesTest` obejmuje m.in. zachowanie projekcji via, wspólne odcinki,
wykluczenia dróg, pętle, przerwanie pracy i zmianę aktywnego roadbooka.
`ProductionRoadPackCheck` ponownie buduje graf dla każdej z trzech tras
referencyjnych, a następnie wymaga jednej lub dwóch alternatyw z roadbookiem
dla każdej trasy. Sprawdza start, metę, ostatnią instrukcję, granice i pokrywanie
się śladów. Dla dowolnej trasy użytkownika brak propozycji jest poprawnym wynikiem.

- W Planerze wybierz zwykłą trasę Kraków–Żywiec z roadbookiem, z paczek przy wyłączonej sieci. W zakładce Trasa sprawdź kilometraż i liczbę instrukcji. Wybierz „Znajdź alternatywy” i anuluj. Pierwotny wynik i roadbook powinny pozostać dostępne.
- Ponów wyszukiwanie. Zmień zakładkę i obróć ekran podczas zadania. Na mapie porównania powinno być widać wszystkie znalezione ślady. Wybierz kolejno B, C (jeśli dostępny) i A. Sprawdź kolor i dystans, roadbook, podgląd w Planerze oraz plik GPX zapisany lub udostępniony z każdego wariantu. Zapisany jest pojedynczy wybrany wariant. Po jego odczycie z Zapisanych nie proponujemy alternatyw.
- Spróbuj edycji po wybraniu B. Anuluj ostrzeżenie i sprawdź, czy lista i zaznaczenie zostały zachowane. Potwierdzenie edycji ma usunąć wszystkie warianty z podglądu.
- Sprawdź ręczne via na odcinku drogi. Warianty otwarte muszą mieć identyczne dopasowanie startu, mety i wszystkich via. Dla pętli ze Skawiny, 100 km na południe, porównaj różne automatyczne via, domknięcie i brak zawracania przy punktach pomocniczych. Bez zaznaczenia roadbooka żaden wariant nie powinien go mieć.
- Przy braku innych dróg nie oczekuj sztucznych objazdów. Przy błędzie drugiego odczytu, w tym po utracie sieci bez cache, A pozostaje dostępna. Sprawdź brak przycisku przy ostrzeżeniu o zasobach, także na pojedynczym etapie.
- Warianty B/C pokazują łączny czas i szczyt sterty wspólnego wyszukiwania. Zmierz osobno A i wyszukiwanie z tymi samymi ustawieniami na telefonie. Testy JVM na paczkach w `checkProductionRoadRouting` sprawdzają także przebieg po ponownym odczycie, granice PL i kompletność roadbooków.

### Alternatywy etapowe i automatyczny podział

1. Kraków–Kielce–Radom z ręcznym via w Kielcach i wyłączonym dodatkowym podziałem powinien dać dwa etapy. Porównaj A, B i C, jeśli są dostępne. Sprawdź identyczne położenie via i odrębne roadbooki.
2. Usuń via i wybierz Kraków–Warszawa w trybie Etapami. Sprawdź liczbę automatycznych podziałów, jeden ciągły ślad i brak dodatkowych punktów Via w GPX i roadbooku.
3. Na tej samej trasie dodaj Radom i zaznacz **Dziel też długie odcinki automatycznie**. Sprawdź, czy Radom jest jedynym via we wszystkich wariantach. Zapisz B, wczytaj i sprawdź punkty oraz tryb podziału w Planerze.
4. Przerwij szukanie na późniejszym etapie. A powinna pozostać dostępna z kompletnym roadbookiem. Powtórz bez roadbooka. Zanotuj maksimum sterty, liczbę etapów i czas dla A oraz osobno dla wyszukiwania wariantów.
5. Przy brakującej paczce sprawdź numer etapu i propozycję doboru map. Plik wspólny dla kilku etapów ma być liczony tylko raz.

`StagedAlternativesTest` używa małych grafów bez sieci. `checkProductionRoadRouting`
obejmuje wszystkie trzy scenariusze na lokalnych paczkach i sprawdza również
kierunek przejazdu po obu stronach automatycznych łączeń. Liczba etapów i dystans
mogą się zmieniać z limitem sterty, wydaniem map i położeniem pinezek.
