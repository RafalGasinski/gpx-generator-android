# Granice PL/DE/CZ/SK/LT — lokalne wyniki generatora i raporty

`pl-2026-11-30.boundaries.json` pochodzi z lokalnego wyciągu Geofabrik Polska,
relacji OSM 49715 (`boundary=administrative`, `admin_level=2`), snapshot
2026-11-30T21:26:17Z — ten sam co paczki drogowe pl-2026-12-01.

1 611 dróg granicy, 68 069 unikalnych węzłów, jeden zamknięty pierścień
(68 070 pozycji wraz z powtórzonym początkiem), 1 596 528 bajtów.
Kompletność odwołań sprawdzona, topologia poprawna według Shapely/GEOS,
bez napraw, upraszczania i domykania brakujących odcinków.
Szczegóły, hashe źródła i pliku wynikowego: pl-2026-11-30.boundaries.report.json.

To pełny administracyjny obszar Polski w OSM, również część morska (23 drogi
z tagiem maritime=yes). Nie jest to linia brzegowa ani spis legalnych przejść.
Folder zawiera także geometrie DE/CZ/SK/LT i ich raporty. Kopie pięciu geometrii
są dołączone do aplikacji w app/src/main/assets/borders/ i obsługują przełącznik
Schengen. Aplikacja nie czyta bezpośrednio tego folderu i nie pobiera tych danych
z R2. Lokalne pliki są używane przy walidacji i odtwarzaniu zasobów.
Aktualny opis całego mechanizmu: docs/BORDERS.md.

Źródło: © OpenStreetMap contributors, ODbL 1.0.
https://www.openstreetmap.org/copyright
https://www.openstreetmap.org/relation/49715
Wyciąg: https://download.geofabrik.de/europe/poland.html

Odtworzenie (lokalne źródło, brak pobierania danych OSM):

```sh
python -m pip install -r tools/road_packs/requirements-boundaries.txt
python tools/road_packs/build_boundaries.py \
  .artifacts/production/work/sources/poland.osm.pbf \
  paczki-testowe/granice-polska/pl-2026-11-30.boundaries.json
./gradlew :app:checkCountryBoundaries --offline --max-workers=2
```
