package pl.example.gpxgenerator.offline.packs

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import pl.example.gpxgenerator.network.RoadBounds
import java.io.IOException

class RoadPackCatalogTest {
    private val pack = RemoteRoadPack("west","West","releases/test-001/west.gpxroads",123,"a".repeat(64),
        RoadBounds(49.0,19.0,50.0,20.0),2)
    private val catalog = RoadPackCatalog(1,"test-001",listOf(pack),listOf(RoadRegion("region","Region",listOf("west"))))
    @Test fun `valid catalog round trip supports shared packs`() {
        val value = catalog.copy(regions=catalog.regions+RoadRegion("other","Other",listOf("west")))
        assertEquals(value,RoadPackCatalogCodec.parse(Gson().toJson(value)))
    }
    @Test fun `invalid versions ids paths sizes hashes bounds and references are rejected`() {
        val badPacks = listOf(pack.copy(id="../x"),pack.copy(path="https://example.org/a.gpxroads"),
            pack.copy(path="releases/test-001/../west.gpxroads"),pack.copy(sizeBytes=-1),
            pack.copy(sizeBytes=RoadPackCatalogCodec.MAX_PACK_BYTES+1),pack.copy(sha256="bad"),
            pack.copy(bounds=RoadBounds(50.0,20.0,49.0,19.0)),pack.copy(formatVersion=99))
        val bad = badPacks.map { catalog.copy(packs=listOf(it)) } + listOf(catalog.copy(schemaVersion=99),
            catalog.copy(packs=listOf(pack,pack)),catalog.copy(regions=listOf(RoadRegion("x","x",listOf("missing")))))
        for (value in bad) assertThrows(IOException::class.java) { RoadPackCatalogCodec.parse(Gson().toJson(value)) }
        assertThrows(IOException::class.java) { RoadPackCatalogCodec.parse("{}") }
    }
}
