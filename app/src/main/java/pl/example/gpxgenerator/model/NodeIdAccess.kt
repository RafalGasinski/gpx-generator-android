package pl.example.gpxgenerator.model

/** Optional primitive view of an immutable List<Long>; ordinary HTTP/test lists still work. */
internal interface PrimitiveNodeIds {
    fun nodeIdAt(index: Int): Long
}

internal fun List<Long>.nodeIdAt(index: Int): Long =
    if (this is PrimitiveNodeIds) nodeIdAt(index) else get(index)
