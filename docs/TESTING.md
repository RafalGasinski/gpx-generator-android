# Testy rdzenia

Uruchomienie lokalnych testów JVM:

```sh
./gradlew :app:testDebugUnitTest
```

Testy w `app/src/test` korzystają z małych grafów OSM tworzonych w pamięci.
Nie wywołują Overpass, geokodera ani usług Androida. Nie wymagają telefonu,
emulatora, uprawnień do sieci ani aktualnych danych OSM. Pierwsze przygotowanie
środowiska Gradle może wymagać pobrania narzędzi i zależności, w tym JUnit;
samo wykonanie testów nie korzysta z sieci. Po przygotowaniu zależności można
użyć opcji `--offline`.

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
teraz z dopasowanych punktów na drogach. Wybrane pinezki pozostają na mapie,
a podsumowanie pokazuje ich odległość od początku/końca śladu. Limit dopasowania
wynosi 200 m (`RoadRoutePlanner.MAX_SNAP_DISTANCE_KM`). Nie oznacza on, że dojazd
od pinezki jest możliwy; takiego dojazdu nie dopisujemy do śladu.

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
obszaru poza cache lub dotychczasowego resetu czyszczącego cache.

Nie wykonano testów z publicznymi serwerami ani pomiarów na telefonie. Kolejność
jest początkową preferencją, nie potwierdzonym benchmarkiem. Obszar i zakres
zapytania nie zostały zmniejszone; przyszłe decyzje o wielkości pobierania powinny
korzystać z zebranej diagnostyki. Wskaźnik RAM wymaga nadal osobnej poprawki.

Źródła: [operator Private.coffee](https://overpass.kumi.systems/),
[limity i błędy Overpass](https://dev.overpass-api.de/overpass-doc/en/preface/commons.html).
