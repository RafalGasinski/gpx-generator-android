# Aktualizacja paczek drogowych

Polecenia uruchamiaj w Terminalu z głównego katalogu projektu. W pierwszym kroku wskazujesz biblioteki Pythona przygotowane na tym Macu.

1. **Raz na sesję Terminala ustaw ścieżkę do bibliotek.**

   ```sh
   export PYTHONPATH="$PWD/.artifacts/production/tool-libs${PYTHONPATH:+:$PYTHONPATH}"
   ```

2. **Opcjonalnie sprawdź datę danych i rozmiar pobrania.** Skrypt pobierze tylko metadane Geofabrik.

   ```sh
   python3.9 tools/road_packs/release_local.py update --check-only
   ```

3. **Zbuduj wydanie z najnowszych danych.** Skrypt pobierze ekstrakty ze wspólną datą, zbuduje paczki, sprawdzi sumy kontrolne i wyznaczy trasę Kraków–Żywiec.

   ```sh
   python3.9 tools/road_packs/release_local.py update
   ```

4. **Odszukaj wynik.** Po sukcesie skrypt wypisze ścieżkę. W Finderze otwórz `paczki-testowe/wydania-lokalne/pl-RRRR-MM-DD/`. W środku są paczki w `releases/` i katalog `catalog/regions.json`. Publikacja na R2 to osobny krok.

5. **Opcjonalnie sprawdź gotowe wydanie ponownie.** Wstaw datę z nazwy folderu.

   ```sh
   python3.9 tools/road_packs/release_local.py verify paczki-testowe/wydania-lokalne/pl-RRRR-MM-DD
   ```

Konfigurację na nowym komputerze i polecenie `build` do odtworzenia wydania z określonej daty opisuje [pełna instrukcja](README.md#lokalne-wydanie-polski-jednym-poleceniem).
