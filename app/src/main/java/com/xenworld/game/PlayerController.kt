package com.xenworld.game

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

data class BlockHit(val x: Int, val y: Int, val z: Int, val nx: Int, val ny: Int, val nz: Int)

/**
 * Jugador en primera persona: física AABB contra el mundo voxel,
 * gravedad/salto/nado/vuelo y raycast DDA para romper y poner bloques.
 * Misma lógica que el prototipo web.
 */
class PlayerController(var world: World) {

    companion object {
        const val HALF_W = 0.3f
        const val HEIGHT = 1.8f
        const val EYE = 1.62f
    }

    var x = World.W / 2f
    var y = 24f
    var z = World.D / 2f

    var velX = 0f
    var velY = 0f
    var velZ = 0f

    var yaw = 0.6f      // radianes; 0 = mirando hacia -Z
    var pitch = -0.15f  // radianes; negativo = hacia abajo
    var onGround = false
    var fly = false

    fun lookDir(out: FloatArray) {
        val cp = cos(pitch.toDouble()).toFloat()
        out[0] = -sin(yaw.toDouble()).toFloat() * cp
        out[1] = sin(pitch.toDouble()).toFloat()
        out[2] = -cos(yaw.toDouble()).toFloat() * cp
    }

    fun eyePos(out: FloatArray) {
        out[0] = x
        out[1] = y + EYE
        out[2] = z
    }

    fun respawn() {
        val cx = World.W / 2
        val cz = World.D / 2
        x = cx + 0.5f
        z = cz + 0.5f
        y = world.terrainH(cx, cz) + 1.01f
        velX = 0f; velY = 0f; velZ = 0f
    }

    fun inWater(): Boolean {
        if (y >= World.WATER_Y + 0.4f) return false
        val bx = floor(x.toDouble()).toInt()
        val bz = floor(z.toDouble()).toInt()
        if (bx < 0 || bz < 0 || bx >= World.W || bz >= World.D) return false
        return world.get(bx, floor(y + 0.4).toInt(), bz) == BlockIds.AIR &&
            world.terrainH(bx, bz) < World.WATER_Y && y > world.terrainH(bx, bz)
    }

    private fun collides(px: Float, py: Float, pz: Float): Boolean {
        val x0 = floor((px - HALF_W).toDouble()).toInt()
        val x1 = floor((px + HALF_W - 0.0001).toDouble()).toInt()
        val y0 = floor(py.toDouble()).toInt()
        val y1 = floor((py + HEIGHT - 0.0001).toDouble()).toInt()
        val z0 = floor((pz - HALF_W).toDouble()).toInt()
        val z1 = floor((pz + HALF_W - 0.0001).toDouble()).toInt()
        for (by in y0..y1) {
            for (bx in x0..x1) {
                for (bz in z0..z1) {
                    if (world.get(bx, by, bz) != BlockIds.AIR) return true
                }
            }
        }
        return false
    }

    // axis: 0 = X, 1 = Y, 2 = Z
    private fun moveAxis(axis: Int, amt: Float) {
        if (amt == 0f) return
        when (axis) {
            0 -> x += amt
            1 -> y += amt
            else -> z += amt
        }
        if (!collides(x, y, z)) return
        when (axis) {
            0 -> {
                x = if (amt > 0) floor((x + HALF_W).toDouble()).toFloat() - HALF_W - 0.001f
                else floor((x - HALF_W).toDouble()).toFloat() + 1f + HALF_W + 0.001f
                velX = 0f
            }
            2 -> {
                z = if (amt > 0) floor((z + HALF_W).toDouble()).toFloat() - HALF_W - 0.001f
                else floor((z - HALF_W).toDouble()).toFloat() + 1f + HALF_W + 0.001f
                velZ = 0f
            }
            else -> {
                if (amt < 0) {
                    y = floor(y.toDouble()).toFloat() + 1f
                    onGround = true
                } else {
                    y = floor((y + HEIGHT).toDouble()).toFloat() - HEIGHT - 0.001f
                }
                velY = 0f
            }
        }
    }

    /**
     * @param forward -1..1 (W positivo), @param strafe -1..1 (D positivo)
     */
    fun update(dt: Float, forward: Float, strafe: Float, jump: Boolean, down: Boolean, sprint: Boolean) {
        val speed = (when {
            fly -> 11f
            inWater() -> 4.2f
            else -> 6.2f
        }) * if (sprint && !fly) 1.7f else 1f

        val sy = sin(yaw.toDouble()).toFloat()
        val cy = cos(yaw.toDouble()).toFloat()
        // forward = (-sinYaw, 0, -cosYaw); right = (cosYaw, 0, -sinYaw)
        var wx = -sy * forward + cy * strafe
        var wz = -cy * forward - sy * strafe
        val len = sqrt(wx * wx + wz * wz)
        if (len > 1f) {
            wx /= len; wz /= len
        }
        velX = wx * speed
        velZ = wz * speed

        if (fly) {
            velY = (if (jump) 7f else 0f) + (if (down) -7f else 0f)
        } else if (inWater()) {
            velY -= 9f * dt
            velY *= 0.92f
            if (jump) velY = 3.4f
        } else {
            velY -= 28f * dt
            if (velY < -42f) velY = -42f
            if (jump && onGround) {
                velY = 9.2f
                onGround = false
            }
        }

        onGround = false
        moveAxis(0, velX * dt)
        moveAxis(2, velZ * dt)
        moveAxis(1, velY * dt)

        if (y < -10f) respawn()
    }

    /** Raycast voxel DDA desde el ojo en la dirección de mirada. */
    fun raycast(maxDist: Float = 6f): BlockHit? {
        val eye = FloatArray(3)
        val dir = FloatArray(3)
        eyePos(eye)
        lookDir(dir)
        var bx = floor(eye[0].toDouble()).toInt()
        var by = floor(eye[1].toDouble()).toInt()
        var bz = floor(eye[2].toDouble()).toInt()
        val sx = if (dir[0] > 0) 1 else -1
        val sy = if (dir[1] > 0) 1 else -1
        val sz = if (dir[2] > 0) 1 else -1
        fun inv(v: Float): Float = if (kotlin.math.abs(v) < 1e-9f) 1e9f else kotlin.math.abs(1f / v)
        val tdx = inv(dir[0]); val tdy = inv(dir[1]); val tdz = inv(dir[2])
        var tmx = (if (dir[0] > 0) bx + 1 - eye[0] else eye[0] - bx) * tdx
        var tmy = (if (dir[1] > 0) by + 1 - eye[1] else eye[1] - by) * tdy
        var tmz = (if (dir[2] > 0) bz + 1 - eye[2] else eye[2] - bz) * tdz
        var nx = 0; var ny = 0; var nz = 0
        var t = 0f
        repeat(128) {
            when {
                tmx < tmy && tmx < tmz -> { bx += sx; t = tmx; tmx += tdx; nx = -sx; ny = 0; nz = 0 }
                tmy < tmz -> { by += sy; t = tmy; tmy += tdy; nx = 0; ny = -sy; nz = 0 }
                else -> { bz += sz; t = tmz; tmz += tdz; nx = 0; ny = 0; nz = -sz }
            }
            if (t > maxDist) return null
            if (world.get(bx, by, bz) != BlockIds.AIR) return BlockHit(bx, by, bz, nx, ny, nz)
        }
        return null
    }

    /** ¿El bloque (x,y,z) se solapa con la caja del jugador? (para no colocarse dentro) */
    fun intersectsPlayer(bx: Int, by: Int, bz: Int): Boolean {
        return bx + 1 > x - HALF_W && bx < x + HALF_W &&
            bz + 1 > z - HALF_W && bz < z + HALF_W &&
            by + 1 > y && by < y + HEIGHT
    }
}
