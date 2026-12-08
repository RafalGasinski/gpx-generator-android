"""Resolve a common, dated road snapshot against the territory used by the installed app."""
import json
import os
from concurrent.futures import ThreadPoolExecutor
from html.parser import HTMLParser
import re
from urllib.parse import urljoin, urlsplit
from urllib.request import urlopen

from plan_border_coverage import COUNTRIES, coverage_plan, load_borders
from plan_poland import make_plan as province_grid
from preflight_sources import inspect

INDEX = 'https://download.geofabrik.de/index-v1.json'
REGIONS = ('poland', 'berlin', 'brandenburg', 'mecklenburg-vorpommern', 'sachsen',
           'czech-republic', 'slovakia', 'lithuania')


def metadata(url):
    with urlopen(url, timeout=45) as response:
        return response.read()


class DatedExtracts(HTMLParser):
    def __init__(self, latest):
        super().__init__()
        self.latest = latest
        self.pattern = re.compile(re.escape(latest[:-len('latest.osm.pbf')]) + r'(\d{6})\.osm\.pbf')
        self.dates = {}

    def handle_starttag(self, tag, attrs):
        if tag == 'a':
            href = dict(attrs).get('href')
            if href:
                url = urljoin(self.latest, href)
                match = self.pattern.fullmatch(url)
                if match:
                    self.dates[match[1]] = url


def dated_files(latest):
    if not latest.startswith('https://download.geofabrik.de/') or not latest.endswith('-latest.osm.pbf'):
        raise ValueError(f'Unexpected Geofabrik download URL: {latest}')
    # Current index uses a per-region directory. Older index layout uses <region>.html.
    stem = urlsplit(latest).path.rsplit('/', 1)[-1][:-len('-latest.osm.pbf')]
    directory = latest.rsplit('/', 1)[0]
    page = directory + ('/index.html' if directory.endswith('/' + stem) else '/' + stem + '.html')
    listing = DatedExtracts(latest)
    listing.feed(metadata(page).decode('utf-8'))
    return listing.dates


def latest_sources(features):
    os.environ.setdefault('OSMIUM_POOL_THREADS', '1')
    with ThreadPoolExecutor(max_workers=3) as pool:
        listings = list(pool.map(dated_files, [features[key]['properties']['urls']['pbf'] for key in REGIONS]))
        dates = set.intersection(*(set(listing) for listing in listings))
        if not dates:
            raise ValueError('Geofabrik has no common dated release for the selected regions')
        date = max(dates)
        sources = list(pool.map(inspect, [dict(id=key, url=listing[date]) for key, listing in zip(REGIONS, listings)]))
    if len({s['snapshotTimestamp'] for s in sources}) != 1:
        raise ValueError('Dated extracts have different OSM timestamps. Retry after Geofabrik finishes updating.')
    return sources


def latest_plan(borders_dir):
    index = json.loads(metadata(INDEX))
    grid = province_grid(index)
    features = {f['properties']['id']: f for f in index['features']}
    sources = latest_sources(features)
    snapshot = sources[0]['snapshotTimestamp']
    manifest = json.loads((borders_dir/'manifest.json').read_bytes())
    border_dates = {e['snapshot'] for e in manifest['countries'] if e['code'] in COUNTRIES}
    if len(border_dates) != 1:
        raise ValueError('Bundled country boundaries must share a snapshot')
    border_snapshot, = border_dates
    borders = load_borders(borders_dir, border_snapshot)
    plan = coverage_plan(grid, features, sources, borders, snapshot, 2, include_edges=True)
    plan['borderSnapshot'] = border_snapshot
    return plan, grid['regions']
