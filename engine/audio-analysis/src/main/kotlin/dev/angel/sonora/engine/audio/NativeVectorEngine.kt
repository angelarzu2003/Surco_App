package dev.angel.sonora.engine.audio

import dev.angel.sonora.core.domain.recommendation.Clusters
import dev.angel.sonora.core.domain.recommendation.VectorEngine
import dev.angel.sonora.core.domain.recommendation.VectorSpace
import dev.angel.sonora.engine.rust.VectorIndex
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject

/** Índice de vectores en Rust (int8, coseno, k-means, MMR). Los datos grandes viajan como bytes, no como listas. */
class NativeVectorEngine @Inject constructor(private val unlock: EngineLock) : VectorEngine {

    override fun index(vectors: List<FloatArray>): VectorSpace {
        unlock.ensure()
        val dim = vectors.firstOrNull()?.size ?: DEFAULT_DIM
        val buffer = ByteBuffer.allocate(vectors.size * dim * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        vectors.forEach { v ->
            require(v.size == dim) { "Todos los vectores deben tener $dim dimensiones" }
            v.forEach(buffer::putFloat)
        }
        return RustVectorSpace(VectorIndex(buffer.array(), dim.toUInt()))
    }

    private companion object {
        const val DEFAULT_DIM = 64
    }
}

internal class RustVectorSpace(private val index: VectorIndex) : VectorSpace {
    override val size: Int = index.len().toInt()

    override fun normalize(raw: FloatArray): FloatArray = index.normalize(raw.asList()).toFloatArray()

    override fun vector(index: Int): FloatArray = this.index.vector(index.toUInt()).toFloatArray()

    override fun scores(query: FloatArray): FloatArray {
        val bytes = ByteBuffer.wrap(index.scores(query.asList())).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(bytes.remaining()).also(bytes::get)
    }

    override fun weightedMean(indices: IntArray, weights: FloatArray): FloatArray =
        index.weightedMean(indices.map(Int::toUInt), weights.asList()).toFloatArray()

    override fun cluster(indices: IntArray, weights: FloatArray, kMin: Int, kMax: Int, seed: Long): Clusters {
        val result = index.cluster(indices.map(Int::toUInt), weights.asList(), kMin.toUInt(), kMax.toUInt(), seed.toULong())
        val k = result.weights.size
        val dim = if (k == 0) 0 else result.centroids.size / k
        val centroids = (0 until k).map { c -> FloatArray(dim) { d -> result.centroids[c * dim + d] } }
        return Clusters(centroids, result.weights.toFloatArray(), result.assignments.map(UInt::toInt).toIntArray())
    }

    override fun mmr(candidates: IntArray, relevance: FloatArray, lambda: Float, count: Int): IntArray =
        index.mmr(candidates.map(Int::toUInt), relevance.asList(), lambda, count.toUInt()).map(UInt::toInt).toIntArray()

    override fun close() = index.close()
}
