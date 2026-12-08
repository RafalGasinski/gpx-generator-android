import json
from pathlib import Path
import subprocess
import tempfile
from argparse import Namespace
import unittest
from unittest.mock import patch

import osmium
from build_production import build,fetch,digest
from build_border_release import stage
from release_local import build_release, verify_bundle
from preflight_sources import first_header
from test_grid_release import PLAN


class ProductionTest(unittest.TestCase):
    def source(self,root):
        xml=Path(root)/'sample.osm'
        xml.write_text('''<osm version="0.6"><node id="1" lat="50.1" lon="20.1"/>
            <node id="2" lat="50.1" lon="20.3"/><way id="100"><nd ref="1"/><nd ref="2"/>
            <tag k="highway" v="tertiary"/><tag k="surface" v="asphalt"/></way></osm>''')
        target=Path(root)/'sample.osm.pbf'
        header=osmium.io.Header();header.set('osmosis_replication_timestamp','2026-11-30T21:26:17Z')
        writer=osmium.SimpleWriter(str(target),header=header)
        class Copy(osmium.SimpleHandler):
            def node(self,node):writer.add_node(node)
            def way(self,way):writer.add_way(way)
        Copy().apply_file(str(xml));writer.close()
        return target

    def test_complete_pipeline_offline_and_existing_parent_reuse(self):
        with tempfile.TemporaryDirectory() as root:
            source=self.source(root)
            config=dict(bounds=PLAN['requiredSourceBounds'],sources=[dict(id='test',bytes=source.stat().st_size,
                url='https://download.geofabrik.de/test.osm.pbf')])
            sources=Path(root)/'sources.json';sources.write_text(json.dumps(config))
            plan=Path(root)/'plan.json';plan.write_text(json.dumps(PLAN))
            with patch('build_production.fetch',return_value=source) as download,patch('build_production.reserve'):
                build(sources,plan,Path(root)/'work',Path(root)/'output','first')
                self.assertEqual(1,download.call_count)
                self.assertTrue((Path(root)/'output/catalog/regions.json').exists())
                build(sources,plan,Path(root)/'work',Path(root)/'output','first')
                self.assertEqual(1,download.call_count)
                build(sources,plan,Path(root)/'work',Path(root)/'output','second')
                self.assertEqual(1,download.call_count)
                config['sources'][0]['bytes']+=1;sources.write_text(json.dumps(config))
                with self.assertRaises(ValueError):
                    build(sources,plan,Path(root)/'work',Path(root)/'output','third')

    def test_border_staging_verifies_local_pbf_and_resumes_with_the_same_inputs(self):
        with tempfile.TemporaryDirectory() as root:
            directory = Path(root)
            work = directory/'work'
            work.mkdir()
            source = self.source(directory)
            item = dict(id='sample', bytes=source.stat().st_size, md5=digest(source,'md5'),
                        url='https://download.geofabrik.de/sample.osm.pbf',
                        snapshotTimestamp='2026-11-30T21:26:17Z')
            plan = dict(kind='border-coverage-plan', tileDegrees=.25, fullSourceTiles=[[800,560]],
                        partialSourceTiles=[[801,560]], sources=[item])
            with patch('build_production.reserve'), patch('build_production.subprocess.Popen') as network:
                for download in (False, True):
                    builder, metadata = stage(plan, work, directory, download_missing=download)
                    try:
                        self.assertEqual(1, builder.count)
                        self.assertEqual(item['snapshotTimestamp'], metadata[0]['osmTimestamp'])
                    finally:
                        builder.close()
                item['snapshotTimestamp'] = 'another snapshot'
                with self.assertRaisesRegex(ValueError, 'separate work directory'):
                    stage(plan, work, directory)
                item['snapshotTimestamp'] = '2026-11-30T21:26:17Z'
                source.write_bytes(b'broken')
                with self.assertRaisesRegex(ValueError, 'inconsistent local source'):
                    stage(plan, work, directory)
                network.assert_not_called()

    def test_local_release_only_finalizes_a_validated_candidate_and_can_retry(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            source = self.source(root)
            snapshot = '2026-11-30T21:26:17Z'
            pbf = dict(id='sample', bytes=source.stat().st_size, md5=digest(source, 'md5'),
                       url='https://download.geofabrik.de/sample.osm.pbf', snapshotTimestamp=snapshot)
            tiles = [[800, 560], [801, 560]]
            plan = dict(kind='border-coverage-plan', snapshot=snapshot, tileDegrees=.25,
                        sources=[pbf], sourceBytes=pbf['bytes'], fullSourceTiles=tiles,
                        partialSourceTiles=[], edgeTiles=[], regionTiles={'sample':tiles})
            grid = root/'grid.json'
            grid.write_text(json.dumps({'regions':[{'id':'sample','name':'Sample'}]}))
            args = Namespace(release='local-test', grid=grid, source_plan=root/'plan', borders=root,
                             index=root/'index', work=root/'work', sources=root, output=root/'output',
                             download_missing=False)
            destination = args.output / args.release
            previous = args.output/'previous/catalog/regions.json'
            previous.parent.mkdir(parents=True)
            previous.write_text('previous catalog')
            with patch('plan_border_coverage.make_plan', return_value=plan), patch('build_production.reserve'), \
                    patch('build_border_release.reserve'), patch('release_local.subprocess.run') as gradle:
                gradle.side_effect = subprocess.CalledProcessError(1, 'gradlew')
                with self.assertRaises(subprocess.CalledProcessError):
                    build_release(args)
                self.assertFalse(destination.exists())
                self.assertEqual('previous catalog', previous.read_text())
                self.assertEqual([previous.parents[1]], list(args.output.iterdir()))

                gradle.side_effect = None
                build_release(args)
                self.assertIn('--offline', gradle.call_args.args[0])
                self.assertIn(':app:checkProductionRoadRouting', gradle.call_args.args[0])
                catalog = json.loads((destination/'catalog/regions.json').read_bytes())
                for item in catalog['packs']:
                    self.assertEqual(item['sha256'], digest(destination/item['path'], 'sha256'))
                with self.assertRaisesRegex(ValueError, 'already exists'):
                    build_release(args)
                verify_bundle(destination, expected_sources=[pbf])
                with self.assertRaisesRegex(ValueError, 'different OSM inputs'):
                    verify_bundle(destination, expected_sources=[dict(pbf, snapshotTimestamp='another date')])
                (destination/catalog['packs'][0]['path']).unlink()
                with self.assertRaisesRegex(ValueError, 'Pack list mismatch'):
                    verify_bundle(destination)
                self.assertEqual(3, gradle.call_count)

    def test_invalid_release_id_is_rejected_before_planning(self):
        with self.assertRaisesRegex(ValueError, 'Release ID'):
            build_release(Namespace(release='../escape'))

    def test_header_probe_requires_complete_blob_but_not_full_pbf(self):
        with tempfile.TemporaryDirectory() as root:
            source=self.source(root)
            header=first_header(source.read_bytes())
            with osmium.io.Reader(osmium.io.FileBuffer(header,'pbf')) as reader:
                self.assertEqual('2026-11-30T21:26:17Z',reader.header().get('osmosis_replication_timestamp'))
            with self.assertRaises(ValueError):first_header(b'')

    def test_verified_local_source_needs_no_network(self):
        with tempfile.TemporaryDirectory() as root:
            source=self.source(root)
            item=dict(id='sample',url='https://download.geofabrik.de/test.osm.pbf',bytes=source.stat().st_size,md5=digest(source,'md5'))
            with patch('build_production.subprocess.Popen') as network:
                self.assertEqual(source,fetch(item,Path(root)))
                network.assert_not_called()
