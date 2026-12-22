package com.example.ui.glitchr

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lightweight, allocation-minimal 3D vector & perspective projection math
 * for the Holo-Prism 3D Breach Cyberpunk Glitchr overlay.
 *
 * Pure Kotlin (no Android/Compose dependencies) so it is deterministic and unit-testable.
 */
data class Vec3(
    val x: Float,
    val y: Float,
    val z: Float
)

data class ProjectedPoint(
    val x: Float,
    val y: Float,
    val scale: Float,
    val depthZ: Float
)

data class Mesh3D(
    val vertices: List<Vec3>,
    val edges: List<Pair<Int, Int>>
)

object Glitchr3DMath {

    private const val MIN_CAMERA_DENOMINATOR = 0.45f

    /**
     * Rotates [v] around X, then Y, then Z axes (radians).
     */
    fun rotate3D(v: Vec3, ax: Float, ay: Float, az: Float): Vec3 {
        val cosX = cos(ax)
        val sinX = sin(ax)
        val y1 = v.y * cosX - v.z * sinX
        val z1 = v.y * sinX + v.z * cosX

        val cosY = cos(ay)
        val sinY = sin(ay)
        val x2 = v.x * cosY + z1 * sinY
        val z2 = -v.x * sinY + z1 * cosY

        val cosZ = cos(az)
        val sinZ = sin(az)
        val x3 = x2 * cosZ - y1 * sinZ
        val y3 = x2 * sinZ + y1 * cosZ

        return Vec3(x3, y3, z2)
    }

    /**
     * Perspective projection with safe clamping to prevent division by zero or NaN/Infinity
     * when a vertex approaches or crosses the camera plane.
     */
    fun project3D(
        v: Vec3,
        centerX: Float,
        centerY: Float,
        fov: Float,
        cameraZ: Float
    ): ProjectedPoint {
        val denom = (v.z + cameraZ).coerceAtLeast(MIN_CAMERA_DENOMINATOR)
        val scale = fov / denom
        return ProjectedPoint(
            x = centerX + v.x * scale,
            y = centerY + v.y * scale,
            scale = scale,
            depthZ = v.z
        )
    }

    /**
     * Projects an entire [Mesh3D] scaled, rotated, and translated in 3D space.
     */
    fun projectMesh(
        mesh: Mesh3D,
        centerX: Float,
        centerY: Float,
        scale: Float,
        ax: Float,
        ay: Float,
        az: Float,
        fov: Float,
        cameraZ: Float
    ): List<ProjectedPoint> {
        return mesh.vertices.map { vert ->
            val scaled = Vec3(vert.x * scale, vert.y * scale, vert.z * scale)
            val rotated = rotate3D(scaled, ax, ay, az)
            project3D(rotated, centerX, centerY, fov, cameraZ)
        }
    }

    /**
     * Octahedron: represents shortlink redirect hops & WebView/Amazon expansion.
     */
    val OCTAHEDRON: Mesh3D = Mesh3D(
        vertices = listOf(
            Vec3(1f, 0f, 0f),
            Vec3(-1f, 0f, 0f),
            Vec3(0f, 1f, 0f),
            Vec3(0f, -1f, 0f),
            Vec3(0f, 0f, 1f),
            Vec3(0f, 0f, -1f)
        ),
        edges = listOf(
            0 to 2, 0 to 3, 0 to 4, 0 to 5,
            1 to 2, 1 to 3, 1 to 4, 1 to 5,
            2 to 4, 4 to 3, 3 to 5, 5 to 2
        )
    )

    /**
     * Wireframe Vault Cube: represents archive snapshot lookups & tumbling success voxels.
     */
    val CUBE: Mesh3D = Mesh3D(
        vertices = listOf(
            Vec3(-0.78f, -0.78f, -0.78f),
            Vec3(0.78f, -0.78f, -0.78f),
            Vec3(0.78f, 0.78f, -0.78f),
            Vec3(-0.78f, 0.78f, -0.78f),
            Vec3(-0.78f, -0.78f, 0.78f),
            Vec3(0.78f, -0.78f, 0.78f),
            Vec3(0.78f, 0.78f, 0.78f),
            Vec3(-0.78f, 0.78f, 0.78f)
        ),
        edges = listOf(
            0 to 1, 1 to 2, 2 to 3, 3 to 0,
            4 to 5, 5 to 6, 6 to 7, 7 to 4,
            0 to 4, 1 to 5, 2 to 6, 3 to 7
        )
    )

    /**
     * Elongated Faceted Diamond Prism: represents subscriber gift-link discovery & auth.
     */
    val DIAMOND_PRISM: Mesh3D = Mesh3D(
        vertices = listOf(
            Vec3(0f, -1.25f, 0f),  // top apex
            Vec3(0f, 1.25f, 0f),   // bottom apex
            Vec3(0.85f, 0f, 0f),
            Vec3(0.42f, 0f, 0.74f),
            Vec3(-0.42f, 0f, 0.74f),
            Vec3(-0.85f, 0f, 0f),
            Vec3(-0.42f, 0f, -0.74f),
            Vec3(0.42f, 0f, -0.74f)
        ),
        edges = listOf(
            // Equatorial hex ring
            2 to 3, 3 to 4, 4 to 5, 5 to 6, 6 to 7, 7 to 2,
            // Top facets
            0 to 2, 0 to 3, 0 to 4, 0 to 5, 0 to 6, 0 to 7,
            // Bottom facets
            1 to 2, 1 to 3, 1 to 4, 1 to 5, 1 to 6, 1 to 7
        )
    )

    /**
     * Tetrahedron Pyramid: represents syndicated reprint discovery queries.
     */
    val TETRAHEDRON: Mesh3D = Mesh3D(
        vertices = listOf(
            Vec3(0f, -1.05f, 0f),
            Vec3(0.95f, 0.65f, 0.55f),
            Vec3(-0.95f, 0.65f, 0.55f),
            Vec3(0f, 0.65f, -1.05f)
        ),
        edges = listOf(
            0 to 1, 0 to 2, 0 to 3,
            1 to 2, 2 to 3, 3 to 1
        )
    )

    /**
     * Dual-Ring Hexagonal Scanner: represents paywall/region access inspection probes.
     */
    val HEX_SCANNER: Mesh3D = run {
        val verts = mutableListOf<Vec3>()
        val edges = mutableListOf<Pair<Int, Int>>()
        val sides = 6
        for (ring in 0..1) {
            val z = if (ring == 0) -0.26f else 0.26f
            val r = if (ring == 0) 0.95f else 0.72f
            for (i in 0 until sides) {
                val angle = (2.0 * PI * i / sides).toFloat()
                verts.add(Vec3(cos(angle) * r, sin(angle) * r, z))
            }
        }
        for (i in 0 until sides) {
            val next = (i + 1) % sides
            edges.add(i to next)
            edges.add((sides + i) to (sides + next))
            edges.add(i to (sides + i))
        }
        Mesh3D(verts, edges)
    }

    /**
     * Generates a wireframe 3D torus mesh for the Grand 3D Success Shockwave.
     */
    fun buildTorusMesh(
        majorRadius: Float = 1.0f,
        minorRadius: Float = 0.36f,
        uSteps: Int = 18,
        vSteps: Int = 8
    ): Mesh3D {
        val safeU = uSteps.coerceAtLeast(6)
        val safeV = vSteps.coerceAtLeast(4)
        val vertices = ArrayList<Vec3>(safeU * safeV)
        val edges = ArrayList<Pair<Int, Int>>(safeU * safeV * 2)

        for (iu in 0 until safeU) {
            val u = (2.0 * PI * iu / safeU).toFloat()
            val cosU = cos(u)
            val sinU = sin(u)
            for (iv in 0 until safeV) {
                val v = (2.0 * PI * iv / safeV).toFloat()
                val radial = majorRadius + minorRadius * cos(v)
                vertices.add(
                    Vec3(
                        x = radial * cosU,
                        y = radial * sinU,
                        z = minorRadius * sin(v)
                    )
                )
            }
        }

        for (iu in 0 until safeU) {
            val nextU = (iu + 1) % safeU
            for (iv in 0 until safeV) {
                val nextV = (iv + 1) % safeV
                val idx = iu * safeV + iv
                val idxNextU = nextU * safeV + iv
                val idxNextV = iu * safeV + nextV
                edges.add(idx to idxNextU)
                edges.add(idx to idxNextV)
            }
        }
        return Mesh3D(vertices, edges)
    }

    val GRAND_TORUS: Mesh3D = buildTorusMesh(
        majorRadius = 1.05f,
        minorRadius = 0.38f,
        uSteps = 18,
        vSteps = 8
    )

    fun meshForShape(shape: GlitchrShape3D): Mesh3D = when (shape) {
        GlitchrShape3D.OCTAHEDRON -> OCTAHEDRON
        GlitchrShape3D.CUBE -> CUBE
        GlitchrShape3D.DIAMOND_PRISM -> DIAMOND_PRISM
        GlitchrShape3D.TETRAHEDRON -> TETRAHEDRON
        GlitchrShape3D.HEX_SCANNER -> HEX_SCANNER
    }
}
