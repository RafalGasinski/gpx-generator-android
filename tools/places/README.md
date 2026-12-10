# Indeks miejscowości

Aplikacja dołącza skompresowaną bazę SQLite w `app/src/main/assets/places/settlements.db.gz`. Obejmuje nazwane węzły OSM z tagami `place=city|town|village|hamlet` w granicach pięciu obsługiwanych krajów i w komórkach planu paczek. Nazwy, współrzędne, populacje i dane administracyjne pochodzą z OpenStreetMap. Dopisek „okolice” wskazuje pobliskie miasto, gdy miejscowości mają taką samą nazwę i brakuje informacji administracyjnej.

Bazę można odtworzyć z lokalnej kopii ekstraktów Geofabrik. Z katalogu głównego projektu, przy zainstalowanych pyosmium i Shapely, uruchom:

```sh
PYTHONPATH=.artifacts/production/tool-libs python3.9 tools/places/build.py .artifacts/production/work/sources
```

Dla innego podziału paczek podaj plik planu przez `--grid`. Wersja początkowa korzysta z ekstraktów z 30 listopada 2026 i planu `poland-grid-v1.json`. Indeks aktualizuje się przy wydaniu APK.

Dane indeksu © OpenStreetMap contributors, udostępnione na [Open Database License 1.0](https://opendatacommons.org/licenses/odbl/1-0/). [Źródło i atrybucja OSM](https://www.openstreetmap.org/copyright)

Lista pobranych paczek wykorzystuje tabelę dominującego regionu wyliczaną z powierzchni
przecięcia kafelka z wielokątami ekstraktów Geofabrik. Są to przybliżone regiony
ekstrakcji. Paczki bez przecięcia przypisuje się do najbliższego regionu.
Generator wymaga lokalnego indeksu Geofabrik, domyślnie
`.artifacts/production/geofabrik-index-grid-v1.json`; inną ścieżkę podaj przez
`--region-index`. Przypisanie obejmuje rozmiary kafelków 0,25°, 0,5° i 1°.
