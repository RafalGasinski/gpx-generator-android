import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import osmium
from build_production import build,fetch,digest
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
