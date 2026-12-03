# Wydanie testowe regionów — test-001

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
