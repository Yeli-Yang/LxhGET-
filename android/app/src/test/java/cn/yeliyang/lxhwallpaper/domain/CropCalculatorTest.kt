package cn.yeliyang.lxhwallpaper.domain

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CropCalculatorTest {

    @Test
    fun matchesSharedGoldenVectorsPixelForPixel() {
        val vectorFile = listOf(
            File("../schema/crop-golden-vectors.json"),
            File("../../schema/crop-golden-vectors.json"),
        ).firstOrNull { it.exists() }
            ?: error("Could not locate schema/crop-golden-vectors.json from ${File(".").absolutePath}")

        val root = JSONObject(vectorFile.readText(Charsets.UTF_8))
        val vectors = root.getJSONArray("vectors")
        assertTrue("Expected at least 10 golden vectors", vectors.length() >= 10)

        for (i in 0 until vectors.length()) {
            val v = vectors.getJSONObject(i)
            val name = v.getString("name")
            val boxObj = v.getJSONObject("box")
            val exp = v.getJSONObject("expected")

            val res = CropCalculator.computeCrop(
                srcW = v.getInt("src_w"),
                srcH = v.getInt("src_h"),
                dstW = v.getInt("dst_w"),
                dstH = v.getInt("dst_h"),
                box = SubjectBox(
                    x = boxObj.getDouble("x"),
                    y = boxObj.getDouble("y"),
                    w = boxObj.getDouble("w"),
                    h = boxObj.getDouble("h"),
                ),
            )

            assertEquals("[$name] x", exp.getInt("x"), res.x)
            assertEquals("[$name] y", exp.getInt("y"), res.y)
            assertEquals("[$name] w", exp.getInt("w"), res.w)
            assertEquals("[$name] h", exp.getInt("h"), res.h)
            assertEquals("[$name] clipped", exp.getBoolean("clipped"), res.clipped)
        }
    }
}
