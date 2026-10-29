//! Índice de vectores para el recomendador: estandariza cada dimensión con la biblioteca, normaliza a norma 1 y
//! guarda int8 (64 dimensiones × 10 000 canciones = 640 KB). Ofrece similitud coseno, k-means esférico ponderado
//! y selección MMR para que una lista no sea 20 canciones casi iguales.

use std::sync::Arc;

use crate::VectorError;

const QUANT: f32 = 127.0;
const KMEANS_ITERATIONS: usize = 40;

#[derive(uniffi::Record)]
pub struct Clustering {
    /// k × dim, ya normalizados.
    pub centroids: Vec<f32>,
    /// Suma de pesos de las canciones de cada grupo.
    pub weights: Vec<f32>,
    /// Grupo de cada canción de entrada (mismo orden que `indices`).
    pub assignments: Vec<u32>,
}

#[derive(uniffi::Object)]
pub struct VectorIndex {
    dim: usize,
    mean: Vec<f32>,
    scale: Vec<f32>,
    data: Vec<i8>,
    norms: Vec<f32>,
}

#[uniffi::export]
impl VectorIndex {
    /// `vectors`: n × dim características crudas en f32 little-endian (en el mismo orden que usará quien
    /// consulta). En bytes y no como lista: desde Kotlin llega como un `ByteArray` sin una caja por número.
    #[uniffi::constructor]
    pub fn new(vectors: Vec<u8>, dim: u32) -> Result<Arc<Self>, VectorError> {
        if !crate::UNLOCKED.load(std::sync::atomic::Ordering::SeqCst) {
            return Err(VectorError::Locked);
        }
        let (chunks, rest) = vectors.as_chunks::<4>();
        if !rest.is_empty() {
            return Err(VectorError::BadShape);
        }
        let vectors: Vec<f32> = chunks.iter().map(|b| f32::from_le_bytes(*b)).collect();
        Self::from_floats(vectors, dim)
    }

    pub fn len(&self) -> u32 {
        self.norms.len() as u32
    }

    pub fn is_empty(&self) -> bool {
        self.norms.is_empty()
    }

    /// Lleva características crudas al espacio del índice (estandarizado y de norma 1).
    pub fn normalize(&self, raw: Vec<f32>) -> Vec<f32> {
        if raw.len() != self.dim {
            return vec![0.0; self.dim];
        }
        self.standardize(&raw)
    }

    /// Vector normalizado de la canción `index`.
    pub fn vector(&self, index: u32) -> Vec<f32> {
        self.row(index as usize)
            .map(|row| self.dequantize(row, index as usize))
            .unwrap_or_else(|| vec![0.0; self.dim])
    }

    /// Coseno entre `query` (ya normalizado) y cada canción del índice, como f32 little-endian.
    pub fn scores(&self, query: Vec<f32>) -> Vec<u8> {
        self.cosine(query)
            .iter()
            .flat_map(|v| v.to_le_bytes())
            .collect()
    }

    /// Media ponderada y normalizada de varias canciones (perfil de sesión, semilla de radio…).
    pub fn weighted_mean(&self, indices: Vec<u32>, weights: Vec<f32>) -> Vec<f32> {
        let mut sum = vec![0f32; self.dim];
        for (i, w) in indices.iter().zip(&weights) {
            for (s, v) in sum.iter_mut().zip(self.vector(*i)) {
                *s += w * v;
            }
        }
        unit(sum)
    }

    /// K-means esférico ponderado; elige k en [k_min, k_max] con la silueta simplificada (distancia a los
    /// centroides), así no hace falta comparar todas las parejas de canciones.
    pub fn cluster(
        &self,
        indices: Vec<u32>,
        weights: Vec<f32>,
        k_min: u32,
        k_max: u32,
        seed: u64,
    ) -> Clustering {
        let points: Vec<Vec<f32>> = indices.iter().map(|i| self.vector(*i)).collect();
        let weights: Vec<f32> = weights.iter().map(|w| w.max(0.0)).collect();
        if points.is_empty() {
            return Clustering {
                centroids: Vec::new(),
                weights: Vec::new(),
                assignments: Vec::new(),
            };
        }
        let k_max = (k_max as usize).min(points.len()).max(1);
        let k_min = (k_min as usize).clamp(1, k_max);
        let mut best: Option<(f32, Vec<Vec<f32>>, Vec<usize>)> = None;
        for k in k_min..=k_max {
            let (centroids, assignments) =
                kmeans(&points, &weights, k, seed.wrapping_add(k as u64));
            let quality = simplified_silhouette(&points, &weights, &centroids, &assignments);
            if best.as_ref().is_none_or(|(q, _, _)| quality > *q) {
                best = Some((quality, centroids, assignments));
            }
        }
        let (_, centroids, assignments) = best.expect("al menos un k");
        let mut totals = vec![0f32; centroids.len()];
        for (a, w) in assignments.iter().zip(&weights) {
            totals[*a] += w;
        }
        Clustering {
            centroids: centroids.into_iter().flatten().collect(),
            weights: totals,
            assignments: assignments.into_iter().map(|a| a as u32).collect(),
        }
    }

    /// Maximal Marginal Relevance: elige `count` de `candidates` equilibrando relevancia (λ) y diferencia con lo
    /// ya elegido (1 − λ). Devuelve posiciones dentro de `candidates`.
    pub fn mmr(
        &self,
        candidates: Vec<u32>,
        relevance: Vec<f32>,
        lambda: f32,
        count: u32,
    ) -> Vec<u32> {
        let vectors: Vec<Vec<f32>> = candidates.iter().map(|i| self.vector(*i)).collect();
        let mut chosen: Vec<usize> = Vec::new();
        let mut remaining: Vec<usize> = (0..candidates.len()).collect();
        while chosen.len() < count as usize && !remaining.is_empty() {
            let (pos, _) = remaining
                .iter()
                .enumerate()
                .map(|(pos, &c)| {
                    let redundancy = chosen
                        .iter()
                        .map(|&s| dot(&vectors[c], &vectors[s]))
                        .fold(0f32, f32::max);
                    (
                        pos,
                        lambda * relevance.get(c).copied().unwrap_or(0.0)
                            - (1.0 - lambda) * redundancy,
                    )
                })
                .max_by(|a, b| a.1.total_cmp(&b.1))
                .expect("quedan candidatos");
            chosen.push(remaining.swap_remove(pos));
        }
        chosen.into_iter().map(|c| c as u32).collect()
    }
}

impl VectorIndex {
    pub(crate) fn from_floats(vectors: Vec<f32>, dim: u32) -> Result<Arc<Self>, VectorError> {
        let dim = dim as usize;
        if dim == 0 || !vectors.len().is_multiple_of(dim) {
            return Err(VectorError::BadShape);
        }
        let count = vectors.len() / dim;
        let mut mean = vec![0f32; dim];
        let mut scale = vec![1f32; dim];
        if count > 0 {
            for row in vectors.chunks_exact(dim) {
                for (m, v) in mean.iter_mut().zip(row) {
                    *m += v / count as f32;
                }
            }
            for d in 0..dim {
                let var = vectors
                    .chunks_exact(dim)
                    .map(|row| (row[d] - mean[d]).powi(2))
                    .sum::<f32>()
                    / count as f32;
                // Una dimensión constante en la biblioteca no aporta: escala 1 para no dividir entre cero.
                scale[d] = if var.sqrt() > 1e-6 { var.sqrt() } else { 1.0 };
            }
        }
        let mut index = Self {
            dim,
            mean,
            scale,
            data: Vec::with_capacity(vectors.len()),
            norms: Vec::with_capacity(count),
        };
        for row in vectors.chunks_exact(dim) {
            let unit = index.standardize(row);
            index.push_quantized(&unit);
        }
        Ok(Arc::new(index))
    }

    fn cosine(&self, query: Vec<f32>) -> Vec<f32> {
        let q = unit(query);
        if q.len() != self.dim {
            return vec![0.0; self.norms.len()];
        }
        let qi: Vec<i32> = q.iter().map(|v| (v * QUANT).round() as i32).collect();
        let qn = (qi.iter().map(|v| (v * v) as f32).sum::<f32>())
            .sqrt()
            .max(1e-9);
        self.data
            .chunks_exact(self.dim)
            .zip(&self.norms)
            .map(|(row, norm)| {
                let dot: i32 = row.iter().zip(&qi).map(|(a, b)| i32::from(*a) * b).sum();
                dot as f32 / (qn * norm.max(1e-9))
            })
            .collect()
    }

    fn standardize(&self, raw: &[f32]) -> Vec<f32> {
        unit(
            raw.iter()
                .zip(&self.mean)
                .zip(&self.scale)
                .map(|((v, m), s)| (v - m) / s)
                .collect(),
        )
    }

    fn push_quantized(&mut self, unit: &[f32]) {
        let start = self.data.len();
        self.data.extend(
            unit.iter()
                .map(|v| (v * QUANT).round().clamp(-QUANT, QUANT) as i8),
        );
        let norm = self.data[start..]
            .iter()
            .map(|v| f32::from(*v).powi(2))
            .sum::<f32>()
            .sqrt();
        self.norms.push(norm);
    }

    fn row(&self, index: usize) -> Option<&[i8]> {
        self.data.get(index * self.dim..(index + 1) * self.dim)
    }

    fn dequantize(&self, row: &[i8], index: usize) -> Vec<f32> {
        let norm = self.norms[index].max(1e-9);
        row.iter().map(|v| f32::from(*v) / norm).collect()
    }
}

fn unit(mut v: Vec<f32>) -> Vec<f32> {
    let norm = v.iter().map(|x| x * x).sum::<f32>().sqrt();
    if norm > 1e-9 {
        v.iter_mut().for_each(|x| *x /= norm);
    }
    v
}

fn dot(a: &[f32], b: &[f32]) -> f32 {
    a.iter().zip(b).map(|(x, y)| x * y).sum()
}

/// Generador xorshift: reproducible con la misma semilla (las pruebas y el perfil no cambian al azar).
struct Rng(u64);

impl Rng {
    fn next_f32(&mut self) -> f32 {
        self.0 ^= self.0 << 13;
        self.0 ^= self.0 >> 7;
        self.0 ^= self.0 << 17;
        (self.0 >> 40) as f32 / (1u64 << 24) as f32
    }
}

fn kmeans(
    points: &[Vec<f32>],
    weights: &[f32],
    k: usize,
    seed: u64,
) -> (Vec<Vec<f32>>, Vec<usize>) {
    let mut rng = Rng(seed | 1);
    // k-means++ ponderado: cada nuevo centro con probabilidad ∝ peso × distancia².
    let mut centroids = vec![points[pick(weights, &mut rng)].clone()];
    while centroids.len() < k {
        let distances: Vec<f32> = points
            .iter()
            .zip(weights)
            .map(|(p, w)| {
                let d = centroids
                    .iter()
                    .map(|c| 1.0 - dot(p, c))
                    .fold(f32::MAX, f32::min)
                    .max(0.0);
                w * d * d
            })
            .collect();
        centroids.push(points[pick(&distances, &mut rng)].clone());
    }
    let mut assignments = vec![0usize; points.len()];
    for _ in 0..KMEANS_ITERATIONS {
        let mut changed = false;
        for (i, p) in points.iter().enumerate() {
            let nearest = nearest(p, &centroids);
            changed |= nearest != assignments[i];
            assignments[i] = nearest;
        }
        for (c, centroid) in centroids.iter_mut().enumerate() {
            let mut sum = vec![0f32; centroid.len()];
            for ((p, w), _) in points
                .iter()
                .zip(weights)
                .zip(&assignments)
                .filter(|(_, a)| **a == c)
            {
                for (s, v) in sum.iter_mut().zip(p) {
                    *s += w * v;
                }
            }
            if sum.iter().any(|v| *v != 0.0) {
                *centroid = unit(sum);
            }
        }
        if !changed {
            break;
        }
    }
    (centroids, assignments)
}

fn nearest(p: &[f32], centroids: &[Vec<f32>]) -> usize {
    centroids
        .iter()
        .enumerate()
        .max_by(|a, b| dot(p, a.1).total_cmp(&dot(p, b.1)))
        .map_or(0, |(i, _)| i)
}

fn pick(weights: &[f32], rng: &mut Rng) -> usize {
    let total: f32 = weights.iter().sum();
    if total <= 0.0 {
        return (rng.next_f32() * weights.len() as f32) as usize % weights.len();
    }
    let mut target = rng.next_f32() * total;
    for (i, w) in weights.iter().enumerate() {
        target -= w;
        if target <= 0.0 {
            return i;
        }
    }
    weights.len() - 1
}

fn simplified_silhouette(
    points: &[Vec<f32>],
    weights: &[f32],
    centroids: &[Vec<f32>],
    assignments: &[usize],
) -> f32 {
    if centroids.len() < 2 {
        // Un solo grupo: silueta neutra, así solo gana si ningún k > 1 separa algo.
        return 0.0;
    }
    let (mut sum, mut total) = (0f32, 0f32);
    for ((p, w), a) in points.iter().zip(weights).zip(assignments) {
        let own = 1.0 - dot(p, &centroids[*a]);
        let other = centroids
            .iter()
            .enumerate()
            .filter(|(c, _)| c != a)
            .map(|(_, c)| 1.0 - dot(p, c))
            .fold(f32::MAX, f32::min);
        let s = if own.max(other) > 1e-9 {
            (other - own) / own.max(other)
        } else {
            0.0
        };
        sum += w * s;
        total += w;
    }
    if total > 0.0 { sum / total } else { 0.0 }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Dos familias de canciones bien separadas (dimensiones 0–1 frente a 2–3) con un poco de variación.
    fn two_families() -> (Vec<f32>, usize) {
        let mut v = Vec::new();
        for i in 0..10 {
            let j = i as f32 * 0.01;
            v.extend([1.0 + j, 0.9 - j, 0.0, 0.1]);
        }
        for i in 0..10 {
            let j = i as f32 * 0.01;
            v.extend([0.0, 0.1, 1.0 + j, 0.9 - j]);
        }
        (v, 4)
    }

    #[test]
    fn similar_songs_score_higher() {
        let (v, dim) = two_families();
        let index = VectorIndex::from_floats(v, dim as u32).unwrap();
        let scores = index.cosine(index.vector(0));
        assert!(scores[0] > 0.99);
        assert!(scores[5] > scores[15]);
        assert!(scores[15] < 0.0);
    }

    #[test]
    fn clustering_finds_the_two_families() {
        let (v, dim) = two_families();
        let index = VectorIndex::from_floats(v, dim as u32).unwrap();
        let result = index.cluster((0..20).collect(), vec![1.0; 20], 1, 5, 42);
        assert_eq!(result.weights.len(), 2);
        let first = result.assignments[0];
        assert!(result.assignments[..10].iter().all(|a| *a == first));
        assert!(result.assignments[10..].iter().all(|a| *a != first));
    }

    #[test]
    fn mmr_mixes_families_instead_of_near_duplicates() {
        let (v, dim) = two_families();
        let index = VectorIndex::from_floats(v, dim as u32).unwrap();
        // La primera familia es algo más relevante, pero la segunda elección debe ser de la otra.
        let relevance: Vec<f32> = (0..20).map(|i| if i < 10 { 0.9 } else { 0.7 }).collect();
        let picked = index.mmr((0..20).collect(), relevance, 0.5, 2);
        assert!(picked[0] < 10);
        assert!(picked[1] >= 10);
    }

    #[test]
    fn rejects_bad_shapes_and_handles_empty() {
        assert!(VectorIndex::from_floats(vec![1.0, 2.0, 3.0], 2).is_err());
        let empty = VectorIndex::from_floats(Vec::new(), 4).unwrap();
        assert_eq!(empty.len(), 0);
        assert!(
            empty
                .cluster(Vec::new(), Vec::new(), 3, 8, 1)
                .centroids
                .is_empty()
        );
    }
}
