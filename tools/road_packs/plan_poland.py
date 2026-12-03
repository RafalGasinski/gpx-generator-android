#!/usr/bin/env python3
"""Plan shared 1-degree packs and 16 region selections; never publishes a catalog.

Input extents are Geofabrik extraction extents, not authoritative administrative
borders. Whole rectangular selections include RoadBounds' 12% / 0.03° margin.
"""
import argparse
import hashlib
import json
import math
from pathlib import Path


NAMES = dict(dolnoslaskie='Dolnośląskie',kujawsko_pomorskie='Kujawsko-pomorskie',lodzkie='Łódzkie',
    lubelskie='Lubelskie',lubuskie='Lubuskie',malopolskie='Małopolskie',mazowieckie='Mazowieckie',
    opolskie='Opolskie',podkarpackie='Podkarpackie',podlaskie='Podlaskie',pomorskie='Pomorskie',
    slaskie='Śląskie',swietokrzyskie='Świętokrzyskie',warminsko_mazurskie='Warmińsko-mazurskie',
    wielkopolskie='Wielkopolskie',zachodniopomorskie='Zachodniopomorskie')


def points(value):
    if len(value) >= 2 and isinstance(value[0],(int,float)):
        yield value
    else:
        for child in value:
            yield from points(child)


def buffered(bounds):
    s,w,n,e = bounds
    dy,dx = max(.03,(n-s)*.12),max(.03,(e-w)*.12)
    return s-dy,w-dx,n+dy,e+dx


def cells(bounds):
    s,w,n,e = bounds
    # Include the cell on a maximum grid boundary, like the reader's inclusive coverage.
    return [(x,y) for y in range(math.floor(s),math.floor(n)+1)
            for x in range(math.floor(w),math.floor(e)+1)]


def key(x,y):
    return 'pl-x%04d-y%04d-s04' % ((x+180)*4,(y+90)*4)


def area(bounds):
    s,w,n,e = bounds
    return 6371**2 * math.radians(e-w) * (math.sin(math.radians(n))-math.sin(math.radians(s)))


def make_plan(index):
    features = [f for f in index['features'] if f['properties'].get('parent') == 'poland']
    if len(features) != 16 or {f['properties']['id'].replace('-','_') for f in features} != set(NAMES):
        raise ValueError('Expected exactly 16 known Polish regional extracts')
    regions = []
    for feature in features:
        coords = list(points(feature['geometry']['coordinates']))
        bounds = [min(p[1] for p in coords),min(p[0] for p in coords),max(p[1] for p in coords),max(p[0] for p in coords)]
        identifier = feature['properties']['id']
        box = buffered(bounds)
        regions.append(dict(id=identifier,name=NAMES[identifier.replace('-','_')],extractBounds=bounds,
            routingBounds=list(box),packIds=[key(x,y) for x,y in cells(box)]))
    nation = [min(r['extractBounds'][0] for r in regions),min(r['extractBounds'][1] for r in regions),
              max(r['extractBounds'][2] for r in regions),max(r['extractBounds'][3] for r in regions)]
    packs = [dict(id=key(x,y),name='Drogi %s–%s°N, %s–%s°E' % (y,y+1,x,x+1),bounds=[y,x,y+1,x+1])
             for x,y in cells(buffered(nation))]
    known = {p['id'] for p in packs}
    if not all(set(r['packIds']) <= known for r in regions):
        raise ValueError('Region outside national envelope')
    return dict(planVersion=1,gridDegrees=1,packFormatVersion=2,regions=regions,packs=packs,
        requiredSourceBounds=[min(p['bounds'][0] for p in packs),min(p['bounds'][1] for p in packs),
                              max(p['bounds'][2] for p in packs),max(p['bounds'][3] for p in packs)],
        note='Plan only: no download sizes, hashes or claim that source data have been built. All source rectangles must be complete, including neighboring countries.')


def write_report(plan,destination):
    measured_density = 8381874 / 3462  # Beskidy compressed bytes per km², not a nationwide measurement.
    sizes = {p['id']:area(p['bounds'])*measured_density/1e6 for p in plan['packs']}
    lines=['# Plan paczek Polski','',
        '16 województw w UI, wspólne pliki siatki 1° × 1°. To plan, nie katalog do publikacji.',
        'Granice wejściowe: obszary ekstraktów Geofabrik; nie są dokładnymi granicami administracyjnymi.',
        'Każdy region obejmuje pełny prostokąt z marginesem routingu 12% (minimum 0,03°).',
        '',f"Łącznie: **{len(plan['packs'])} plików**, wymagane pełne źródło bbox S/W/N/E: `{plan['requiredSourceBounds']}`.",
        '', '## Szacunki, nie zmierzone rozmiary', '',
        'Ekstrapolacja z 8,38 MB / 3462 km² w Beskidach. Rzeczywista gęstość, duplikacja granic i obszary morskie zmienią wynik.',
        'Wartości nie są obietnicą górnego limitu. Dla całego zestawu prostokątnego uwzględniono także obszary sąsiednich państw.',
        '', '| Region | Pliki | Szacunek MB |','| --- | ---: | ---: |']
    for region in plan['regions']:
        lines.append('| %s | %s | %.0f |' % (region['name'],len(region['packIds']),sum(sizes[p] for p in region['packIds'])))
    lines += ['', 'Razem unikalne pliki (bez wielokrotnego liczenia regionów): około **%.0f MB**.' % sum(sizes.values()),
        '', 'Nie sumować wierszy: sąsiednie województwa współdzielą pliki.',
        'Pojedynczy plik: w tej ekstrapolacji około %.0f–%.0f MB; cel roboczy 10–50 MB wymaga pomiaru.' % (min(sizes.values()),max(sizes.values())),
        '', 'Pełny buforowany prostokąt ma większy zakres niż sama Polska. Sam poland.osm.pbf nie daje dowodu jego pokrycia.',
        'Przed budową potrzebny spójny zestaw danych przygranicznych lub kompletne źródło większego obszaru.',
        'Nie publikować regions.json z fikcyjnymi rozmiarami ani SHA; katalog powstaje dopiero z gotowych paczek.']
    Path(destination).write_text('\n'.join(lines)+'\n')


if __name__ == '__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('index',type=Path)
    parser.add_argument('output',type=Path)
    parser.add_argument('--report',type=Path,required=True)
    args=parser.parse_args()
    plan=make_plan(json.loads(args.index.read_text()))
    plan['sourceIndex']=dict(url='https://download.geofabrik.de/index-v1.json',sha256=hashlib.sha256(args.index.read_bytes()).hexdigest())
    args.output.parent.mkdir(parents=True,exist_ok=True)
    args.output.write_text(json.dumps(plan,ensure_ascii=False,indent=2)+'\n')
    write_report(plan,args.report)
    print('Planned packs:',len(plan['packs']),'regions:',len(plan['regions']))
