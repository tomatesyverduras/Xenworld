package com.xenworld.game

import java.io.File
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Mundo voxel único (48x48x32 en v1) generado proceduralmente con ruido de valor.
 * Misma receta que el prototipo web: colinas + montañas, playa, árboles y nivel de agua.
 *
 * Guardado: archivo binario "mundo.bin" = semilla (Int, 4 bytes LE) + un byte por voxel.
 */
class World(var seed: Int) {

    companion object {
        const val W = 48
        const val D = 48
        const val H = 32
        const val WATER_Y = 7
        private const val SAVE_MAGIC = 0x584C5752 // "XLWR" por si guardamos versiones
    }

    val blocks = ByteArray(W * D * H)

    fun idx(x: Int, y: Int, z: Int): Int = (y * D + z) * W + x

    fun get(x: Int, y: Int, z: Int): Int {
        if (x < 0 || z < 0 || x >= W || z >= D || y < 0) return BlockIds.BEDROCK
        if (y >= H) return BlockIds.AIR
        return blocks[idx(x, y, z)].toInt() and 0xFF
    }

    fun set(x: Int, y: Int, z: Int, id: Int) {
        if (x >= 0 && z >= 0 && x < W && z < D && y >= 0 && y < H) {
            blocks[idx(x, y, z)] = id.toByte()
        }
    }

    fun isSolid(x: Int, y: Int, z: Int): Boolean = get(x, y, z) != BlockIds.AIR

    // ---- Ruido de valor determinista por semilla ----

    private fun hash2(ix: Int, iz: Int): Double {
        var n = (ix * 374761393 + iz * 668265263 + seed * 974711)
        n = n xor (n ushr 13)
        n *= 1274126177
        return ((n xor (n ushr 16)).toUInt().toLong() and 0xFFFFFFFFL).toDouble() / 4294967295.0
    }

    private fun vnoise(x: Double, z: Double): Double {
        val ix = floor(x).toInt()
        val iz = floor(z).toInt()
        val fx = x - ix
        val fz = z - iz
        val sx = fx * fx * (3 - 2 * fx)
        val sz = fz * fz * (3 - 2 * fz)
        val a = hash2(ix, iz)
        val b = hash2(ix + 1, iz)
        val c = hash2(ix, iz + 1)
        val d = hash2(ix + 1, iz + 1)
        return a + (b - a) * sx + (c - a) * sz + (a - b - c + d) * sx * sz
    }

    private fun fbm(x: Double, z: Double): Double {
        var v = 0.0
        var amp = 0.5
        var f = 1.0
        repeat(4) {
            v += amp * vnoise(x * f, z * f)
            f *= 2.1
            amp *= 0.5
        }
        return v
    }

    fun terrainH(x: Int, z: Int): Int {
        var h = 6.0 + fbm(x * 0.045, z * 0.045) * 15.0
        val m = max(0.0, fbm(x * 0.016 + 100.0, z * 0.016 + 100.0) - 0.58) * 46.0
        h += m
        return max(2, min(H - 9, floor(h).toInt()))
    }

    fun generate() {
        blocks.fill(BlockIds.AIR.toByte())
        for (x in 0 until W) {
            for (z in 0 until D) {
                val h = terrainH(x, z)
                for (y in 0..h) {
                    val b = when {
                        y == 0 -> BlockIds.BEDROCK
                        y == h -> when {
                            h >= 24 -> BlockIds.SNOW
                            h <= WATER_Y + 1 -> BlockIds.SAND
                            else -> BlockIds.GRASS
                        }
                        y >= h - 3 -> if (h <= WATER_Y + 1) BlockIds.SAND else BlockIds.DIRT
                        else -> BlockIds.STONE
                    }
                    blocks[idx(x, y, z)] = b.toByte()
                }
                // Árboles dispersos (determinista por columna)
                val r = hash2(x * 3 + 77, z * 3 + 131)
                if (h > WATER_Y + 2 && h < 23 && r > 0.986 && x > 2 && x < W - 3 && z > 2 && z < D - 3) {
                    val th = 4 + floor(hash2(x, z * 7) * 2).toInt()
                    for (y in 1..th) blocks[idx(x, h + y, z)] = BlockIds.LOG.toByte()
                    for (dy in th - 1..th + 1) {
                        for (dx in -2..2) {
                            for (dz in -2..2) {
                                if (dx == 0 && dz == 0 && dy <= th) continue
                                if (kotlin.math.abs(dx) == 2 && kotlin.math.abs(dz) == 2 && dy != th) continue
                                val px = x + dx
                                val py = h + dy
                                val pz = z + dz
                                if (py in 0 until H && get(px, py, pz) == BlockIds.AIR) {
                                    blocks[idx(px, py, pz)] = BlockIds.LEAVES.toByte()
                                }
                            }
                        }
                    }
                    if (h + th + 2 < H) blocks[idx(x, h + th + 2, z)] = BlockIds.LEAVES.toByte()
                }
            }
        }
    }

    // ---- Guardado / carga ----

    fun save(file: File) {
        val out = ByteArray(8 + blocks.size)
        // magic + semilla en little-endian
        out[0] = (SAVE_MAGIC and 0xFF).toByte()
        out[1] = ((SAVE_MAGIC shr 8) and 0xFF).toByte()
        out[2] = ((SAVE_MAGIC shr 16) and 0xFF).toByte()
        out[3] = ((SAVE_MAGIC shr 24) and 0xFF).toByte()
        out[4] = (seed and 0xFF).toByte()
        out[5] = ((seed shr 8) and 0xFF).toByte()
        out[6] = ((seed shr 16) and 0xFF).toByte()
        out[7] = ((seed shr 24) and 0xFF).toByte()
        blocks.copyInto(out, 8)
        file.writeBytes(out)
    }

    /** Devuelve true si cargó un mundo válido del archivo. */
    fun load(file: File): Boolean {
        if (!file.exists()) return false
        val data = try {
            file.readBytes()
        } catch (e: Exception) {
            return false
        }
        if (data.size != 8 + blocks.size) return false
        val magic = (data[0].toInt() and 0xFF) or ((data[1].toInt() and 0xFF) shl 8) or
            ((data[2].toInt() and 0xFF) shl 16) or ((data[3].toInt() and 0xFF) shl 24)
        if (magic != SAVE_MAGIC) return false
        seed = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8) or
            ((data[6].toInt() and 0xFF) shl 16) or ((data[7].toInt() and 0xFF) shl 24)
        data.copyInto(blocks, 0, 8, data.size)
        return true
    }
}
