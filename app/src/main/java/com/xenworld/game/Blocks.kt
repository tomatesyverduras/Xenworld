package com.xenworld.game

/** IDs de bloque del mundo (valores guardados en el mundo.bin). No reordenar: rompería guardados. */
object BlockIds {
    const val AIR = 0
    const val GRASS = 1
    const val DIRT = 2
    const val STONE = 3
    const val COBBLE = 4
    const val PLANKS = 5
    const val LOG = 6
    const val LEAVES = 7
    const val SAND = 8
    const val GLASS = 9
    const val BRICK = 10
    const val SNOW = 11
    const val BEDROCK = 12
}

/**
 * Materiales de cara de Filament. En v1 cada material es una instancia del mismo
 * material "lit" compilado en runtime, con su propio baseColor.
 * Así una sola malla dibuja el mundo agrupando caras por material.
 */
enum class FaceMat {
    GRASS_TOP, GRASS_SIDE, DIRT, STONE, COBBLE, PLANKS,
    LOG_SIDE, LOG_TOP, LEAVES, SAND, GLASS, BRICK, SNOW, BEDROCK
}

/** Color sRGB (0..1) de cada material. Debe coincidir con el atlas del prototipo web. */
object FaceColors {
    fun rgb(mat: FaceMat): FloatArray {
        val hex = when (mat) {
            FaceMat.GRASS_TOP -> 0x6AB04A
            FaceMat.GRASS_SIDE -> 0x77563A // lateral marrón tipo tierra (sin textura en v1)
            FaceMat.DIRT -> 0x866043
            FaceMat.STONE -> 0x7D7D7D
            FaceMat.COBBLE -> 0x6E6E6E
            FaceMat.PLANKS -> 0xAC8A52
            FaceMat.LOG_SIDE -> 0x685232
            FaceMat.LOG_TOP -> 0xB09460
            FaceMat.LEAVES -> 0x3A742C
            FaceMat.SAND -> 0xDBCFA3
            FaceMat.GLASS -> 0xBEE4F5
            FaceMat.BRICK -> 0x963C32
            FaceMat.SNOW -> 0xF0F8FA
            FaceMat.BEDROCK -> 0x464646
        }
        return floatArrayOf(
            ((hex shr 16) and 0xFF) / 255f,
            ((hex shr 8) and 0xFF) / 255f,
            (hex and 0xFF) / 255f
        )
    }
}

data class BlockDef(
    val id: Int,
    val name: String,
    val top: FaceMat,
    val side: FaceMat,
    val bottom: FaceMat,
    /** Color para pintar el hueco de la hotbar en la UI. */
    val uiHex: Int
)

object BlockTable {
    val defs: List<BlockDef> = listOf(
        BlockDef(BlockIds.GRASS, "Césped", FaceMat.GRASS_TOP, FaceMat.GRASS_SIDE, FaceMat.DIRT, 0x6AB04A),
        BlockDef(BlockIds.DIRT, "Tierra", FaceMat.DIRT, FaceMat.DIRT, FaceMat.DIRT, 0x866043),
        BlockDef(BlockIds.STONE, "Piedra", FaceMat.STONE, FaceMat.STONE, FaceMat.STONE, 0x7D7D7D),
        BlockDef(BlockIds.COBBLE, "Adoquín", FaceMat.COBBLE, FaceMat.COBBLE, FaceMat.COBBLE, 0x6E6E6E),
        BlockDef(BlockIds.PLANKS, "Tablas", FaceMat.PLANKS, FaceMat.PLANKS, FaceMat.PLANKS, 0xAC8A52),
        BlockDef(BlockIds.LOG, "Tronco", FaceMat.LOG_TOP, FaceMat.LOG_SIDE, FaceMat.LOG_TOP, 0x685232),
        BlockDef(BlockIds.LEAVES, "Hojas", FaceMat.LEAVES, FaceMat.LEAVES, FaceMat.LEAVES, 0x3A742C),
        BlockDef(BlockIds.SAND, "Arena", FaceMat.SAND, FaceMat.SAND, FaceMat.SAND, 0xDBCFA3),
        BlockDef(BlockIds.GLASS, "Vidrio", FaceMat.GLASS, FaceMat.GLASS, FaceMat.GLASS, 0xBEE4F5),
        BlockDef(BlockIds.BRICK, "Ladrillo", FaceMat.BRICK, FaceMat.BRICK, FaceMat.BRICK, 0x963C32),
        BlockDef(BlockIds.SNOW, "Nieve", FaceMat.SNOW, FaceMat.SNOW, FaceMat.DIRT, 0xF0F8FA),
        BlockDef(BlockIds.BEDROCK, "Roca madre", FaceMat.BEDROCK, FaceMat.BEDROCK, FaceMat.BEDROCK, 0x464646)
    )

    private val byIdMap = defs.associateBy { it.id }

    fun byId(id: Int): BlockDef? = byIdMap[id]

    /** Caras colocables en la hotbar (sin roca madre). */
    val hotbar: List<BlockDef> = defs.filter { it.id != BlockIds.BEDROCK }

    /** face: 0 = abajo, 1 = arriba, 2 = lado */
    fun materialFor(blockId: Int, face: Int): FaceMat {
        val d = byId(blockId) ?: return FaceMat.STONE
        return when (face) {
            0 -> d.bottom
            1 -> d.top
            else -> d.side
        }
    }

    fun isOpaque(blockId: Int): Boolean = blockId != BlockIds.AIR && blockId != BlockIds.GLASS
}
