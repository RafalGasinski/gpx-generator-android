# Profil pamięci paczki Beskidy

Pomiar lokalnej JVM HotSpot z limitem 512 MiB, nie Androida. Dane: ta sama
paczka Beskidy i domyślne pinezki, szuter wyłączony. Histogramy mierzą rozmiary
żywych obiektów po GC. GC wymusza wyłącznie narzędzie profilujące; aplikacja
nie wywołuje GC. Rozmiary obiektów i zachowanie GC mogą być inne na ART.

| Etap | Żywe obiekty (MiB) |
| --- | ---: |
| Baza procesu testowego | 7.80 |
| Dane odczytane z paczki | 69.51 |
| Graf razem z danymi źródłowymi | 167.57 |
| Graf bez list źródłowych | 158.61 |
| Graf i wynik po wyznaczeniu trasy | 159.02 |

To kolejne stany tego samego procesu — wartości nie sumują się. Obiekty węzłów
są współdzielone przez dane źródłowe i graf.

Sam graf ponad bazę procesu: **150.82 MiB**. Usunięcie źródłowych list dróg:
**8.96 MiB**. To wskazuje na graf jako główny koszt trwałych danych.

Największe klasy w stanie „graf bez list źródłowych” (rozmiary samych obiektów,
bez rekurencyjnego doliczania obiektów referencjonowanych):

| Klasa / struktura | MiB | Liczba obiektów |
| --- | ---: | ---: |
| Krawędzie | 43.08 | 941164 |
| Wpisy HashMap | 31.87 | 1044325 |
| Obiektowe identyfikatory Long | 23.83 | 1041217 |
| Punkty GeoPoint | 17.27 | 565763 |
| Tablice referencji obiektów | 14.66 | 476952 |
| Listy ArrayList | 10.85 | 474030 |
| Tablice kubełków HashMap | 8.12 | 638 |

Stan grafu ma 565761 węzłów i 941164 skierowanych krawędzi. Podczas samego wyznaczania
trasy zaobserwowano 245.61 MiB zajętej sterty, przy 165.24 MiB na początku fazy.
To próbki zajętej sterty, obejmujące też śmieci przed GC, a nie rozmiary samych
żywych kolekcji A*. Po zakończeniu i GC graf z wynikiem nadal ma około 159.02 MiB.
Nie przypisujemy całej różnicy szczytu do jednej kolekcji A*.

Trasa: 100.587158124 km, 4428 punktów. Zgodność wszystkich punktów z wcześniejszym GPX:
potwierdzona. Algorytm i graf produkcyjny nie zostały zmienione w tym etapie.

## Wniosek i następny etap

Kolejna optymalizacja powinna dotyczyć reprezentacji grafu, szczególnie
obiektów map i list, a nie dalszych kosmetycznych zmian w odczycie ZIP.
Najpierw porównać zwartą reprezentację jednej kolekcji z obecną: pamięć,
czas oraz dokładną zgodność śladu. Trzeba zachować kolejność iteracji tam,
gdzie wpływa ona na wybór równorzędnego odcinka i domyślną szerokość do
obliczania odległości. Nie zastępować po prostu HashMap inną mapą bez
regresji tras. Nie zmniejszać obszaru ani gęstości geometrii dla pozornego zysku.

Nie dodano jeszcze takiej zmiany do aplikacji. Profil telefonu wymaga
podłączonego/autoryzowanego urządzenia ADB; obecnie lista urządzeń jest pusta.

Powtórzenie pomiaru na komputerze:

```sh
./gradlew :app:profileRoadMemory --offline
```

Artefakty: `.artifacts/memory-profile/report.json` i histogramy `.txt`.
Narzędzie nie pobiera danych. Standardowe testy nie uruchamiają tego profilu
i nie potrzebują paczki Beskidy.
