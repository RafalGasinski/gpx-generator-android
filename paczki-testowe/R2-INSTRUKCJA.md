# Publikacja paczek R2

**Automatyczny upload działa.** 13 grudnia 2026 potwierdzono go na rzeczywistym
R2: 2 małe paczki syntetyczne i 2 katalogi, pełne odczyty/hash oraz ponowienie
publikacji bez zmiany produkcyjnego katalogu. Zestaw testowy pozostał pod
`tests/r2-smoke-20261213T133352Z-1a801861/`; nie służy do realnego trasowania.

## Standardowa ścieżka: skrypt zamiast ręcznego uploadu

Z katalogu projektu, po instalacji zależności i uzupełnieniu głównego `.env`:

```sh
set -a
source .env
set +a
.venv-road-packs/bin/python tools/road_packs/release_local.py update --publish
```

To pobranie świeżych danych, budowa, walidacja i upload w jednym przebiegu.
Sam upload gotowego zestawu, bez budowania ponownie:

```sh
.venv-road-packs/bin/python tools/road_packs/release_local.py publish paczki-testowe/r2-production-upload
```

`publish --dry-run <folder>` (lub `<folder> --dry-run`) sprawdza lokalny zestaw
bez kontaktu z R2. Pełna [krótka instrukcja wydawania](../tools/road_packs/INSTRUKCJA.md)
opisuje zależności, klucze, wznowienie i test połączenia. `.env` nie jest automatycznie
wczytywany przez `release_local.py`; nie umieszczaj kluczy w repozytorium lub APK.

Skrypt publikuje paczki, archiwalny katalog wydania, a aktywny katalog na końcu.
Sprawdza SHA lokalnie, przez S3 i publiczny adres; poprawne istniejące pliki
wykorzystuje ponownie. Nie usuwa starych wydań i nie nadpisuje innych danych
pod istniejącym ID. Automatyczny upload jest lokalnym poleceniem operatora;
nie oznacza jeszcze harmonogramu CI ani automatycznego pobierania w aplikacji.

## Przygotowane wydanie pl-2026-11-30-r01

Dane OSM pochodzą z 30 listopada 2026. Rewizja `r01` zawiera poprawiony podział
209 paczek współdzielonych przez 16 województw, łącznie 734 261 883 B.
Pliki przygotowane do wysłania znajdują się w `paczki-testowe/r2-production-upload/`.

Do publikacji użyj powyższego `publish paczki-testowe/r2-production-upload`.
Przy ponowieniu już opublikowanego identycznego wydania skrypt zweryfikuje pliki
i nie będzie wysyłał ich ponownie.

W aplikacji zainstaluj aktualne `paczki-testowe/app-debug.apk`, otwórz
**Mapy → Offline → Sprawdź aktualizacje map**. Jeśli katalog wskazuje inne wydanie,
pojawi się możliwość aktualizacji pobranych map. Ponowna publikacja identycznego
wydania nie powinna tworzyć pozornej aktualizacji.

Docelowe klucze w R2 mają postać:

```text
releases/pl-2026-11-30-r01/<id-paczki>.gpxroads
releases/pl-2026-11-30-r01/regions.json
catalog/regions.json
```

Dwa pliki `regions.json` są celowe: ten w `releases/` jest niezmienną kopią
katalogu danego wydania, a `catalog/regions.json` wskazuje bieżące wydanie i jest
jedynym katalogiem pobieranym przez aplikację. Kopia pomaga w kontroli i rollbacku.

Publiczny katalog pozostaje pod adresem
[regions.json](https://pub-34b7de26cef34ecd9f42c7ec51c2f8a3.r2.dev/catalog/regions.json).
Nazwa lokalnego folderu `r2-production-upload` służy do organizacji plików na komputerze.
Publikator zachowuje klucze `releases/…` i `catalog/…`, bez nazwy lokalnego folderu.

Nowa aplikacja dobiera odpowiedniki pobranego obszaru z aktualnego katalogu,
również przy zmianie siatki paczek. Pobieranie i sprawdzanie poprzedzają wymianę
całego aktywnego zestawu. Anulowanie przed zatwierdzeniem zachowuje stare mapy.
Aktualizacja może wymagać dodatkowego miejsca na nowe pliki. Wznowienie korzysta
ze zweryfikowanych części w cache, jeśli system ich nie usunął.

Starsze wydanie `releases/pl-2026-12-01/` służy jako dotychczasowe wydanie i możliwość
przywrócenia starszego katalogu. Zestaw roboczy `pl-2026-12-02` został uporządkowany
pod nową nazwą; jego paczki zachowują te same bajty i sumy kontrolne.

## Ręczny upload — wariant awaryjny

1. Wyślij wszystkie pliki `releases/<wydanie>/*.gpxroads`.
2. Wyślij katalog wydania jako `releases/<wydanie>/regions.json`.
3. Dopiero po sprawdzeniu plików podmień aktywny `catalog/regions.json`.
4. Dla aktywnego katalogu ustaw `Cache-Control: no-cache`, dla niezmiennych plików
   `Cache-Control: public, max-age=31536000, immutable`.

Zwykle wykonuje to automatycznie skrypt. Nie podmieniaj ręcznie zawartości
opublikowanych paczek pod tym samym identyfikatorem; wybierz nową rewizję.

# Archiwalna instrukcja test-001

Poniższy opis dokumentuje dawny ręczny etap. Nie jest aktualną instrukcją wydania;
dzisiejszy proces i udany test automatycznego uploadu opisano powyżej.

## Wydanie testowe regionów — test-001

Gotowe pliki są w katalogu `paczki-testowe/r2-upload`.
To zawartość do wysłania do istniejącego bucketa R2, nie pliki już opublikowane.
Nie mam dostępu do zapisu w Twoim koncie Cloudflare.

## Kolejność wysyłania

Najpierw wyślij trzy paczki, zachowując dokładnie te klucze w buckecie:

| Klucz | Rozmiar |
| --- | ---: |
| releases/test-001/beskidy-zachod.gpxroads | 2 648 617 B |
| releases/test-001/beskidy-centrum.gpxroads | 2 382 552 B |
| releases/test-001/beskidy-wschod.gpxroads | 3 424 428 B |

Dopiero po zakończeniu wysyłania wszystkich paczek wyślij katalog:

`catalog/regions.json`

Wysyłamy zawartość folderu r2-upload: adresy nie powinny zawierać dodatkowego
fragmentu `/r2-upload/`. Stary plik releases/test-000/beskidy-test.gpxroads może
pozostać na serwerze. W katalogu nie wpisuj ręcznie innych rozmiarów ani SHA.

Katalog pod publicznym adresem:

https://pub-34b7de26cef34ecd9f42c7ec51c2f8a3.r2.dev/catalog/regions.json

Przykład adresu paczki:

https://pub-34b7de26cef34ecd9f42c7ec51c2f8a3.r2.dev/releases/test-001/beskidy-zachod.gpxroads

To testowy endpoint r2.dev. DNS domeny bloga pozostaje bez zmian.

## Test w aplikacji

1. Zainstaluj paczki-testowe/app-debug.apk.
2. W „Źródło danych drogowych” wybierz „Paczki OSM offline”.
3. Naciśnij „Wybierz region do pobrania”. Lista pobierana jest jawnie, nie przy
   każdym uruchomieniu aplikacji i nie podczas trasowania.
4. Pobierz region osobno lub wybierz „Pobierz cały zestaw”. Trasa domyślna
   Kraków–Żywiec wymaga wszystkich trzech regionów.
5. Do testu samego podziału usuń z listy aplikacji starą pełną paczkę Beskidów,
   jeśli nadal jest zainstalowana. Jej pokrycie mogłoby zamaskować brak regionu.
6. Wyznacz trasę offline. Referencja bez szutru: 100.58715812394955 km,
   4428 punktów GPX; test JVM potwierdził identyczność geometrii.
7. Sprawdź anulowanie/powtórzenie pobierania oraz obrót ekranu w trakcie.
   Odczytane części są zachowywane w cache; system może ten cache usunąć.

Ręczny wybór pliku z telefonu został usunięty zgodnie z decyzją użytkownika.
Pobieranie używa dotychczasowej wewnętrznej walidacji i atomowego zapisu paczek.
Istniejące prywatne paczki pozostają do użycia/usunięcia, nie są kasowane automatycznie.

## Dane i ograniczenia etapu

Trzy regiony to podział znanej kompletnej paczki, nie nowe województwa:
- zachód: 49.64,19.09,50.05,19.45;
- centrum: 49.64,19.45,50.05,19.80;
- wschód: 49.64,19.80,50.05,20.15.

Geometria z PBF 19 listopada, oznaczenia rond z 29 listopada, jak w dotychczasowej
paczce. Wszystkie pliki mają wspólne źródła i zachowane identyfikatory OSM.
Aplikacja sprawdza SHA-256, rozmiar i manifest, następnie weryfikuje sumy fragmentów
przed aktywacją. Błąd pobierania nie zastępuje dobrej zainstalowanej paczki.
Wznowienie korzysta z HTTP Range; gdy serwer zwraca cały plik, pobieranie rusza
od początku. Ponowne pobranie już zainstalowanego poprawnego pliku jest pomijane.

Nie ma jeszcze transakcyjnej aktualizacji całego zestawu do nowej daty ani
pobierania w systemowej usłudze po zamknięciu procesu. Zadanie działa w ViewModel
(przetrwa obrót), a po przerwaniu można je ponowić. Instalacja niezgodnego czasowo
zestawu obok nakładających się starych danych jest blokowana: należy usunąć stare
paczki wskazane w komunikacie. Automatyczny dobór regionów do trasy to kolejny etap.

## Przygotowanie kolejnego zestawu lokalnie

Z katalogu projektu, Python 3.9 lub nowszy:

```sh
python3.9 tools/road_packs/build_test_release.py \
  paczki-testowe/beskidy-test.gpxroads paczki-testowe/r2-upload
```

Nie uruchamiaj ponownie po publikacji test-001, aby zmienić jego zawartość pod
istniejącymi adresami. Kolejne wydanie powinno mieć nowy identyfikator w skrypcie
(np. test-002); katalog publikujemy na końcu. Script działa offline i korzysta
ze standardowej biblioteki Pythona; nie potrzebuje pyosmium do podziału paczki.
