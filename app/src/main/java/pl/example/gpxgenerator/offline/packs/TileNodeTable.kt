package pl.example.gpxgenerator.offline.packs

import pl.example.gpxgenerator.model.GeoPoint

/** Temporary tile coordinates, no boxed keys, map entries or GeoPoint per decoded node. */
internal class TileNodeTable(private val expectedSize: Int) {
    private val capacity = capacityFor(expectedSize)
    private val keys = LongArray(capacity) // OSM IDs are positive; zero marks an empty slot.
    private val latitudes = IntArray(capacity)
    private val longitudes = IntArray(capacity)
    private val mask = capacity - 1
    private var size = 0
    private val merged = java.util.BitSet(capacity)

    fun put(id: Long, latitudeE7: Int, longitudeE7: Int): Boolean {
        require(id > 0)
        var slot = hash(id) and mask
        while (keys[slot] != 0L) {
            if (keys[slot] == id) return false
            slot = (slot + 1) and mask
        }
        check(size < expectedSize) { "Tile node count exceeded" }
        size++
        keys[slot] = id
        latitudes[slot] = latitudeE7
        longitudes[slot] = longitudeE7
        return true
    }

    fun slotOf(id: Long): Int {
        if (id <= 0) return -1
        var slot = hash(id) and mask
        while (keys[slot] != 0L) {
            if (keys[slot] == id) return slot
            slot = (slot + 1) and mask
        }
        return -1
    }

    fun idAt(slot: Int): Long = keys[slot]

    /** Coordinates cannot change for an existing ID. Merge/compare this tile's slot just once. */
    fun firstMerge(slot: Int): Boolean {
        if (merged[slot]) return false
        merged.set(slot)
        return true
    }

    fun latitudeE7(slot: Int): Int = latitudes[slot]
    fun longitudeE7(slot: Int): Int = longitudes[slot]
    fun point(slot: Int) = GeoPoint(latitudes[slot] / 1e7, longitudes[slot] / 1e7)
    fun matches(slot: Int, point: GeoPoint): Boolean =
        latitudes[slot] / 1e7 == point.latitude && longitudes[slot] / 1e7 == point.longitude

    companion object {
        private fun capacityFor(size: Int): Int {
            require(size in 0..250_000)
            var capacity = 1
            while (capacity < (size.toLong() * 4 + 2) / 3 + 1) capacity = capacity shl 1
            return capacity
        }
        private fun hash(id: Long): Int {
            var value = id
            value = (value xor (value ushr 33)) * -49064778989728563L
            value = (value xor (value ushr 33)) * -4265267296055464877L
            return (value xor (value ushr 33)).toInt()
        }
    }
}
