package com.xenworld.game

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.filament.Box
import com.google.android.filament.Camera
import com.google.android.filament.Colors
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndexBuffer
import com.google.android.filament.LightManager
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.MathUtils
import com.google.android.filament.RenderableManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.VertexBuffer
import com.google.android.filament.View as FilamentView
import com.google.android.filament.Viewport
import com.google.android.filament.android.DisplayHelper
import com.google.android.filament.android.FilamentHelper
import com.google.android.filament.android.UiHelper
import com.google.android.filament.filamat.MaterialBuilder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Xenworld en Android con Google Filament.
 *
 * - Render: patrón oficial de los samples de Filament (UiHelper + Engine + Choreographer).
 *   En 1.64.1 no existe ChoreographerHelper en Maven, así que el bucle de frames
 *   se implementa directamente con android.view.Choreographer.
 * - Material: se compila en tiempo de ejecución con MaterialBuilder (filamat-android),
 *   sin necesidad de matc ni de assets .filamat precompilados.
 * - Mundo: una sola malla con primitivas agrupadas por material (una instancia por tipo de cara).
 */
class MainActivity : Activity() {

    companion object {
        init {
            Filament.init()
        }
        private const val DEFAULT_SEED = 12345
    }

    // ---- Filament ----
    private lateinit var surfaceView: SurfaceView
    private lateinit var uiHelper: UiHelper
    private lateinit var displayHelper: DisplayHelper
    private lateinit var engine: Engine
    private lateinit var renderer: Renderer
    private lateinit var scene: Scene
    private lateinit var view: FilamentView
    private lateinit var camera: Camera
    private lateinit var material: Material
    private val materialInstances = mutableMapOf<FaceMat, MaterialInstance>()
    private var waterInstance: MaterialInstance? = null
    private var skybox: Skybox? = null
    private var swapChain: SwapChain? = null

    private var worldEntity = 0
    private var waterEntity = 0
    private var sunEntity = 0
    private val primBuffers = mutableListOf<Pair<VertexBuffer, IndexBuffer>>()
    private var waterBuffers: Pair<VertexBuffer, IndexBuffer>? = null

    // ---- Juego ----
    private lateinit var world: World
    private lateinit var player: PlayerController
    private var selectedBlockId: Int = BlockIds.GRASS
    private var isDay = true

    // ---- Entrada ----
    private val keysDown = mutableSetOf<Int>()
    private var jumpHeld = false
    private var downHeld = false
    private var breakHeld = false
    private var breakTimer = 0f
    private var joystickView: JoystickView? = null
    private var lookPointerId = -1
    private var lookLastX = 0f
    private var lookLastY = 0f

    // ---- UI / HUD ----
    private var hudView: TextView? = null
    private var flyBtnView: TextView? = null
    private var dayBtnView: TextView? = null
    private val hotbarSlots = mutableListOf<TextView>()
    private var flashText = ""
    private var flashTimer = 0f

    // ---- Bucle de frames ----
    private var lastFrameNanos = 0L
    private var fpsAccum = 0f
    private var fpsFrames = 0
    private var hudTimer = 0f
    private var lastFps = 60

    private val saveHandler = Handler(Looper.getMainLooper())
    private val saveRunnable = Runnable { saveWorld() }

    private val choreoCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            Choreographer.getInstance().postFrameCallback(this)
            handleFrame(frameTimeNanos)
        }
    }

    // ============ Ciclo de vida ============

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        world = World(DEFAULT_SEED)
        if (!world.load(saveFile())) {
            world.generate()
        }
        player = PlayerController(world)
        player.respawn()

        val root = FrameLayout(this)
        surfaceView = SurfaceView(this)
        root.addView(
            surfaceView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

        displayHelper = DisplayHelper(this)
        setupSurfaceView()
        setupFilament()
        setupView()
        setupScene()
        buildUi(root)
    }

    override fun onResume() {
        super.onResume()
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(choreoCallback)
    }

    override fun onPause() {
        super.onPause()
        Choreographer.getInstance().removeFrameCallback(choreoCallback)
        saveWorld()
    }

    override fun onDestroy() {
        super.onDestroy()
        Choreographer.getInstance().removeFrameCallback(choreoCallback)
        saveHandler.removeCallbacks(saveRunnable)

        uiHelper.detach()

        if (sunEntity != 0) {
            engine.destroyEntity(sunEntity)
            EntityManager.get().destroy(sunEntity)
        }
        if (waterEntity != 0) {
            engine.destroyEntity(waterEntity)
            EntityManager.get().destroy(waterEntity)
        }
        waterBuffers?.let {
            engine.destroyVertexBuffer(it.first)
            engine.destroyIndexBuffer(it.second)
        }
        if (worldEntity != 0) {
            engine.destroyEntity(worldEntity)
            EntityManager.get().destroy(worldEntity)
        }
        for ((vb, ib) in primBuffers) {
            engine.destroyVertexBuffer(vb)
            engine.destroyIndexBuffer(ib)
        }
        waterInstance?.let { engine.destroyMaterialInstance(it) }
        for (inst in materialInstances.values) engine.destroyMaterialInstance(inst)
        engine.destroyMaterial(material)
        skybox?.let { engine.destroySkybox(it) }
        engine.destroyView(view)
        engine.destroyScene(scene)
        engine.destroyCameraComponent(camera.entity)
        EntityManager.get().destroy(camera.entity)
        engine.destroy()
    }

    // ============ Setup de Filament (patrón oficial) ============

    private fun setupSurfaceView() {
        uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
        uiHelper.renderCallback = SurfaceCallback()
        uiHelper.attachTo(surfaceView)
    }

    private fun setupFilament() {
        engine = Engine.create()
        renderer = engine.createRenderer()
        scene = engine.createScene()
        view = engine.createView()
        camera = engine.createCamera(engine.entityManager.create())
    }

    private fun setupView() {
        view.camera = camera
        view.scene = scene
        // Sin post-proceso: colores planos y más FPS en móvil
        view.isPostProcessingEnabled = false
    }

    private fun setupScene() {
        buildMaterial()
        createMaterialInstances()
        setDayTime(true)
        rebuildWorldMesh()
        createWater()
        camera.setExposure(16.0f, 1.0f / 125.0f, 100.0f)
    }

    /** Compila el material "lit" en runtime con filamat (sin matc). */
    private fun buildMaterial() {
        MaterialBuilder.init()
        val matPackage = MaterialBuilder()
            .platform(MaterialBuilder.Platform.MOBILE)
            .name("XenworldLit")
            .shading(MaterialBuilder.Shading.LIT)
            .uniformParameter(MaterialBuilder.UniformType.FLOAT3, "baseColor")
            .material(
                "void material(inout MaterialInputs material) {\n" +
                    "    prepareMaterial(material);\n" +
                    "    material.baseColor.rgb = materialParams.baseColor;\n" +
                    "    material.roughness = 0.92;\n" +
                    "    material.metallic = 0.0;\n" +
                    "}\n"
            )
            .optimization(MaterialBuilder.Optimization.NONE)
            .build(engine)
        check(matPackage.isValid) { "Filamat no pudo compilar el material XenworldLit" }
        val buffer = matPackage.buffer
        material = Material.Builder().payload(buffer, buffer.remaining()).build(engine)
        MaterialBuilder.shutdown()
    }

    private fun createMaterialInstances() {
        for (mat in FaceMat.values()) {
            val inst = material.createInstance()
            val c = FaceColors.rgb(mat)
            inst.setParameter("baseColor", Colors.RgbType.SRGB, c[0], c[1], c[2])
            materialInstances[mat] = inst
        }
        // Material propio para la lámina de agua
        val water = material.createInstance()
        water.setParameter("baseColor", Colors.RgbType.SRGB, 0.16f, 0.42f, 0.85f)
        waterInstance = water
    }

    private fun setDayTime(day: Boolean) {
        isDay = day
        if (sunEntity != 0) {
            scene.removeEntity(sunEntity)
            engine.destroyEntity(sunEntity)
            EntityManager.get().destroy(sunEntity)
            sunEntity = 0
        }
        sunEntity = EntityManager.get().create()
        val (r, g, b) = Colors.cct(5500.0f, null)
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(r, g, b)
            .intensity(if (day) 110_000.0f else 6_000.0f)
            .direction(0.0f, -0.5f, -1.0f)
            .castShadows(true)
            .build(engine, sunEntity)
        scene.addEntity(sunEntity)

        skybox?.let { engine.destroySkybox(it) }
        skybox = if (day) {
            Skybox.Builder().color(0.35f, 0.55f, 0.85f, 1.0f).build(engine)
        } else {
            Skybox.Builder().color(0.01f, 0.02f, 0.05f, 1.0f).build(engine)
        }
        scene.skybox = skybox
        dayBtnView?.text = if (day) "☀ Día" else "🌙 Noche"
    }

    // ============ Mallado del mundo ============

    private class FaceDef(
        val dir: IntArray,
        val kind: Int, // 0 abajo, 1 arriba, 2 lado
        val corners: Array<IntArray>,
        val tangentFrame: FloatArray
    )

    private fun faceDefs(): List<FaceDef> {
        fun tf(nx: Float, ny: Float, nz: Float, tx: Float, ty: Float, tz: Float, bx: Float, by: Float, bz: Float): FloatArray {
            val out = FloatArray(4)
            MathUtils.packTangentFrame(tx, ty, tz, bx, by, bz, nx, ny, nz, out)
            return out
        }
        // Frames de tangentes copiados del sample oficial lit-cube (uno por dirección)
        val tfPX = tf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, -1f)
        val tfNX = tf(-1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, -1f)
        val tfPY = tf(0f, 1f, 0f, -1f, 0f, 0f, 0f, 0f, -1f)
        val tfNY = tf(0f, -1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f)
        val tfPZ = tf(0f, 0f, 1f, 0f, 1f, 0f, 1f, 0f, 0f)
        val tfNZ = tf(0f, 0f, -1f, 0f, -1f, 0f, 1f, 0f, 0f)
        return listOf(
            FaceDef(intArrayOf(1, 0, 0), 2, arrayOf(intArrayOf(1, 0, 0), intArrayOf(1, 1, 0), intArrayOf(1, 1, 1), intArrayOf(1, 0, 1)), tfPX),
            FaceDef(intArrayOf(-1, 0, 0), 2, arrayOf(intArrayOf(0, 0, 0), intArrayOf(0, 0, 1), intArrayOf(0, 1, 1), intArrayOf(0, 1, 0)), tfNX),
            FaceDef(intArrayOf(0, 1, 0), 1, arrayOf(intArrayOf(0, 1, 0), intArrayOf(0, 1, 1), intArrayOf(1, 1, 1), intArrayOf(1, 1, 0)), tfPY),
            FaceDef(intArrayOf(0, -1, 0), 0, arrayOf(intArrayOf(0, 0, 0), intArrayOf(1, 0, 0), intArrayOf(1, 0, 1), intArrayOf(0, 0, 1)), tfNY),
            FaceDef(intArrayOf(0, 0, 1), 2, arrayOf(intArrayOf(0, 0, 1), intArrayOf(1, 0, 1), intArrayOf(1, 1, 1), intArrayOf(0, 1, 1)), tfPZ),
            FaceDef(intArrayOf(0, 0, -1), 2, arrayOf(intArrayOf(0, 0, 0), intArrayOf(0, 1, 0), intArrayOf(1, 1, 0), intArrayOf(1, 0, 0)), tfNZ)
        )
    }

    private fun rebuildWorldMesh() {
        // Destruir la malla anterior
        if (worldEntity != 0) {
            scene.removeEntity(worldEntity)
            engine.destroyEntity(worldEntity)
            EntityManager.get().destroy(worldEntity)
            worldEntity = 0
        }
        for ((vb, ib) in primBuffers) {
            engine.destroyVertexBuffer(vb)
            engine.destroyIndexBuffer(ib)
        }
        primBuffers.clear()

        // Agrupar caras visibles por material
        val verts = mutableMapOf<FaceMat, MutableList<Float>>()
        val idxs = mutableMapOf<FaceMat, MutableList<Int>>()
        val faces = faceDefs()
        for (y in 0 until World.H) {
            for (z in 0 until World.D) {
                for (x in 0 until World.W) {
                    val b = world.blocks[world.idx(x, y, z)].toInt() and 0xFF
                    if (b == BlockIds.AIR) continue
                    for (f in faces) {
                        val nb = world.get(x + f.dir[0], y + f.dir[1], z + f.dir[2])
                        if (BlockTable.isOpaque(nb)) continue
                        if (b == BlockIds.GLASS && nb != BlockIds.AIR) continue
                        val mat = BlockTable.materialFor(b, f.kind)
                        val vList = verts.getOrPut(mat) { mutableListOf() }
                        val iList = idxs.getOrPut(mat) { mutableListOf() }
                        val base = vList.size / 7
                        for (c in f.corners) {
                            vList.add((x + c[0]).toFloat())
                            vList.add((y + c[1]).toFloat())
                            vList.add((z + c[2]).toFloat())
                            for (t in f.tangentFrame) vList.add(t)
                        }
                        iList.add(base); iList.add(base + 1); iList.add(base + 2)
                        iList.add(base); iList.add(base + 2); iList.add(base + 3)
                    }
                }
            }
        }

        val mats = FaceMat.values().filter { verts[it]?.isNotEmpty() == true }
        if (mats.isEmpty()) return

        val vertexSize = 7 * 4
        val primData = mutableListOf<Triple<FaceMat, VertexBuffer, IndexBuffer>>()
        val primCounts = mutableListOf<Int>()
        for (mat in mats) {
            val vList = verts[mat]!!
            val iList = idxs[mat]!!
            val vertexCount = vList.size / 7

            val vbData = ByteBuffer.allocate(vList.size * 4).order(ByteOrder.nativeOrder())
            for (v in vList) vbData.putFloat(v)
            vbData.flip()
            val vb = VertexBuffer.Builder()
                .bufferCount(1)
                .vertexCount(vertexCount)
                .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, vertexSize)
                .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 12, vertexSize)
                .build(engine)
            vb.setBufferAt(engine, 0, vbData)

            val ibData = ByteBuffer.allocate(iList.size * 4).order(ByteOrder.nativeOrder())
            for (i in iList) ibData.putInt(i)
            ibData.flip()
            val ib = IndexBuffer.Builder()
                .indexCount(iList.size)
                .bufferType(IndexBuffer.Builder.IndexType.UINT)
                .build(engine)
            ib.setBuffer(engine, ibData)

            primData.add(Triple(mat, vb, ib))
            primCounts.add(iList.size)
            primBuffers.add(vb to ib)
        }

        worldEntity = EntityManager.get().create()
        val builder = RenderableManager.Builder(primData.size)
            .boundingBox(Box(0f, 0f, 0f, World.W.toFloat(), World.H.toFloat(), World.D.toFloat()))
        primData.forEachIndexed { i, (mat, vb, ib) ->
            builder
                .geometry(i, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, primCounts[i])
                .material(i, materialInstances[mat]!!)
        }
        builder.build(engine, worldEntity)
        scene.addEntity(worldEntity)
    }

    /** Lámina de agua estática sobre el nivel del mar (entidad aparte, material azul). */
    private fun createWater() {
        val wy = World.WATER_Y + 0.42f
        val tf = FloatArray(4)
        MathUtils.packTangentFrame(-1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f, tf)
        val corners = arrayOf(
            floatArrayOf(0f, wy, 0f),
            floatArrayOf(0f, wy, World.D.toFloat()),
            floatArrayOf(World.W.toFloat(), wy, World.D.toFloat()),
            floatArrayOf(World.W.toFloat(), wy, 0f)
        )
        val vbData = ByteBuffer.allocate(4 * 7 * 4).order(ByteOrder.nativeOrder())
        for (c in corners) {
            vbData.putFloat(c[0]); vbData.putFloat(c[1]); vbData.putFloat(c[2])
            vbData.putFloat(tf[0]); vbData.putFloat(tf[1]); vbData.putFloat(tf[2]); vbData.putFloat(tf[3])
        }
        vbData.flip()
        val vb = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(4)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 28)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 12, 28)
            .build(engine)
        vb.setBufferAt(engine, 0, vbData)

        val ibData = ByteBuffer.allocate(6 * 4).order(ByteOrder.nativeOrder())
        for (i in intArrayOf(0, 1, 2, 0, 2, 3)) ibData.putInt(i)
        ibData.flip()
        val ib = IndexBuffer.Builder()
            .indexCount(6)
            .bufferType(IndexBuffer.Builder.IndexType.UINT)
            .build(engine)
        ib.setBuffer(engine, ibData)
        waterBuffers = vb to ib

        waterEntity = EntityManager.get().create()
        RenderableManager.Builder(1)
            .boundingBox(Box(0f, 0f, 0f, World.W.toFloat(), World.H.toFloat(), World.D.toFloat()))
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, 6)
            .material(0, waterInstance!!)
            .build(engine, waterEntity)
        scene.addEntity(waterEntity)
    }

    // ============ Bucle principal ============

    private val eyeTmp = FloatArray(3)
    private val dirTmp = FloatArray(3)

    private fun handleFrame(frameTimeNanos: Long) {
        val dt = if (lastFrameNanos == 0L) 0.016f
        else ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
        lastFrameNanos = frameTimeNanos

        updateGame(dt)

        player.eyePos(eyeTmp)
        player.lookDir(dirTmp)
        camera.lookAt(
            eyeTmp[0].toDouble(), eyeTmp[1].toDouble(), eyeTmp[2].toDouble(),
            (eyeTmp[0] + dirTmp[0] * 10).toDouble(),
            (eyeTmp[1] + dirTmp[1] * 10).toDouble(),
            (eyeTmp[2] + dirTmp[2] * 10).toDouble(),
            0.0, 1.0, 0.0
        )

        if (flashTimer > 0f) flashTimer -= dt
        fpsAccum += dt
        fpsFrames++
        hudTimer += dt
        if (hudTimer >= 0.5f) {
            if (fpsAccum > 0f) lastFps = (fpsFrames / fpsAccum).toInt()
            fpsAccum = 0f; fpsFrames = 0; hudTimer = 0f
            updateHud()
        }

        if (uiHelper.isReadyToRender) {
            val sc = swapChain
            if (sc != null) {
                if (renderer.beginFrame(sc, frameTimeNanos)) {
                    renderer.render(view)
                    renderer.endFrame()
                }
            }
        }
    }

    private fun updateGame(dt: Float) {
        var fwd = 0f
        var strafe = 0f
        if (keysDown.contains(KeyEvent.KEYCODE_W) || keysDown.contains(KeyEvent.KEYCODE_DPAD_UP)) fwd += 1f
        if (keysDown.contains(KeyEvent.KEYCODE_S) || keysDown.contains(KeyEvent.KEYCODE_DPAD_DOWN)) fwd -= 1f
        if (keysDown.contains(KeyEvent.KEYCODE_D) || keysDown.contains(KeyEvent.KEYCODE_DPAD_RIGHT)) strafe += 1f
        if (keysDown.contains(KeyEvent.KEYCODE_A) || keysDown.contains(KeyEvent.KEYCODE_DPAD_LEFT)) strafe -= 1f
        joystickView?.let {
            strafe += it.inputX
            fwd += -it.inputY
        }
        val jump = keysDown.contains(KeyEvent.KEYCODE_SPACE) || jumpHeld
        val shift = keysDown.contains(KeyEvent.KEYCODE_SHIFT_LEFT) || keysDown.contains(KeyEvent.KEYCODE_SHIFT_RIGHT)
        val down = shift || keysDown.contains(KeyEvent.KEYCODE_C) || downHeld
        player.update(
            dt,
            fwd.coerceIn(-1f, 1f),
            strafe.coerceIn(-1f, 1f),
            jump, down, shift
        )

        if (breakHeld) {
            breakTimer += dt
            if (breakTimer >= 0.23f) {
                breakBlock()
                breakTimer = 0f
            }
        }
    }

    private fun updateHud() {
        val extra = if (flashTimer > 0f && flashText.isNotEmpty()) " · $flashText" else ""
        val mode = if (player.fly) "Volando" else "Creativo"
        hudView?.text = "Xenworld · $lastFps FPS · XYZ ${player.x.toInt()} / ${player.y.toInt()} / ${player.z.toInt()} · $mode · ${BlockTable.byId(selectedBlockId)?.name ?: ""}$extra"
    }

    // ============ Acciones del jugador ============

    private fun breakBlock() {
        val hit = player.raycast() ?: return
        if (hit.y <= 0) return // roca madre irrompible
        world.set(hit.x, hit.y, hit.z, BlockIds.AIR)
        rebuildWorldMesh()
        queueSave()
    }

    private fun placeBlock() {
        val hit = player.raycast() ?: return
        val x = hit.x + hit.nx
        val y = hit.y + hit.ny
        val z = hit.z + hit.nz
        if (world.get(x, y, z) != BlockIds.AIR) return
        if (player.intersectsPlayer(x, y, z)) return
        world.set(x, y, z, selectedBlockId)
        rebuildWorldMesh()
        queueSave()
    }

    private fun toggleFly() {
        player.fly = !player.fly
        player.velX = 0f; player.velY = 0f; player.velZ = 0f
        flyBtnView?.text = if (player.fly) "✈ Volando" else "✈ Volar"
        flash(if (player.fly) "🕊 Volar: ON" else "🚶 Volar: OFF")
    }

    private fun newWorld() {
        val newSeed = (10000..99999).random()
        world = World(newSeed)
        world.generate()
        player.world = world
        player.respawn()
        rebuildWorldMesh()
        saveWorld()
        flash("🌍 Mundo nuevo · semilla $newSeed")
    }

    private fun selectBlock(id: Int) {
        selectedBlockId = id
        refreshHotbar()
        flash(BlockTable.byId(id)?.name ?: "")
    }

    // ============ Guardado ============

    private fun saveFile(): File = File(filesDir, "world.bin")

    private fun saveWorld() {
        try {
            world.save(saveFile())
            flash("💾 Mundo guardado")
        } catch (e: Exception) {
            flash("Error al guardar")
        }
    }

    private fun queueSave() {
        saveHandler.removeCallbacks(saveRunnable)
        saveHandler.postDelayed(saveRunnable, 1500)
    }

    private fun flash(msg: String) {
        flashText = msg
        flashTimer = 2.2f
        updateHud()
    }

    // ============ Teclado (emulador / teclado físico) ============

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        keysDown.add(keyCode)
        val first = event?.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_F -> { if (first) toggleFly() }
            KeyEvent.KEYCODE_G -> { if (first) saveWorld() }
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> {
                val i = keyCode - KeyEvent.KEYCODE_1
                if (i in BlockTable.hotbar.indices) selectBlock(BlockTable.hotbar[i].id)
            }
            KeyEvent.KEYCODE_0 -> {
                if (BlockTable.hotbar.size > 9) selectBlock(BlockTable.hotbar[9].id)
            }
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_D,
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT,
            KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_G,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        keysDown.remove(keyCode)
        return super.onKeyUp(keyCode, event)
    }

    // ============ UI táctil ============

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun roundedBg(color: Int, radiusDp: Int, strokeColor: Int = Color.TRANSPARENT, strokeDp: Int = 0): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
        }
    }

    private fun ovalBg(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.argb(110, 0, 0, 0))
        setStroke(dp(2), Color.argb(180, 255, 255, 255))
    }

    private fun refreshHotbar() {
        hotbarSlots.forEachIndexed { i, slot ->
            val def = BlockTable.hotbar[i]
            val sel = def.id == selectedBlockId
            slot.background = roundedBg(0xFF000000.toInt() or def.uiHex, 6, if (sel) Color.WHITE else Color.BLACK, if (sel) 3 else 2)
        }
    }

    private fun buildUi(root: FrameLayout) {
        val matchAll = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )

        // Zona de mirada (derecha de la pantalla): arrastrar gira la cámara.
        // Se añade antes que los botones para quedar por debajo de ellos.
        val lookPad = View(this)
        lookPad.setBackgroundColor(Color.TRANSPARENT)
        val lookLp = FrameLayout.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.55).toInt(),
            FrameLayout.LayoutParams.MATCH_PARENT
        )
        lookLp.gravity = Gravity.END or Gravity.TOP
        lookPad.layoutParams = lookLp
        lookPad.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lookPointerId = ev.getPointerId(0)
                    lookLastX = ev.x; lookLastY = ev.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val i = ev.findPointerIndex(lookPointerId)
                    if (i >= 0) {
                        val nx = ev.getX(i)
                        val ny = ev.getY(i)
                        player.yaw -= (nx - lookLastX) * 0.005f
                        player.pitch = (player.pitch - (ny - lookLastY) * 0.005f).coerceIn(-1.55f, 1.55f)
                        lookLastX = nx; lookLastY = ny
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    lookPointerId = -1
                    true
                }
                else -> true
            }
        }
        root.addView(lookPad)

        // Miras (crosshair)
        val cross = TextView(this).apply {
            text = "+"
            textSize = 26f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setShadowLayer(4f, 1f, 1f, Color.BLACK)
        }
        val crossLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )
        crossLp.gravity = Gravity.CENTER
        cross.layoutParams = crossLp
        root.addView(cross)

        // HUD superior izquierdo
        val hud = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(dp(8), dp(5), dp(8), dp(5))
            background = roundedBg(Color.argb(120, 0, 0, 0), 8)
        }
        hudView = hud
        val hudLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )
        hudLp.gravity = Gravity.TOP or Gravity.START
        hudLp.setMargins(dp(10), dp(10), 0, 0)
        hud.layoutParams = hudLp
        root.addView(hud)

        // Botones superiores derechos
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(Color.argb(120, 0, 0, 0), 8)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        fun topBtn(label: String, onClick: () -> Unit): TextView {
            val tv = TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(Color.WHITE)
                setPadding(dp(8), dp(5), dp(8), dp(5))
                setOnClickListener { onClick() }
            }
            topBar.addView(tv)
            return tv
        }
        dayBtnView = topBtn("☀ Día") { setDayTime(!isDay) }
        topBtn("💾 Guardar") { saveWorld() }
        flyBtnView = topBtn("✈ Volar") { toggleFly() }
        topBtn("🌍 Nuevo") { newWorld() }
        val topLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )
        topLp.gravity = Gravity.TOP or Gravity.END
        topLp.setMargins(0, dp(10), dp(10), 0)
        topBar.layoutParams = topLp
        root.addView(topBar)

        // Joystick izquierdo
        val joy = JoystickView(this)
        joystickView = joy
        val joyLp = FrameLayout.LayoutParams(dp(110), dp(110))
        joyLp.gravity = Gravity.BOTTOM or Gravity.START
        joyLp.setMargins(dp(18), 0, 0, dp(92))
        joy.layoutParams = joyLp
        root.addView(joy)

        // Botones de acción (mantener pulsado)
        fun holdRoundButton(label: String, gravity: Int, marginRight: Int, marginBottom: Int, onChange: (Boolean) -> Unit): TextView {
            val tv = TextView(this).apply {
                text = label
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = ovalBg()
                setOnTouchListener { v, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> { onChange(true); v.alpha = 0.55f; true }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { onChange(false); v.alpha = 1f; true }
                        else -> true
                    }
                }
            }
            val lp = FrameLayout.LayoutParams(dp(56), dp(56))
            lp.gravity = gravity
            lp.setMargins(0, 0, dp(marginRight), dp(marginBottom))
            tv.layoutParams = lp
            root.addView(tv)
            return tv
        }
        holdRoundButton("⬆", Gravity.BOTTOM or Gravity.END, 20, 100) { jumpHeld = it }
        holdRoundButton("⛏", Gravity.BOTTOM or Gravity.END, 92, 84) {
            breakHeld = it
            if (it) {
                breakBlock()
                breakTimer = 0f
            }
        }
        // Botón poner (un toque por bloque)
        val placeBtn = TextView(this).apply {
            text = "🧱"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = ovalBg()
            setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) placeBlock()
                true
            }
        }
        val placeLp = FrameLayout.LayoutParams(dp(56), dp(56))
        placeLp.gravity = Gravity.BOTTOM or Gravity.END
        placeLp.setMargins(0, 0, dp(20), dp(172))
        placeBtn.layoutParams = placeLp
        root.addView(placeBtn)

        // Hotbar inferior centrada
        val hotbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(Color.argb(120, 0, 0, 0), 8)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        BlockTable.hotbar.take(10).forEachIndexed { i, def ->
            val slot = TextView(this).apply {
                text = "${(i + 1) % 10}"
                textSize = 10f
                gravity = Gravity.BOTTOM or Gravity.START
                setTextColor(Color.WHITE)
                setShadowLayer(3f, 1f, 1f, Color.BLACK)
                setOnClickListener { selectBlock(def.id) }
            }
            val lp = LinearLayout.LayoutParams(dp(38), dp(38))
            lp.setMargins(dp(2), 0, dp(2), 0)
            slot.layoutParams = lp
            hotbar.addView(slot)
            hotbarSlots.add(slot)
        }
        val hotLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )
        hotLp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        hotLp.setMargins(0, 0, 0, dp(10))
        hotbar.layoutParams = hotLp
        root.addView(hotbar)
        refreshHotbar()

        updateHud()
    }

    // ============ Callbacks de superficie (patrón oficial) ============

    inner class SurfaceCallback : UiHelper.RendererCallback {
        override fun onNativeWindowChanged(surface: Surface) {
            swapChain?.let { engine.destroySwapChain(it) }
            swapChain = engine.createSwapChain(surface)
            displayHelper.attach(renderer, surfaceView.display)
        }

        override fun onDetachedFromSurface() {
            displayHelper.detach()
            swapChain?.let {
                engine.destroySwapChain(it)
                engine.flushAndWait()
                swapChain = null
            }
        }

        override fun onResized(width: Int, height: Int) {
            val aspect = width.toDouble() / height.toDouble()
            camera.setProjection(75.0, aspect, 0.1, 500.0, Camera.Fov.VERTICAL)
            view.viewport = Viewport(0, 0, width, height)
            FilamentHelper.synchronizePendingFrames(engine)
        }
    }
}

/** Joystick táctil: inputX (derecha +) e inputY (abajo +), en -1..1. */
class JoystickView(context: Context) : View(context) {

    var inputX = 0f
    var inputY = 0f
    private var knobX = 0f
    private var knobY = 0f
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 255, 255, 255)
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) / 2f
        canvas.drawCircle(cx, cy, radius - 4f, basePaint)
        canvas.drawCircle(cx, cy, radius - 4f, ringPaint)
        canvas.drawCircle(cx + knobX, cy + knobY, radius * 0.42f, knobPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cx = width / 2f
        val cy = height / 2f
        val maxR = (minOf(width, height) / 2f - 10f).coerceAtLeast(1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                var dx = event.x - cx
                var dy = event.y - cy
                val len = kotlin.math.sqrt(dx * dx + dy * dy)
                if (len > maxR) {
                    dx *= maxR / len
                    dy *= maxR / len
                }
                knobX = dx
                knobY = dy
                inputX = (dx / maxR).coerceIn(-1f, 1f)
                inputY = (dy / maxR).coerceIn(-1f, 1f)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                knobX = 0f; knobY = 0f
                inputX = 0f; inputY = 0f
                invalidate()
                return true
            }
            else -> return true
        }
    }
}
