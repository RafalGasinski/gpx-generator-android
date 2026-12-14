# Wydawanie paczek drogowych — budowa i automatyczny upload R2

Automatyczny upload działa. **13 grudnia 2026** potwierdzono go na rzeczywistym
R2: zapis małego wydania, odczyt przez S3 i publiczny URL, kontrola SHA-256 oraz
ponowienie publikacji. Użytkownik potwierdził obecność plików w panelu.
Pełnego nowego wydania Polski nie zbudowano ani nie opublikowano w ramach tego testu.

Polecenia uruchamiaj w Terminalu z głównego katalogu projektu.

## 1. Przygotowanie jednorazowe

Jeśli `.venv-road-packs` już istnieje, pomiń pierwsze polecenie.
Do pełnej budowy potrzebne są zależności granic/OSM oraz publikatora:

```sh
python3.9 -m venv .venv-road-packs
.venv-road-packs/bin/python -m pip install -r tools/road_packs/requirements-boundaries.txt -r tools/road_packs/requirements-publish.txt
```

W głównym `.env` ustaw `R2_ENDPOINT_URL`, `R2_BUCKET`, `R2_PUBLIC_BASE_URL`,
`AWS_ACCESS_KEY_ID` i `AWS_SECRET_ACCESS_KEY`. Klucze pochodzą z tokenu R2
**Object Read & Write**, ograniczonego do bucketa paczek. Alternatywą dla pary
kluczy w `.env` jest lokalny profil AWS wybrany przez `AWS_PROFILE`.
Wzór publicznej konfiguracji: [.env.example](.env.example).
Sekrety pozostają lokalnie; `.env` jest ignorowany przez Git i nie trafia do APK.

## 2. Załadowanie konfiguracji — raz na sesję Terminala

```sh
set -a
source .env
set +a
```

**`release_local.py` sam nie wczytuje `.env`.** Polecenia powyżej eksportują
ustawienia do procesu Pythona. Po otwarciu nowego Terminala wykonaj je ponownie.

## 3. Zwykła aktualizacja: świeże dane → budowa → publikacja

Opcjonalnie najpierw sprawdź dostępną datę i rozmiar danych źródłowych:

```sh
.venv-road-packs/bin/python tools/road_packs/release_local.py update --check-only
```

Następnie uruchom cały proces jednym poleceniem:

```sh
.venv-road-packs/bin/python tools/road_packs/release_local.py update --publish
```

Skrypt sprawdza konfigurację publikacji, dobiera najnowszy wspólny snapshot,
pobiera brakujące PBF-y, buduje paczki, uruchamia walidację czytnikiem Androida
oraz testy routingu i wysyła zestaw do R2. Na końcu publikuje aktywny katalog.
Walidacja obejmuje [alternatywy i roadbooki na trzech trasach](../../docs/TESTING.md#alternatywy-po-wyznaczeniu-trasy).
Jeśli test się nie powiedzie, publikacja zostanie zatrzymana.
`--check-only` nie można łączyć z `--publish`. Samo `update` bez `--publish`
buduje wyłącznie lokalnie.

Gotowy zestaw pozostaje w `paczki-testowe/wydania-lokalne/pl-RRRR-MM-DD-r01/`.
Data oznacza snapshot OSM; `r01` to rewizja. Przebudowę najnowszego snapshotu
jako drugą rewizję uruchom przez `update --revision 2 --publish`.
Odtworzenie archiwalnych danych wymaga `build` z odpowiednim planem źródeł;
sama zmiana ID nie aktualizuje dróg.

## 4. Sam upload gotowego wydania — bez ponownej budowy

Dla obecnego przygotowanego zestawu:

```sh
.venv-road-packs/bin/python tools/road_packs/release_local.py publish paczki-testowe/r2-production-upload
```

Dla nowo zbudowanego wydania wskaż jego folder
`paczki-testowe/wydania-lokalne/pl-RRRR-MM-DD-r01` zamiast `r2-production-upload`.
`publish` ponownie waliduje gotowe pliki i routing, ale nie pobiera PBF-ów
ani nie buduje dróg od nowa. To również sposób ponowienia po błędzie uploadu.

Aby sprawdzić zestaw bez żadnego kontaktu z R2 i bez poświadczeń:

```sh
.venv-road-packs/bin/python tools/road_packs/release_local.py publish paczki-testowe/r2-production-upload --dry-run
```

## 5. Co skrypt zapisuje na R2

1. `releases/<wydanie>/*.gpxroads` — paczki, wysyłane sekwencyjnie.
2. `releases/<wydanie>/regions.json` — niezmienna kopia katalogu tego wydania.
3. `catalog/regions.json` — aktywny katalog aplikacji, publikowany **na końcu**.

Dwa `regions.json` są celowe: aplikacja czyta aktywny katalog, kopia wydania
służy do kontroli i ewentualnego przywrócenia starszego zestawu.
Skrypt ustawia `no-cache` dla aktywnego katalogu i `immutable` dla plików wydania.
Poprzedni aktywny katalog zachowuje lokalnie w `.publication-backups/` w zestawie.
Starsze wydania i testy na R2 nie są automatycznie usuwane.

Każda paczka jest sprawdzana lokalnie, przez S3 i publiczny URL (pełne odczyty
oraz SHA-256). To dodatkowy transfer do komputera i czas. Poprawne istniejące
pliki są wykorzystywane ponownie, a inne bajty pod istniejącym ID powodują błąd.
Skrypt nie nadpisuje niezmiennych wydań ani nie cofa nowszego wydania starszym.
Błąd przed publikacją aktywnego katalogu nie przełącza aplikacji na niepełny zestaw.
Błąd końcowej kontroli katalogu wymaga sprawdzenia cache lub równoległej publikacji;
nie powoduje automatycznego rollbacku.

Po sukcesie w aplikacji otwórz **Mapy → Offline → Sprawdź aktualizacje map**.
Nowe wydanie powinno zostać wykryte przez dotychczasowy adres katalogu.

## 6. Opcjonalny mały test dostępu

```sh
.venv-road-packs/bin/python tools/road_packs/smoke_r2.py
```

Tylko ten skrypt sam wczytuje literalne wartości głównego `.env`, bez wykonywania
poleceń powłoki. Wysyła 2 syntetyczne paczki (2018 B) i 2 katalogi JSON do
`tests/r2-smoke-<czas>-<id>/`. Sprawdza SHA i ponowienie publikacji. Nie zmienia
produkcyjnego katalogu i **pozostawia pliki** do obejrzenia w panelu.
Raport trafia do `.artifacts/r2-smoke/`. To test transportu, nie mapa do realnych tras.
Do wznowienia użyj `--prefix tests/r2-smoke-...` z nazwą poprzedniej próby.
Nie trzeba powtarzać go przy każdym wydaniu; każda nowa próba tworzy osobny folder.

Pełna dokumentacja: [narzędzia paczek](README.md) i
[układ R2 oraz ręczny wariant awaryjny](../../paczki-testowe/R2-INSTRUKCJA.md).
